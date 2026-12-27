package com.gpsphotostamp.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.LogText
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.Mercator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

private const val ESRI = "https://server.arcgisonline.com/ArcGIS/rest/services"

/** Where map pictures come from. The credit is a condition of the providers. */
enum class TileProvider(val maxZoom: Int, val credit: String) {
    OSM(19, "© OpenStreetMap"),
    ESRI_STREET(17, "© Esri"),
    ESRI_IMAGERY(19, "© Esri");

    // blankTile=false: the server says "not there" instead of sending a "no data" picture
    fun url(z: Int, x: Int, y: Int): String = when (this) {
        OSM -> "https://tile.openstreetmap.org/$z/$x/$y.png"
        ESRI_STREET -> "$ESRI/World_Street_Map/MapServer/tile/$z/$y/$x?blankTile=false"
        ESRI_IMAGERY -> "$ESRI/World_Imagery/MapServer/tile/$z/$y/$x?blankTile=false"
    }
}

/** First choice and stand-in for each map style. A satellite view never falls back to a street map. */
val MapStyle.providers: List<TileProvider>
    get() = when (this) {
        MapStyle.STREET -> listOf(TileProvider.OSM, TileProvider.ESRI_STREET)
        MapStyle.ROAD -> listOf(TileProvider.ESRI_STREET)
        MapStyle.SATELLITE -> listOf(TileProvider.ESRI_IMAGERY)
    }

data class TileId(val provider: TileProvider, val z: Int, val x: Int, val y: Int) {
    val parent: TileId get() = TileId(provider, z - 1, x shr 1, y shr 1)
}

/** Map tiles: memory first, then the cache folder, then the network with few requests at a time. */
class TileStore(cacheDir: File, private val http: Http) {
    private val dir = File(cacheDir, "tiles")
    private val memory = object : LruCache<TileId, Bitmap>(MEMORY_KB) {
        override fun sizeOf(key: TileId, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val missing = Collections.synchronizedSet(HashSet<TileId>())
    private val slots = Semaphore(PARALLEL)
    private val writes = AtomicInteger()

    fun peek(id: TileId): Bitmap? = memory[id]

    /** Known not to exist, so asking again is pointless. */
    fun isMissing(id: TileId): Boolean = id in missing

    suspend fun load(id: TileId): Bitmap? {
        memory[id]?.let { return it }
        if (isMissing(id)) return null
        return withContext(Dispatchers.IO) {
            val file = File(dir, "${id.provider.name}_${id.z}_${id.x}_${id.y}")
            val fresh = System.currentTimeMillis() - file.lastModified() < KEEP_MS
            (if (fresh) decode(file) else null)
                ?: slots.withPermit { memory[id] ?: download(id, file) }
                ?: decode(file)          // an old tile is better than none
        }?.also { memory.put(id, it) }
    }

    fun trimMemory() = memory.evictAll()

    private suspend fun download(id: TileId, file: File): Bitmap? = try {
        val bytes = http.get(id.provider.url(id.z, id.x, id.y), MAX_TILE_BYTES, "image/*")
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, OPTIONS)?.also { store(file, bytes) }.also { note(id, if (it != null) "works" else "no picture") }
    } catch (e: HttpStatusException) {
        if (e.code == 404) {
            if (missing.size > 2000) missing.clear()
            missing.add(id)
        } else {
            note(id, "HTTP ${e.code}")
        }
        null
    } catch (e: IOException) {
        note(id, LogText.brief(e))
        null
    }

    private fun note(id: TileId, state: String) = AppLog.change("Map", id.provider.name, state)

    private fun decode(file: File): Bitmap? =
        if (file.exists()) BitmapFactory.decodeFile(file.path, OPTIONS) else null

    private fun store(file: File, bytes: ByteArray) {
        try {
            dir.mkdirs()
            val part = File.createTempFile("tile", ".part", dir)
            part.writeBytes(bytes)
            if (!part.renameTo(file)) part.delete()
            if (writes.incrementAndGet() % 64 == 1) trimDisk()
        } catch (_: IOException) {
            // The cache is only a convenience
        }
    }

    private fun trimDisk() {
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= DISK_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            total -= f.length()
            f.delete()
            if (total <= DISK_BYTES * 3 / 4) return
        }
    }

    private companion object {
        const val PARALLEL = 4                          // the public servers ask apps to be modest
        const val MAX_TILE_BYTES = 512 * 1024
        const val DISK_BYTES = 32L * 1024 * 1024
        const val KEEP_MS = 30L * 24 * 3_600_000
        val MEMORY_KB = (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt().coerceIn(4 * 1024, 16 * 1024)
        val OPTIONS get() = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
    }
}

/** The small map on the stamp, ready to draw, with the credit it has to carry. */
class MiniMap(val bitmap: Bitmap, val credit: String)

/** Puts the small map together from tiles, with the photo's position exactly in the middle. */
class MiniMaps(private val tiles: TileStore) {
    private val made = LruCache<String, MiniMap>(4)

    private fun key(center: LatLng, style: MapStyle) =
        "%s,%.4f,%.4f".format(java.util.Locale.US, style.name, center.lat, center.lng)

    fun peek(center: LatLng, style: MapStyle): MiniMap? = made[key(center, style)]

    /** Null until every tile is there: half a map would look like a real place with nothing in it. */
    suspend fun load(center: LatLng, style: MapStyle): MiniMap? {
        peek(center, style)?.let { return it }
        return style.providers.firstNotNullOfOrNull { compose(center, it) }?.also { made.put(key(center, style), it) }
    }

    private suspend fun compose(center: LatLng, provider: TileProvider): MiniMap? {
        val middle = Mercator.toWorld(center, ZOOM.toDouble())
        val left = middle.x - CROP / 2.0
        val top = middle.y - CROP / 2.0
        val columns = tileRange(left)
        val rows = tileRange(top)
        val count = 1 shl ZOOM
        if (rows.first < 0 || rows.last >= count) return null
        val parts = coroutineScope {
            rows.flatMap { y ->
                columns.map { x ->
                    async { Triple(x, y, tiles.load(TileId(provider, ZOOM, Math.floorMod(x, count), y))) }
                }
            }.awaitAll()
        }
        if (parts.any { it.third == null }) return null
        val scale = SIZE / CROP.toFloat()
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((x, y, tile) in parts) {
            val x0 = ((x * Mercator.TILE - left) * scale).toFloat()
            val y0 = ((y * Mercator.TILE - top) * scale).toFloat()
            val side = Mercator.TILE * scale
            canvas.drawBitmap(tile!!, null, RectF(x0, y0, x0 + side, y0 + side), paint)
        }
        return MiniMap(bitmap, provider.credit)
    }

    private fun tileRange(start: Double): IntRange =
        floor(start / Mercator.TILE).toInt()..floor((start + CROP - 1) / Mercator.TILE).toInt()

    private companion object {
        const val ZOOM = 17
        const val CROP = 384        // map pixels shown: about 400 m across in India
        const val SIZE = 640        // sharp enough for a 12 megapixel photo
    }
}
