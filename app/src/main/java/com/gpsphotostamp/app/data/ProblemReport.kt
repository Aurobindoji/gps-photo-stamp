package com.gpsphotostamp.app.data

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.ACCESS_MEDIA_LOCATION
import android.Manifest.permission.CAMERA
import android.Manifest.permission.WRITE_EXTERNAL_STORAGE
import android.annotation.TargetApi
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.util.Size
import android.view.SurfaceHolder
import com.gpsphotostamp.app.BuildConfig
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.LogText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The log together with what one has to know about the phone to understand it. In English, for whoever repairs the app. */
class ProblemReport(context: Context) {
    private val context = context.applicationContext        // with the phone's own language and text size

    val fileName: String
        get() = "GPS-Stamp-log_${"${Build.MANUFACTURER} ${Build.MODEL}".replace(Regex("[^A-Za-z0-9]+"), "-")}_${time("yyyyMMdd-HHmm")}.txt"

    /** Writes a new report into the cache folder, where only the newest one is kept. Throws [java.io.IOException]. */
    suspend fun file(): File = withContext(Dispatchers.IO) {
        val dir = folder(context)
        dir.deleteRecursively()
        dir.mkdirs()
        File(dir, fileName).apply { writeText(compose()) }
    }

    suspend fun text(): String = withContext(Dispatchers.IO) { compose() }

    private fun compose() = buildString {
        line("GPS Photo Stamp ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE}), problem log of ${time("yyyy-MM-dd HH:mm:ss Z")}")
        line("Contains no position, address, note or photo.")
        part("Phone") { phone() }
        part("Allowed and switched on") { rights() }
        part("Settings") { settings() }
        part("Cameras") { cameras() }
        if (Build.VERSION.SDK_INT >= 30) part("How the app ended before") { ends() }
        part("Log") { append(AppLog.read()) }
    }

    /** Some phones throw errors where Android promises an answer. The other parts must get through all the same. */
    private inline fun StringBuilder.part(title: String, content: () -> Unit) {
        line("\n== $title")
        try {
            content()
        } catch (e: Exception) {
            line("Not readable: ${LogText.brief(e)}")
        }
    }

    private fun StringBuilder.line(text: String) {
        append(text).append('\n')
    }

    private fun StringBuilder.phone() {
        line("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}, ${Build.HARDWARE})")
        line("Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}, patch ${Build.VERSION.SECURITY_PATCH}, build ${Build.DISPLAY}")
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        line("Memory ${memory.totalMem / MB} MB, free ${memory.availMem / MB} MB, for one app ${manager.memoryClass} MB, low-memory phone ${manager.isLowRamDevice}")
        line("Free storage ${Environment.getExternalStorageDirectory().usableSpace / MB} MB, processor ${Build.SUPPORTED_ABIS.joinToString()}")
        val screen = context.resources.displayMetrics
        line("Screen ${screen.widthPixels}x${screen.heightPixels}, density ${screen.densityDpi}, text size ${context.resources.configuration.fontScale}, language ${Locale.getDefault()}")
    }

    private fun StringBuilder.rights() {
        val permissions = buildList {
            addAll(listOf(CAMERA, ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
            add(if (Build.VERSION.SDK_INT >= 29) ACCESS_MEDIA_LOCATION else WRITE_EXTERNAL_STORAGE)
        }
        line(permissions.joinToString { "${it.substringAfterLast('.')} ${context.checkSelfPermission(it) == PERMISSION_GRANTED}" })
        val location = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        line("Location switched on ${context.app.location.switchedOn}, sources ${location.getProviders(true)} of ${location.allProviders}")
        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        line("Address service ${Geocoder.isPresent()}, battery saver ${power.isPowerSaveMode}")
    }

    private fun StringBuilder.settings() {
        val settings = context.app.settings
        line("Flash ${settings.flash}, front camera ${settings.frontCamera}, Hindi ${settings.hindi}")
        line("${settings.stamp.value}")
    }

    private fun StringBuilder.cameras() {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        for (id in manager.cameraIdList) {
            val c = manager.getCameraCharacteristics(id)
            val facing = when (c[CameraCharacteristics.LENS_FACING]) {
                CameraCharacteristics.LENS_FACING_FRONT -> "front"
                CameraCharacteristics.LENS_FACING_BACK -> "back"
                else -> "external"
            }
            line(
                "$id $facing, level ${c[CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL]}, turned ${c[CameraCharacteristics.SENSOR_ORIENTATION]}, " +
                    "flash ${c[CameraCharacteristics.FLASH_INFO_AVAILABLE]}, focus ${c[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.asList()}, " +
                    "light ${c[CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES]?.asList()}",
            )
            val map = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]
            line("   photo ${sizes(map?.getOutputSizes(ImageFormat.JPEG))}")
            line("   preview ${sizes(map?.getOutputSizes(SurfaceHolder::class.java))}")
        }
    }

    private fun sizes(all: Array<Size>?): String = all.orEmpty().sortedByDescending { it.width.toLong() * it.height }.let { sorted ->
        "${sorted.size} sizes: ${sorted.take(MAX_SIZES).joinToString(" ")}"
    }

    /** Android's own records. They also know about hangs and crashes that the app cannot note itself. */
    @TargetApi(30)
    private fun StringBuilder.ends() {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (end in manager.getHistoricalProcessExitReasons(null, 0, MAX_ENDS)) {
            val reason = REASONS.getOrElse(end.reason) { "reason ${end.reason}" }
            line("${time("MM-dd HH:mm:ss", end.timestamp)} $reason, status ${end.status}, importance ${end.importance}, ${LogText.clean(end.description.orEmpty())}")
            if (end.reason != ApplicationExitInfo.REASON_ANR) continue
            end.traceInputStream?.bufferedReader()?.useLines { lines ->
                lines.dropWhile { !it.startsWith("\"main\"") }.takeWhile { it.isNotBlank() }.take(MAX_TRACE)
                    .forEach { line("    ${LogText.clean(it)}") }
            }
        }
    }

    private fun time(pattern: String, at: Long = System.currentTimeMillis()) = SimpleDateFormat(pattern, Locale.US).format(Date(at))

    companion object {
        private const val MB = 1024 * 1024
        private const val MAX_SIZES = 8
        private const val MAX_ENDS = 6
        private const val MAX_TRACE = 40
        private val REASONS = listOf(
            "unknown", "ended itself", "killed by a signal", "low memory", "crash", "crash in native code", "not responding",
            "could not start", "permission changed", "used too much", "asked by the user", "user stopped", "part it needed ended",
            "other", "frozen", "package changed", "package updated",
        )

        private fun folder(context: Context) = File(context.cacheDir, "report")

        /** The report that was made last. */
        fun latest(context: Context): File? = folder(context).listFiles()?.singleOrNull()
    }
}
