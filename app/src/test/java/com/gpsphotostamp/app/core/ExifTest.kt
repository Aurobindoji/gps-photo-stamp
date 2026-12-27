package com.gpsphotostamp.app.core

import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.Metadata
import com.drew.metadata.exif.ExifIFD0Directory
import com.drew.metadata.exif.ExifSubIFDDirectory
import com.drew.metadata.exif.GpsDirectory
import com.drew.metadata.jpeg.JpegDirectory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.TimeZone

/** Checks the written EXIF data with a reader this app has nothing to do with. */
class ExifTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    private val moment = 1_764_832_680_000L              // 2025-12-04 07:18:00 UTC, 12:48 in India

    private val photo = PhotoInfo(
        position = LatLng(25.3861345, 83.0084178),
        altitudeMeters = 81.25,
        accuracyMeters = 4.5f,
        positionMethod = "GPS",
        address = "92P5+F9, मुख्य सड़क, वाराणसी",
        timeMillis = moment,
        note = "पाइप लाइन",
    )

    private fun jpeg(): ByteArray = javaClass.getResourceAsStream("/small.jpg")!!.use { it.readBytes() }

    private fun stamped(info: PhotoInfo, camera: CameraTags = CameraTags.NONE): ByteArray {
        val out = ByteArrayOutputStream()
        SegmentInserter(out, ExifSegment.build(info, camera, 4000, 3000, "GPS Photo Stamp 2.0.0", india)).use { it.write(jpeg()) }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray): Metadata = ImageMetadataReader.readMetadata(ByteArrayInputStream(bytes)).also { all ->
        all.directories.forEach { assertFalse("${it.name}: ${it.errors.toList()}", it.hasErrors()) }
    }

    @Test
    fun positionAndTimeAreReadByOthers() {
        val all = read(stamped(photo))
        val gps = all.getFirstDirectoryOfType(GpsDirectory::class.java)
        assertEquals(25.3861345, gps.geoLocation.latitude, 0.0000001)
        assertEquals(83.0084178, gps.geoLocation.longitude, 0.0000001)
        assertEquals("81.25 metres", gps.getDescription(GpsDirectory.TAG_ALTITUDE))
        assertEquals("2025:12:04", gps.getString(GpsDirectory.TAG_DATE_STAMP))
        assertEquals("07:18:00.000 UTC", gps.getDescription(GpsDirectory.TAG_TIME_STAMP))
        assertEquals("WGS-84", gps.getString(GpsDirectory.TAG_MAP_DATUM))
        assertEquals("GPS", gps.getDescription(GpsDirectory.TAG_PROCESSING_METHOD))

        val exif = all.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
        assertEquals("2025:12:04 12:48:00", exif.getString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL))
        assertEquals("+05:30", exif.getString(ExifSubIFDDirectory.TAG_TIME_ZONE_ORIGINAL))
        assertEquals("with the time zone the moment is exact", moment, exif.dateOriginal.time)
        assertEquals(4000, exif.getInt(ExifSubIFDDirectory.TAG_EXIF_IMAGE_WIDTH))
        assertEquals("92P5+F9, मुख्य सड़क, वाराणसी", comment(all).first)
        assertEquals("पाइप लाइन", comment(all).second)

        val main = all.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
        assertEquals(1, main.getInt(ExifIFD0Directory.TAG_ORIENTATION))
        assertEquals("GPS Photo Stamp 2.0.0", main.getString(ExifIFD0Directory.TAG_SOFTWARE))
    }

    @Test
    fun southWestAndBelowSeaLevel() {
        val gps = read(stamped(photo.copy(position = LatLng(-33.86882, -151.209296), altitudeMeters = -12.5, positionMethod = "MANUAL")))
            .getFirstDirectoryOfType(GpsDirectory::class.java)
        assertEquals(-33.86882, gps.geoLocation.latitude, 0.0000001)
        assertEquals(-151.209296, gps.geoLocation.longitude, 0.0000001)
        assertEquals("S", gps.getString(GpsDirectory.TAG_LATITUDE_REF))
        assertEquals(1, gps.getInt(GpsDirectory.TAG_ALTITUDE_REF))
        assertEquals("MANUAL", gps.getDescription(GpsDirectory.TAG_PROCESSING_METHOD))
    }

    @Test
    fun withoutPositionThereIsNoGpsBlock() {
        assertNull(read(stamped(photo.copy(position = null))).getFirstDirectoryOfType(GpsDirectory::class.java))
    }

    @Test
    fun secondsNeverReachSixty() {
        for (value in listOf(12.9999999999, 0.0166666666, 89.99999999999, 1.0 / 3)) {
            val gps = read(stamped(photo.copy(position = LatLng(value, value)))).getFirstDirectoryOfType(GpsDirectory::class.java)
            val parts = gps.getRationalArray(GpsDirectory.TAG_LATITUDE)
            assertTrue("$value: ${parts.toList()}", parts[1].toDouble() < 60 && parts[2].toDouble() < 60)
            assertEquals(value, gps.geoLocation.latitude, 0.0000001)
        }
    }

    @Test
    fun timeOfAPhotoFromAnotherZoneStaysAsItWas() {
        val exif = read(stamped(photo.copy(utcOffsetMinutes = -210))).getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
        assertEquals("2025:12:04 03:48:00", exif.getString(ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL))
        assertEquals("-03:30", exif.getString(ExifSubIFDDirectory.TAG_TIME_ZONE_ORIGINAL))
        assertEquals(moment, exif.dateOriginal.time)
    }

    @Test
    fun cameraDetailsSurvive() {
        val camera = CameraTags(
            texts = mapOf(ExifSegment.MAKE to "Samsung", ExifSegment.MODEL to "SM-A155F", ExifSegment.LENS_MODEL to "Main हिन्दी lens"),
            integers = mapOf(ExifSegment.ISO to 320, ExifSegment.FLASH to 16),
            decimals = mapOf(
                ExifSegment.EXPOSURE_TIME to 1.0 / 125, ExifSegment.F_NUMBER to 1.8,
                ExifSegment.FOCAL_LENGTH to 4.25, ExifSegment.EXPOSURE_BIAS to -0.5,
            ),
        )
        val all = read(stamped(photo, camera))
        val main = all.getFirstDirectoryOfType(ExifIFD0Directory::class.java)
        assertEquals("Samsung", main.getString(ExifIFD0Directory.TAG_MAKE))
        assertEquals("SM-A155F", main.getString(ExifIFD0Directory.TAG_MODEL))
        val exif = all.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java)
        assertEquals("1/125", exif.getRational(ExifSubIFDDirectory.TAG_EXPOSURE_TIME).toString())
        assertEquals(1.8, exif.getDouble(ExifSubIFDDirectory.TAG_FNUMBER), 0.001)
        assertEquals(4.25, exif.getDouble(ExifSubIFDDirectory.TAG_FOCAL_LENGTH), 0.001)
        assertEquals(-0.5, exif.getDouble(ExifSubIFDDirectory.TAG_EXPOSURE_BIAS), 0.001)
        assertEquals(320, exif.getInt(ExifSubIFDDirectory.TAG_ISO_EQUIVALENT))
        assertEquals("Main  lens", exif.getString(ExifSubIFDDirectory.TAG_LENS_MODEL))
    }

    @Test
    fun thePictureItselfIsUntouched() {
        val original = jpeg()
        val out = ByteArrayOutputStream()
        val segment = ExifSegment.build(photo, CameraTags.NONE, 8, 6, "x", india)
        // In odd pieces, as an encoder may deliver it
        SegmentInserter(out, segment).use { target ->
            target.write(original[0].toInt())
            target.write(original, 1, 1)
            target.write(original, 2, 7)
            target.write(original, 9, original.size - 9)
        }
        val result = out.toByteArray()
        assertEquals(original.size + segment.size, result.size)
        assertArrayEquals(original.copyOfRange(0, 2) + segment + original.copyOfRange(2, original.size), result)
        assertEquals("8 pixels", read(result).getFirstDirectoryOfType(JpegDirectory::class.java).getDescription(JpegDirectory.TAG_IMAGE_WIDTH))
    }

    @Test
    fun veryLongTextsStillFit() {
        val long = "अ".repeat(100_000)
        val bytes = stamped(photo.copy(address = long, note = long))
        assertEquals(2000, comment(read(bytes)).first.length)
    }

    private fun comment(all: Metadata) =
        PhotoComment.decode(all.getFirstDirectoryOfType(ExifSubIFDDirectory::class.java).getByteArray(ExifSubIFDDirectory.TAG_USER_COMMENT))

    @Test
    fun commentsOfVersionOne() {
        // Plain text without a head, ending in a zero
        assertEquals("Main Road" to "Site 1", PhotoComment.decode("ADDR=Main Road | NOTE=Site 1\u0000".toByteArray()))
        assertEquals("" to "Site 1", PhotoComment.decode("NOTE=Site 1\u0000".toByteArray()))
        // Hindi in the byte order of the file, with a double zero at the end
        val text = "ADDR=8Q6R+2C, मुख्य सड़क | NOTE=पाइप लाइन\u0000"
        val head = "UNICODE\u0000".toByteArray()
        val expected = "8Q6R+2C, मुख्य सड़क" to "पाइप लाइन"
        assertEquals(expected, PhotoComment.decode(head + text.toByteArray(Charsets.UTF_16BE)))
        assertEquals(expected, PhotoComment.decode(head + text.toByteArray(Charsets.UTF_16LE)))
        // Somebody else's comment
        assertEquals("" to "", PhotoComment.decode("ASCII\u0000\u0000\u0000Hello".toByteArray()))
        assertEquals("" to "", PhotoComment.decode(ByteArray(0)))
        assertEquals("" to "", PhotoComment.decode(null))
    }

    @Test
    fun separatorsInTheTextDoNotBreakIt() {
        val raw = PhotoComment.encode("Plot 5 | Block A\nDelhi", "a|b")
        assertEquals("Plot 5 Block A Delhi" to "a b", PhotoComment.decode(raw))
        assertNull(PhotoComment.encode(" ", ""))
    }

    @Test
    fun exifDates() {
        assertEquals(moment, ExifTime.parse("2025:12:04 12:48:00", null, india)!!.millis)
        assertNull(ExifTime.parse("2025:12:04 12:48:00", null, india)!!.offsetMinutes)
        assertEquals(moment, ExifTime.parse("2025:12:04 07:18:00", "+00:00", india)!!.millis)
        assertEquals(moment, ExifTime.parse("2025-12-04 12:48:00", "bad", india)!!.millis)
        for (bad in listOf(null, "", "0000:00:00 00:00:00", "2025:13:45 99:00:00", "soon")) assertNull(bad, ExifTime.parse(bad, null, india))
        assertEquals(330, ExifTime.parseOffset("+05:30"))
        assertEquals(-210, ExifTime.parseOffset("-0330"))
        assertEquals(0, ExifTime.parseOffset("Z"))
        for (bad in listOf(null, "", "+25:00", "+05:99", "5")) assertNull(bad, ExifTime.parseOffset(bad))
    }
}
