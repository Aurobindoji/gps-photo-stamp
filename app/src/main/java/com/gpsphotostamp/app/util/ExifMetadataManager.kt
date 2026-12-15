package com.gpsphotostamp.app.util

import android.content.Context
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.gpsphotostamp.app.model.PhotoStampMetadata
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToLong

object ExifMetadataManager {

    fun readMetadata(context: Context, uri: Uri): PhotoStampMetadata {
        val targetUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                MediaStore.setRequireOriginal(uri)
            } catch (_: Exception) {
                uri
            }
        } else {
            uri
        }

        val exif = tryReadExif(context, targetUri) ?: tryReadExif(context, uri)
        if (exif == null) {
            return PhotoStampMetadata(
                timestampMillis = System.currentTimeMillis(),
                hasExistingGps = false,
                hasExistingTimestamp = false
            )
        }

        val lat = GeoFormatUtils.parseExifRationalDms(
            exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE),
            exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)
        )
        val lng = GeoFormatUtils.parseExifRationalDms(
            exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE),
            exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)
        )

        val validLatLng = if (lat != null && lng != null &&
            GeoFormatUtils.isValidLatLng(lat, lng) &&
            !(lat == 0.0 && lng == 0.0)
        ) {
            lat to lng
        } else {
            null
        }

        val altRaw = exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE)
        val altRef = exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF)
        val altitude = parseAltitude(altRaw, altRef)

        val dateString = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        val parsedTimestamp = GeoFormatUtils.parseExifDateTime(dateString)

        val rawComment = (readUnicodeComment(context, targetUri) ?: readUnicodeComment(context, uri)
            ?: exif.getAttribute(ExifInterface.TAG_USER_COMMENT).orEmpty()).trim()
        val (savedAddress, savedNote) = parseUserComment(rawComment)

        return PhotoStampMetadata(
            latitude = validLatLng?.first,
            longitude = validLatLng?.second,
            altitudeMeters = altitude,
            address = savedAddress,
            timestampMillis = parsedTimestamp ?: System.currentTimeMillis(),
            note = savedNote,
            hasExistingGps = validLatLng != null,
            hasExistingTimestamp = parsedTimestamp != null
        )
    }

    fun readOrientation(context: Context, uri: Uri): Int {
        val exif = tryReadExif(context, uri) ?: return ExifInterface.ORIENTATION_NORMAL
        return exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }

    fun writeMetadata(file: File, metadata: PhotoStampMetadata) {
        val exif = ExifInterface(file.absolutePath)

        // Reset orientation because rendered bitmap is already upright
        exif.setAttribute(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL.toString()
        )

        val exifDate = GeoFormatUtils.formatExifDateTime(metadata.timestampMillis)
        exif.setAttribute(ExifInterface.TAG_DATETIME, exifDate)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)

        val lat = metadata.latitude
        val lng = metadata.longitude
        if (lat != null && lng != null && GeoFormatUtils.isValidLatLng(lat, lng)) {
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, GeoFormatUtils.toExifRationalDms(lat))
            exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, if (lat >= 0.0) "N" else "S")
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, GeoFormatUtils.toExifRationalDms(lng))
            exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, if (lng >= 0.0) "E" else "W")
            exif.setAttribute(
                ExifInterface.TAG_GPS_DATESTAMP,
                GeoFormatUtils.formatUtcGpsDate(metadata.timestampMillis)
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_TIMESTAMP,
                GeoFormatUtils.formatUtcGpsTime(metadata.timestampMillis)
            )
            exif.setAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD, "GPS")

            val alt = metadata.altitudeMeters
            if (alt != null && !alt.isNaN() && !alt.isInfinite()) {
                val scaledAlt = (abs(alt) * 100.0).roundToLong()
                exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "$scaledAlt/100")
                exif.setAttribute(
                    ExifInterface.TAG_GPS_ALTITUDE_REF,
                    if (alt >= 0.0) "0" else "1"
                )
            }
        }

        val commentParts = buildList {
            if (metadata.address.isNotBlank()) add("ADDR=${metadata.address.trim()}")
            if (metadata.note.isNotBlank()) add("NOTE=${metadata.note.trim()}")
        }
        val comment = commentParts.joinToString(" | ")
        val unicode = comment.any { it.code > 0x7E }
        if (commentParts.isNotEmpty()) {
            // ExifInterface writes this tag as ASCII only (Hindi turns into "????"). For other text an
            // ASCII placeholder of the right length is written, then replaced in the file by the
            // EXIF "UNICODE" form (UTF-16 in the file's byte order).
            exif.setAttribute(
                ExifInterface.TAG_USER_COMMENT,
                if (unicode) unicodePlaceholder(comment) else comment
            )
        }

        exif.saveAttributes()

        if (commentParts.isNotEmpty() && unicode) {
            val bytes = file.readBytes()
            if (patchUnicodeComment(bytes, comment)) file.writeBytes(bytes)
        }
    }

    private const val PLACEHOLDER_HEAD = "GPSSTAMP-UC-"
    private val UNICODE_PREFIX = byteArrayOf(0x55, 0x4E, 0x49, 0x43, 0x4F, 0x44, 0x45, 0x00) // "UNICODE\0"

    /** ASCII text that ExifInterface stores in exactly as many bytes as the UNICODE form needs. */
    internal fun unicodePlaceholder(text: String): String {
        val need = UNICODE_PREFIX.size + 2 * (text.length + 1)   // + UTF-16 NUL terminator
        val len = need - 1                                        // ExifInterface adds one NUL byte
        return (PLACEHOLDER_HEAD + "_".repeat(maxOf(0, len - PLACEHOLDER_HEAD.length))).take(len)
    }

    /** Replaces the placeholder in a JPEG by "UNICODE\0" + UTF-16 text; false if not found. */
    internal fun patchUnicodeComment(jpeg: ByteArray, text: String): Boolean {
        val ph = (unicodePlaceholder(text) + "\u0000").toByteArray(Charsets.US_ASCII)
        val at = indexOf(jpeg, ph, 0)
        if (at < 0) return false
        val bigEndian = tiffBigEndian(jpeg)
        val utf16 = (text + "\u0000").toByteArray(if (bigEndian) Charsets.UTF_16BE else Charsets.UTF_16LE)
        val payload = UNICODE_PREFIX + utf16
        if (payload.size != ph.size) return false
        System.arraycopy(payload, 0, jpeg, at, payload.size)
        return true
    }

    /** Finds a UNICODE user comment (as written above) in the first part of a JPEG. */
    internal fun findUnicodeComment(jpeg: ByteArray): String? {
        val at = indexOf(jpeg, UNICODE_PREFIX, 0)
        if (at < 0) return null
        val bigEndian = tiffBigEndian(jpeg)
        var end = at + UNICODE_PREFIX.size
        while (end + 1 < jpeg.size && !(jpeg[end].toInt() == 0 && jpeg[end + 1].toInt() == 0)) end += 2
        if (end + 1 >= jpeg.size) return null
        return String(jpeg, at + UNICODE_PREFIX.size, end - at - UNICODE_PREFIX.size,
            if (bigEndian) Charsets.UTF_16BE else Charsets.UTF_16LE)
    }

    private fun tiffBigEndian(jpeg: ByteArray): Boolean {
        val exifHead = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0x00, 0x00) // "Exif\0\0"
        val i = indexOf(jpeg, exifHead, 0)
        return if (i >= 0 && i + 7 < jpeg.size) jpeg[i + 6].toInt() == 0x4D else true
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray, from: Int): Int {
        if (needle.isEmpty()) return -1
        val last = hay.size - needle.size
        var i = from
        outer@ while (i <= last) {
            for (k in needle.indices) if (hay[i + k] != needle[k]) { i++; continue@outer }
            return i
        }
        return -1
    }

    private fun readUnicodeComment(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            // EXIF lives in the first 64 KB of a JPEG
            val buf = ByteArray(65536)
            var n = 0
            while (n < buf.size) {
                val r = input.read(buf, n, buf.size - n)
                if (r <= 0) break
                n += r
            }
            findUnicodeComment(buf.copyOf(n))
        }
    } catch (_: Exception) {
        null
    }

    private fun tryReadExif(context: Context, uri: Uri): ExifInterface? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseAltitude(raw: String?, ref: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val value = if (raw.contains('/')) {
            val parts = raw.split('/')
            if (parts.size == 2) {
                val n = parts[0].toDoubleOrNull()
                val d = parts[1].toDoubleOrNull()
                if (n != null && d != null && d != 0.0) n / d else null
            } else {
                null
            }
        } else {
            raw.toDoubleOrNull()
        } ?: return null

        return if (ref == "1") -abs(value) else abs(value)
    }

    private fun parseUserComment(comment: String): Pair<String, String> {
        if (comment.isBlank()) return "" to ""
        var address = ""
        var note = ""
        val parts = comment.split(" | ")
        var matchedStructured = false
        for (part in parts) {
            when {
                part.startsWith("ADDR=") -> {
                    address = part.removePrefix("ADDR=").trim()
                    matchedStructured = true
                }
                part.startsWith("NOTE=") -> {
                    note = part.removePrefix("NOTE=").trim()
                    matchedStructured = true
                }
            }
        }
        return if (matchedStructured) address to note else "" to ""
    }
}
