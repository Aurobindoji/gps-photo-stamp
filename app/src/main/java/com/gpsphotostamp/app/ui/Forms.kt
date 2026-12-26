package com.gpsphotostamp.app.ui

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.Geo
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.data.Place
import com.gpsphotostamp.app.databinding.ViewPlaceFormBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

var View.shown: Boolean
    get() = visibility == View.VISIBLE
    set(value) {
        visibility = if (value) View.VISIBLE else View.GONE
    }

/** Changes the text without being taken for the user's typing. */
fun EditText.put(value: String) {
    if (text.toString() == value) return
    setTag(R.id.changed_by_app, true)
    setText(value)
    setTag(R.id.changed_by_app, null)
}

/** Runs [action] when the user changes the text; its argument tells whether something was pasted. */
fun EditText.onUserEdit(action: (pasted: Boolean) -> Unit) = addTextChangedListener(
    object : TextWatcher {
        private var added = 0
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            added = count - before
        }
        override fun afterTextChanged(s: Editable?) {
            if (getTag(R.id.changed_by_app) == null) action(added > 3)
        }
    },
)

/** Shows the number keys, yet accepts anything pasted, such as both coordinates at once. */
fun EditText.useNumberKeys() =
    setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or InputType.TYPE_NUMBER_FLAG_DECIMAL)

fun EditText.onSearchKey(action: () -> Unit) = setOnEditorActionListener { _, _, event: KeyEvent? ->
    if (event == null || event.action == KeyEvent.ACTION_DOWN) action()
    true
}

fun View.hideKeyboard() {
    val manager = context.getSystemService(InputMethodManager::class.java)
    manager.hideSoftInputFromWindow(windowToken, 0)
}

/** Fills a row of choices of which one is always selected. */
fun RadioGroup.choices(labels: List<CharSequence>, selected: Int, onSelect: (Int) -> Unit) {
    setOnCheckedChangeListener(null)
    removeAllViews()
    val vertical = orientation == LinearLayout.VERTICAL
    val wide = vertical || layoutParams.width == ViewGroup.LayoutParams.MATCH_PARENT
    labels.forEachIndexed { index, label ->
        val button = LayoutInflater.from(context).inflate(R.layout.item_segment, this, false) as RadioButton
        button.id = View.generateViewId()
        button.text = label
        val params = button.layoutParams as RadioGroup.LayoutParams
        if (vertical) params.width = ViewGroup.LayoutParams.MATCH_PARENT
        else if (wide) {
            params.width = 0
            params.weight = 1f
        }
        addView(button, params)
        button.isChecked = index == selected
    }
    setOnCheckedChangeListener { group, id -> group.findViewById<View>(id)?.let { onSelect(group.indexOfChild(it)) } }
}

/** Android's own date picker. The day is meant in [zone], where the photo was taken. */
fun Activity.pickDate(millis: Long, zone: TimeZone, done: (Long) -> Unit) {
    val c = Calendar.getInstance(zone).apply { timeInMillis = millis }
    DatePickerDialog(
        this,
        { _, year, month, day ->
            c.set(year, month, day)
            done(c.timeInMillis)
        },
        c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH),
    ).show()
}

fun Activity.pickTime(millis: Long, zone: TimeZone, done: (Long) -> Unit) {
    val c = Calendar.getInstance(zone).apply { timeInMillis = millis }
    TimePickerDialog(
        this,
        { _, hour, minute ->
            c.set(Calendar.HOUR_OF_DAY, hour)
            c.set(Calendar.MINUTE, minute)
            done(c.timeInMillis)
        },
        c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), DateFormat.is24HourFormat(this),
    ).show()
}

/** Looks a place up by name; with several results the user chooses. */
fun BaseActivity.searchPlace(query: String, found: (Place) -> Unit): Job = scope.launch {
    if (!app.places.available) return@launch toast(R.string.no_geocoder)
    val places = app.places.search(query)
    when (places.size) {
        0 -> toast(R.string.place_not_found)
        1 -> found(places[0])
        else -> AlertDialog.Builder(this@searchPlace)
            .setTitle(R.string.choose_place)
            .setItems(places.map { it.address }.toTypedArray()) { _, index -> found(places[index]) }
            .show()
    }
}

