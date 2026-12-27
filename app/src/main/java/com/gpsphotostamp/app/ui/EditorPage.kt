package com.gpsphotostamp.app.ui

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.gpsphotostamp.app.MainActivity
import com.gpsphotostamp.app.Page
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.Geo
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.core.Weather
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.Keyed
import com.gpsphotostamp.app.data.MiniMap
import com.gpsphotostamp.app.data.PhotoDecoder
import com.gpsphotostamp.app.data.PhotoDetails
import com.gpsphotostamp.app.data.PhotoReader
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.databinding.PageEditorBinding
import com.gpsphotostamp.app.stamp.PhotoSaver
import com.gpsphotostamp.app.stamp.SaveResult
import com.gpsphotostamp.app.stamp.Stamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** Puts place, time and weather on a photo from the gallery. */
class EditorPage(private val host: MainActivity, parent: ViewGroup, state: Bundle?) : Page {
    private val app = host.app
    private val ui = PageEditorBinding.inflate(host.layoutInflater, parent, false)
    override val view: View get() = ui.root

    private val form = PlaceForm(host, ui.place, { host.pickOnMap(it, forCamera = false) }, ::placeOrTimeChanged)
    private var file: File? = null
    private var hadPosition = false
    private var hadTime = false
    private var timeMillis = System.currentTimeMillis()
    private var utcOffset: Int? = null
    private var ownWeather = false          // typed by the user, so it is not replaced
    private var saving = false
    private var importing: Job? = null
    private var weatherJob: Job? = null

    private val maps = Keyed<Pair<LatLng, MapStyle>, MiniMap>(
        host.scope,
        onChange = ::refresh,
        fetch = {
            delay(TYPING_PAUSE_MS)          // not for every digit typed
            app.miniMaps.load(it.first, it.second)
        },
    )

    private val weatherFields: List<EditText> get() = listOf(ui.wind, ui.pressure, ui.humidity, ui.temperature)

    init {
        ui.importPhoto.setOnClickListener { host.pickPhoto() }
        ui.note.onUserEdit { refresh() }
        weatherFields.forEach { field ->
            field.useNumberKeys()
            field.onUserEdit {
                weatherJob?.cancel()
                ownWeather = true
                refresh()
            }
        }
        ui.fetchWeather.setOnClickListener { fetchWeather(asked = true) }
        ui.pickDate.setOnClickListener { host.pickDate(timeMillis, zone, ::setTime) }
        ui.pickTime.setOnClickListener { host.pickTime(timeMillis, zone, ::setTime) }
        ui.now.setOnClickListener {
            utcOffset = null
            setTime(System.currentTimeMillis())
        }
        ui.save.setOnClickListener { save() }
        state?.let(::restore)
        host.scope.launch { app.settings.stamp.collect { refresh() } }
    }

    private val zone get() = StampText.zone(info())

    override fun onShow() = app.location.start()          // for the "current GPS" button
    override fun onHide() = app.location.stop()

    // ---- choosing a photo ----

    fun import(uri: Uri) {
        if (saving) return
        importing?.cancel()                                // a second choice replaces one still loading
        importing = host.scope.launch {
            ui.empty.shown = false
            ui.form.shown = false
            ui.save.shown = false
            ui.loading.shown = true
            try {
                val copy = app.importer.copy(uri)
                val details = withContext(Dispatchers.IO) { PhotoReader.details(PhotoSource.Image(copy).exif()) }
                show(copy, details)
            } catch (e: IOException) {
                AppLog.w("Editor", "Photo not opened", e)
                host.toast(R.string.photo_unreadable)
                file = null
            }
            ui.loading.shown = false
            ui.empty.shown = file == null
        }
    }

