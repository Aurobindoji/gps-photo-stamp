package com.gpsphotostamp.app.ui

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.CAMERA
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.OrientationEventListener
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.view.ViewGroup
import com.gpsphotostamp.app.MainActivity
import com.gpsphotostamp.app.Page
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.camera.CameraEngine
import com.gpsphotostamp.app.camera.CameraSpec
import com.gpsphotostamp.app.core.Fix
import com.gpsphotostamp.app.core.Geo
import com.gpsphotostamp.app.core.GpsStatus
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.Weather
import com.gpsphotostamp.app.data.FlashMode
import com.gpsphotostamp.app.data.Keyed
import com.gpsphotostamp.app.data.MiniMap
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.databinding.PageCameraBinding
import com.gpsphotostamp.app.stamp.PhotoSaver
import com.gpsphotostamp.app.stamp.SaveResult
import com.gpsphotostamp.app.stamp.Stamp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The camera with the stamp on top, exactly as it will be saved. */
class CameraPage(private val host: MainActivity, parent: ViewGroup, state: Bundle?) :
    Page, CameraEngine.Listener, SurfaceHolder.Callback {

    private val app = host.app
    private val ui = PageCameraBinding.inflate(host.layoutInflater, parent, false)
    override val view: View get() = ui.root

    private val engine = CameraEngine(host, this)
    private var spec: CameraSpec? = null
    private var surface: Surface? = null
    private var visible = false
    private var asked = false
    private var cameraOpen = false
    private var capturing = false
    private var savingCount = 0
    private var failures = 0
    private var deviceTurn = 0
    private var ticking: Job? = null
    private var retry: Job? = null
    private var own = OwnValues.restore(state)
    private var dialog: OwnValuesDialog? = null

    // Each value belongs to a place and is never shown for another one
    private val addresses = Keyed<LatLng, String>(
        host.scope,
        same = { a, b -> Geo.distance(a, b) < 25 },
        near = { a, b -> Geo.distance(a, b) < 80 },
        onChange = ::refresh,
        fetch = { app.places.address(it) },
    )
    private val maps = Keyed<Pair<LatLng, MapStyle>, MiniMap>(
        host.scope,
        same = { a, b -> a.second == b.second && Geo.distance(a.first, b.first) < 5 },
        near = { a, b -> a.second == b.second && Geo.distance(a.first, b.first) < 40 },
        onChange = ::refresh,
        fetch = { app.miniMaps.load(it.first, it.second) },
    )

    /** The weather of the photo's own time; no time means now. */
    private val weather = Keyed<Pair<LatLng, Long?>, Weather>(
        host.scope,
        refreshMs = 15 * MINUTE,
        expireMs = 60 * MINUTE,
        same = { a, b -> a.second == b.second && Geo.distance(a.first, b.first) < 1_000 },
        onChange = ::refresh,
        fetch = { app.weather.at(it.first, it.second ?: System.currentTimeMillis()) },
    )

    private val tilt = object : OrientationEventListener(host) {
        override fun onOrientationChanged(reading: Int) {
            if (reading == ORIENTATION_UNKNOWN) return           // lying flat: keep the last position
            val turn = CameraSpec.quarterTurn(reading, deviceTurn)
            if (turn == deviceTurn) return
            deviceTurn = turn
            fitToDisplay()
        }
    }

    init {
        ui.preview.holder.addCallback(this)
        ui.shutter.setOnClickListener { shoot() }
        ui.flip.setOnClickListener { switchCamera() }
        ui.flash.setOnClickListener { nextFlash() }
        ui.edit.setOnClickListener { editOwnValues() }
        ui.stamp.setOnClickListener { editOwnValues() }
        ui.gps.setOnClickListener { gpsTapped() }
    }

    // ---- lifecycle ----

    override fun onShow() {
        visible = true
        failures = 0
        app.location.start()
        if (tilt.canDetectOrientation()) tilt.enable()
        startCamera()
        ticking = host.scope.launch {
            launch { app.location.fix.collect { refresh() } }
            while (true) {
                refresh()
                delay(1_000 - System.currentTimeMillis() % 1_000)
            }
        }
    }

    override fun onHide() {
        visible = false
        cameraOpen = false
        retry?.cancel()
        ticking?.cancel()
        tilt.disable()
        engine.close()
        app.location.stop()
        listOf(addresses, maps, weather).forEach { it.stop() }
        updateButtons()
    }

    override fun onSave(state: Bundle) = own.save(state)

    override fun onDestroy() {
        dialog?.dismiss()
        engine.release()
    }

    // ---- camera ----

    private fun startCamera() {
        when {
            host.granted(CAMERA) -> {
                if (failures == 0) notice(null)
                ui.preview.visibility = View.VISIBLE
                engine.choose(app.settings.frontCamera)
            }
            // Once per start by itself, also because the user may have allowed it "only this time"
            !asked -> {
                asked = true
                host.askForCamera(byUser = false)
            }
            else -> notice(R.string.camera_permission_needed, R.string.allow) { host.askForCamera(byUser = true) }
        }
    }

    override fun onCameraChosen(spec: CameraSpec) {
        if (!visible) return
        this.spec = spec
        fitToDisplay()
        ui.preview.holder.setFixedSize(spec.preview.width, spec.preview.height)
        openIfReady()
        updateButtons()
    }

    private fun openIfReady() {
        val spec = spec ?: return
        val surface = surface ?: return
        val size = ui.preview.holder.surfaceFrame
        // The surface follows the wish for a new size a little later; surfaceChanged() then calls again
        if (visible && size.width() == spec.preview.width && size.height() == spec.preview.height) {
            engine.open(spec, surface, app.settings.flash)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surface = holder.surface
        openIfReady()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surface = null
        cameraOpen = false
        engine.closeAndWait()
    }

    override fun onCameraReady(spec: CameraSpec) {
        if (!visible || spec != this.spec) return
        cameraOpen = true
        failures = 0
        notice(null)
        updateButtons()
    }

    /**
     * Another app took the camera, or Android's camera service stopped. Both pass, so this goes on
     * trying while the page is open; after a few failures it also says so.
     */
    override fun onCameraFailed() {
        cameraOpen = false
        updateButtons()
        if (!visible || !host.granted(CAMERA)) return
        failures++
        if (failures >= SILENT_RETRIES) notice(R.string.camera_unavailable, R.string.try_again) { startCamera() }
        // After a crash of the camera service the surface still counts as connected to it, and no new
        // connection is possible. Hiding the view for a moment gives it a fresh surface.
        ui.preview.visibility = View.INVISIBLE
        retry?.cancel()
        retry = host.scope.launch {
            delay((600L * failures).coerceAtMost(3_000))
            startCamera()
        }
    }

    override fun onNoCamera() {
        if (!visible) return
        // The list of cameras is also empty while the camera service restarts
        val exists = host.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        if (exists) onCameraFailed() else notice(R.string.no_camera)
    }

    private fun switchCamera() {
        val front = !(spec?.front ?: app.settings.frontCamera)
        app.settings.frontCamera = front
        cameraOpen = false
        updateButtons()
        engine.close()
        engine.choose(front)
    }

    private fun nextFlash() {
        val modes = FlashMode.entries
        val next = modes[(app.settings.flash.ordinal + 1) % modes.size]
        app.settings.flash = next
        engine.setFlash(next)
        updateButtons()
    }

    /** Gives the preview the photo's shape and turns the stamp the way it will be on the photo. */
    private fun fitToDisplay() {
        val rotation = if (Build.VERSION.SDK_INT >= 30) {
            host.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            host.windowManager.defaultDisplay.rotation
        }
        val displayTurn = rotation * 90                          // ROTATION_0 to ROTATION_270 are 0 to 3
        ui.stamp.quarterTurn = (deviceTurn + displayTurn) % 360
        spec?.let {
            val upright = (it.sensorOrientation - displayTurn) % 180 != 0
            val (long, short) = it.preview.width.toFloat() to it.preview.height.toFloat()
            ui.viewfinder.ratio = if (upright) short / long else long / short
        }
    }

    // ---- taking photos ----

    /** Without the camera permission there is nothing to take, and the volume buttons keep their own job. */
    val isRunning get() = visible && host.granted(CAMERA)

    /** Does nothing while the camera is not ready for the next photo. */
    fun shoot() {
        val camera = spec ?: return
        if (!cameraOpen || capturing || savingCount >= MAX_SAVING || !host.canSave()) return
        val stamp = stampNow(forPhoto = true)
        val mirror = camera.front && stamp.config.mirrorSelfie
        capturing = true
        updateButtons()
        ui.blink.alpha = 0.7f
        ui.blink.animate().alpha(0f).setDuration(180).start()
        engine.capture(deviceTurn) { shot ->
            capturing = false
            if (shot != null) save(shot, stamp, mirror) else if (visible) host.toast(R.string.capture_failed)
            updateButtons()
        }
    }

    /** Goes on in the background, also when the user leaves the app, while the next photo can be taken. */
    private fun save(shot: PhotoSource.Shot, stamp: Stamp, mirror: Boolean) {
        savingCount++
        app.scope.launch {
            val result = app.saver.save(shot, stamp, PhotoSaver.CAMERA_PREFIX, mirror)
            savingCount--
            updateButtons()
            host.toast(
                when (result) {
                    is SaveResult.Saved -> if (stamp.info.position != null) R.string.saved else R.string.saved_without_gps
                    SaveResult.StorageFull -> R.string.storage_full
                    SaveResult.Failed -> R.string.save_failed
                },
            )
        }
    }

    // ---- stamp ----

    /** For a photo only the map of the exact place will do; the saver fetches it if it is not here yet. */
    private fun stampNow(forPhoto: Boolean): Stamp {
        val config = app.settings.stamp.value
        val fix = app.location.current()
        val chosen = own.place
        val position = chosen?.position ?: fix?.position
        return Stamp(
            PhotoInfo(
                position = position,
                altitudeMeters = if (chosen != null) chosen.altitude else fix?.altitudeMeters,
                accuracyMeters = if (chosen != null) null else fix?.accuracyMeters,
                positionMethod = if (chosen != null) PlaceForm.MANUAL else fix?.let { PlaceForm.methodOf(it.provider) },
                address = when {
                    position == null -> ""
                    chosen != null && chosen.address.isNotEmpty() -> chosen.address
                    else -> addresses.getNear(position) ?: app.places.withoutAddress(position)
                },
                timeMillis = own.timeMillis ?: System.currentTimeMillis(),
                note = own.note,
                weather = position?.let { weather.get(it to own.timeMillis) } ?: Weather.NONE,
            ),
            config,
            position?.let { (it to config.mapStyle).let { key -> if (forPhoto) maps.get(key) else maps.getNear(key) } },
        )
    }

    private fun refresh() {
        if (!visible) return
        fitToDisplay()
        val stamp = stampNow(forPhoto = false)
        ui.stamp.show(stamp)
        stamp.info.position?.let { p ->
            if (stamp.config.applyVisualStamp) maps.want(p to stamp.config.mapStyle)
            if (stamp.config.showWeather) weather.want(p to own.timeMillis)
            if (own.place?.address.isNullOrEmpty()) addresses.want(p)
        }
        showGps(app.location.status(), app.location.current())
    }

    private fun showGps(status: GpsStatus, fix: Fix?) {
        val chosen = own.place != null
        val metres = fix?.accuracyMeters?.roundToInt() ?: 0
        val text = when {
            chosen -> host.getString(R.string.gps_custom)
            status == GpsStatus.NO_PERMISSION -> host.getString(R.string.gps_permission)
            status == GpsStatus.OFF -> host.getString(R.string.gps_off)
            status == GpsStatus.SEARCHING -> host.getString(R.string.gps_searching)
            status == GpsStatus.WEAK -> host.getString(R.string.gps_weak, metres)
            else -> host.getString(R.string.gps_locked, metres)
        }
        val color = when {
            chosen -> R.color.orange
            status == GpsStatus.LOCKED -> R.color.ok
            else -> R.color.yellow
        }
        if (ui.gps.text.toString() != text) ui.gps.text = text
        ui.gps.setTextColor(host.getColor(color))
    }

    private fun gpsTapped() {
        when {
            own.place != null -> editOwnValues()
            app.location.status() == GpsStatus.OFF -> host.openLocationSettings()
            // Also when only the approximate position is allowed, which can be 2 km off
            !host.granted(ACCESS_FINE_LOCATION) -> host.askForLocation()
            else -> editOwnValues()
        }
    }

    // ---- own place, time and note ----

    private fun editOwnValues() {
        if (dialog?.isShowing == true) return
        dialog = OwnValuesDialog(host, own) {
            own = it
            refresh()
        }
    }

    fun placePicked(p: LatLng) {
        // The dialog is gone if Android had to restart the app while the map was open
        editOwnValues()
        dialog?.placePicked(p)
    }

    // ---- buttons and messages ----

    private fun updateButtons() {
        ui.shutter.isEnabled = cameraOpen && !capturing && savingCount < MAX_SAVING
        ui.saving.shown = savingCount > 0
        ui.flash.shown = spec?.hasFlash == true && host.granted(CAMERA)
        val (icon, text) = when (app.settings.flash) {
            FlashMode.AUTO -> R.drawable.ic_flash_auto to R.string.flash_auto
            FlashMode.ON -> R.drawable.ic_flash_on to R.string.flash_on
            FlashMode.OFF -> R.drawable.ic_flash_off to R.string.flash_off
        }
        ui.flash.setImageResource(icon)
        ui.flash.contentDescription = host.getString(text)
    }

    private fun notice(text: Int?, button: Int? = null, action: () -> Unit = {}) {
        ui.notice.shown = text != null
        if (text != null) ui.noticeText.setText(text)
        ui.noticeButton.shown = button != null
        if (button != null) ui.noticeButton.setText(button)
        ui.noticeButton.setOnClickListener { action() }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val SILENT_RETRIES = 3
        const val MAX_SAVING = 3          // photos waiting to be written; each takes several megabytes
    }
}
