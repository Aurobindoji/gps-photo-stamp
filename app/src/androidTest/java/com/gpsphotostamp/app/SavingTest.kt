package com.gpsphotostamp.app

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gpsphotostamp.app.core.CoordinateFormat
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.StampConfig
import com.gpsphotostamp.app.core.StampPosition
import com.gpsphotostamp.app.core.StampTheme
import com.gpsphotostamp.app.core.Weather
import com.gpsphotostamp.app.data.MiniMap
import com.gpsphotostamp.app.data.PhotoDecoder
import com.gpsphotostamp.app.data.PhotoReader
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.data.Settings
import com.gpsphotostamp.app.stamp.PhotoSaver
import com.gpsphotostamp.app.stamp.SaveResult
import com.gpsphotostamp.app.stamp.Stamp
import com.gpsphotostamp.app.stamp.StampPainter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** The way of a photo from the camera's bytes to the gallery, on a real Android. */
@RunWith(AndroidJUnit4::class)
class SavingTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.app
    private val saved = ArrayList<Uri>()

    private val info = PhotoInfo(
        position = LatLng(25.3861345, 83.0084178),
        altitudeMeters = 81.2,
        accuracyMeters = 4f,
        positionMethod = "GPS",
        address = "92P5+F9, मुख्य सड़क, कोनिया, वाराणसी, उत्तर प्रदेश 221001, भारत",
        timeMillis = 1_764_832_680_000L,
        utcOffsetMinutes = 330,
        note = "पाइप लाइन का काम",
        weather = Weather(9.0, 1002.0, 48, 24.0),
    )

    @After
    fun cleanUp() = saved.forEach { context.contentResolver.delete(it, null, null) }

    /** Red at the top left, green top right, blue bottom left, yellow bottom right. */
    private fun corners(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        canvas.drawColor(Color.GRAY)
        val w = width / 5f
        val h = height / 5f
        fun box(x: Float, y: Float, color: Int) = canvas.drawRect(x, y, x + w, y + h, Paint().apply { this.color = color })
        box(0f, 0f, Color.RED)
        box(width - w, 0f, Color.GREEN)
        box(0f, height - h, Color.BLUE)
        box(width - w, height - h, Color.YELLOW)
    }

    private fun jpeg(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()

    private fun withOrientation(bytes: ByteArray, orientation: Int): ByteArray {
        val file = File(context.cacheDir, "test.jpg").apply { writeBytes(bytes) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setAttribute(ExifInterface.TAG_MODEL, "Test phone")
            saveAttributes()
        }
        return file.readBytes().also { file.delete() }
    }

    private fun assertCorners(expected: List<Int>, bitmap: Bitmap) {
        val x = bitmap.width / 12
        val y = bitmap.height / 12
        val found = listOf(x to y, bitmap.width - x to y, x to bitmap.height - y, bitmap.width - x to bitmap.height - y)
            .map { bitmap.getPixel(it.first, it.second) }
        expected.zip(found).forEachIndexed { i, (a, b) ->
            val far = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
            assertTrue("corner $i: wanted ${Integer.toHexString(a)}, got ${Integer.toHexString(b)}", far < 60)
        }
    }

    private fun save(source: PhotoSource, stamp: Stamp, mirror: Boolean = false): Uri {
        val result = runBlocking { app.saver.save(source, stamp, PhotoSaver.CAMERA_PREFIX, mirror) }
        assertTrue("$result", result is SaveResult.Saved)
        return (result as SaveResult.Saved).uri.also { saved += it }
    }

    private val plain = StampConfig(applyVisualStamp = false)

    @Test
    fun photoArrivesCompleteInTheGallery() {
        val shot = PhotoSource.Shot(withOrientation(jpeg(corners(1600, 1200)), 1), rotation = 0, landscape = true)
        val uri = save(shot, Stamp(info, StampConfig(), null))

        context.contentResolver.query(uri, null, null, null, null)!!.use { c ->
            assertTrue(c.moveToFirst())
            fun text(column: String) = c.getString(c.getColumnIndexOrThrow(column))
            assertEquals("GPS_STAMP_CAM_20251204_124800.jpg", text(MediaStore.Images.Media.DISPLAY_NAME))
            assertEquals("Pictures/GPSPhotoStamp/", text(MediaStore.Images.Media.RELATIVE_PATH))
            assertEquals("0", text(MediaStore.Images.Media.IS_PENDING))
            assertEquals("1600", text(MediaStore.Images.Media.WIDTH))
            assertEquals(info.timeMillis, c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)))
        }
        assertTrue(runBlocking { app.photos.list() }.any { it.id == ContentUris.parseId(uri) })

        val details = PhotoReader.details(PhotoSource.Stored(context.contentResolver, uri).exif())
        assertEquals(info.position!!.lat, details.info.position!!.lat, 0.0000001)
        assertEquals(info.position!!.lng, details.info.position!!.lng, 0.0000001)
        assertEquals(81.2, details.info.altitudeMeters!!, 0.01)
        assertEquals("GPS", details.info.positionMethod)
        assertEquals(info.address, details.info.address)
        assertEquals(info.note, details.info.note)
        assertEquals(info.timeMillis, details.info.timeMillis)
        assertEquals(330, details.info.utcOffsetMinutes)
        assertEquals("Test phone", details.camera.texts.values.single())
    }

    @Test
    fun turnedPicturesBecomeUpright() {
        // A phone held upright: the sensor delivers the picture lying on its side
        val lying = jpeg(corners(1200, 1600).turned(-90f))
        val upright = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        fun check(shot: PhotoSource.Shot) {
            val bitmap = PhotoDecoder.upright(shot, 25_000_000)
            assertEquals(1200 to 1600, bitmap.width to bitmap.height)
            assertCorners(upright, bitmap)
            assertTrue(bitmap.isMutable)
        }
        check(PhotoSource.Shot(withOrientation(lying, ExifInterface.ORIENTATION_ROTATE_90), 90, landscape = true))    // says so
        check(PhotoSource.Shot(lying, 90, landscape = true))                                                         // says nothing
        check(PhotoSource.Shot(jpeg(corners(1200, 1600)), 90, landscape = true))                                     // turned it itself
    }

    private fun Bitmap.turned(degrees: Float) =
        Bitmap.createBitmap(this, 0, 0, width, height, android.graphics.Matrix().apply { postRotate(degrees) }, false)

    @Test
    fun selfieIsMirroredOnlyOnRequest() {
        val shot = PhotoSource.Shot(jpeg(corners(1600, 1200)), 0, landscape = true)
        val normal = PhotoSource.Stored(context.contentResolver, save(shot, Stamp(info, plain, null)))
        assertCorners(listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW), PhotoDecoder.upright(normal, 9_000_000))
        val mirrored = PhotoSource.Stored(context.contentResolver, save(shot, Stamp(info, plain, null), mirror = true))
        assertCorners(listOf(Color.GREEN, Color.RED, Color.YELLOW, Color.BLUE), PhotoDecoder.upright(mirrored, 9_000_000))
    }

    @Test
    fun hugePicturesAreScaledDown() {
        val file = File(context.cacheDir, "huge.jpg").apply { writeBytes(jpeg(corners(4000, 3000))) }
        assertEquals(2000, PhotoDecoder.upright(PhotoSource.Image(file), 3_000_000).width)
        assertEquals(4000, PhotoDecoder.upright(PhotoSource.Image(file), 12_000_000).width)
        file.writeText("not a picture")
        try {
            PhotoDecoder.upright(PhotoSource.Image(file), 1_000_000)
            fail("text accepted as a picture")
        } catch (_: IOException) {
        }
        file.delete()
    }

    @Test
    fun clearBackgroundBecomesWhite() {
        val file = File(context.cacheDir, "clear.png")
        file.outputStream().use { Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = save(PhotoSource.Image(file), Stamp(info, plain, null))
        val bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        assertCorners(List(4) { Color.WHITE }, bitmap)
        file.delete()
    }

    @Test
    fun withoutExifNothingIsRevealed() {
        val shot = PhotoSource.Shot(withOrientation(jpeg(corners(800, 600)), 1), 0, landscape = true)
        val uri = save(shot, Stamp(info, StampConfig(writeExifMetadata = false), null))
        val exif = PhotoSource.Stored(context.contentResolver, uri).exif()
        assertNull(exif.latLong)
        assertNull(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNull(exif.getAttribute(ExifInterface.TAG_MODEL))
    }

    @Test
    fun aBrokenWriteLeavesNothingBehind() {
        val name = "GPS_STAMP_CAM_broken.jpg"
        try {
            app.photos.save(name, 0) { out ->
                out.write(ByteArray(100_000))
                throw IOException("disk full")
            }
            fail("the error was swallowed")
        } catch (e: IOException) {
            assertEquals("disk full", e.message)
        }
        assertFalse(runBlocking { app.photos.list() }.any { it.name == name })
        val damaged = runBlocking {
            app.saver.save(PhotoSource.Shot(ByteArray(500) { 7 }, 0, true), Stamp(info, plain, null), PhotoSaver.CAMERA_PREFIX)
        }
        assertEquals(SaveResult.Failed, damaged)
    }

    /** What the preview shows must be what is saved, only smaller. */
    @Test
    fun previewAndPhotoLookTheSame() {
        val map = MiniMap(corners(640, 640), "© OpenStreetMap")
        val out = File(context.filesDir, "stamps").apply { mkdirs() }
        val painter = StampPainter(context)
        val looks = listOf(
            Triple("portrait", 3000 to 4000, StampConfig()),
            Triple("landscape", 4000 to 3000, StampConfig(theme = StampTheme.CLASSIC_ORANGE, showAltitude = true, coordinateFormat = CoordinateFormat.BOTH)),
            Triple("light_top", 3000 to 4000, StampConfig(theme = StampTheme.MINIMAL_LIGHT, position = StampPosition.TOP, coordinateFormat = CoordinateFormat.DMS)),
        )
        for ((name, size, config) in looks) {
            val (w, h) = size
            val stamp = Stamp(info, config, map)
            fun draw(scale: Int): Bitmap = Bitmap.createBitmap(w / scale, h / scale, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.drawColor(0xFF7090A0.toInt())
                painter.layout(stamp, it.width, it.height)!!.draw(canvas)
            }
            val photo = Bitmap.createScaledBitmap(draw(1), w / 4, h / 4, true)
            val preview = draw(4)
            File(out, "$name.png").outputStream().use { photo.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // Averages of small squares: blind to softer letter edges, but not to a line that moved
            val different = averages(photo).zip(averages(preview)).count { (a, b) -> abs(a - b) > 30 }
            assertTrue("$name differs in $different squares", different <= 5)
        }
    }

    /** Mean brightness of every square of 10 by 10 pixels. */
    private fun averages(bitmap: Bitmap): List<Int> {
        val w = bitmap.width
        val pixels = IntArray(w * bitmap.height).also { bitmap.getPixels(it, 0, w, 0, 0, w, bitmap.height) }
        return (0 until bitmap.height / 10).flatMap { by ->
            (0 until w / 10).map { bx ->
                var sum = 0
                for (y in by * 10 until by * 10 + 10) for (x in bx * 10 until bx * 10 + 10) sum += Color.green(pixels[y * w + x])
                sum / 100
            }
        }
    }

    @Test
    fun theCardStaysOnEveryPhoto() {
        val long = info.copy(address = "लंबा पता ".repeat(60), note = "note ".repeat(80))
        val everything = StampConfig(showAltitude = true, coordinateFormat = CoordinateFormat.BOTH)
        for ((w, h) in listOf(3000 to 4000, 4000 to 3000, 9000 to 1500, 1080 to 5000, 320 to 240, 64 to 64)) {
            val card = StampPainter(context).layout(Stamp(long, everything, null), w, h)!!.card
            assertTrue("$w x $h: $card", card.left >= 0 && card.top >= 0 && card.right <= w && card.bottom <= h)
        }
        assertNull("nothing to show", StampPainter(context).layout(Stamp(info, plain, null), 100, 100))
    }

    @Test
    fun settingsOfVersionOneAreKept() {
        val prefs = context.getSharedPreferences("gps_stamp_settings", Context.MODE_PRIVATE)
        val before = prefs.all
        try {
            prefs.edit().clear()
                .putString("position", "TOP").putString("theme", "CLASSIC_ORANGE").putString("dateFormat", "ISO_24H")
                .putString("coordinateFormat", "BOTH").putString("mapStyle", "SATELLITE")
                .putBoolean("showAltitude", true).putBoolean("showWeather", false).putBoolean("hindi", false)
                .commit()
            val settings = Settings(context)
            assertEquals(StampPosition.TOP, settings.stamp.value.position)
            assertEquals(StampTheme.CLASSIC_ORANGE, settings.stamp.value.theme)
            assertEquals(CoordinateFormat.BOTH, settings.stamp.value.coordinateFormat)
            assertTrue(settings.stamp.value.showAltitude && !settings.stamp.value.showWeather && settings.stamp.value.showAddress)
            assertFalse(settings.hindi)
            prefs.edit().putString("theme", "NO_LONGER_KNOWN").commit()
            assertEquals(StampTheme.DARK_GLASS, Settings(context).stamp.value.theme)
        } finally {
            val edit = prefs.edit().clear()
            before.forEach { (key, value) ->
                when (value) {
                    is String -> edit.putString(key, value)
                    is Boolean -> edit.putBoolean(key, value)
                    is Long -> edit.putLong(key, value)
                }
            }
            edit.commit()
        }
    }
}
