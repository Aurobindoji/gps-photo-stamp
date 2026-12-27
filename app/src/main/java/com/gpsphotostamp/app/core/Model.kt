package com.gpsphotostamp.app.core

/*
 * The enum names below are stored in the settings file, and version 1 used the same ones.
 * Renaming one would silently reset that setting on phones that update.
 */

enum class StampPosition { BOTTOM, TOP }

enum class StampTheme { DARK_GLASS, CLASSIC_ORANGE, MINIMAL_LIGHT }

enum class CoordinateFormat { DECIMAL, DMS, BOTH }

enum class MapStyle { STREET, ROAD, SATELLITE }

enum class DateFormatOption(val pattern: String) {
    REFERENCE_DMY("dd-MM-yyyy"),
    READABLE_12H("dd MMM yyyy, hh:mm:ss a"),
    SLASH_24H("dd/MM/yyyy HH:mm:ss"),
    ISO_24H("yyyy-MM-dd HH:mm:ss"),
}

data class StampConfig(
    val position: StampPosition = StampPosition.BOTTOM,
    val theme: StampTheme = StampTheme.DARK_GLASS,
    val dateFormat: DateFormatOption = DateFormatOption.REFERENCE_DMY,
    val coordinateFormat: CoordinateFormat = CoordinateFormat.DECIMAL,
    val showAddress: Boolean = true,
    val showCoordinates: Boolean = true,
    val showAltitude: Boolean = false,
    val showTimestamp: Boolean = true,
    val showWeather: Boolean = true,
    val showNote: Boolean = true,
    val applyVisualStamp: Boolean = true,
    val writeExifMetadata: Boolean = true,
    val mapStyle: MapStyle = MapStyle.STREET,
    val mirrorSelfie: Boolean = false,
)

data class LatLng(val lat: Double, val lng: Double) {
    val isValid: Boolean
        get() = lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0
}

data class Weather(
    val windKmh: Double? = null,
    val pressureHpa: Double? = null,
    val humidityPercent: Int? = null,
    val temperatureC: Double? = null,
) {
    val isEmpty: Boolean
        get() = windKmh == null && pressureHpa == null && humidityPercent == null && temperatureC == null

    companion object {
        val NONE = Weather()
    }
}

/** Everything one photo says about itself: what is drawn on it and written into its EXIF data. */
data class PhotoInfo(
    val position: LatLng? = null,
    val altitudeMeters: Double? = null,
    val accuracyMeters: Float? = null,
    /** How the position was found, in EXIF terms ("GPS", "NETWORK", "MANUAL"); null when unknown. */
    val positionMethod: String? = null,
    val address: String = "",
    val timeMillis: Long,
    /** Time zone the photo was taken in, when its EXIF data says so; null means the phone's zone. */
    val utcOffsetMinutes: Int? = null,
    val note: String = "",
    val weather: Weather = Weather.NONE,
)

/** Camera settings carried over from the original photo (EXIF tag number to value). */
data class CameraTags(
    val texts: Map<Int, String> = emptyMap(),
    val integers: Map<Int, Int> = emptyMap(),
    val decimals: Map<Int, Double> = emptyMap(),
) {
    companion object {
        val NONE = CameraTags()
    }
}
