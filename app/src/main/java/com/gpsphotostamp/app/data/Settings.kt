package com.gpsphotostamp.app.data

import android.content.Context
import android.content.SharedPreferences
import com.gpsphotostamp.app.core.CoordinateFormat
import com.gpsphotostamp.app.core.DateFormatOption
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.StampConfig
import com.gpsphotostamp.app.core.StampPosition
import com.gpsphotostamp.app.core.StampTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class FlashMode { AUTO, ON, OFF }

/** What the user chose. File name and keys are those of version 1, so an update keeps every setting. */
class Settings(context: Context) {
    private val prefs = file(context)
    private val _stamp = MutableStateFlow(load())
    val stamp: StateFlow<StampConfig> = _stamp

    fun updateStamp(change: (StampConfig) -> StampConfig) {
        val config = change(_stamp.value)
        if (config == _stamp.value) return
        _stamp.value = config
        prefs.edit()
            .putString("position", config.position.name)
            .putString("theme", config.theme.name)
            .putString("dateFormat", config.dateFormat.name)
            .putString("coordinateFormat", config.coordinateFormat.name)
            .putBoolean("showAddress", config.showAddress)
            .putBoolean("showCoordinates", config.showCoordinates)
            .putBoolean("showAltitude", config.showAltitude)
            .putBoolean("showTimestamp", config.showTimestamp)
            .putBoolean("showWeather", config.showWeather)
            .putBoolean("showNote", config.showNote)
            .putBoolean("applyVisualStamp", config.applyVisualStamp)
            .putBoolean("writeExifMetadata", config.writeExifMetadata)
            .putString("mapStyle", config.mapStyle.name)
            .putBoolean("mirrorSelfie", config.mirrorSelfie)
            .apply()
    }

    var hindi: Boolean
        get() = isHindi(prefs)
        set(value) = prefs.edit().putBoolean(KEY_HINDI, value).apply()

    var flash: FlashMode
        get() = enum("flash", FlashMode.AUTO)
        set(value) = prefs.edit().putString("flash", value.name).apply()

    var frontCamera: Boolean
        get() = prefs.getBoolean("frontCamera", false)
        set(value) = prefs.edit().putBoolean("frontCamera", value).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0)
        set(value) = prefs.edit().putLong("lastUpdateCheck", value).apply()

    fun wasAsked(permission: String): Boolean = prefs.getBoolean("asked.$permission", false)

    fun markAsked(permissions: List<String>) {
        val edit = prefs.edit()
        permissions.forEach { edit.putBoolean("asked.$it", true) }
        edit.apply()
    }

    private fun load(): StampConfig {
        val d = StampConfig()
        return StampConfig(
            position = enum("position", d.position),
            theme = enum("theme", d.theme),
            dateFormat = enum("dateFormat", d.dateFormat),
            coordinateFormat = enum("coordinateFormat", d.coordinateFormat),
            showAddress = prefs.getBoolean("showAddress", d.showAddress),
            showCoordinates = prefs.getBoolean("showCoordinates", d.showCoordinates),
            showAltitude = prefs.getBoolean("showAltitude", d.showAltitude),
            showTimestamp = prefs.getBoolean("showTimestamp", d.showTimestamp),
            showWeather = prefs.getBoolean("showWeather", d.showWeather),
            showNote = prefs.getBoolean("showNote", d.showNote),
            applyVisualStamp = prefs.getBoolean("applyVisualStamp", d.applyVisualStamp),
            writeExifMetadata = prefs.getBoolean("writeExifMetadata", d.writeExifMetadata),
            mapStyle = enum<MapStyle>("mapStyle", d.mapStyle),
            mirrorSelfie = prefs.getBoolean("mirrorSelfie", d.mirrorSelfie),
        )
    }

    private inline fun <reified E : Enum<E>> enum(key: String, fallback: E): E {
        val name = prefs.getString(key, null)
        return enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }

    companion object {
        private const val KEY_HINDI = "hindi"

        private fun file(context: Context): SharedPreferences =
            context.getSharedPreferences("gps_stamp_settings", Context.MODE_PRIVATE)

        private fun isHindi(prefs: SharedPreferences) = prefs.getBoolean(KEY_HINDI, true)

        /** The language is needed before an activity has its resources. */
        fun isHindi(context: Context): Boolean = isHindi(file(context))
    }
}
