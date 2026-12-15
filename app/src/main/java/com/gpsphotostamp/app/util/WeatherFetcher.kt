package com.gpsphotostamp.app.util

import com.gpsphotostamp.app.model.WeatherData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

object WeatherFetcher {
    /** Current weather belongs only on a photo taken now (within 3 hours), not on a back-dated one. */
    fun isCurrentFor(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): Boolean =
        kotlin.math.abs(nowMillis - timestampMillis) <= 3 * 60 * 60 * 1000L


    private data class CachedWeather(
        val data: WeatherData,
        val fetchedAtMillis: Long
    )

    private const val CACHE_TTL_MS = 10 * 60_000L
    private const val CONNECT_TIMEOUT_MS = 2500
    private const val READ_TIMEOUT_MS = 3000

    private val fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cache: MutableMap<String, CachedWeather> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedWeather>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedWeather>?): Boolean {
                return size > 24
            }
        }
    )

    private val inFlight = ConcurrentHashMap<String, Deferred<WeatherData?>>()

    fun getCachedWeather(lat: Double, lng: Double): WeatherData? {
        val key = cacheKey(lat, lng)
        val entry = cache[key] ?: return null
        return if (System.currentTimeMillis() - entry.fetchedAtMillis < CACHE_TTL_MS) {
            entry.data
        } else {
            null
        }
    }

    /**
     * Fetches current Wind (km/h), Surface Pressure (hPa), Relative Humidity (%),
     * and Temperature (°C) from Open-Meteo (free, no API key required), with LRU caching
     * and in-flight deduplication.
     */
    suspend fun fetchCurrentWeather(lat: Double, lng: Double): WeatherData? {
        val key = cacheKey(lat, lng)
        getCachedWeather(lat, lng)?.let { return it }

        val existing = inFlight[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = fetchScope.async {
            var conn: HttpURLConnection? = null
            var shouldDisconnect = false
            try {
                val urlStr = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&current=temperature_2m,relative_humidity_2m,surface_pressure,wind_speed_10m",
                    lat,
                    lng
                )
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "GPSPhotoStampApp/1.1")
                    setRequestProperty("Connection", "keep-alive")
                }

                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    try {
                        conn.errorStream?.use { it.readBytes() }
                    } catch (_: Exception) {
                    }
                    return@async null
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val current = root.optJSONObject("current") ?: return@async null

                val temp = if (current.has("temperature_2m")) current.optDouble("temperature_2m") else Double.NaN
                val humidity = if (current.has("relative_humidity_2m")) current.optDouble("relative_humidity_2m") else Double.NaN
                val pressure = if (current.has("surface_pressure")) current.optDouble("surface_pressure") else Double.NaN
                val wind = if (current.has("wind_speed_10m")) current.optDouble("wind_speed_10m") else Double.NaN

                val data = WeatherData(
                    windKmh = wind.takeIf { !it.isNaN() },
                    pressureHpa = pressure.takeIf { !it.isNaN() },
                    humidityPercent = humidity.takeIf { !it.isNaN() }?.roundToInt(),
                    temperatureC = temp.takeIf { !it.isNaN() }
                )
                if (data.hasAnyData) {
                    cache[key] = CachedWeather(data, System.currentTimeMillis())
                    data
                } else {
                    null
                }
            } catch (_: Exception) {
                shouldDisconnect = true
                null
            } finally {
                if (shouldDisconnect) {
                    conn?.disconnect()
                }
                inFlight.remove(key)
            }
        }

        val winner = inFlight.putIfAbsent(key, deferred) ?: deferred
        if (winner !== deferred) {
            deferred.cancel()
        }
        return winner.await()
    }

    private fun cacheKey(lat: Double, lng: Double): String {
        return String.format(Locale.US, "%.2f,%.2f", lat, lng)
    }
}
