package com.gpsphotostamp.app.ui

import android.app.AlertDialog
import android.os.Bundle
import com.gpsphotostamp.app.MainActivity
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.databinding.DialogOwnValuesBinding
import java.util.TimeZone

/** A place the user chose for the camera instead of the GPS position. */
data class ChosenPlace(val position: LatLng, val altitude: Double?, val address: String, val ownAddress: Boolean)

/** What the user set for the camera. Each part stands alone: a note, for example, never stops GPS or the clock. */
data class OwnValues(val place: ChosenPlace? = null, val timeMillis: Long? = null, val note: String = "") {

    fun save(state: Bundle) {
        state.putString(NOTE, note)
        timeMillis?.let { state.putLong(TIME, it) }
        place?.let {
            state.putDouble(LAT, it.position.lat)
            state.putDouble(LNG, it.position.lng)
            it.altitude?.let { m -> state.putDouble(ALTITUDE, m) }
            state.putString(ADDRESS, it.address)
            state.putBoolean(OWN, it.ownAddress)
        }
    }

    companion object {
        private const val NOTE = "camera.note"
        private const val TIME = "camera.time"
        private const val LAT = "camera.lat"
        private const val LNG = "camera.lng"
        private const val ALTITUDE = "camera.altitude"
        private const val ADDRESS = "camera.address"
        private const val OWN = "camera.ownAddress"

        fun restore(state: Bundle?): OwnValues {
            if (state == null) return OwnValues()
            return OwnValues(
                place = if (state.containsKey(LAT)) {
                    ChosenPlace(
                        LatLng(state.getDouble(LAT), state.getDouble(LNG)),
                        if (state.containsKey(ALTITUDE)) state.getDouble(ALTITUDE) else null,
                        state.getString(ADDRESS).orEmpty(),
                        state.getBoolean(OWN),
                    )
                } else {
                    null
                },
                timeMillis = if (state.containsKey(TIME)) state.getLong(TIME) else null,
                note = state.getString(NOTE).orEmpty(),
            )
        }
    }
}

/** Asks for note, place and time for the next photos. */
class OwnValuesDialog(private val host: MainActivity, start: OwnValues, private val done: (OwnValues) -> Unit) {
    private val ui = DialogOwnValuesBinding.inflate(host.layoutInflater)
    private val zone = TimeZone.getDefault()
    private var time = start.timeMillis ?: System.currentTimeMillis()
    private val form = PlaceForm(host, ui.place, { host.pickOnMap(it, forCamera = true) }, onChange = {})
    private val dialog: AlertDialog

    init {
        ui.note.put(start.note)
        start.place?.let { form.set(it.position, it.altitude, it.address, PlaceForm.MANUAL, it.ownAddress) }
        ui.customPlace.isChecked = start.place != null
        ui.customTime.isChecked = start.timeMillis != null
        ui.customPlace.setOnCheckedChangeListener { _, on ->
            // Start from where the phone is, which is usually nearer than nothing
            if (on && form.position == null) {
                host.app.location.current()?.let { form.moveTo(it.position, it.altitudeMeters, null, PlaceForm.MANUAL) }
            }
            refresh()
        }
        ui.customTime.setOnCheckedChangeListener { _, _ -> refresh() }
        ui.pickDate.setOnClickListener { host.pickDate(time, zone, ::setTime) }
        ui.pickTime.setOnClickListener { host.pickTime(time, zone, ::setTime) }
        refresh()

        dialog = AlertDialog.Builder(host)
            .setTitle(R.string.own_title)
            .setView(ui.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.apply, null)
            .create()
        dialog.show()
        // Set here, because the normal listener closes the dialog even when the input is wrong
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { apply() }
    }

    val isShowing: Boolean get() = dialog.isShowing

    fun placePicked(p: LatLng) = form.moveTo(p, null, null, PlaceForm.MANUAL)

    fun dismiss() = dialog.dismiss()

    private fun setTime(millis: Long) {
        time = millis
        refresh()
    }

    private fun refresh() {
        ui.place.root.shown = ui.customPlace.isChecked
        ui.placeOff.shown = !ui.customPlace.isChecked
        ui.timeForm.shown = ui.customTime.isChecked
        ui.timeOff.shown = !ui.customTime.isChecked
        ui.time.text = StampText.time(time, "dd MMM yyyy, hh:mm a", zone)
    }

    private fun apply() {
        val position = form.position
        if (ui.customPlace.isChecked && position == null) return host.toast(R.string.invalid_coordinates)
        ui.root.hideKeyboard()
        done(
            OwnValues(
                place = if (ui.customPlace.isChecked && position != null) {
                    ChosenPlace(position, form.altitude, form.address, form.ownAddress)
                } else {
                    null
                },
                timeMillis = if (ui.customTime.isChecked) time else null,
                note = ui.note.text.toString().trim(),
            ),
        )
        dialog.dismiss()
    }
}
