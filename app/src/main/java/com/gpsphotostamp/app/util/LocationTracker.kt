package com.gpsphotostamp.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.gpsphotostamp.app.model.GeoLocationData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

class LocationTracker(private val context: Context) {

    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _locationState = MutableStateFlow(GeoLocationData())
    val locationState: StateFlow<GeoLocationData> = _locationState.asStateFlow()

    private val _isTracking = MutableStateFlow(false)
    val isTracking: StateFlow<Boolean> = _isTracking.asStateFlow()

    private var lastGeocodedLat: Double? = null
    private var lastGeocodedLng: Double? = null
    private var geocodeJob: Job? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleNewLocation(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (!hasLocationPermission()) return
        stopTracking()
        _isTracking.value = true

        // Seed with best last known location immediately
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }

        var bestLast: Location? = null
        for (provider in providers) {
            try {
                if (locationManager.allProviders.contains(provider)) {
                    val last = locationManager.getLastKnownLocation(provider)
                    // An old cached fix can be from another place: use it only if it is recent
                    if (last != null && ageMs(last) <= MAX_SEED_AGE_MS && isBetterLocation(last, bestLast)) {
                        bestLast = last
                    }
                }
            } catch (_: Exception) {
            }
        }
        bestLast?.let { handleNewLocation(it) }