    /** Fills the whole form anew: nothing of the photo before may stay behind. */
    private suspend fun show(copy: File, details: PhotoDetails) {
        val picture = preview(copy)
        val info = details.info
        file = copy
        hadPosition = details.hasPosition
        hadTime = details.hasTime
        timeMillis = info.timeMillis
        utcOffset = info.utcOffsetMinutes
        ui.note.put(info.note)
        clearWeather()
        // An address found in the photo was put there on purpose
        form.set(info.position, info.altitudeMeters, info.address, info.positionMethod, ownAddress = info.address.isNotEmpty())
        ui.photo.photo = picture
        ui.form.shown = true
        ui.save.shown = true
        ui.scroll.scrollTo(0, 0)
        placeOrTimeChanged()
    }

    private suspend fun preview(copy: File) = withContext(Dispatchers.IO) {
        PhotoDecoder.upright(PhotoSource.Image(copy), PREVIEW_PIXELS)
    }

    // ---- the form ----

    fun placePicked(p: LatLng) = form.moveTo(p, null, null, PlaceForm.MANUAL)

    private fun setTime(millis: Long) {
        timeMillis = millis
        placeOrTimeChanged()
    }

    private fun placeOrTimeChanged() {
        if (file == null) return
        if (!ownWeather) {
            clearWeather()                                 // it was the weather of another place or hour
            fetchWeather(asked = false)
        }
        refresh()
    }

    private fun fetchWeather(asked: Boolean) {
        weatherJob?.cancel()
        val place = form.position
        if (place == null) {
            if (asked) host.toast(R.string.invalid_coordinates)
            return
        }
        if (!asked && !app.settings.stamp.value.showWeather) return
        val time = timeMillis
        weatherJob = host.scope.launch {
            if (asked) ui.fetchWeather.isEnabled = false else delay(TYPING_PAUSE_MS)
            try {
                val found = app.weather.at(place, time)
                if (found != null) {
                    ownWeather = false
                    fill(found)
                    refresh()
                } else if (asked) {
                    host.toast(R.string.weather_failed)
                }
            } finally {
                ui.fetchWeather.isEnabled = true
            }
        }
    }

    private fun clearWeather() {
        weatherJob?.cancel()
        ownWeather = false
        weatherFields.forEach { it.put("") }
    }

    private fun fill(w: Weather) {
        fun whole(value: Double?) = value?.let { String.format(Locale.US, "%.0f", it) }.orEmpty()
        ui.wind.put(whole(w.windKmh))
        ui.pressure.put(whole(w.pressureHpa))
        ui.humidity.put(w.humidityPercent?.toString().orEmpty())
        ui.temperature.put(whole(w.temperatureC))
    }

    private fun weather(): Weather {
        fun number(field: EditText, range: ClosedRange<Double>) = Geo.number(field.text.toString())?.takeIf { it in range }
        return Weather(
            windKmh = number(ui.wind, 0.0..500.0),
            pressureHpa = number(ui.pressure, 300.0..1100.0),
            humidityPercent = number(ui.humidity, 0.0..100.0)?.roundToInt(),
            temperatureC = number(ui.temperature, -90.0..70.0),
        )
    }

    private fun info() = PhotoInfo(
        position = form.position,
        altitudeMeters = form.altitude,
        positionMethod = form.method,
        address = form.address,
        timeMillis = timeMillis,
        utcOffsetMinutes = utcOffset,
        note = ui.note.text.toString().trim(),
        weather = weather(),
    )

    private fun stamp(): Stamp {
        val config = app.settings.stamp.value
        val info = info()
        return Stamp(info, config, info.position?.let { maps.get(it to config.mapStyle) })
    }

