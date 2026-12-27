package com.gpsphotostamp.app

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.SavedPhoto
import com.gpsphotostamp.app.data.UpdateState
import com.gpsphotostamp.app.databinding.ActivityMainBinding
import com.gpsphotostamp.app.ui.BaseActivity
import com.gpsphotostamp.app.ui.CameraPage
import com.gpsphotostamp.app.ui.EditorPage
import com.gpsphotostamp.app.ui.GalleryPage
import com.gpsphotostamp.app.ui.MapPickerActivity
import com.gpsphotostamp.app.ui.PhotoActivity
import com.gpsphotostamp.app.ui.SettingsActivity
import com.gpsphotostamp.app.ui.shown
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One of the three tabs. It is created when it is first opened and then kept, with everything typed into it. */
interface Page {
    val view: View

    /** Visible and usable from now on. */
    fun onShow()
    fun onHide()
    fun onSave(state: Bundle) = Unit
    fun onDestroy() = Unit
}

class MainActivity : BaseActivity() {
    private lateinit var ui: ActivityMainBinding
    private val pages = arrayOfNulls<Page>(3)
    private var restored: Bundle? = null
    private var current = CAMERA_TAB
    private var active = false
    private var waiting = false                  // for an answer that comes before the pages may start
    private var askedAt = 0L
    private var askedByUser = false

    private val camera get() = page(CAMERA_TAB) as CameraPage
    private val editor get() = page(EDITOR_TAB) as EditorPage

    override fun onCreate(state: Bundle?) {
        setTheme(R.style.Theme_App)          // the start picture has done its job
        super.onCreate(state)
        restored = state
        ui = ActivityMainBinding.inflate(layoutInflater)
        setContentView(ui.root)

        for (i in 0 until ui.tabs.childCount) ui.tabs.getChildAt(i).setOnClickListener { select(i) }
        ui.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        ui.update.setOnClickListener { startActivity(SettingsActivity.updateIntent(this)) }
        ui.language.setOnClickListener {
            app.settings.hindi = !app.settings.hindi
            recreate()
        }
        // A tab with something typed into it comes back at once, also when it is not the open one
        if (state?.containsKey(EditorPage.STATE) == true) page(EDITOR_TAB)
        select(state?.getInt(TAB) ?: CAMERA_TAB)
        if (AppLog.hasCrashed()) offerReport()

        scope.launch { app.updater.state.collect { ui.update.shown = it.isWaiting } }
        scope.launch {
            delay(4_000)                     // the camera, GPS and map go first
            app.updater.checkQuietly()
        }
    }

    private val UpdateState.isWaiting
        get() = this is UpdateState.Available || this is UpdateState.Downloading || this is UpdateState.Ready

    private fun page(index: Int): Page = pages[index] ?: when (index) {
        CAMERA_TAB -> CameraPage(this, ui.pages, restored)
        EDITOR_TAB -> EditorPage(this, ui.pages, restored)
        else -> GalleryPage(this, ui.pages)
    }.also {
        pages[index] = it
        // The camera picture lies below the other tabs and stays there, so its surface need not be rebuilt
        ui.pages.addView(it.view, if (index == CAMERA_TAB) 0 else -1, ViewGroup.LayoutParams(MATCH, MATCH))
        if (index != CAMERA_TAB) it.view.shown = false
    }

    private fun select(index: Int) {
        if (active && index != current) pages[current]?.onHide()
        val changed = index != current
        current = index
        val page = page(index)
        for (i in 0 until ui.tabs.childCount) ui.tabs.getChildAt(i).isSelected = i == index
        pages.forEachIndexed { i, other ->
            if (i != CAMERA_TAB) other?.view?.shown = i == index
        }
        // Screen readers must not wander into the covered camera page
        pages[CAMERA_TAB]?.view?.importantForAccessibility =
            if (index == CAMERA_TAB) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (active && changed) page.onShow()
    }

    override fun onResume() {
        super.onResume()
        active = true
        if (!waiting) page(current).onShow()
    }

