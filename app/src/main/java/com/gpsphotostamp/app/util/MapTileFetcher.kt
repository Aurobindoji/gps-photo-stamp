package com.gpsphotostamp.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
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

data class FallbackTileMatch(
    val bitmap: Bitmap,
    val srcRect: Rect
)

internal data class TileRange(
    val minTileX: Int,
    val maxTileX: Int,
    val minTileY: Int,
    val maxTileY: Int,
    val worldX: Double,
    val worldY: Double
)

/**
 * High-speed multi-provider slippy map tile fetcher with:
 * - Fast CDN tile sources + automatic unhealthy-host circuit breaker
 * - HTTP keep-alive connection reuse
 * - In-flight request deduplication
 * - Two-tier LRU memory cache (RGB_565) + disk cache
 * - Parallel minimal-tile thumbnail stitching shared between preview and save
 */
@OptIn(ExperimentalCoroutinesApi::class)
object MapTileFetcher {

    const val TILE_SIZE = 256
    const val DEFAULT_ZOOM = 16
    const val MIN_DISPLAY_ZOOM = 3.0
    const val MAX_DISPLAY_ZOOM = 21.0
    const val THUMBNAIL_OUTPUT_PX = 384
    internal const val THUMBNAIL_CROP_HALF = 140

    fun maxNativeZoom(style: MapLayerStyle): Int = when (style) {
        MapLayerStyle.STREET -> 19
        MapLayerStyle.ROAD -> 17
        MapLayerStyle.SATELLITE -> 19
    }

    private const val MAX_MEMORY_TILES = 240
    private const val MAX_SNAPSHOTS = 24
    private const val MAX_DISK_CACHE_BYTES = 25L * 1024L * 1024L
    private const val HOST_COOLDOWN_MS = 120_000L
    private const val HOST_FAILURE_THRESHOLD = 2
    private const val CONNECT_TIMEOUT_MS = 2500
    private const val READ_TIMEOUT_MS = 3500

    // Few parallel requests: the public tile servers ask apps not to flood them
    private val tileDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val fetchScope = CoroutineScope(SupervisorJob() + tileDispatcher)

