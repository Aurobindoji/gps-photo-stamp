package com.gpsphotostamp.app.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone
import kotlin.math.roundToInt

enum class Metric(val label: String) { WIND("Wind"), PRESSURE("Pressure"), HUMIDITY("Humidity"), TEMPERATURE("Temperature") }

/** One row of the stamp card. [quiet] rows use the smaller, dimmer text. */
sealed interface StampRow {
    data class Paragraph(val text: String, val maxLines: Int, val quiet: Boolean = false) : StampRow

    /** Texts side by side; [starts] are their left edges as a share of the text width. */
    data class Columns(val texts: List<String>, val starts: List<Float>, val quiet: Boolean = false) : StampRow
    data class Metrics(val values: List<Pair<Metric, String>>) : StampRow
}

/** Decides what the stamp says. The preview and the saved photo both use these rows. */
object StampText {

    fun rows(info: PhotoInfo, config: StampConfig): List<StampRow> = buildList {
        val address = info.address.oneLine()
        if (config.showAddress && address.isNotEmpty()) add(StampRow.Paragraph(address, maxLines = 3))

        val p = info.position
        if (config.showCoordinates && p != null) {
            when (config.coordinateFormat) {
                CoordinateFormat.DECIMAL -> add(decimalRow(p))
                CoordinateFormat.DMS -> add(dmsRow(p, quiet = false))
                CoordinateFormat.BOTH -> {
                    add(decimalRow(p))
                    add(dmsRow(p, quiet = true))
                }
            }
        }
        if (config.showTimestamp) add(timeRow(info, config.dateFormat))
        if (config.showWeather && !info.weather.isEmpty) addAll(weatherRows(info.weather))
        if (config.showAltitude && info.altitudeMeters != null) {
            add(StampRow.Paragraph(String.format(Locale.US, "Altitude: %.1f m", info.altitudeMeters), 1, quiet = true))
        }
        val note = info.note.oneLine()
        if (config.showNote && note.isNotEmpty()) add(StampRow.Paragraph("Note: $note", maxLines = 2, quiet = true))
    }

    fun zone(info: PhotoInfo): TimeZone =
        info.utcOffsetMinutes?.let { SimpleTimeZone(it * 60_000, ExifTime.formatOffset(it)) } ?: TimeZone.getDefault()

    fun time(millis: Long, pattern: String, zone: TimeZone): String =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }.format(Date(millis))

    private fun decimalRow(p: LatLng) = StampRow.Columns(
        listOf(String.format(Locale.US, "Lat: %.7f", p.lat), String.format(Locale.US, "Long: %.7f", p.lng)),
        listOf(0f, HALF),
    )

    private fun dmsRow(p: LatLng, quiet: Boolean) =
        StampRow.Columns(listOf(Geo.dms(p.lat, true), Geo.dms(p.lng, false)), listOf(0f, HALF), quiet)

    private fun timeRow(info: PhotoInfo, format: DateFormatOption): StampRow {
        val zone = zone(info)
        fun part(pattern: String) = time(info.timeMillis, pattern, zone)
        return if (format == DateFormatOption.REFERENCE_DMY) {
            StampRow.Columns(listOf(part("dd-MM-yyyy"), part("hh:mm a"), part("Z")), listOf(0f, 0.36f, 0.65f))
        } else {
            StampRow.Columns(listOf(part(format.pattern)), listOf(0f))
        }
    }

    private fun weatherRows(w: Weather) = listOf(
        StampRow.Metrics(
            listOf(
                Metric.WIND to (w.windKmh?.let { "${it.roundToInt()} km/h" } ?: NOTHING),
                Metric.PRESSURE to (w.pressureHpa?.let { "${it.roundToInt()} hPa" } ?: NOTHING),
            ),
        ),
        StampRow.Metrics(
            listOf(
                Metric.HUMIDITY to (w.humidityPercent?.let { "$it %" } ?: NOTHING),
                Metric.TEMPERATURE to (w.temperatureC?.let { "${it.roundToInt()} °C" } ?: NOTHING),
            ),
        ),
    )

    private fun String.oneLine() = trim().replace(Regex("\\s+"), " ")

    const val HALF = 0.48f
    private const val NOTHING = "--"
}
