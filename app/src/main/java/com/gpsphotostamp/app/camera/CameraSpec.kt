package com.gpsphotostamp.app.camera

import kotlin.math.abs

/** Width and height, free of Android classes so that the choice below can be tested on its own. */
data class Dim(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    val ratio: Double get() = maxOf(width, height).toDouble() / minOf(width, height)
}

/** One camera of the phone and the picture sizes used with it. */
data class CameraSpec(
    val id: String,
    val front: Boolean,
    val sensorOrientation: Int,
    val hasFlash: Boolean,
    val hasAutofocus: Boolean,
    val capture: Dim,
    val preview: Dim,
) {
    /** Clockwise turn that makes the photo upright when the phone itself is turned by [device] degrees. */
    fun rotationFor(device: Int): Int {
        val turn = if (front) -device else device
        return Math.floorMod(sensorOrientation + turn, 360)
    }

    companion object {
        private val FALLBACK = Dim(1280, 960)

        /** The largest photo, but not the 50 to 200 megapixel modes, which phones deliver slowly and in poorer quality. */
        fun captureSize(sizes: List<Dim>, maxPixels: Long): Dim =
            sizes.filter { it.pixels <= maxPixels }.maxByOrNull { it.pixels }
                ?: sizes.minByOrNull { it.pixels }
                ?: FALLBACK

        /** A preview of the same shape as the photo, so that the screen shows exactly what will be saved. */
        fun previewSize(sizes: List<Dim>, capture: Dim): Dim {
            val possible = sizes.filter { maxOf(it.width, it.height) <= 1920 && minOf(it.width, it.height) <= 1080 }.ifEmpty { sizes }
            return possible.filter { abs(it.ratio - capture.ratio) < 0.02 }.maxByOrNull { it.pixels }
                ?: possible.minByOrNull { abs(it.ratio - capture.ratio) }
                ?: FALLBACK
        }

        /**
         * Rounds the reading of the tilt sensor to a quarter turn. Leaves [current] only when the phone
         * is clearly past the diagonal, so that the stamp does not flicker between two positions.
         */
        fun quarterTurn(reading: Int, current: Int): Int {
            val away = abs(((reading - current) % 360 + 540) % 360 - 180)
            return if (away <= 55) current else (reading + 45) / 90 * 90 % 360
        }
    }
}
