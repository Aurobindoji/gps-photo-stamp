package com.gpsphotostamp.app

import com.gpsphotostamp.app.camera.Camera2Controller
import com.gpsphotostamp.app.util.ExifMetadataManager
import com.gpsphotostamp.app.util.LocationTracker
import com.gpsphotostamp.app.util.PhotoStampRenderer
import com.gpsphotostamp.app.util.WeatherFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugFixesTest {

    @Test
    fun jpegRotationFollowsHowThePhoneIsHeld() {
        // Back camera, sensor 90: portrait 90, landscape-left 180, upside down 270, landscape-right 0
        assertEquals(90, Camera2Controller.jpegRotationFor(90, 0, false))
        assertEquals(180, Camera2Controller.jpegRotationFor(90, 90, false))
        assertEquals(270, Camera2Controller.jpegRotationFor(90, 180, false))
        assertEquals(0, Camera2Controller.jpegRotationFor(90, 270, false))
        // Front camera, sensor 270
        assertEquals(270, Camera2Controller.jpegRotationFor(270, 0, true))
        assertEquals(180, Camera2Controller.jpegRotationFor(270, 90, true))
    }

    @Test
    fun coarseFixDoesNotOverwriteFreshGpsFix() {
        assertTrue(LocationTracker.shouldReplace(null, null, 900f, 0))
        // fresh 5 m GPS fix, new 600 m network fix: keep GPS
        assertFalse(LocationTracker.shouldReplace(5f, 3_000, 600f, 0))
        // similar accuracy: take the newer one
        assertTrue(LocationTracker.shouldReplace(8f, 3_000, 10f, 0))
        // the shown fix is old: any newer fix wins
        assertTrue(LocationTracker.shouldReplace(5f, 60_000, 600f, 0))
        // an older fix never replaces a newer one
        assertFalse(LocationTracker.shouldReplace(50f, 1_000, 4f, 5_000))
    }

    @Test
    fun hindiCommentIsWrittenAsUnicodeAndReadBack() {
        val text = "ADDR=8Q6R+2C, मुख्य सड़क, नया नगर | NOTE=पाइप लाइन"
        val ph = ExifMetadataManager.unicodePlaceholder(text)
        assertTrue(ph.all { it.code in 0x20..0x7E })
        for (bigEndian in listOf(true, false)) {
            val head = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x45, 0x78, 0x69, 0x66, 0, 0) +
                (if (bigEndian) byteArrayOf(0x4D, 0x4D) else byteArrayOf(0x49, 0x49))
            val jpeg = head + ByteArray(20) + (ph + "\u0000").toByteArray(Charsets.US_ASCII) + byteArrayOf(1, 2, 3)
            assertTrue(ExifMetadataManager.patchUnicodeComment(jpeg, text))
            assertEquals(text, ExifMetadataManager.findUnicodeComment(jpeg))
        }
    }

    @Test
    fun cameraPhotosKeepFullResolution() {
        assertEquals(1, PhotoStampRenderer.calculateInSampleSize(4000, 3000, 8192))
        assertEquals(1, PhotoStampRenderer.calculateInSampleSize(4624, 3472, 8192))
        assertEquals(2, PhotoStampRenderer.calculateInSampleSize(8160, 6120, 8192))
    }

    @Test
    fun weatherOnlyForPhotosTakenNow() {
        val now = 1_800_000_000_000L
        assertTrue(WeatherFetcher.isCurrentFor(now - 60_000L, now))
        assertFalse(WeatherFetcher.isCurrentFor(now - 5L * 3600_000L, now))
        assertFalse(WeatherFetcher.isCurrentFor(now - 30L * 86_400_000L, now))
    }
}
