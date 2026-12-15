package com.gpsphotostamp.app.util

import android.content.Context
import com.gpsphotostamp.app.model.CoordinateFormat
import com.gpsphotostamp.app.model.DateFormatOption
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampPosition
import com.gpsphotostamp.app.model.StampTheme

/** Keeps the stamp settings and the language between launches. */
object SettingsStore {
    private const val PREFS = "gps_stamp_settings"

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        name?.let { n -> runCatching { enumValueOf<E>(n) }.getOrNull() } ?: fallback

    fun loadConfig(ctx: Context): StampConfig {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = StampConfig()
        return StampConfig(
            position = enumOr<StampPosition>(p.getString("position", null), d.position),
            theme = enumOr<StampTheme>(p.getString("theme", null), d.theme),
            dateFormat = enumOr<DateFormatOption>(p.getString("dateFormat", null), d.dateFormat),
            coordinateFormat = enumOr<CoordinateFormat>(p.getString("coordinateFormat", null), d.coordinateFormat),
            showAddress = p.getBoolean("showAddress", d.showAddress),
            showCoordinates = p.getBoolean("showCoordinates", d.showCoordinates),
            showAltitude = p.getBoolean("showAltitude", d.showAltitude),
            showTimestamp = p.getBoolean("showTimestamp", d.showTimestamp),
            showWeather = p.getBoolean("showWeather", d.showWeather),
            showNote = p.getBoolean("showNote", d.showNote),
            applyVisualStamp = p.getBoolean("applyVisualStamp", d.applyVisualStamp),
            writeExifMetadata = p.getBoolean("writeExifMetadata", d.writeExifMetadata),
            mapStyle = enumOr<MapLayerStyle>(p.getString("mapStyle", null), d.mapStyle)
        )
    }

    fun saveConfig(ctx: Context, c: StampConfig) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("position", c.position.name)
            .putString("theme", c.theme.name)
            .putString("dateFormat", c.dateFormat.name)
            .putString("coordinateFormat", c.coordinateFormat.name)
            .putBoolean("showAddress", c.showAddress)
            .putBoolean("showCoordinates", c.showCoordinates)
            .putBoolean("showAltitude", c.showAltitude)
            .putBoolean("showTimestamp", c.showTimestamp)
            .putBoolean("showWeather", c.showWeather)
            .putBoolean("showNote", c.showNote)
            .putBoolean("applyVisualStamp", c.applyVisualStamp)
            .putBoolean("writeExifMetadata", c.writeExifMetadata)
            .putString("mapStyle", c.mapStyle.name)
            .apply()
    }

    fun loadHindi(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("hindi", true)

    fun saveHindi(ctx: Context, hindi: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("hindi", hindi).apply()
    }
}
