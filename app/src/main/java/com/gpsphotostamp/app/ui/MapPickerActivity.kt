package com.gpsphotostamp.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.Geo
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.databinding.ActivityMapBinding
import kotlinx.coroutines.Job

/** Lets the user choose a place on the map and returns it. */
class MapPickerActivity : BaseActivity() {
    private lateinit var ui: ActivityMapBinding
    private var search: Job? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = ActivityMapBinding.inflate(layoutInflater)
        setContentView(ui.root)

        val styles = MapStyle.entries
        val names = listOf(R.string.style_street, R.string.style_road, R.string.style_satellite).map(::getString)
        ui.map.style = app.settings.stamp.value.mapStyle
        ui.style.choices(names, styles.indexOf(ui.map.style)) { index ->
            ui.map.style = styles[index]
            app.settings.updateStamp { it.copy(mapStyle = styles[index]) }
        }
        ui.map.onChange = ::describe

        val start = place(state) ?: place(intent.extras) ?: app.location.current()?.position
        if (start != null) ui.map.show(start, state?.getDouble(ZOOM) ?: MapView.STREET_ZOOM)
        describe()

        ui.back.setOnClickListener { finish() }
        ui.zoomIn.setOnClickListener { ui.map.zoomBy(1.0) }
        ui.zoomOut.setOnClickListener { ui.map.zoomBy(-1.0) }
        ui.locate.setOnClickListener {
            val fix = app.location.current()
            if (fix == null) toast(R.string.gps_not_ready) else ui.map.show(fix.position, maxOf(ui.map.zoom, MapView.STREET_ZOOM))
        }
        ui.search.setOnClickListener { search() }
        ui.query.onSearchKey { search() }
        ui.use.setOnClickListener {
            setResult(RESULT_OK, Intent().putExtras(bundleOf(ui.map.center)))
            finish()
        }
    }

    private fun search() {
        val query = ui.query.text.toString().trim()
        if (query.isEmpty() || search?.isActive == true) return
        ui.query.hideKeyboard()
        // Coordinates are understood as well
        val typed = Geo.pair(query)
        if (typed != null) return ui.map.show(typed, MapView.STREET_ZOOM)
        search = searchPlace(query) { ui.map.show(it.position, MapView.STREET_ZOOM) }
    }

    private fun describe() {
        ui.coordinates.text = Geo.decimal(ui.map.center)
        ui.credit.text = ui.map.credit
        ui.map.contentDescription = getString(R.string.map_hint) + ". " + ui.coordinates.text
    }

    override fun onResume() {
        super.onResume()
        app.location.start()
    }

    override fun onPause() {
        app.location.stop()
        super.onPause()
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putAll(bundleOf(ui.map.center))
        state.putDouble(ZOOM, ui.map.zoom)
    }

    companion object {
        private const val LAT = "lat"
        private const val LNG = "lng"
        private const val ZOOM = "zoom"

        fun intent(context: Context, start: LatLng?): Intent =
            Intent(context, MapPickerActivity::class.java).apply { start?.let { putExtras(bundleOf(it)) } }

        /** The chosen place from this activity's result. */
        fun place(data: Bundle?): LatLng? =
            if (data != null && data.containsKey(LAT)) LatLng(data.getDouble(LAT), data.getDouble(LNG)).takeIf { it.isValid } else null

        private fun bundleOf(p: LatLng) = Bundle().apply {
            putDouble(LAT, p.lat)
            putDouble(LNG, p.lng)
        }
    }
}