/** Position, altitude and address, with every way to fill them in. For the editor and the camera. */
class PlaceForm(
    private val host: BaseActivity,
    private val ui: ViewPlaceFormBinding,
    private val openMap: (LatLng?) -> Unit,
    private val onChange: () -> Unit,
) {
    private var lookup: Job? = null
    private var search: Job? = null

    /** The user typed the address, so it must not be replaced when a digit of the position changes. */
    var ownAddress = false
        private set

    /** How the position was found, for the EXIF data. Everything set here is the user's choice, also "current GPS". */
    var method: String? = null
        private set

    val position: LatLng?
        get() {
            val lat = Geo.number(ui.latitude.text.toString()) ?: return null
            val lng = Geo.number(ui.longitude.text.toString()) ?: return null
            return LatLng(lat, lng).takeIf { it.isValid }
        }

    /** Either no position at all or a complete, valid one. */
    val isValid: Boolean get() = position != null || (ui.latitude.text.isBlank() && ui.longitude.text.isBlank())
    val altitude: Double? get() = Geo.number(ui.altitude.text.toString())
    val address: String get() = ui.address.text.toString().trim()

    init {
        listOf(ui.latitude, ui.longitude, ui.altitude).forEach { it.useNumberKeys() }
        for (field in listOf(ui.latitude, ui.longitude)) field.onUserEdit { pasted -> positionEdited(field, pasted) }
        ui.altitude.onUserEdit { onChange() }
        ui.address.onUserEdit {
            lookup?.cancel()
            ownAddress = address.isNotEmpty()
            onChange()
        }
        ui.useGps.setOnClickListener {
            val fix = host.app.location.current()
            if (fix == null) host.toast(R.string.gps_not_ready) else moveTo(fix.position, fix.altitudeMeters, null, MANUAL)
        }
        ui.pickOnMap.setOnClickListener { openMap(position) }
        ui.search.setOnClickListener { search() }
        ui.query.onSearchKey { search() }
    }

    fun set(position: LatLng?, altitude: Double?, address: String, method: String?, ownAddress: Boolean = false) {
        lookup?.cancel()
        ui.latitude.put(position?.let { number(it.lat) }.orEmpty())
        ui.longitude.put(position?.let { number(it.lng) }.orEmpty())
        ui.altitude.put(altitude?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
        ui.address.put(address)
        this.method = method
        this.ownAddress = ownAddress
        if (position != null && address.isEmpty()) findAddress(position, 0)
    }

    /** For a place the user picked: everything about the old place goes. */
    fun moveTo(position: LatLng, altitude: Double?, address: String?, method: String) {
        set(position, altitude, address.orEmpty(), method)
        onChange()
    }

    private fun positionEdited(field: EditText, pasted: Boolean) {
        val pair = if (pasted) Geo.pair(field.text.toString()) else null
        if (pair != null) {
            ui.latitude.put(number(pair.lat))
            ui.longitude.put(number(pair.lng))
        }
        method = MANUAL
        lookup?.cancel()
        val p = position
        if (!ownAddress) {
            ui.address.put("")                    // it belonged to the place before
            if (p != null) findAddress(p, TYPING_PAUSE_MS)
        }
        onChange()
    }

    private fun findAddress(p: LatLng, waitMs: Long) {
        lookup = host.scope.launch {
            delay(waitMs)
            val text = host.app.places.address(p) ?: host.app.places.withoutAddress(p)
            ui.address.put(text)
            onChange()
        }
    }

    private fun search() {
        val query = ui.query.text.toString().trim()
        if (query.isEmpty() || search?.isActive == true) return
        ui.query.hideKeyboard()
        search = host.searchPlace(query) { moveTo(it.position, null, it.address, MANUAL) }
    }

    /** Seven decimals, as in EXIF data, so that an unchanged position stays exactly as it was. */
    private fun number(value: Double) = String.format(Locale.US, "%.7f", value).trimEnd('0').trimEnd('.')

    companion object {
        const val MANUAL = "MANUAL"
        private const val TYPING_PAUSE_MS = 900L

        /** The names the EXIF standard knows. */
        fun methodOf(provider: String): String = if (provider == "network") "NETWORK" else "GPS"
    }
}
