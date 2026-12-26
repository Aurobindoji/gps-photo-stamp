package com.gpsphotostamp.app.core

import com.gpsphotostamp.app.camera.CameraSpec
import com.gpsphotostamp.app.camera.Dim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RulesTest {

    // ---- GPS ----

    private fun fix(accuracy: Float?, at: Long, provider: String = "gps", speed: Float? = null) =
        Fix(LatLng(28.6, 77.2), null, accuracy, speed, provider, at)

    @Test
    fun coarsePositionDoesNotPushOutGoodGps() {
        val now = 100_000L
        assertTrue(FixPolicy.replaces(fix(900f, now, "network"), null, now))
        assertFalse(FixPolicy.replaces(fix(600f, now, "network"), fix(5f, now - 3_000), now))
        assertTrue("similar accuracy", FixPolicy.replaces(fix(10f, now, "fused"), fix(8f, now - 3_000), now))
        assertTrue("old one is too old", FixPolicy.replaces(fix(600f, now, "network"), fix(5f, now - 60_000), now))
        assertFalse("older than what we have", FixPolicy.replaces(fix(4f, now - 5_000), fix(50f, now - 1_000), now))
        assertTrue("same source knows best", FixPolicy.replaces(fix(30f, now), fix(5f, now - 1_000), now))
        assertTrue("fast car: the old position is far behind", FixPolicy.replaces(fix(60f, now, "network"), fix(5f, now - 3_000, speed = 25f), now))
    }

    @Test
    fun oldPositionsAreNeverStamped() {
        val seen = fix(5f, 1_000)
        assertNotNull(FixPolicy.usable(seen, 1_000 + 119_000))
        assertNull(FixPolicy.usable(seen, 1_000 + 121_000))
        assertEquals(GpsStatus.LOCKED, FixPolicy.status(true, true, seen, 30_000))
        assertEquals("not fresh any more", GpsStatus.WEAK, FixPolicy.status(true, true, seen, 90_000))
        assertEquals("coarse", GpsStatus.WEAK, FixPolicy.status(true, true, fix(2_000f, 1_000), 2_000))
        assertEquals(GpsStatus.SEARCHING, FixPolicy.status(true, true, seen, 200_000))
        assertEquals(GpsStatus.SEARCHING, FixPolicy.status(true, true, null, 0))
        assertEquals(GpsStatus.OFF, FixPolicy.status(true, false, seen, 2_000))
        assertEquals(GpsStatus.NO_PERMISSION, FixPolicy.status(false, true, seen, 2_000))
    }

    // ---- camera ----

    @Test
    fun photosAreUprightHoweverThePhoneIsHeld() {
        val back = CameraSpec("0", false, 90, true, true, Dim(4000, 3000), Dim(1440, 1080))
        assertEquals(listOf(90, 180, 270, 0), listOf(0, 90, 180, 270).map(back::rotationFor))
        val front = back.copy(front = true, sensorOrientation = 270)
        assertEquals(listOf(270, 180, 90, 0), listOf(0, 90, 180, 270).map(front::rotationFor))
    }

    @Test
    fun pictureSizes() {
        val photos = listOf(Dim(12000, 9000), Dim(4000, 3000), Dim(4000, 2250), Dim(1920, 1080))
        val best = CameraSpec.captureSize(photos, 16_800_000)
        assertEquals("not the 108 megapixel mode", Dim(4000, 3000), best)
        assertEquals("less memory", Dim(1920, 1080), CameraSpec.captureSize(photos, 8_300_000))
        assertEquals("only huge ones", Dim(8000, 6000), CameraSpec.captureSize(listOf(Dim(12000, 9000), Dim(8000, 6000)), 16_800_000))

        val previews = listOf(Dim(1920, 1080), Dim(1440, 1080), Dim(1280, 960), Dim(4000, 3000))
        assertEquals("same shape as the photo", Dim(1440, 1080), CameraSpec.previewSize(previews, best))
        assertEquals(Dim(1920, 1080), CameraSpec.previewSize(previews, Dim(4000, 2250)))
        assertEquals("nearest shape", Dim(1920, 1080), CameraSpec.previewSize(listOf(Dim(1920, 1080), Dim(1088, 1080)), Dim(4000, 2000)))
    }

    @Test
    fun theStampTurnsOnlyWhenThePhoneClearlyDoes() {
        assertEquals(0, CameraSpec.quarterTurn(10, 0))
        assertEquals("just past the diagonal", 0, CameraSpec.quarterTurn(50, 0))
        assertEquals(90, CameraSpec.quarterTurn(60, 0))
        assertEquals("and stays there on the way back", 90, CameraSpec.quarterTurn(40, 90))
        assertEquals(0, CameraSpec.quarterTurn(30, 90))
        assertEquals(270, CameraSpec.quarterTurn(290, 0))
        assertEquals(0, CameraSpec.quarterTurn(350, 0))
        assertEquals(0, CameraSpec.quarterTurn(359, 270))
    }

    // ---- festivals ----

    private fun day(year: Int, month: Int, day: Int): Calendar =
        Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            clear()
            set(year, month - 1, day, 15, 30)
        }

    @Test
    fun festivalIcons() {
        assertEquals(Festival.CHRISTMAS, Festival.on(day(2026, 12, 24)))
        assertEquals(Festival.CHRISTMAS, Festival.on(day(2026, 12, 25)))
        assertNull(Festival.on(day(2026, 12, 26)))
        assertEquals(Festival.NEW_YEAR, Festival.on(day(2026, 12, 31)))
        assertEquals(Festival.NEW_YEAR, Festival.on(day(2027, 1, 1)))
        assertEquals(Festival.HOLI, Festival.on(day(2027, 3, 21)))
        assertEquals(Festival.DIWALI, Festival.on(day(2027, 10, 29)))
        assertEquals("the day before, across the month", Festival.HOLI, Festival.on(day(2029, 2, 28)))
        assertEquals(Festival.EID, Festival.on(day(2030, 2, 5)))
    }

    @Test
    fun nextIconChange() {
        fun next(from: Calendar) = Festival.nextChange(from).run {
            listOf(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH), get(Calendar.HOUR_OF_DAY))
        }
        assertEquals(listOf(2026, 12, 31, 0), next(day(2026, 12, 26)))
        assertEquals(listOf(2027, 1, 2, 0), next(day(2026, 12, 31)))
        assertEquals(listOf(2027, 3, 9, 0), next(day(2027, 1, 2)))
        assertEquals("after the lists end", listOf(2035, 12, 24, 0), next(day(2035, 6, 1)))
    }

    // ---- weather ----

    @Test
    fun weatherOfThePhotosOwnHour() {
        val delhi = LatLng(28.612912, 77.22951)
        val now = 1_798_253_100_000L                     // 2026-12-26 02:45 UTC
        val present = WeatherApi.url(delhi, now - 60_000, now)!!
        assertTrue(present, present.contains("/v1/forecast?latitude=28.61&longitude=77.23&current="))
        val recent = WeatherApi.url(delhi, now - 3 * 86_400_000L, now)!!
        assertTrue(recent, recent.startsWith("https://api.open-meteo.com/") && recent.endsWith("&start_hour=2026-12-23T03:00&end_hour=2026-12-23T03:00"))
        val old = WeatherApi.url(delhi, 1_565_848_800_000L, now)!!
        assertTrue(old, old.startsWith("https://archive-api.open-meteo.com/v1/archive?") && old.contains("start_hour=2019-08-15T06:00"))
        assertNull("future", WeatherApi.url(delhi, now + 86_400_000L, now))
        assertNull("before the records begin", WeatherApi.url(delhi, -2_000_000_000_000L, now))
    }

    @Test
    fun weatherAnswers() {
        val expected = Weather(windKmh = 11.6, pressureHpa = 991.6, humidityPercent = 91, temperatureC = 16.6)
        assertEquals(expected, WeatherApi.parse("""{"current":{"time":1798253100,"temperature_2m":16.6,"relative_humidity_2m":91,"surface_pressure":991.6,"wind_speed_10m":11.6}}"""))
        assertEquals(expected, WeatherApi.parse("""{"hourly":{"time":[1798005600],"temperature_2m":[16.6],"relative_humidity_2m":[91],"surface_pressure":[991.6],"wind_speed_10m":[11.6]}}"""))
        assertEquals(Weather(temperatureC = 5.0), WeatherApi.parse("""{"hourly":{"temperature_2m":[5],"surface_pressure":[null],"wind_speed_10m":[]}}"""))
        assertNull(WeatherApi.parse("""{"hourly":{"temperature_2m":[null]}}"""))
        assertNull(WeatherApi.parse("""{"error":true}"""))
    }

    // ---- stamp text ----

    @Test
    fun stampRows() {
        val info = PhotoInfo(
            position = LatLng(25.3861345, 83.0084178),
            altitudeMeters = 81.25,
            address = " Main Road,\n Varanasi ",
            timeMillis = 1_764_832_680_000L,
            utcOffsetMinutes = 330,
            note = "Site 1",
            weather = Weather(windKmh = 9.4, temperatureC = 24.6),
        )
        val all = StampText.rows(info, StampConfig(showAltitude = true, coordinateFormat = CoordinateFormat.BOTH))
        assertEquals(StampRow.Paragraph("Main Road, Varanasi", 3), all[0])
        assertEquals(listOf("Lat: 25.3861345", "Long: 83.0084178"), (all[1] as StampRow.Columns).texts)
        assertEquals(listOf("25°23'10.08\"N", "83°00'30.30\"E"), (all[2] as StampRow.Columns).texts)
        assertEquals(listOf("04-12-2025", "12:48 PM", "+0530"), (all[3] as StampRow.Columns).texts)
        assertEquals(listOf(Metric.WIND to "9 km/h", Metric.PRESSURE to "--"), (all[4] as StampRow.Metrics).values)
        assertEquals(listOf(Metric.HUMIDITY to "--", Metric.TEMPERATURE to "25 °C"), (all[5] as StampRow.Metrics).values)
        assertEquals("Altitude: 81.3 m", (all[6] as StampRow.Paragraph).text)
        assertEquals("Note: Site 1", (all[7] as StampRow.Paragraph).text)

        val nothing = StampConfig(showAddress = false, showCoordinates = false, showTimestamp = false, showWeather = false, showNote = false)
        assertTrue(StampText.rows(info, nothing).isEmpty())
        assertEquals("only the time without a place", 1, StampText.rows(PhotoInfo(timeMillis = 0), StampConfig()).size)
        val long = StampText.rows(info, StampConfig(dateFormat = DateFormatOption.READABLE_12H))[2] as StampRow.Columns
        assertEquals(listOf("04 Dec 2025, 12:48:00 PM"), long.texts)
    }

    // ---- update ----

    private fun release(
        url: String = "https://github.com/Aurobindoji/gps-photo-stamp/releases/download/v2.0.1/GPSPhotoStamp-v2.0.1.apk",
        digest: String = "sha256:" + "ab".repeat(32),
        size: Long = 700_000,
        page: String = "https://github.com/Aurobindoji/gps-photo-stamp/releases/tag/v2.0.1",
    ) = Release.parse(
        """{"tag_name":"v2.0.1","html_url":"$page","body":"Notes","assets":[
           {"name":"notes.txt","browser_download_url":"https://github.com/x.txt","size":5,"digest":"$digest"},
           {"name":"a.apk","browser_download_url":"$url","size":$size,"digest":"$digest"}]}""",
    )!!

    @Test
    fun onlyVerifiableUpdatesAreOffered() {
        assertEquals("2.0.1", release().version)
        assertEquals("ab".repeat(32), release().apk!!.sha256)
        assertNull("no checksum", release(digest = "").apk)
        assertNull("weak checksum", release(digest = "md5:abcd").apk)
        assertNull("other repository", release(url = "https://github.com/someone/else/releases/download/v9/a.apk").apk)
        assertNull("not encrypted", release(url = "http://github.com/Aurobindoji/gps-photo-stamp/releases/download/v2.0.1/a.apk").apk)
        assertNull("not an app", release(url = "https://github.com/Aurobindoji/gps-photo-stamp/releases/download/v2.0.1/a.zip").apk)
        assertNull("absurdly large", release(size = 900_000_000).apk)
        assertNull("empty", release(size = 0).apk)
        assertEquals("a foreign page is replaced by ours", Release.PAGE_URL, release(page = "https://evil.example/x").pageUrl)
        assertNull(Release.parse("""{"message":"Not Found"}"""))
        assertNull(Release.parse("""{"tag_name":"latest"}"""))
    }

    @Test
    fun downloadsStayAtGitHub() {
        assertTrue(Release.mayDownloadFrom("https://github.com/a/b.apk"))
        assertTrue(Release.mayDownloadFrom("https://release-assets.githubusercontent.com/x?sig=1"))
        for (bad in listOf(
            "http://github.com/a", "https://github.com.evil.example/a", "https://evilgithubusercontent.com/a",
            "https://github.com@evil.example/a", "https://github.com:8443/a", "file:///etc/passwd", "nonsense", "",
        )) assertFalse(bad, Release.mayDownloadFrom(bad))
    }

    @Test
    fun versionOrder() {
        assertTrue(Release.compareVersions("2.0.0", "1.0.13") > 0)
        assertTrue(Release.compareVersions("v1.0.10", "1.0.9") > 0)
        assertTrue(Release.compareVersions("2.0", "2.0.1") < 0)
        assertEquals(0, Release.compareVersions("v2.0", "2.0.0"))
        assertEquals(0, Release.compareVersions("2.0.0-debug", "2.0.0"))
    }
}
