package com.gpsphotostamp.app.ui

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import com.gpsphotostamp.app.BuildConfig
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.ShareProvider
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.CoordinateFormat
import com.gpsphotostamp.app.core.DateFormatOption
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.Release
import com.gpsphotostamp.app.core.StampConfig
import com.gpsphotostamp.app.core.StampPosition
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.core.StampTheme
import com.gpsphotostamp.app.core.Weather
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.ProblemReport
import com.gpsphotostamp.app.data.UpdateState
import com.gpsphotostamp.app.databinding.ActivitySettingsBinding
import com.gpsphotostamp.app.stamp.Stamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.TimeZone

/** Stamp settings with a live sample, app update, problem log and information about the app. */
class SettingsActivity : BaseActivity() {
    private lateinit var ui: ActivitySettingsBinding
    private var waitingForPermission = false
    private var reporting: Job? = null
    private val config: StampConfig get() = app.settings.stamp.value

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.back.setOnClickListener { finish() }
        ui.sample.emptyRatio = 3f / 2
        ui.sample.setBackgroundResource(R.drawable.sample_photo)

        stampChoices()
        toggles()
        about()
        problemLog()
        update()
        scope.launch { app.settings.stamp.collect { ui.sample.show(Stamp(SAMPLE.copy(timeMillis = System.currentTimeMillis()), it, null)) } }
        if (intent.getBooleanExtra(TO_UPDATE, false) && state == null) {
            ui.updatePanel.post { ui.scroll.scrollTo(0, ui.updatePanel.top) }
        }
    }

    // ---- stamp ----

    private fun stampChoices() {
        choose(ui.position, listOf(R.string.position_bottom, R.string.position_top), config.position.ordinal) {
            copy(position = StampPosition.entries[it])
        }
        choose(ui.theme, listOf(R.string.theme_dark, R.string.theme_classic, R.string.theme_light), config.theme.ordinal) {
            copy(theme = StampTheme.entries[it])
        }
        choose(
            ui.coordinateFormat,
            listOf(R.string.format_decimal, R.string.format_dms, R.string.format_both),
            config.coordinateFormat.ordinal,
        ) { copy(coordinateFormat = CoordinateFormat.entries[it]) }

        // The formats explain themselves best with today's date
        val now = System.currentTimeMillis()
        val examples = DateFormatOption.entries.map {
            val pattern = if (it == DateFormatOption.REFERENCE_DMY) "dd-MM-yyyy   hh:mm a   Z" else it.pattern
            StampText.time(now, pattern, TimeZone.getDefault())
        }
        ui.dateFormat.choices(examples, config.dateFormat.ordinal) { index ->
            app.settings.updateStamp { it.copy(dateFormat = DateFormatOption.entries[index]) }
        }
    }

    private fun choose(group: RadioGroup, labels: List<Int>, selected: Int, change: StampConfig.(Int) -> StampConfig) =
        group.choices(labels.map(::getString), selected) { index -> app.settings.updateStamp { it.change(index) } }

    private fun toggles() {
        toggle(ui.contents, R.string.show_address, config.showAddress) { copy(showAddress = it) }
        toggle(ui.contents, R.string.show_coordinates, config.showCoordinates) { copy(showCoordinates = it) }
        toggle(ui.contents, R.string.show_time, config.showTimestamp) { copy(showTimestamp = it) }
        toggle(ui.contents, R.string.show_weather, config.showWeather) { copy(showWeather = it) }
        toggle(ui.contents, R.string.show_altitude, config.showAltitude) { copy(showAltitude = it) }
        toggle(ui.contents, R.string.show_note, config.showNote) { copy(showNote = it) }
        toggle(ui.output, R.string.show_stamp, config.applyVisualStamp) { copy(applyVisualStamp = it) }
        toggle(ui.output, R.string.write_exif, config.writeExifMetadata) { copy(writeExifMetadata = it) }
        toggle(ui.output, R.string.mirror_selfie, config.mirrorSelfie) { copy(mirrorSelfie = it) }
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")      // the platform's own switch is all this app needs
    private fun toggle(panel: ViewGroup, label: Int, on: Boolean, change: StampConfig.(Boolean) -> StampConfig) {
        val row = layoutInflater.inflate(R.layout.item_toggle, panel, false) as Switch
        row.setText(label)
        row.isChecked = on
        row.setOnCheckedChangeListener { _, checked -> app.settings.updateStamp { it.change(checked) } }
        panel.addView(row)
    }

    // ---- update ----

    private fun update() {
        ui.version.text = getString(R.string.version, BuildConfig.VERSION_NAME)
        ui.openGithub.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse(Release.PAGE_URL))) }
        scope.launch { app.updater.state.collect(::showUpdate) }
    }

    private fun showUpdate(state: UpdateState) {
        val release = when (state) {
            is UpdateState.Available -> state.release
            is UpdateState.Downloading -> state.release
            is UpdateState.Ready -> state.release
            else -> null
        }
        val problem = (state as? UpdateState.Available)?.problem == true || (state as? UpdateState.Ready)?.problem == true
        ui.updateText.text = when {
            problem -> getString(R.string.update_failed)
            release != null -> getString(R.string.update_available, release.version)
            state == UpdateState.Checking -> getString(R.string.checking)
            state == UpdateState.CheckFailed -> getString(R.string.update_check_failed)
            state == UpdateState.UpToDate -> getString(R.string.up_to_date)
            else -> ""
        }
        ui.updateText.shown = ui.updateText.text.isNotEmpty()
        ui.updateNotes.text = release?.notes.orEmpty()
        ui.updateNotes.shown = ui.updateNotes.text.isNotEmpty()
        ui.updateProgress.shown = state is UpdateState.Downloading
        ui.updateButton.shown = release == null || release.apk != null
        ui.updateButton.isEnabled = state != UpdateState.Checking

        when (state) {
            is UpdateState.Available -> updateButton(getString(R.string.download_install, megabytes(state.release))) {
                app.updater.download(state.release)
            }
            is UpdateState.Downloading -> {
                ui.updateProgress.progress = state.percent
                updateButton(getString(R.string.cancel) + "  •  " + getString(R.string.downloading, state.percent)) { app.updater.cancelDownload() }
            }
            is UpdateState.Ready -> {
                updateButton(getString(R.string.install), ::install)
                if (!state.problem && !app.updater.mayInstall()) toast(R.string.install_permission)
            }
            else -> updateButton(getString(R.string.check_update)) { app.updater.check() }
        }
    }

    private fun updateButton(text: String, action: () -> Unit) {
        ui.updateButton.text = text
        ui.updateButton.setOnClickListener { action() }
    }

    private fun megabytes(release: Release) = String.format(Locale.US, "%.1f", (release.apk?.size ?: 0) / 1_048_576.0)

    private fun install() {
        if (app.updater.mayInstall()) return app.updater.install()
        waitingForPermission = true
        if (Build.VERSION.SDK_INT >= 26) open(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", packageName, null)))
    }

    override fun onResume() {
        super.onResume()
        if (waitingForPermission && app.updater.mayInstall()) {
            waitingForPermission = false
            app.updater.install()
        }
    }

    // ---- problem log ----

    private fun problemLog() {
        ui.logSend.setOnClickListener { report { sendReport() } }
        ui.logView.setOnClickListener { report { showReport() } }
        ui.logSave.setOnClickListener {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
            open(intent.putExtra(Intent.EXTRA_TITLE, ProblemReport(this).fileName), SAVE_LOG)
        }
    }

    /** Making the report takes a moment, in which a second tap must not start another one. */
    private fun report(work: suspend () -> Unit) {
        if (reporting?.isActive != true) reporting = scope.launch { work() }
    }

    private suspend fun showReport() {
        val lines = ProblemReport(this).text().trimEnd().lines()
        val list = ListView(this).apply {
            adapter = ArrayAdapter(context, R.layout.item_log, lines)
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            isFastScrollEnabled = true
        }
        AlertDialog.Builder(this).setTitle(R.string.section_log).setView(list).setPositiveButton(R.string.close, null).show()
    }

    /** Goes on when this screen is closed meanwhile. */
    private fun saveReport(target: Uri) = app.scope.launch {
        val text = ProblemReport(applicationContext).text()
        val saved = withContext(Dispatchers.IO) {
            try {
                // "t" also empties an older file that the user chose to replace
                contentResolver.openOutputStream(target, "wt")?.use { it.write(text.toByteArray()) } != null
            } catch (e: Exception) {                // whatever the storage app behind the address throws
                AppLog.w("Settings", "Log not saved", e)
                false
            }
        }
        toast(if (saved) R.string.log_saved else R.string.log_failed)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request == SAVE_LOG && result == RESULT_OK) data?.data?.let(::saveReport)
    }

    // ---- about ----

    private fun about() {
        ui.shareApp.setOnClickListener { open(Intent.createChooser(ShareProvider.apkIntent(this), null)) }
        for ((name, text) in OTHER_APPS) {
            val row = layoutInflater.inflate(R.layout.item_app, ui.about, false) as TextView
            row.text = SpannableStringBuilder(name).apply {
                setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, length, 0)
                val end = length
                append("\n").append(getString(text))
                setSpan(ForegroundColorSpan(getColor(R.color.text_dim)), end, length, 0)
            }
            row.setOnClickListener { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Aurobindoji/$name/releases/latest"))) }
            ui.about.addView(row)
        }
    }

    companion object {
        private const val TO_UPDATE = "update"
        private const val SAVE_LOG = 1
        private val OTHER_APPS = listOf(
            "FastPlanPDF" to R.string.fastplanpdf,
            "FastPlanDWG" to R.string.fastplandwg,
            "FileSetu" to R.string.filesetu,
        )
        private val SAMPLE = PhotoInfo(
            position = LatLng(28.612912, 77.22951),
            altitudeMeters = 216.0,
            address = "J67H+5R, India Gate, Kartavya Path, New Delhi, Delhi 110001, India",
            timeMillis = 0,
            note = "Site visit 1",
            weather = Weather(windKmh = 9.0, pressureHpa = 991.0, humidityPercent = 48, temperatureC = 24.0),
        )

        fun updateIntent(context: Context): Intent = Intent(context, SettingsActivity::class.java).putExtra(TO_UPDATE, true)
    }
}