    private val tileCache: MutableMap<String, Bitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(160, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > MAX_MEMORY_TILES
            }
        }
    )

    private val snapshotCache: MutableMap<String, Bitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(24, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > MAX_SNAPSHOTS
            }
        }
    )

    private val inFlightTiles = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val inFlightSnapshots = ConcurrentHashMap<String, Deferred<Bitmap?>>()
    private val hostFailureCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val hostCooldownUntilMs = ConcurrentHashMap<String, Long>()

    @Volatile
    private var diskCacheDir: File? = null
    private val diskWriteCounter = AtomicInteger(0)

    fun initDiskCache(context: Context) {
        if (diskCacheDir != null) return
        val cacheRoot = context.applicationContext.cacheDir
        val legacyDir = File(cacheRoot, "map_tiles")
        if (legacyDir.exists()) {
            legacyDir.deleteRecursively()
        }
        val dir = File(cacheRoot, "map_tiles_v2")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        diskCacheDir = dir
    }

    fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> =
        latLngToWorldPx(lat, lng, zoom.toDouble())

    fun latLngToWorldPx(lat: Double, lng: Double, zoom: Double): Pair<Double, Double> {
        val worldSize = TILE_SIZE * 2.0.pow(zoom)
        val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
        val x = ((lng + 180.0) / 360.0) * worldSize
        val sinLat = sin(Math.toRadians(clampedLat))
        val y = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * worldSize
        return x to y
    }

    fun worldPxToLatLng(px: Double, py: Double, zoom: Int): Pair<Double, Double> =
        worldPxToLatLng(px, py, zoom.toDouble())

    fun worldPxToLatLng(px: Double, py: Double, zoom: Double): Pair<Double, Double> {
        val worldSize = TILE_SIZE * 2.0.pow(zoom)
        val wrappedX = ((px % worldSize) + worldSize) % worldSize
        val clampedY = py.coerceIn(0.0, worldSize)
        val lng = (wrappedX / worldSize) * 360.0 - 180.0
        val n = PI - (2.0 * PI * clampedY) / worldSize
        val lat = Math.toDegrees(atan(sinh(n))).coerceIn(-85.05112878, 85.05112878)
        return lat to lng
    }

    internal fun computeThumbnailTileRange(
        lat: Double,
        lng: Double,
        zoom: Int,
        cropHalf: Int = THUMBNAIL_CROP_HALF
    ): TileRange {
        val (worldX, worldY) = latLngToWorldPx(lat, lng, zoom)
        val minTileX = floor((worldX - cropHalf) / TILE_SIZE).toInt()
        val maxTileX = floor((worldX + cropHalf - 1.0) / TILE_SIZE).toInt()
        val minTileY = floor((worldY - cropHalf) / TILE_SIZE).toInt()
        val maxTileY = floor((worldY + cropHalf - 1.0) / TILE_SIZE).toInt()
        return TileRange(minTileX, maxTileX, minTileY, maxTileY, worldX, worldY)
    }

    fun getCachedTile(
        zoom: Int,
        x: Int,
        y: Int,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        val maxTile = 1 shl zoom
        if (y < 0 || y >= maxTile) return null
        val wrappedX = ((x % maxTile) + maxTile) % maxTile
        val key = "${style.name}/$zoom/$wrappedX/$y"
        return tileCache[key]?.takeIf { !it.isRecycled }
    }

    /**
     * Looks up a cached parent tile (zoom-1 .. zoom-3) so the map canvas can display
     * a crisp scaled preview immediately while higher-zoom tiles are loading.
     */
    fun findFallbackTile(
        zoom: Int,
        x: Int,
        y: Int,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): FallbackTileMatch? {
        val maxTile = 1 shl zoom
        if (y < 0 || y >= maxTile) return null
        val wrappedX = ((x % maxTile) + maxTile) % maxTile

        for (dz in 1..3) {
            val parentZ = zoom - dz
            if (parentZ < 0) break
            val scale = 1 shl dz
            val parentX = wrappedX shr dz
            val parentY = y shr dz
            val parentBmp = getCachedTile(parentZ, parentX, parentY, style) ?: continue

            val subX = wrappedX and (scale - 1)
            val subY = y and (scale - 1)
            val srcW = (parentBmp.width / scale).coerceAtLeast(1)
            val srcH = (parentBmp.height / scale).coerceAtLeast(1)
            val srcLeft = (subX * srcW).coerceIn(0, parentBmp.width - srcW)
            val srcTop = (subY * srcH).coerceIn(0, parentBmp.height - srcH)
            return FallbackTileMatch(
                bitmap = parentBmp,
                srcRect = Rect(srcLeft, srcTop, srcLeft + srcW, srcTop + srcH)
            )
        }
        return null
    }

    fun getCachedThumbnail(
        lat: Double,
        lng: Double,
        zoom: Int = DEFAULT_ZOOM,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        if (!GeoFormatUtils.isValidLatLng(lat, lng)) return null
        val key = snapshotCacheKey(style, lat, lng, zoom)
        return snapshotCache[key]?.takeIf { !it.isRecycled }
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

        val existing = inFlightTiles[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = fetchScope.async {
            try {
                // 1. Check disk cache first (<2ms)
                readTileFromDisk(style, zoom, wrappedX, y)?.let { diskBmp ->
                    tileCache[key] = diskBmp
                    return@async diskBmp
                }

                // 2. Download from fastest healthy provider
                val urls = prioritizeHealthyUrls(buildCandidateUrls(zoom, wrappedX, y, style))
                for (tileUrl in urls) {
                    val host = extractHost(tileUrl)
                    val bytes = downloadTileBytes(tileUrl)
                    if (bytes != null) {
                        val bmp = decodeTileBitmap(bytes)
                        if (bmp != null) {
                            markHostHealthy(host)
                            tileCache[key] = bmp
                            writeTileToDisk(style, zoom, wrappedX, y, bytes)
                            return@async bmp
                        }
                    }
                    markHostFailure(host)
                }
                null
            } finally {
                inFlightTiles.remove(key)
            }
        }

        val winner = inFlightTiles.putIfAbsent(key, deferred) ?: deferred
        if (winner !== deferred) {
            deferred.cancel()
        }
        return winner.await()
    }

    suspend fun fetchMapThumbnail(
        lat: Double,
        lng: Double,
        zoom: Int = DEFAULT_ZOOM,
        outputSizePx: Int = THUMBNAIL_OUTPUT_PX,
        style: MapLayerStyle = MapLayerStyle.STREET
    ): Bitmap? {
        if (!GeoFormatUtils.isValidLatLng(lat, lng)) return null
        val key = snapshotCacheKey(style, lat, lng, zoom)
        snapshotCache[key]?.takeIf { !it.isRecycled }?.let { return it }

        val existing = inFlightSnapshots[key]
        if (existing != null) {
            return existing.await()
        }

        val deferred = fetchScope.async {
            try {
                val range = computeThumbnailTileRange(lat, lng, zoom, THUMBNAIL_CROP_HALF)
                val cols = (range.maxTileX - range.minTileX + 1).coerceAtLeast(1)
                val rows = (range.maxTileY - range.minTileY + 1).coerceAtLeast(1)

                // Fetch only the exact overlapping tiles (usually 4) in parallel
                val tileCoords = buildList(cols * rows) {
                    for (ty in range.minTileY..range.maxTileY) {
                        for (tx in range.minTileX..range.maxTileX) {
                            add(tx to ty)
                        }
                    }
                }

                val fetchedTiles = coroutineScope {
                    tileCoords.map { (tx, ty) ->
                        async { Triple(tx, ty, fetchTile(zoom, tx, ty, style)) }
                    }.awaitAll()
                }

                if (fetchedTiles.none { it.third != null }) {
                    return@async null
                }

                val stitchedW = cols * TILE_SIZE
                val stitchedH = rows * TILE_SIZE
                val stitched = Bitmap.createBitmap(stitchedW, stitchedH, Bitmap.Config.RGB_565)
                val canvas = Canvas(stitched)
                canvas.drawColor(android.graphics.Color.rgb(241, 245, 249))

                for ((tx, ty, tile) in fetchedTiles) {
                    if (tile != null && !tile.isRecycled) {
                        canvas.drawBitmap(
                            tile,
                            ((tx - range.minTileX) * TILE_SIZE).toFloat(),
                            ((ty - range.minTileY) * TILE_SIZE).toFloat(),
                            null
                        )
                    }
                }

                val centerInStitchedX = (range.worldX - range.minTileX * TILE_SIZE).toInt()
                val centerInStitchedY = (range.worldY - range.minTileY * TILE_SIZE).toInt()
                val cropSize = THUMBNAIL_CROP_HALF * 2

                val srcLeft = (centerInStitchedX - THUMBNAIL_CROP_HALF)
                    .coerceIn(0, (stitchedW - cropSize).coerceAtLeast(0))
                val srcTop = (centerInStitchedY - THUMBNAIL_CROP_HALF)
                    .coerceIn(0, (stitchedH - cropSize).coerceAtLeast(0))
                val srcRect = Rect(
                    srcLeft,
                    srcTop,
                    (srcLeft + cropSize).coerceAtMost(stitchedW),
                    (srcTop + cropSize).coerceAtMost(stitchedH)
                )

                val targetSize = outputSizePx.coerceAtLeast(THUMBNAIL_OUTPUT_PX)
                val finalBitmap = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.RGB_565)
                val finalCanvas = Canvas(finalBitmap)
                finalCanvas.drawBitmap(
                    stitched,
                    srcRect,
                    Rect(0, 0, targetSize, targetSize),
                    Paint(Paint.FILTER_BITMAP_FLAG)
                )
                stitched.recycle()

                snapshotCache[key] = finalBitmap
                finalBitmap
            } catch (_: Exception) {
                null
            } finally {
                inFlightSnapshots.remove(key)
            }
        }

        val winner = inFlightSnapshots.putIfAbsent(key, deferred) ?: deferred
        if (winner !== deferred) {
            deferred.cancel()
        }
        return winner.await()
    }

    private fun snapshotCacheKey(
        style: MapLayerStyle,
        lat: Double,
        lng: Double,
        zoom: Int
    ): String {
        return String.format(Locale.US, "%s,%.4f,%.4f,%d", style.name, lat, lng, zoom)
    }

    internal fun buildCandidateUrls(zoom: Int, x: Int, y: Int, style: MapLayerStyle): List<String> {
        return when (style) {
            MapLayerStyle.STREET -> buildList {
                // 1. Standard OSM detailed street & building map (supports crisp tiles up to Z19, watermark-free)
                add("https://tile.openstreetmap.org/$zoom/$x/$y.png")
                // 2. Esri ArcGIS World Street Map fallback (supports up to Z17 without placeholder tiles)
                if (zoom <= 17) {
                    add("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x")
                }
            }
            MapLayerStyle.ROAD -> listOf(
                // 1. Esri ArcGIS World Street Map (clean road map, native up to Z17)
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x",
                // 2. Esri ArcGIS World Topo Map
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$zoom/$y/$x",
                // 3. Standard OSM fallback
                "https://tile.openstreetmap.org/$zoom/$x/$y.png"
            )
            MapLayerStyle.SATELLITE -> buildList {
                // 1. Esri World Imagery (crisp satellite view up to Z19)
                add("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x")
                // 2. Fallback to OSM / Esri Street
                add("https://tile.openstreetmap.org/$zoom/$x/$y.png")
                if (zoom <= 17) {
                    add("https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x")
                }
            }
        }
    }

    private fun prioritizeHealthyUrls(urls: List<String>): List<String> {
        val now = System.currentTimeMillis()
        val healthy = urls.filter { url ->
            val cooldown = hostCooldownUntilMs[extractHost(url)] ?: 0L
            now >= cooldown
        }
        return if (healthy.isNotEmpty()) healthy else urls
    }

    private fun markHostHealthy(host: String) {
        hostFailureCounts[host]?.set(0)
        hostCooldownUntilMs.remove(host)
    }

    private fun markHostFailure(host: String) {
        val count = hostFailureCounts.computeIfAbsent(host) { AtomicInteger(0) }.incrementAndGet()
        if (count >= HOST_FAILURE_THRESHOLD) {
            hostCooldownUntilMs[host] = System.currentTimeMillis() + HOST_COOLDOWN_MS
        }
    }

    private fun extractHost(urlStr: String): String {
        return try {
            URL(urlStr).host
        } catch (_: Exception) {
            urlStr
        }
    }

    private fun downloadTileBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        var shouldDisconnect = false
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "GPSPhotoStamp/${com.gpsphotostamp.app.BuildConfig.VERSION_NAME} (Android; +https://github.com/Aurobindoji/gps-photo-stamp)")
                setRequestProperty("Accept", "image/png,image/jpeg,image/*")
                setRequestProperty("Connection", "keep-alive")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                try {
                    conn.errorStream?.use { it.readBytes() }
                } catch (_: Exception) {
                }
                return null
            }
            conn.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            shouldDisconnect = true
            null
        } finally {
            // Only disconnect on error; closing the stream normally allows HTTP keep-alive socket reuse
            if (shouldDisconnect) {
                conn?.disconnect()
            }
        }
    }

    private fun decodeTileBitmap(bytes: ByteArray): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun diskTileFile(style: MapLayerStyle, zoom: Int, x: Int, y: Int): File? {
        val dir = diskCacheDir ?: return null
        return File(dir, "${style.name}_${zoom}_${x}_${y}.tile")
    }

    private fun readTileFromDisk(style: MapLayerStyle, zoom: Int, x: Int, y: Int): Bitmap? {
        val file = diskTileFile(style, zoom, x, y) ?: return null
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            val bytes = file.readBytes()
            val bmp = decodeTileBitmap(bytes)
            if (bmp != null) {
                file.setLastModified(System.currentTimeMillis())
            } else {
                file.delete()
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    private fun writeTileToDisk(style: MapLayerStyle, zoom: Int, x: Int, y: Int, bytes: ByteArray) {
        val file = diskTileFile(style, zoom, x, y) ?: return
        try {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) {
                tmp.delete()
            }
            if (diskWriteCounter.incrementAndGet() % 40 == 0) {
                trimDiskCacheIfNeeded()
            }
        } catch (_: Exception) {
        }
    }

    private fun trimDiskCacheIfNeeded() {
        val dir = diskCacheDir ?: return
        try {
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= MAX_DISK_CACHE_BYTES) return

            val targetBytes = (MAX_DISK_CACHE_BYTES * 0.75).toLong()
            val sortedOldest = files.sortedBy { it.lastModified() }
            for (f in sortedOldest) {
                if (totalBytes <= targetBytes) break
                val len = f.length()
                if (f.delete()) {
                    totalBytes -= len
                }
            }
        } catch (_: Exception) {
        }
    }
}
