package com.gpsphotostamp.app.stamp

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import com.gpsphotostamp.app.BuildConfig
import com.gpsphotostamp.app.core.CameraTags
import com.gpsphotostamp.app.core.ExifSegment
import com.gpsphotostamp.app.core.SegmentInserter
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.MiniMaps
import com.gpsphotostamp.app.data.PhotoDecoder
import com.gpsphotostamp.app.data.PhotoReader
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.data.PhotoStore
import com.gpsphotostamp.app.data.WeatherService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

sealed interface SaveResult {
    class Saved(val uri: Uri) : SaveResult
    data object StorageFull : SaveResult
    data object Failed : SaveResult
}

/** Turns a picture and its stamp into a finished photo in the gallery. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoSaver(
    private val context: Context,
    private val store: PhotoStore,
    private val maps: MiniMaps,
    private val weather: WeatherService,
) {
    // One photo at a time: a full-size bitmap takes 50 MB or more
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val painter by lazy { StampPainter(context) }

    private val maxPixels: Long by lazy {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        if (manager.isLowRamDevice) 12_600_000L else 25_000_000L
    }

    /** Never throws, except when the calling coroutine is cancelled. */
    suspend fun save(source: PhotoSource, stamp: Stamp, prefix: String, mirror: Boolean = false): SaveResult {
        val started = SystemClock.elapsedRealtime()
        val complete = complete(stamp)
        return withContext(worker) {
            try {
                SaveResult.Saved(write(source, complete, prefix, mirror)).also {
                    val info = complete.info
                    AppLog.i(
                        TAG,
                        "$prefix saved after ${SystemClock.elapsedRealtime() - started} ms, position ${info.position != null}, " +
                            "address ${info.address.isNotEmpty()}, weather ${!info.weather.isEmpty}, map ${complete.map != null}",
                    )
                }
            } catch (e: Exception) {
                AppLog.w(TAG, "Photo not saved, ${freeBytes() / 1024 / 1024} MB free", e)
                if (freeBytes() < MIN_FREE_BYTES) SaveResult.StorageFull else SaveResult.Failed
            } catch (e: OutOfMemoryError) {
                AppLog.w(TAG, "Photo not saved", e)
                SaveResult.Failed
            }
        }
    }

    /** Fetches what the preview did not have yet. The camera is free again meanwhile, so a short wait hurts nobody. */
    private suspend fun complete(stamp: Stamp): Stamp {
        val info = stamp.info
        val place = info.position
        if (place == null || !stamp.config.applyVisualStamp) return stamp
        return coroutineScope {
            val map = async {
                stamp.map ?: withTimeoutOrNull(WAIT_MS) { maps.load(place, stamp.config.mapStyle) }
            }
            val sky = async {
                if (stamp.config.showWeather && info.weather.isEmpty) {
                    withTimeoutOrNull(WAIT_MS) { weather.at(place, info.timeMillis) }
                } else {
                    null
                }
            }
            Stamp(sky.await()?.let { info.copy(weather = it) } ?: info, stamp.config, map.await())
        }
    }

    private fun write(source: PhotoSource, stamp: Stamp, prefix: String, mirror: Boolean): Uri {
        if (freeBytes() < MIN_FREE_BYTES) throw IOException("Storage full")
        val camera = try {
            PhotoReader.details(source.exif()).camera
        } catch (_: IOException) {
            CameraTags.NONE
        }
        val bitmap = try {
            PhotoDecoder.upright(source, maxPixels, mirror)
        } catch (_: OutOfMemoryError) {
            AppLog.w(TAG, "Too little memory for the whole photo")
            // A smaller photo is better than none
            PhotoDecoder.upright(source, maxPixels / 4, mirror)
        }
        try {
            painter.layout(stamp, bitmap.width, bitmap.height)?.draw(Canvas(bitmap))
            val exif = if (stamp.config.writeExifMetadata) {
                ExifSegment.build(stamp.info, camera, bitmap.width, bitmap.height, SOFTWARE)
            } else {
                null
            }
            return store.save(fileName(stamp, prefix), stamp.info.timeMillis) { out ->
                val target = if (exif != null) SegmentInserter(out, exif) else out
                // compress() reports a full disk only through its result
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, target)) throw IOException("JPEG not written")
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun fileName(stamp: Stamp, prefix: String): String =
        "${prefix}_${StampText.time(stamp.info.timeMillis, "yyyyMMdd_HHmmss", StampText.zone(stamp.info))}.jpg"

    private fun freeBytes(): Long = Environment.getExternalStorageDirectory().usableSpace

    companion object {
        /** The beginning of every file name, also in version 1. The gallery finds photos by it. */
        const val CAMERA_PREFIX = "GPS_STAMP_CAM"
        const val EDIT_PREFIX = "GPS_STAMP_EDIT"

        private const val TAG = "PhotoSaver"
        private const val SOFTWARE = "GPS Photo Stamp ${BuildConfig.VERSION_NAME}"
        private const val QUALITY = 92
        private const val WAIT_MS = 4_000L
        private const val MIN_FREE_BYTES = 20L * 1024 * 1024
    }
}
