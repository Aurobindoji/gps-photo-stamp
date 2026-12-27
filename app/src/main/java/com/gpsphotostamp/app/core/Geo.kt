package com.gpsphotostamp.app.core

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/** Reading, writing and measuring coordinates. */
object Geo {

    /** Distance in metres, good to about 0.5 %. */
    fun distance(a: LatLng, b: LatLng): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2)
        return 2 * 6_371_000.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun decimal(p: LatLng): String = String.format(Locale.US, "%.6f, %.6f", p.lat, p.lng)

    /** Degrees, minutes, seconds. Works in whole hundredths of a second, so it never prints 60.00". */
    fun dms(value: Double, isLatitude: Boolean): String {
        val total = (abs(value) * 360_000).roundToLong()
        val hemisphere = when {
            isLatitude -> if (value >= 0) 'N' else 'S'
            else -> if (value >= 0) 'E' else 'W'
        }
        return String.format(
            Locale.US, "%d°%02d'%05.2f\"%c",
            total / 360_000, total / 6_000 % 60, total % 6_000 / 100.0, hemisphere,
        )
    }

    fun dms(p: LatLng): String = "${dms(p.lat, true)}  ${dms(p.lng, false)}"

    private val NUMBER = Regex("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)")

    /** A number as typed by hand: Hindi digits, a decimal comma and a typographic minus are fine. */
    fun number(raw: String): Double? {
        val text = plainDigits(raw).trim().replace(',', '.')
        return if (NUMBER.matches(text)) text.toDoubleOrNull() else null
    }

    private const val ANGLE =
        "([+-]?\\d{1,3}(?:\\.\\d+)?)\\s*°?\\s*" +
            "(?:(\\d{1,2}(?:\\.\\d+)?)\\s*['′’]\\s*)?" +
            "(?:(\\d{1,2}(?:\\.\\d+)?)\\s*(?:\"|″|”|'')\\s*)?" +
            "([NSEW])?"
    private val PAIR = Regex("\\(?\\s*$ANGLE(?:\\s*[,;]\\s*|\\s+)$ANGLE\\s*\\)?", RegexOption.IGNORE_CASE)

    /** A pasted pair such as "28.61, 77.20", "28.61° N, 77.20° E" or 28°36'50.0"N 77°12'32.4"E. */
    fun pair(raw: String): LatLng? {
        // "28,61" is one number with a decimal comma, not a pair
        if (raw.none { it == '.' || it == '°' || it.isLetter() }) return null
        val g = PAIR.matchEntire(plainDigits(raw).trim())?.groupValues ?: return null
        val first = angle(g[1], g[2], g[3], g[4]) ?: return null
        val second = angle(g[5], g[6], g[7], g[8]) ?: return null
        val swapped = g[4].uppercase() in EAST_WEST || g[8].uppercase() in NORTH_SOUTH
        val point = if (swapped) LatLng(second, first) else LatLng(first, second)
        return point.takeIf { it.isValid }
    }

    private val EAST_WEST = setOf("E", "W")
    private val NORTH_SOUTH = setOf("N", "S")

    private fun angle(degrees: String, minutes: String, seconds: String, hemisphere: String): Double? {
        val whole = degrees.toDoubleOrNull() ?: return null
        val value = abs(whole) + (minutes.toDoubleOrNull() ?: 0.0) / 60 + (seconds.toDoubleOrNull() ?: 0.0) / 3600
        val negative = degrees.startsWith("-") || hemisphere.uppercase() == "S" || hemisphere.uppercase() == "W"
        return if (negative) -value else value
    }

    private fun plainDigits(raw: String): String = buildString(raw.length) {
        for (c in raw) {
            append(
                when {
                    c.isDigit() -> '0' + Character.digit(c, 10)
                    c == '−' || c == '–' -> '-'
                    else -> c
                },
            )
        }
    }
}

/** Open Location Code (Plus Code), 10 digits, following Google's reference encoder. */
object PlusCode {
    private const val ALPHABET = "23456789CFGHJMPQRVWX"
    private const val LAT_UNITS = 8000L * 3125   // units per degree in the full 15-digit code
    private const val LNG_UNITS = 8000L * 1024

    /** The global code, for example "7JWVJ67H+5R". It needs no town name to be understood. */
    fun full(p: LatLng): String {
        val lat = p.lat.coerceIn(-90.0, 90.0)
        var lng = p.lng
        while (lng < -180) lng += 360
        while (lng >= 180) lng -= 360
        // The pole belongs to the last cell below it
        var y = minOf(units(lat + 90, LAT_UNITS), 180 * LAT_UNITS - 1) / 3125
        var x = units(lng + 180, LNG_UNITS) / 1024
        val code = CharArray(11)
        code[8] = '+'
        for (i in intArrayOf(9, 6, 4, 2, 0)) {
            code[i] = ALPHABET[(y % 20).toInt()]
            code[i + 1] = ALPHABET[(x % 20).toInt()]
            y /= 20
            x /= 20
        }
        return String(code)
    }

    /** The local part, for example "J67H+5R". It is only clear next to a town name. */
    fun local(p: LatLng): String = full(p).substring(4)

    private fun units(degrees: Double, perDegree: Long): Long = ((degrees * perDegree * 1e6).roundToLong() / 1e6).toLong()
}

/** Web Mercator: the projection of all map tiles used here. */
object Mercator {
    const val TILE = 256
    const val MAX_LAT = 85.05112878

    class Point(val x: Double, val y: Double)

    /** World position in pixels at a zoom level, where the whole world is 256 * 2^zoom wide. */
    fun toWorld(p: LatLng, zoom: Double): Point {
        val size = TILE * 2.0.pow(zoom)
        val s = sin(Math.toRadians(p.lat.coerceIn(-MAX_LAT, MAX_LAT)))
        return Point(
            (p.lng + 180) / 360 * size,
            (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * size,
        )
    }

    fun toLatLng(x: Double, y: Double, zoom: Double): LatLng {
        val size = TILE * 2.0.pow(zoom)
        val wrapped = ((x % size) + size) % size
        val lat = Math.toDegrees(atan(sinh(PI - 2 * PI * y.coerceIn(0.0, size) / size)))
        return LatLng(lat.coerceIn(-MAX_LAT, MAX_LAT), wrapped / size * 360 - 180)
    }
}
