package com.gpsphotostamp.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

object GeoFormatUtils {

    fun isValidLatLng(lat: Double, lng: Double): Boolean {
        return !lat.isNaN() && !lng.isNaN() &&
            !lat.isInfinite() && !lng.isInfinite() &&
            lat in -90.0..90.0 && lng in -180.0..180.0
    }

    fun parseCoordinateInput(raw: String): Double? {
        val cleaned = raw.trim().replace(',', '.')
        if (cleaned.isEmpty()) return null
        return cleaned.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
    }

    fun formatDecimal(lat: Double, lng: Double): String {
        return String.format(Locale.US, "%.6f, %.6f", lat, lng)
    }

    fun formatDms(coordinate: Double, isLatitude: Boolean): String {
        val hemi = when {
            isLatitude && coordinate >= 0 -> "N"
            isLatitude -> "S"
            coordinate >= 0 -> "E"
            else -> "W"
        }
        val absolute = abs(coordinate)
        val degrees = floor(absolute).toInt()
        val minutesFull = (absolute - degrees) * 60.0
        val minutes = floor(minutesFull).toInt()
        val seconds = (minutesFull - minutes) * 60.0
        return String.format(Locale.US, "%d°%02d'%05.2f\"%s", degrees, minutes, seconds, hemi)
    }

    fun formatCoordinatesDms(lat: Double, lng: Double): String {
        return "${formatDms(lat, true)}  ${formatDms(lng, false)}"
    }

    fun toExifRationalDms(coordinate: Double): String {
        val absolute = abs(coordinate)
        val degrees = floor(absolute).toInt()
        val minutesFull = (absolute - degrees) * 60.0
        val minutes = floor(minutesFull).toInt()
        val seconds = (minutesFull - minutes) * 60.0
        val secScaled = (seconds * 10000.0).roundToLong()
        return "$degrees/1,$minutes/1,$secScaled/10000"
    }

    fun parseExifRationalDms(dms: String?, ref: String?): Double? {
        if (dms.isNullOrBlank()) return null
        val parts = dms.split(",")
        if (parts.size != 3) return null
        val deg = parseRational(parts[0]) ?: return null
        val min = parseRational(parts[1]) ?: return null
        val sec = parseRational(parts[2]) ?: return null
        var decimal = deg + (min / 60.0) + (sec / 3600.0)
        if (ref.equals("S", ignoreCase = true) || ref.equals("W", ignoreCase = true)) {
            decimal = -decimal
        }
        return decimal
    }

    private fun parseRational(token: String): Double? {
        val trimmed = token.trim()
        val slashIndex = trimmed.indexOf('/')
        if (slashIndex < 0) return trimmed.toDoubleOrNull()
        val num = trimmed.substring(0, slashIndex).toDoubleOrNull() ?: return null
        val den = trimmed.substring(slashIndex + 1).toDoubleOrNull() ?: return null
        if (den == 0.0) return null
        return num / den
    }

    fun formatExifDateTime(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
        return sdf.format(Date(millis))
    }

    fun parseExifDateTime(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val trimmed = value.trim()
        val patterns = listOf(
            "yyyy:MM:dd HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy:MM:dd HH:mm"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.isLenient = false
                val parsed = sdf.parse(trimmed)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    fun formatUtcGpsDate(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy:MM:dd", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(millis))
    }

    fun formatUtcGpsTime(millis: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        val parts = sdf.format(Date(millis)).split(":")
        return "${parts[0].toInt()}/1,${parts[1].toInt()}/1,${parts[2].toInt()}/1"
    }

    fun formatDisplayDateTime(millis: Long, pattern: String): String {
        val sdf = SimpleDateFormat(pattern, Locale.getDefault())
        return sdf.format(Date(millis))
    }
}
