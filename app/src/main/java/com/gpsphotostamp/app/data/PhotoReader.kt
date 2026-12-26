package com.gpsphotostamp.app.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.gpsphotostamp.app.core.CameraTags
import com.gpsphotostamp.app.core.ExifSegment
import com.gpsphotostamp.app.core.ExifTime
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.PhotoComment
import com.gpsphotostamp.app.core.PhotoInfo
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/** What a photo's EXIF data says. */
class PhotoDetails(val info: PhotoInfo, val hasTime: Boolean, val camera: CameraTags) {
    val hasPosition: Boolean get() = info.position != null
}

object PhotoReader {

    fun details(exif: ExifInterface): PhotoDetails {
        // 0,0 is what broken software writes when it has no position
        val position = exif.latLong?.let { LatLng(it[0], it[1]) }?.takeIf { it.isValid && (it.lat != 0.0 || it.lng != 0.0) }
        val time = time(exif)
        val (address, note) = PhotoComment.decode(exif.getAttributeBytes(ExifInterface.TAG_USER_COMMENT))
        return PhotoDetails(
            info = PhotoInfo(
                position = position,
                altitudeMeters = exif.getAltitude(Double.NaN).takeIf { it.isFinite() && position != null },
                positionMethod = if (position != null) method(exif) else null,
                address = address,
                timeMillis = time?.millis ?: System.currentTimeMillis(),
                utcOffsetMinutes = time?.offsetMinutes,
                note = note,
            ),
            hasTime = time != null,
            camera = camera(exif),
        )
    }

    private fun time(exif: ExifInterface): ExifTime.Moment? = listOf(
        ExifInterface.TAG_DATETIME_ORIGINAL to ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED to ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_DATETIME to ExifInterface.TAG_OFFSET_TIME,
    ).firstNotNullOfOrNull { (time, offset) -> ExifTime.parse(exif.getAttribute(time), exif.getAttribute(offset)) }

    private fun method(exif: ExifInterface): String? =
        exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)?.removePrefix("ASCII")
            ?.filter { it.isLetterOrDigit() || it == '-' || it == ' ' }?.trim()?.take(20)?.takeIf { it.isNotEmpty() }

    /** Camera model, exposure and the like, so that they survive in the stamped copy. */
    private fun camera(exif: ExifInterface) = CameraTags(
        texts = tags(TEXTS) { exif.getAttribute(it)?.trim()?.takeIf(String::isNotEmpty) },
        integers = tags(INTEGERS) { name -> exif.getAttributeInt(name, -1).takeIf { it >= 0 } },
        decimals = tags(DECIMALS) { name -> exif.getAttributeDouble(name, Double.NaN).takeIf { it.isFinite() } },
    )

    private fun <T : Any> tags(names: Map<Int, String>, read: (String) -> T?): Map<Int, T> = buildMap {
        for ((id, name) in names) read(name)?.let { put(id, it) }
    }

    private val TEXTS = mapOf(
        ExifSegment.MAKE to ExifInterface.TAG_MAKE,
        ExifSegment.MODEL to ExifInterface.TAG_MODEL,
        ExifSegment.LENS_MAKE to ExifInterface.TAG_LENS_MAKE,
        ExifSegment.LENS_MODEL to ExifInterface.TAG_LENS_MODEL,
    )
    private val INTEGERS = mapOf(
        ExifSegment.EXPOSURE_PROGRAM to ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifSegment.ISO to ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifSegment.METERING_MODE to ExifInterface.TAG_METERING_MODE,
        ExifSegment.FLASH to ExifInterface.TAG_FLASH,
        ExifSegment.WHITE_BALANCE to ExifInterface.TAG_WHITE_BALANCE,
        ExifSegment.FOCAL_LENGTH_35MM to ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
    )
    private val DECIMALS = mapOf(
        ExifSegment.EXPOSURE_TIME to ExifInterface.TAG_EXPOSURE_TIME,
        ExifSegment.F_NUMBER to ExifInterface.TAG_F_NUMBER,
        ExifSegment.EXPOSURE_BIAS to ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifSegment.FOCAL_LENGTH to ExifInterface.TAG_FOCAL_LENGTH,
    )
}

/** An encoded picture that can be read more than once: a file or the camera's bytes. */
sealed interface PhotoSource {
    fun exif(): ExifInterface
    fun decode(options: BitmapFactory.Options): Bitmap?

    class Image(private val file: File) : PhotoSource {
        override fun exif() = ExifInterface(file)
        override fun decode(options: BitmapFactory.Options): Bitmap? = BitmapFactory.decodeFile(file.path, options)
    }

    /** A photo in the phone's gallery. */
    class Stored(private val resolver: ContentResolver, private val uri: Uri) : PhotoSource {
        override fun exif() = open { ExifInterface(it) }
        override fun decode(options: BitmapFactory.Options): Bitmap? = open { BitmapFactory.decodeStream(it, null, options) }

        private fun <T> open(read: (InputStream) -> T): T =
            (resolver.openInputStream(uri) ?: throw IOException("Photo cannot be opened")).use(read)
    }

    /**
     * [rotation] is what the camera was asked to apply and [landscape] the shape it delivers when it
     * ignores that request, which some phones do.
     */
    class Shot(private val jpeg: ByteArray, val rotation: Int, val landscape: Boolean) : PhotoSource {
        override fun exif() = ExifInterface(ByteArrayInputStream(jpeg))
        override fun decode(options: BitmapFactory.Options): Bitmap? = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
    }
}

/** Turns encoded pictures into upright bitmaps of a bounded size. */
object PhotoDecoder {

    /** Scaled down in steps of two until it has at most [maxPixels]. Throws [IOException] if it is not a picture. */
    fun upright(source: PhotoSource, maxPixels: Long, mirror: Boolean = false): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source.decode(bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a picture")
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxPixels)
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
            if (Build.VERSION.SDK_INT >= 26) inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val raw = source.decode(options) ?: throw IOException("Unreadable picture")
        // The HDR layer of new phones would light up parts of the stamp
        if (Build.VERSION.SDK_INT >= 34) raw.gainmap = null
        // JPEG has no transparency; without this a clear background would turn black
        if (raw.hasAlpha()) Canvas(raw).drawColor(Color.WHITE, PorterDuff.Mode.DST_OVER)
        return turn(raw, matrix(source, bounds, mirror))
    }

    fun sampleSize(width: Int, height: Int, maxPixels: Long): Int {
        var sample = 1
        while ((width / sample).toLong() * (height / sample) > maxPixels) sample *= 2
        return sample
    }

    private fun matrix(source: PhotoSource, bounds: BitmapFactory.Options, mirror: Boolean): Matrix {
        val matrix = Matrix()
        val exif = try { source.exif() } catch (_: IOException) { null }
        if (exif?.isFlipped == true) matrix.postScale(-1f, 1f)
        var degrees = exif?.rotationDegrees ?: 0
        if (source is PhotoSource.Shot && degrees == 0 && source.rotation % 180 != 0 &&
            source.landscape == (bounds.outWidth > bounds.outHeight)
        ) {
            degrees = source.rotation          // the camera neither turned the picture nor said so
        }
        if (degrees != 0) matrix.postRotate(degrees.toFloat())
        if (mirror) matrix.postScale(-1f, 1f)
        return matrix
    }

    private fun turn(raw: Bitmap, matrix: Matrix): Bitmap {
        if (matrix.isIdentity) return raw
        try {
            return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, false)   // a new, mutable bitmap
        } finally {
            // Also when there was no memory for the second bitmap: the caller then tries a smaller one
            raw.recycle()
        }
    }
}
