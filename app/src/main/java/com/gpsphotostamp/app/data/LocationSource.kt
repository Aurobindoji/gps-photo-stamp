package com.gpsphotostamp.app.data

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.gpsphotostamp.app.core.Fix
import com.gpsphotostamp.app.core.FixPolicy
import com.gpsphotostamp.app.core.GpsStatus
import com.gpsphotostamp.app.core.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The phone's position. It only runs while a screen that needs it is visible. */
class LocationSource(private val context: Context) {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val _fix = MutableStateFlow<Fix?>(null)
    val fix: StateFlow<Fix?> = _fix
    private var running = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = offer(location)

        // Android before 11 crashes when these three are missing
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    val permitted: Boolean
        get() = granted(ACCESS_FINE_LOCATION) || granted(ACCESS_COARSE_LOCATION)

    /** Whether location is switched on in the phone's quick settings. */
    val switchedOn: Boolean
        get() = if (Build.VERSION.SDK_INT >= 28) {
            manager.isLocationEnabled
        } else {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) || manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }

    fun status(): GpsStatus = FixPolicy.status(permitted, switchedOn, _fix.value, SystemClock.elapsedRealtime())

    /** The position, if it is recent enough to be stamped on a photo. */
    fun current(): Fix? = if (permitted) FixPolicy.usable(_fix.value, SystemClock.elapsedRealtime()) else null

    @SuppressLint("MissingPermission")   // checked by [permitted]; a refusal in between is caught below
    fun start() {
        if (running || !permitted) return
        running = true
        val known = manager.allProviders
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { it in known }
        for (provider in wanted) {
            try {
                manager.getLastKnownLocation(provider)?.let(::offer)
                // Also for providers that are off: updates then begin as soon as the user switches location on.
                // No minimum distance, or a phone at rest would stop reporting and look as if it had lost GPS.
                manager.requestLocationUpdates(provider, INTERVAL_MS, 0f, listener, Looper.getMainLooper())
            } catch (_: SecurityException) {
                // Only the approximate position is allowed: this provider stays out
            } catch (_: IllegalArgumentException) {
                // The provider vanished
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        manager.removeUpdates(listener)
    }

    private fun offer(location: Location) {
        val fix = location.toFix() ?: return
        val now = SystemClock.elapsedRealtime()
        if (fix.ageMs(now) <= FixPolicy.USABLE_MS && FixPolicy.replaces(fix, _fix.value, now)) _fix.value = fix
    }

    private fun Location.toFix(): Fix? {
        val position = LatLng(latitude, longitude)
        if (!position.isValid) return null
        return Fix(
            position = position,
            altitudeMeters = when {
                Build.VERSION.SDK_INT >= 34 && hasMslAltitude() -> mslAltitudeMeters   // above sea level
                hasAltitude() -> altitude
                else -> null
            },
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            speedMps = if (hasSpeed()) speed else null,
            provider = provider ?: "",
            elapsedMs = elapsedRealtimeNanos / 1_000_000,
        )
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PERMISSION_GRANTED

    private companion object {
        const val INTERVAL_MS = 1500L
    }
}
