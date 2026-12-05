package com.gpsphotostamp.app.util

import kotlin.math.floor

/**
 * Pure-Kotlin Open Location Code (Plus Code) encoder (short 8-char code like "92P5+4GQ").
 */
object PlusCodeUtils {
    private const val ALPHABET = "23456789CFGHJMPQRVWX"

    fun encodeFull(latitude: Double, longitude: Double): String {
        val lat = latitude.coerceIn(-90.0, 90.0)
        var lng = longitude
        while (lng < -180.0) lng += 360.0
        while (lng >= 180.0) lng -= 360.0

        val adjLat = if (lat == 90.0) 89.99999 else lat + 90.0
        val adjLng = lng + 180.0

        val latInt = floor(adjLat * 8000.0).toLong()
        val lngInt = floor(adjLng * 8000.0).toLong()

        val code = CharArray(11)
        code[8] = '+'

        var latRem = latInt
        var lngRem = lngInt

        // Pair 5 (after '+')
        code[10] = ALPHABET[(lngRem % 20).toInt()]
        code[9] = ALPHABET[(latRem % 20).toInt()]
        latRem /= 20
        lngRem /= 20

        // Pairs 4..1 (before '+')
        for (i in 3 downTo 0) {
            code[i * 2 + 1] = ALPHABET[(lngRem % 20).toInt()]
            code[i * 2] = ALPHABET[(latRem % 20).toInt()]
            latRem /= 20
            lngRem /= 20
        }
        return String(code)
    }

    /**
     * Returns the compact local Plus Code (e.g. "92P5+4GQ") used in address headers.
     */
    fun encodeShort(latitude: Double, longitude: Double): String {
        val full = encodeFull(latitude, longitude)
        return full.substring(4)
    }
}