        // Request active updates from GPS, Network, and Fused (API 31+)
        val activeProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }

        for (provider in activeProviders) {
            try {
                if (locationManager.allProviders.contains(provider) &&
                    locationManager.isProviderEnabled(provider)
                ) {
                    locationManager.requestLocationUpdates(
                        provider,
                        2500L,
                        2f,
                        listener,
                        Looper.getMainLooper()
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    fun stopTracking() {
        try {
            locationManager.removeUpdates(listener)
        } catch (_: Exception) {
        }
        _isTracking.value = false
    }

    private fun ageMs(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000L

    private fun handleNewLocation(location: Location) {
        val cur = _locationState.value
        val now = SystemClock.elapsedRealtime()
        val fixAt = location.elapsedRealtimeNanos / 1_000_000L
        if (!shouldReplace(
                curAccuracy = cur.accuracyMeters,
                curAgeMs = cur.fixElapsedMs?.let { now - it },
                newAccuracy = if (location.hasAccuracy()) location.accuracy else null,
                newAgeMs = now - fixAt
            )
        ) return
        val currentAddress = cur.address
        _locationState.value = GeoLocationData(
            latitude = location.latitude,
            longitude = location.longitude,
            altitudeMeters = if (location.hasAltitude()) location.altitude else null,
            accuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
            address = currentAddress,
            provider = location.provider ?: "gps",
            isManual = false,
            fixElapsedMs = fixAt
        )

        val prevLat = lastGeocodedLat
        val prevLng = lastGeocodedLng
        val movedEnough = prevLat == null || prevLng == null ||
            abs(prevLat - location.latitude) > 0.00025 ||
            abs(prevLng - location.longitude) > 0.00025 ||
            currentAddress.isBlank()

        if (movedEnough) {
            lastGeocodedLat = location.latitude
            lastGeocodedLng = location.longitude
            geocodeJob?.cancel()
            geocodeJob = scope.launch {
                val addr = reverseGeocode(context, location.latitude, location.longitude)
                if (addr.isNotBlank()) {
                    _locationState.value = _locationState.value.copy(address = addr)
                }
            }
        }
    }

    private fun isBetterLocation(candidate: Location, currentBest: Location?): Boolean {
        if (currentBest == null) return true
        val timeDelta = candidate.time - currentBest.time
        val isSignificantlyNewer = timeDelta > 60_000L
        val isSignificantlyOlder = timeDelta < -60_000L
        if (isSignificantlyNewer) return true
        if (isSignificantlyOlder) return false

        val accuracyDelta = (candidate.accuracy - currentBest.accuracy).toInt()
        return accuracyDelta < 0 || (timeDelta > 0 && accuracyDelta <= 30)
    }

    companion object {
        const val MAX_SEED_AGE_MS = 2 * 60_000L
        /** A fix counts as current this long; after that any newer fix may replace it */
        const val FRESH_MS = 30_000L
        /** "GPS locked" needs at least this accuracy and a fresh fix */
        const val LOCK_ACCURACY_M = 50f

        /**
         * Whether a new fix should replace the shown one. A coarse network fix must not
         * overwrite a fresh, clearly better GPS fix; an older fix never replaces a newer one.
         */
        fun shouldReplace(curAccuracy: Float?, curAgeMs: Long?, newAccuracy: Float?, newAgeMs: Long): Boolean {
            if (curAgeMs == null) return true
            if (newAgeMs > curAgeMs) return false
            if (curAgeMs > FRESH_MS) return true
            if (curAccuracy == null) return true
            if (newAccuracy == null) return false
            return newAccuracy <= curAccuracy * 1.5f + 5f
        }

        fun isLocked(data: GeoLocationData, nowElapsedMs: Long): Boolean {
            if (!data.hasCoordinates) return false
            val acc = data.accuracyMeters ?: return false
            val at = data.fixElapsedMs ?: return false
            return acc <= LOCK_ACCURACY_M && nowElapsedMs - at <= FRESH_MS * 2
        }

        suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): String {
            val plusCode = PlusCodeUtils.encodeShort(lat, lng)
            if (!Geocoder.isPresent()) return plusCode
            return withContext(Dispatchers.IO) {
                try {
                    val geocoder = Geocoder(context, Locale.getDefault())
                    val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        withTimeoutOrNull(8000L) {
                            suspendCancellableCoroutine<List<Address>> { cont ->
                                geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                                    override fun onGeocode(addresses: MutableList<Address>) {
                                        if (cont.isActive) cont.resume(addresses)
                                    }
                                    // Without this the call could wait forever when the service fails
                                    override fun onError(errorMessage: String?) {
                                        if (cont.isActive) cont.resume(emptyList())
                                    }
                                })
                            }
                        } ?: emptyList()
                    } else {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocation(lat, lng, 1).orEmpty()
                    }
                    val formatted = addresses.firstOrNull()?.let { formatAddress(it) }.orEmpty()
                    if (formatted.isBlank()) {
                        plusCode
                    } else if (formatted.contains("+")) {
                        formatted
                    } else {
                        "$plusCode, $formatted"
                    }
                } catch (_: Exception) {
                    plusCode
                }
            }
        }

        suspend fun searchPlace(
            context: Context,
            query: String
        ): Triple<Double, Double, String>? {
            if (query.isBlank() || !Geocoder.isPresent()) return null
            return withContext(Dispatchers.IO) {
                try {
                    val geocoder = Geocoder(context, Locale.getDefault())
                    val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        withTimeoutOrNull(8000L) {
                            suspendCancellableCoroutine<List<Address>> { cont ->
                                geocoder.getFromLocationName(query, 1, object : Geocoder.GeocodeListener {
                                    override fun onGeocode(addresses: MutableList<Address>) {
                                        if (cont.isActive) cont.resume(addresses)
                                    }
                                    override fun onError(errorMessage: String?) {
                                        if (cont.isActive) cont.resume(emptyList())
                                    }
                                })
                            }
                        } ?: emptyList()
                    } else {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocationName(query, 1).orEmpty()
                    }
                    val first = addresses.firstOrNull() ?: return@withContext null
                    Triple(first.latitude, first.longitude, formatAddress(first))
                } catch (_: Exception) {
                    null
                }
            }
        }

        private fun formatAddress(addr: Address): String {
            val line = addr.getAddressLine(0)
            if (!line.isNullOrBlank()) return line.trim()
            return listOfNotNull(
                addr.thoroughfare,
                addr.subLocality,
                addr.locality,
                addr.adminArea,
                addr.postalCode,
                addr.countryName
            ).distinct().joinToString(", ")
        }
    }
}
