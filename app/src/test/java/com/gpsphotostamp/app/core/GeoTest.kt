package com.gpsphotostamp.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    private val varanasi = LatLng(25.3861345, 83.0084178)

    @Test
    fun validPositions() {
        assertTrue(LatLng(-90.0, 180.0).isValid)
        assertFalse(LatLng(91.0, 77.0).isValid)
        assertFalse(LatLng(28.0, -181.0).isValid)
        assertFalse(LatLng(Double.NaN, 77.0).isValid)
    }

    @Test
    fun numbersAsPeopleTypeThem() {
        assertEquals(25.3861, Geo.number(" 25.3861 ")!!, 0.0)
        assertEquals(25.5, Geo.number("25,5")!!, 0.0)
        assertEquals("Hindi digits", 28.61, Geo.number("२८.६१")!!, 0.0)
        assertEquals("typographic minus", -3.5, Geo.number("−3.5")!!, 0.0)
        for (bad in listOf("", "abc", "1e5", "12f", "NaN", "0x10", "1.2.3", "-")) assertNull(bad, Geo.number(bad))
    }

    @Test
    fun pastedPairs() {
        fun check(text: String, lat: Double, lng: Double) {
            val p = Geo.pair(text)
            assertNotNull(text, p)
            assertEquals(text, lat, p!!.lat, 0.0001)
            assertEquals(text, lng, p.lng, 0.0001)
        }
        check("28.6139, 77.2090", 28.6139, 77.2090)
        check("28.6139 77.2090", 28.6139, 77.2090)
        check("(28.6139,77.2090)", 28.6139, 77.2090)
        check("२८.६१३९, ७७.२०९०", 28.6139, 77.2090)
        check("28.6139° N, 77.2090° E", 28.6139, 77.2090)
        check("77.2090 E, 28.6139 N", 28.6139, 77.2090)
        check("33.8688° S, 151.2093° W", -33.8688, -151.2093)
        check("28°36'50.0\"N 77°12'32.4\"E", 28.61389, 77.209)
        check("-33.8688, 151.2093", -33.8688, 151.2093)
        for (bad in listOf("28.6139", "28,61", "hello, world", "95.5, 77.2", "28.6139, 777.2", "")) assertNull(bad, Geo.pair(bad))
    }

    @Test
    fun degreesMinutesSeconds() {
        assertEquals("25°23'10.08\"N", Geo.dms(varanasi.lat, true))
        assertEquals("83°00'30.30\"E", Geo.dms(varanasi.lng, false))
        assertEquals("33°52'07.75\"S", Geo.dms(-33.86882, true))
        // Rounds over to the next degree instead of printing 60.00 seconds
        assertEquals("13°00'00.00\"N", Geo.dms(12.9999999, true))
        assertEquals("0°00'00.00\"W", Geo.dms(-0.0000001, false))
    }

    @Test
    fun distances() {
        assertEquals(0.0, Geo.distance(varanasi, varanasi), 0.0)
        assertEquals("one degree of latitude", 111_195.0, Geo.distance(LatLng(0.0, 0.0), LatLng(1.0, 0.0)), 1.0)
        // Delhi to Mumbai, across the date line, and pole to pole
        assertEquals(1_148_000.0, Geo.distance(LatLng(28.6139, 77.2090), LatLng(19.0760, 72.8777)), 3_000.0)
        assertEquals(22_239.0, Geo.distance(LatLng(0.0, 179.9), LatLng(0.0, -179.9)), 10.0)
        assertEquals(20_015_000.0, Geo.distance(LatLng(90.0, 0.0), LatLng(-90.0, 0.0)), 1_000.0)
    }

    /** From the test data of Google's Open Location Code project. */
    @Test
    fun plusCodesMatchTheReference() {
        assertEquals("7FG49QCJ+2V", PlusCode.full(LatLng(20.3700625, 2.7821875)))
        assertEquals("8FVC2222+22", PlusCode.full(LatLng(47.0000625, 8.0000625)))
        assertEquals("4VCPPQGP+Q9", PlusCode.full(LatLng(-41.2730625, 174.7859375)))
        assertEquals("22222222+22", PlusCode.full(LatLng(-90.0, -180.0)))
        assertTrue(PlusCode.local(varanasi).startsWith("92P5+"))
        // The last cells below the pole and before the date line are still valid codes
        assertEquals(11, PlusCode.full(LatLng(90.0, 180.0)).length)
        assertTrue(PlusCode.full(LatLng(90.0, 1.0)).startsWith("CFX3"))
    }

    @Test
    fun mercatorThereAndBack() {
        for (zoom in listOf(0.0, 3.0, 16.0, 19.75)) {
            for (p in listOf(varanasi, LatLng(-33.86, -151.2), LatLng(0.0, 0.0), LatLng(84.9, 179.99))) {
                val world = Mercator.toWorld(p, zoom)
                val back = Mercator.toLatLng(world.x, world.y, zoom)
                assertEquals(p.lat, back.lat, 0.00001)
                assertEquals(p.lng, back.lng, 0.00001)
            }
        }
        // Connaught Place, New Delhi; tile numbers from the other form of the formula, as in the OpenStreetMap wiki
        val delhi = Mercator.toWorld(LatLng(28.6315, 77.2167), 17.0)
        assertEquals(93649, (delhi.x / 256).toInt())
        assertEquals(54648, (delhi.y / 256).toInt())
    }
}