    override fun onPause() {
        active = false
        pages[current]?.onHide()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) FestivalIcon.apply(applicationContext)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putInt(TAB, current)
        pages.forEach { it?.onSave(state) }
    }

    override fun onDestroy() {
        pages.forEach { it?.onDestroy() }
        super.onDestroy()
    }

    /** While the camera is open, the volume buttons take a photo. Remotes for selfies send the same keys. */
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isShutter(code)) return super.onKeyDown(code, event)
        if (event.repeatCount == 0) camera.shoot()          // held down, a button still takes only one photo
        return true
    }

    override fun onKeyUp(code: Int, event: KeyEvent): Boolean = isShutter(code) || super.onKeyUp(code, event)

    private fun isShutter(code: Int) =
        (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && current == CAMERA_TAB && camera.isRunning

    /**
     * After a crash. The pages wait for the answer: should the camera be what crashes on this phone, there
     * would be no other chance to send the log.
     */
    private fun offerReport() {
        fun goOn() {
            waiting = false
            if (active) page(current).onShow()
        }
        waiting = true
        AlertDialog.Builder(this)
            .setTitle(R.string.crashed_title)
            .setMessage(R.string.crashed_text)
            .setPositiveButton(R.string.log_send) { _, _ ->
                // Once it is on its way, the pages start when the user comes back
                scope.launch { if (sendReport()) waiting = false else goOn() }
            }
            .setNegativeButton(R.string.not_now) { _, _ -> goOn() }
            .setOnCancelListener { goOn() }
            .show()
    }

    // ---- what the pages ask for ----

    fun pickOnMap(start: LatLng?, forCamera: Boolean) =
        startActivityForResult(MapPickerActivity.intent(this, start), if (forCamera) MAP_FOR_CAMERA else MAP_FOR_EDITOR)

    fun openPhoto(photo: SavedPhoto) = startActivityForResult(PhotoActivity.intent(this, photo), PHOTO)

    /** Lets the user pick a photo. Its GPS data needs a permission, which is offered once, just before. */
    fun pickPhoto() {
        if (app.importer.seesPosition || app.settings.wasAsked(ACCESS_MEDIA_LOCATION)) openPicker() else explainPhotoPermission()
    }

    /** Android words its question as if the app wanted to see all photos, so say first what it is about. */
    fun explainPhotoPermission() {
        AlertDialog.Builder(this)
            .setTitle(R.string.photo_gps_title)
            .setMessage(R.string.photo_gps_text)
            .setPositiveButton(R.string.go_on) { _, _ ->
                if (Build.VERSION.SDK_INT >= 29) ask(listOf(ACCESS_MEDIA_LOCATION), PERMISSION_FOR_IMPORT)
            }
            .setNegativeButton(R.string.without_gps) { _, _ ->
                app.settings.markAsked(listOf(ACCESS_MEDIA_LOCATION))
                openPicker()
            }
            .show()
    }

    private fun openPicker() {
        open(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK)
    }

    /** Asks for the camera and, in the same go, for the position. */
    fun askForCamera(byUser: Boolean) = ask(
        buildList {
            add(CAMERA)
            add(ACCESS_FINE_LOCATION)
            add(ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT <= 28) add(WRITE_EXTERNAL_STORAGE)
        },
        byUser = byUser,
    )

    fun askForLocation() = ask(listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))

    /** Whether photos can be saved. Before Android 10 that needs a permission, which is asked for here if it is missing. */
    fun canSave(): Boolean {
        val can = Build.VERSION.SDK_INT >= 29 || granted(WRITE_EXTERNAL_STORAGE)
        if (!can) ask(listOf(WRITE_EXTERNAL_STORAGE))
        return can
    }

    fun openLocationSettings() = open(Intent(ACTION_LOCATION_SOURCE_SETTINGS))

    fun granted(permission: String) = checkSelfPermission(permission) == PERMISSION_GRANTED

    /** The first permission is the one that matters. */
    private fun ask(permissions: List<String>, request: Int = PERMISSION, byUser: Boolean = true) {
        app.settings.markAsked(permissions)
        askedAt = SystemClock.elapsedRealtime()
        askedByUser = byUser
        requestPermissions(permissions.toTypedArray(), request)
    }

    override fun onRequestPermissionsResult(request: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(request, permissions, results)
        AppLog.i("Permissions", permissions.zip(results.toList()).joinToString { (name, result) -> "${name.substringAfterLast('.')} ${result == PERMISSION_GRANTED}" })
        val refused = results.isNotEmpty() && results[0] != PERMISSION_GRANTED
        // After two refusals Android no longer asks: it answers at once, and only the settings can help
        val nothingShown = SystemClock.elapsedRealtime() - askedAt < NOBODY_IS_THIS_FAST_MS
        when {
            refused && nothingShown && askedByUser ->
                open(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            request == PERMISSION_FOR_IMPORT -> openPicker()
            // For the camera nothing is needed here: its page looks again when the question has gone
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (result != RESULT_OK || data == null) return
        when (request) {
            PICK -> data.data?.let { editor.import(it) }
            PHOTO -> data.data?.let {
                select(EDITOR_TAB)
                editor.import(it)
            }
            MAP_FOR_EDITOR -> MapPickerActivity.place(data.extras)?.let { editor.placePicked(it) }
            MAP_FOR_CAMERA -> MapPickerActivity.place(data.extras)?.let { camera.placePicked(it) }
        }
    }

    private companion object {
        const val CAMERA_TAB = 0
        const val EDITOR_TAB = 1
        const val TAB = "tab"
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val PICK = 1
        const val PHOTO = 2
        const val MAP_FOR_EDITOR = 3
        const val MAP_FOR_CAMERA = 4
        const val PERMISSION = 5
        const val PERMISSION_FOR_IMPORT = 6
        const val NOBODY_IS_THIS_FAST_MS = 400L
    }
}
