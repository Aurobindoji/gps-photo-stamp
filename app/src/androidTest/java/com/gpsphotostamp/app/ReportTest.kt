package com.gpsphotostamp.app

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.StampConfig
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.data.ProblemReport
import com.gpsphotostamp.app.stamp.PhotoSaver
import com.gpsphotostamp.app.stamp.SaveResult
import com.gpsphotostamp.app.stamp.Stamp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileNotFoundException
import java.io.IOException

/** The problem log the way somebody else gets to see it. */
@RunWith(AndroidJUnit4::class)
class ReportTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.app

    /** Does everything the app does with a place, also in ways that fail, and then looks for traces of it. */
    @Test
    fun theReportDescribesThePhoneButNoPlace() {
        val place = LatLng(25.3861345, 83.0084178)
        val info = PhotoInfo(
            position = place,
            address = "92P5+F9, मुख्य सड़क, Konia Ghat, वाराणसी",
            timeMillis = 1_764_832_680_000L,
            note = "Ramesh ka ghar",
        )
        val stamp = Stamp(info, StampConfig(), null)
        runBlocking {
            app.places.address(place)
            app.places.search("Konia Ghat Varanasi")
            app.weather.at(place, info.timeMillis)
            app.miniMaps.load(place, MapStyle.STREET)
            assertEquals(SaveResult.Failed, app.saver.save(PhotoSource.Shot(ByteArray(500) { 7 }, 0, true), stamp, PhotoSaver.CAMERA_PREFIX))
            for (photo in listOf(
                "content://media/external/images/media/999999999",
                "content://nobody.here/Ramesh%20ka%20ghar.jpg",
                "file:///storage/emulated/0/DCIM/Ramesh ka ghar/1.jpg",
            )) {
                try {
                    app.importer.copy(Uri.parse(photo))
                    fail("$photo was read")
                } catch (_: IOException) {
                }
            }
        }
        AppLog.w("Test", "Somewhere", IllegalStateException("${place.lat} ${place.lng} \"${info.note}\" at 92P5+F9 वाराणसी"))

        val report = runBlocking { ProblemReport(context).text() }
        for (part in listOf(Build.MODEL, "API ${Build.VERSION.SDK_INT}", "== Cameras\n0 ", "== Log\n", "Photo not saved", "cannot be opened", "W Test: Somewhere")) {
            assertTrue("$part is missing in:\n$report", part in report)
        }
        assertFalse(report, "Not readable" in report)
        for (secret in listOf("25.38", "83.00", "92P5", "Konia", "Varanasi", "Ramesh", "DCIM")) assertFalse("$secret in:\n$report", secret in report)
        assertTrue("only plain letters", report.all { it == '\n' || it in ' '..'~' })
    }

    @Test
    fun onlyTheNewestReportCanBeRead() {
        val resolver = context.contentResolver
        val file = runBlocking { ProblemReport(context).file() }
        val address = ShareProvider.reportIntent(context, file).clipData!!.getItemAt(0).uri
        assertTrue(file.name, Regex("GPS-Stamp-log_[A-Za-z0-9-]+_\\d{8}-\\d{4}\\.txt").matches(file.name))
        assertEquals(file.readText(), resolver.openInputStream(address)!!.use { String(it.readBytes()) })
        assertEquals("text/plain", resolver.getType(address))
        try {
            resolver.openOutputStream(address)?.close()
            fail("the report could be overwritten")
        } catch (_: FileNotFoundException) {
        }
        file.delete()                // as the next report does
        try {
            resolver.openInputStream(address)?.close()
            fail("an old report could be read")
        } catch (_: FileNotFoundException) {
        }
    }
}
