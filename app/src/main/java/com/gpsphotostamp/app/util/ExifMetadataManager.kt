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

        val rawComment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT).orEmpty().trim()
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
        if (commentParts.isNotEmpty()) {
            exif.setAttribute(
                ExifInterface.TAG_USER_COMMENT,
                commentParts.joinToString(" | ")
            )
        }

        exif.saveAttributes()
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
