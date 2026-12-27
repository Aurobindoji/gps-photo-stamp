package com.gpsphotostamp.app.data

import android.annotation.TargetApi
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.os.SystemClock
import android.util.LruCache
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.LogText
import com.gpsphotostamp.app.core.PlusCode
import com.gpsphotostamp.app.core.Weather
import com.gpsphotostamp.app.core.WeatherApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

class Place(val position: LatLng, val address: String)

/** What the geocoding service found, or what kept it from answering. */
private typealias Done = (List<Address>, String?) -> Unit

/** Addresses, from the phone's own geocoding service. */
class Places(private val context: Context) {
    private val io = Dispatchers.IO.asExecutor()
    private val known = LruCache<String, String>(32)

    val available: Boolean get() = Geocoder.isPresent()

    /** Address with its Plus Code, or null when the service has no answer (offline, for example). */
    suspend fun address(p: LatLng): String? {
        val key = String.format(Locale.US, "%.4f,%.4f", p.lat, p.lng)
        known[key]?.let { return it }
        val text = ask("address") { coder, done ->
            if (Build.VERSION.SDK_INT >= 33) {
                coder.getFromLocation(p.lat, p.lng, 1, Answer(done))
            } else {
                @Suppress("DEPRECATION")
                done(coder.getFromLocation(p.lat, p.lng, 1).orEmpty(), null)
            }
        }.firstOrNull()?.oneLine()?.takeIf { it.isNotEmpty() } ?: return null
        return withPlusCode(p, text).also { known.put(key, it) }
    }

    suspend fun search(query: String): List<Place> = ask(SEARCH) { coder, done ->
        if (Build.VERSION.SDK_INT >= 33) {
            coder.getFromLocationName(query, MAX_RESULTS, Answer(done))
        } else {
            @Suppress("DEPRECATION")
            done(coder.getFromLocationName(query, MAX_RESULTS).orEmpty(), null)
        }
    }.filter { it.hasLatitude() && it.hasLongitude() }.map {
        val p = LatLng(it.latitude, it.longitude)
        Place(p, withPlusCode(p, it.oneLine().ifEmpty { query }))
    }

    /** Without an address the full code is used: the short one only works next to a town name. */
    fun withoutAddress(p: LatLng): String = PlusCode.full(p)

    private fun withPlusCode(p: LatLng, address: String) =
        if (PLUS_CODE.containsMatchIn(address)) address else "${PlusCode.local(p)}, $address"

    /** Never fails and never waits forever: some phones' services simply do not answer. */
    private suspend fun ask(what: String, request: (Geocoder, Done) -> Unit): List<Address> {
        if (!available) {
            AppLog.change(TAG, what, "this phone has no such service")
            return emptyList()
        }
        val started = SystemClock.elapsedRealtime()
        val answer = withTimeoutOrNull(TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val done: Done = { found, error -> if (cont.isActive) cont.resume(found to error) }
                io.execute {
                    try {
                        request(Geocoder(context, Locale.getDefault()), done)
                    } catch (e: IOException) {
                        done(emptyList(), LogText.brief(e))
                    } catch (e: IllegalArgumentException) {
                        done(emptyList(), LogText.brief(e))
                    }
                }
            }
        }
        val (found, error) = answer ?: (emptyList<Address>() to "no answer")
        val state = when {
            error == null -> if (found.isEmpty()) "nothing found" else "works"
            what == SEARCH && answer != null -> "failed"          // the message may repeat what the user typed
            else -> error
        }
        AppLog.change(TAG, what, state, ", ${SystemClock.elapsedRealtime() - started} ms")
        return found
    }

    /** A class of its own, because Android before 13 does not know the interface. */
    @TargetApi(33)
    private class Answer(private val done: Done) : Geocoder.GeocodeListener {
        override fun onGeocode(addresses: MutableList<Address>) = done(addresses, null)
        override fun onError(errorMessage: String?) = done(emptyList(), "error $errorMessage")
    }

    private fun Address.oneLine(): String = getAddressLine(0)?.trim()?.takeIf { it.isNotEmpty() }
        ?: listOfNotNull(thoroughfare, subLocality, locality, adminArea, postalCode, countryName).distinct().joinToString(", ")

    private companion object {
        const val TAG = "Places"
        const val SEARCH = "search"
        const val TIMEOUT_MS = 8_000L
        const val MAX_RESULTS = 5
        val PLUS_CODE = Regex("\\b[2-9CFGHJMPQRVWX]{4,8}\\+[2-9CFGHJMPQRVWX]{2,3}\\b")
    }
}

/** Weather for a place and time, from Open-Meteo. */
class WeatherService(private val http: Http) {
    private class Entry(val weather: Weather, val until: Long)

    private val known = LruCache<String, Entry>(32)

    /** Null when there is no answer or the time lies in the future. */
    suspend fun at(place: LatLng, timeMillis: Long): Weather? {
        val now = System.currentTimeMillis()
        val url = WeatherApi.url(place, timeMillis, now) ?: return null
        known[url]?.takeIf { now < it.until }?.let { return it.weather }
        val weather = try {
            WeatherApi.parse(String(http.get(url, MAX_BYTES, "application/json"))).also { note(if (it != null) "works" else "no data") }
        } catch (e: IOException) {
            note(LogText.brief(e))
            null
        } catch (e: org.json.JSONException) {
            note(e.javaClass.simpleName)            // its message holds the whole answer, and with it the place
            null
        }
        return weather?.also { known.put(url, Entry(it, now + KEEP_MS)) }
    }

    private fun note(state: String) = AppLog.change("Weather", "Open-Meteo", state)

    private companion object {
        const val KEEP_MS = 10 * 60_000L
        const val MAX_BYTES = 64 * 1024
    }
}
