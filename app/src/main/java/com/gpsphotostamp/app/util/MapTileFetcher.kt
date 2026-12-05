package com.gpsphotostamp.app.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh

enum class MapLayerStyle {
    STREET,
    ROAD,
    SATELLITE
}

/**
 * Multi-provider slippy map tile fetcher with LRU memory caching and
 * Web Mercator projection helpers for both the interactive Map Picker
 * and the photo stamp map thumbnail.
 */
object MapTileFetcher {

    const val TILE_SIZE = 256
    private const val DEFAULT_ZOOM = 16

    private val tileCache: MutableMap<String, Bitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(96, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > 120
            }
        }
    )

    private val snapshotCache: MutableMap<String, Bitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > 16
            }
        }
    )

    fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
        val worldSize = TILE_SIZE * 2.0.pow(zoom.toDouble())
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val x = ((lng + 180.0) / 360.0) * worldSize
        val sinLat = sin(Math.toRadians(clampedLat))
        val y = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * worldSize
        return x to y
    }

    fun worldPxToLatLng(px: Double, py: Double, zoom: Int): Pair<Double, Double> {
        val worldSize = TILE_SIZE * 2.0.pow(zoom.toDouble())
        val wrappedX = ((px % worldSize) + worldSize) % worldSize
        val clampedY = py.coerceIn(0.0, worldSize)
        val lng = (wrappedX / worldSize) * 360.0 - 180.0
        val n = PI - (2.0 * PI * clampedY) / worldSize
        val lat = Math.toDegrees(atan(sinh(n))).coerceIn(-85.05112878, 85.05112878)
        return lat to lng
    }

    fun getCachedTile(
        zoom: Int,
        x: Int,
        y: Int,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        val key = "${style.name}/$zoom/$x/$y"
        return tileCache[key]?.takeIf { !it.isRecycled }
    }

    suspend fun fetchTile(
        zoom: Int,
        x: Int,
        y: Int,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        val maxTile = 1 shl zoom
        if (y < 0 || y >= maxTile) return null
        val wrappedX = ((x % maxTile) + maxTile) % maxTile
        val key = "${style.name}/$zoom/$wrappedX/$y"

        tileCache[key]?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            val urls = buildCandidateUrls(zoom, wrappedX, y, style)
            for (tileUrl in urls) {
                val bmp = downloadBitmap(tileUrl)
                if (bmp != null) {
                    tileCache[key] = bmp
                    return@withContext bmp
                }
            }
            null
        }
    }

    suspend fun fetchMapThumbnail(
        lat: Double,
        lng: Double,
        zoom: Int = DEFAULT_ZOOM,
        outputSizePx: Int = 360,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        if (!GeoFormatUtils.isValidLatLng(lat, lng)) return null
        val key = String.format(Locale.US, "%s,%.4f,%.4f,%d,%d", style.name, lat, lng, zoom, outputSizePx)
        snapshotCache[key]?.takeIf { !it.isRecycled }?.let { return it }

        return withContext(Dispatchers.IO) {
            try {
                val (worldX, worldY) = latLngToWorldPx(lat, lng, zoom)
                val centerTileX = floor(worldX / TILE_SIZE).toInt()
                val centerTileY = floor(worldY / TILE_SIZE).toInt()
                val offsetPxX = (worldX - centerTileX * TILE_SIZE).toInt()
                val offsetPxY = (worldY - centerTileY * TILE_SIZE).toInt()

                val stitched = Bitmap.createBitmap(TILE_SIZE * 3, TILE_SIZE * 3, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(stitched)
                var fetchedAny = false

                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val tile = fetchTile(zoom, centerTileX + dx, centerTileY + dy, style)
                        if (tile != null) {
                            fetchedAny = true
                            canvas.drawBitmap(
                                tile,
                                ((dx + 1) * TILE_SIZE).toFloat(),
                                ((dy + 1) * TILE_SIZE).toFloat(),
                                null
                            )
                        }
                    }
                }

                if (!fetchedAny) {
                    stitched.recycle()
                    return@withContext null
                }

                val centerInStitchedX = TILE_SIZE + offsetPxX
                val centerInStitchedY = TILE_SIZE + offsetPxY
                val cropHalf = 140

                val srcLeft = (centerInStitchedX - cropHalf).coerceIn(0, stitched.width - cropHalf * 2)
                val srcTop = (centerInStitchedY - cropHalf).coerceIn(0, stitched.height - cropHalf * 2)
                val srcRect = Rect(srcLeft, srcTop, srcLeft + cropHalf * 2, srcTop + cropHalf * 2)

                val finalBitmap = Bitmap.createBitmap(outputSizePx, outputSizePx, Bitmap.Config.ARGB_8888)
                val finalCanvas = Canvas(finalBitmap)
                finalCanvas.drawBitmap(
                    stitched,
                    srcRect,
                    Rect(0, 0, outputSizePx, outputSizePx),
                    null
                )
                stitched.recycle()

                snapshotCache[key] = finalBitmap
                finalBitmap
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun buildCandidateUrls(zoom: Int, x: Int, y: Int, style: MapLayerStyle): List<String> {
        val sub = listOf("a", "b", "c")[(((x + y) % 3) + 3) % 3]
        return when (style) {
            MapLayerStyle.STREET -> listOf(
                // 1. OSM France detailed street map (verified watermark-free, rich road labels & buildings)
                "https://$sub.tile.openstreetmap.fr/osmfr/$zoom/$x/$y.png",
                // 2. Esri ArcGIS World Street Map (verified watermark-free, note {z}/{y}/{x})
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x",
                // 3. Esri ArcGIS World Topo Map
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$zoom/$y/$x"
            )
            MapLayerStyle.ROAD -> listOf(
                // 1. Esri ArcGIS World Street Map (clean road map)
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x",
                // 2. Esri ArcGIS World Topo Map
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$zoom/$y/$x",
                // 3. OSM France fallback
                "https://$sub.tile.openstreetmap.fr/osmfr/$zoom/$x/$y.png"
            )
            MapLayerStyle.SATELLITE -> listOf(
                // 1. Esri World Imagery (verified crisp satellite view)
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x",
                // 2. Fallback to Esri World Street Map
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x"
            )
        }
    }

    private fun downloadBitmap(urlStr: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "GPSPhotoStamp/1.0 (Android; contact: gpsphotostamp.local)")
                setRequestProperty("Accept", "image/png,image/jpeg,image/*")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
