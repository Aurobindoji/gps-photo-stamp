package com.gpsphotostamp.app

import com.gpsphotostamp.app.util.GeoFormatUtils
import com.gpsphotostamp.app.util.MapTileFetcher
import com.gpsphotostamp.app.util.PlusCodeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoFormatUtilsTest {

    @Test
    fun exifDmsRoundTripNorthEast() {
        val lat = 25.3861345
        val lng = 83.0084178

        val latDms = GeoFormatUtils.toExifRationalDms(lat)
        val lngDms = GeoFormatUtils.toExifRationalDms(lng)

        val parsedLat = GeoFormatUtils.parseExifRationalDms(latDms, "N")
        val parsedLng = GeoFormatUtils.parseExifRationalDms(lngDms, "E")

        assertNotNull(parsedLat)
        assertNotNull(parsedLng)
        assertEquals(lat, parsedLat!!, 0.0001)
        assertEquals(lng, parsedLng!!, 0.0001)
    }

    @Test
    fun exifDmsRoundTripSouthWest() {
        val lat = -33.868820
        val lng = -151.209296

        val latDms = GeoFormatUtils.toExifRationalDms(lat)
        val lngDms = GeoFormatUtils.toExifRationalDms(lng)

        val parsedLat = GeoFormatUtils.parseExifRationalDms(latDms, "S")
        val parsedLng = GeoFormatUtils.parseExifRationalDms(lngDms, "W")

        assertNotNull(parsedLat)
        assertNotNull(parsedLng)
        assertEquals(lat, parsedLat!!, 0.0001)
        assertEquals(lng, parsedLng!!, 0.0001)
    }

    @Test
    fun plusCodeEncodingMatchesVaranasiReference() {
        // Varanasi Konia reference coordinates from user sample
        val shortCode = PlusCodeUtils.encodeShort(25.3861345, 83.0084178)
        assertTrue("Short code should contain '+'", shortCode.contains("+"))
        assertEquals(7, shortCode.length)
        assertTrue("Expected Varanasi 92P5+ prefix, got $shortCode", shortCode.startsWith("92P5+"))
    }

    @Test
    fun coordinateValidationChecksBounds() {
        assertTrue(GeoFormatUtils.isValidLatLng(28.6139, 77.2090))
        assertTrue(GeoFormatUtils.isValidLatLng(-90.0, 180.0))
        assertFalse(GeoFormatUtils.isValidLatLng(91.0, 77.0))
        assertFalse(GeoFormatUtils.isValidLatLng(28.0, -181.0))
        assertFalse(GeoFormatUtils.isValidLatLng(Double.NaN, 77.0))
        assertNull(GeoFormatUtils.parseCoordinateInput("abc"))
        assertEquals(25.3861, GeoFormatUtils.parseCoordinateInput(" 25.3861 ")!!, 0.00001)
    }

    @Test
    fun exifDateTimeRoundTrip() {
        val sampleMillis = 1764832680000L // deterministic timestamp rounded to whole second
        val formatted = GeoFormatUtils.formatExifDateTime(sampleMillis)
        val parsed = GeoFormatUtils.parseExifDateTime(formatted)
        assertNotNull(parsed)
        assertEquals(sampleMillis, parsed!!)
    }

    @Test
    fun webMercatorTileProjectionRoundTrip() {
        val lat = 25.3861345
        val lng = 83.0084178
        val zoom = 16
        val (px, py) = MapTileFetcher.latLngToWorldPx(lat, lng, zoom)
        val (outLat, outLng) = MapTileFetcher.worldPxToLatLng(px, py, zoom)
        assertEquals(lat, outLat, 0.00001)
        assertEquals(lng, outLng, 0.00001)
    }
}
