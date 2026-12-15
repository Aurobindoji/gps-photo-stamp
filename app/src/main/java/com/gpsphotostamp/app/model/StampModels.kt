package com.gpsphotostamp.app.model

import android.net.Uri
import com.gpsphotostamp.app.util.MapLayerStyle

enum class StampPosition {
    BOTTOM,
    TOP
}

enum class StampTheme {
    DARK_GLASS,
    CLASSIC_ORANGE,
    MINIMAL_LIGHT
}

enum class CoordinateFormat {
    DECIMAL,
    DMS,
    BOTH
}

enum class DateFormatOption(val pattern: String, val label: String) {
    REFERENCE_DMY("dd-MM-yyyy", "04-12-2026  12:48 PM  +0530"),
    READABLE_12H("dd MMM yyyy, hh:mm:ss a", "05 Dec 2026, 08:30:15 PM"),
    SLASH_24H("dd/MM/yyyy HH:mm:ss", "05/12/2026 20:30:15"),
    ISO_24H("yyyy-MM-dd HH:mm:ss", "2026-12-05 20:30:15")
}

data class WeatherData(
    val windKmh: Double? = null,
    val pressureHpa: Double? = null,
    val humidityPercent: Int? = null,
    val temperatureC: Double? = null
) {
    val hasAnyData: Boolean
        get() = windKmh != null || pressureHpa != null || humidityPercent != null || temperatureC != null
}

data class GeoLocationData(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val accuracyMeters: Float? = null,
    val address: String = "",
    val provider: String = "",
    val isManual: Boolean = false,
    /** SystemClock.elapsedRealtime() of the fix, for its age */
    val fixElapsedMs: Long? = null
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null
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
    val mapStyle: MapLayerStyle = MapLayerStyle.STREET
)

data class PhotoStampMetadata(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val address: String = "",
    val timestampMillis: Long = System.currentTimeMillis(),
    val note: String = "",
    val weather: WeatherData = WeatherData(),
    val hasExistingGps: Boolean = false,
    val hasExistingTimestamp: Boolean = false
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null
}

data class SavedPhotoItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val dateAddedMillis: Long,
    val sizeBytes: Long
)