    private fun refresh() {
        if (file == null) return
        val stamp = stamp()
        ui.photo.show(stamp)
        stamp.info.position?.let { if (stamp.config.applyVisualStamp) maps.want(it to stamp.config.mapStyle) }
        ui.time.text = StampText.time(timeMillis, "dd MMM yyyy, hh:mm:ss a", StampText.zone(stamp.info))

        val position = when {
            hadPosition -> R.string.exif_gps_found
            app.importer.seesPosition -> R.string.exif_gps_missing
            else -> R.string.exif_gps_hidden
        }
        ui.exifStatus.text = listOfNotNull(position, R.string.exif_time_missing.takeUnless { hadTime })
            .joinToString("\n") { host.getString(it) }
        ui.exifStatus.setTextColor(host.getColor(if (hadPosition) R.color.ok else R.color.orange))
        val hidden = position == R.string.exif_gps_hidden
        ui.exifStatus.setOnClickListener(if (hidden) View.OnClickListener { host.explainPhotoPermission() } else null)
        ui.exifStatus.isClickable = hidden
    }

    // ---- saving ----

    private fun save() {
        val source = file ?: return
        if (!form.isValid) return host.toast(R.string.invalid_coordinates)
        if (!host.canSave()) return
        ui.save.hideKeyboard()
        val stamp = stamp()
        showSaving(true)
        // Not in this screen's scope: leaving it must not stop a photo half-way
        app.scope.launch {
            val result = app.saver.save(PhotoSource.Image(source), stamp, PhotoSaver.EDIT_PREFIX)
            showSaving(false)
            host.toast(
                when (result) {
                    is SaveResult.Saved -> R.string.saved
                    SaveResult.StorageFull -> R.string.storage_full
                    SaveResult.Failed -> R.string.save_failed
                },
            )
        }
    }

    private fun showSaving(on: Boolean) {
        saving = on
        ui.save.isEnabled = !on
        ui.importPhoto.isEnabled = !on                    // a new photo would replace the file being read
        ui.save.setText(if (on) R.string.saving else R.string.save_photo)
    }

    // ---- surviving a restart of the screen or the app ----

    override fun onSave(state: Bundle) {
        val path = file?.path ?: return
        state.putBundle(
            STATE,
            Bundle().apply {
                putString("file", path)
                putBoolean("hadPosition", hadPosition)
                putBoolean("hadTime", hadTime)
                putLong("time", timeMillis)
                utcOffset?.let { putInt("offset", it) }
                putString("note", ui.note.text.toString())
                form.position?.let {
                    putDouble("lat", it.lat)
                    putDouble("lng", it.lng)
                }
                form.altitude?.let { putDouble("altitude", it) }
                putString("address", form.address)
                putString("method", form.method)
                putBoolean("ownAddress", form.ownAddress)
                putStringArray("weather", weatherFields.map { it.text.toString() }.toTypedArray())
                putBoolean("ownWeather", ownWeather)
            },
        )
    }

    private fun restore(all: Bundle) {
        val s = all.getBundle(STATE) ?: return
        val copy = File(s.getString("file").orEmpty()).takeIf { it.exists() } ?: return
        hadPosition = s.getBoolean("hadPosition")
        hadTime = s.getBoolean("hadTime")
        timeMillis = s.getLong("time")
        utcOffset = if (s.containsKey("offset")) s.getInt("offset") else null
        ui.note.put(s.getString("note").orEmpty())
        form.set(
            position = if (s.containsKey("lat")) LatLng(s.getDouble("lat"), s.getDouble("lng")) else null,
            altitude = if (s.containsKey("altitude")) s.getDouble("altitude") else null,
            address = s.getString("address").orEmpty(),
            method = s.getString("method"),
            ownAddress = s.getBoolean("ownAddress"),
        )
        s.getStringArray("weather")?.let { texts -> weatherFields.zip(texts).forEach { (field, text) -> field.put(text) } }
        ownWeather = s.getBoolean("ownWeather")
        file = copy
        ui.empty.shown = false
        ui.form.shown = true
        ui.save.shown = true
        importing = host.scope.launch {
            try {
                ui.photo.photo = preview(copy)
            } catch (_: IOException) {
                host.toast(R.string.photo_unreadable)
            }
        }
        refresh()
    }

    companion object {
        const val STATE = "editor"
        private const val PREVIEW_PIXELS = 2_500_000L
        private const val TYPING_PAUSE_MS = 700L
    }
}
