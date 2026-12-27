package com.gpsphotostamp.app.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.gpsphotostamp.app.BuildConfig
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.LogText
import com.gpsphotostamp.app.core.Release
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.IOException

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object CheckFailed : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release, val problem: Boolean = false) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState
    data class Ready(val release: Release, val problem: Boolean = false) : UpdateState
}

/**
 * Updates the app from its GitHub releases. A file is only offered for installation when its size and
 * SHA-256 sum are the published ones, it is this app, it is newer, and it comes from the same signer.
 */
class Updater(
    private val context: Context,
    private val http: Http,
    private val settings: Settings,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private val apk = File(context.cacheDir, "update/app.apk")
    private var job: Job? = null

    /** At most once a day and without bothering anyone when there is nothing new. */
    fun checkQuietly() {
        val since = System.currentTimeMillis() - settings.lastUpdateCheck
        if (_state.value == UpdateState.Idle && since !in 0 until DAY_MS) check(quiet = true)
    }

    fun check(quiet: Boolean = false) {
        if (job?.isActive == true) return
        if (!quiet) _state.value = UpdateState.Checking
        job = scope.launch {
            val release = latest()
            if (release != null) settings.lastUpdateCheck = System.currentTimeMillis()
            _state.value = when {
                release != null && Release.compareVersions(release.version, BuildConfig.VERSION_NAME) > 0 -> UpdateState.Available(release)
                quiet -> UpdateState.Idle
                release == null -> UpdateState.CheckFailed
                else -> UpdateState.UpToDate
            }
        }
    }

    private suspend fun latest(): Release? = try {
        Release.parse(String(http.get(Release.API_URL, MAX_ANSWER_BYTES, "application/vnd.github+json")))
    } catch (e: IOException) {
        AppLog.i(TAG, "No update information: ${LogText.brief(e)}")
        null
    } catch (e: JSONException) {
        AppLog.w(TAG, "Unexpected update information", e)
        null
    }

    fun download(release: Release) {
        val wanted = release.apk ?: return
        if (job?.isActive == true) return
        _state.value = UpdateState.Downloading(release, 0)
        job = scope.launch {
            val good = withContext(Dispatchers.IO) { fetch(release, wanted) }
            _state.value = if (good) UpdateState.Ready(release) else UpdateState.Available(release, problem = true)
            if (good) install()
        }
    }

    fun cancelDownload() {
        val current = _state.value as? UpdateState.Downloading ?: return
        job?.cancel()
        _state.value = UpdateState.Available(current.release)
    }

    private suspend fun fetch(release: Release, wanted: Release.Apk): Boolean {
        val part = File(apk.path + ".part")
        return try {
            apk.parentFile?.mkdirs()
            apk.delete()
            val sum = http.download(wanted.url, part, wanted.size, { Release.mayDownloadFrom(it) }) { percent ->
                _state.compareAndSetDownloading(release, percent)
            }
            val whole = sum == wanted.sha256
            val good = whole && isOurUpdate(part)
            if (!good) AppLog.w(TAG, if (whole) "Refused: not this app, not newer or signed by somebody else" else "Refused: wrong SHA-256 sum")
            good && part.renameTo(apk)
        } catch (e: IOException) {
            AppLog.w(TAG, "Download failed", e)
            false
        } finally {
            part.delete()
        }
    }

    private fun MutableStateFlow<UpdateState>.compareAndSetDownloading(release: Release, percent: Int) {
        val now = value
        if (now is UpdateState.Downloading) compareAndSet(now, UpdateState.Downloading(release, percent))
    }

    /** This app, a newer version, and signed by whoever signed the installed one. */
    internal fun isOurUpdate(file: File): Boolean {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val theirs = manager.getPackageArchiveInfo(file.path, flag) ?: return false
        val mine = manager.getPackageInfo(context.packageName, flag)
        if (theirs.packageName != mine.packageName || theirs.code() <= mine.code()) return false
        val accepted = theirs.signers(withHistory = true)
        // Some Android 9 phones cannot read this from a file. Installing then still fails for a foreign signature.
        return accepted.isEmpty() || mine.signers(withHistory = false).all { it in accepted }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

    /** After a key change the new file names the old key too; that is what [withHistory] includes. */
    private fun PackageInfo.signers(withHistory: Boolean): List<String> {
        val found = if (Build.VERSION.SDK_INT >= 28) {
            val info = signingInfo
            if (withHistory && info?.hasMultipleSigners() == false) info.signingCertificateHistory else info?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            signatures
        }
        return found.orEmpty().filterNotNull().map { it.toCharsString() }
    }

    /** False until the user allows this app to install; the caller opens that setting. */
    fun mayInstall(): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Hands the checked file to Android, which asks the user and compares the signature once more. */
    fun install() {
        val ready = _state.value as? UpdateState.Ready ?: return
        if (!mayInstall()) return
        scope.launch {
            val sent = withContext(Dispatchers.IO) {
                try {
                    commit()
                    true
                } catch (e: IOException) {
                    AppLog.w(TAG, "Installation not started", e)
                    false
                }
            }
            if (!sent) _state.value = UpdateState.Available(ready.release, problem = true)
        }
    }

    private fun commit() {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            // Android adds its answer to this intent, so it has to be mutable; it can only reach our own receiver
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val answer = PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags)
            session.commit(answer.intentSender)
        }
    }

    internal fun installEnded(status: Int, message: String?) {
        AppLog.w(TAG, "Installer: status $status, $message")
        val ready = _state.value as? UpdateState.Ready ?: return
        if (status != PackageInstaller.STATUS_FAILURE_ABORTED) _state.value = ready.copy(problem = true)
    }

    private companion object {
        const val TAG = "Updater"
        const val DAY_MS = 24 * 3_600_000L
        const val MAX_ANSWER_BYTES = 512 * 1024
    }
}

/** Receives Android's answers about an installation this app started. Not reachable for other apps. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val question = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                question?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> context.app.updater.installEnded(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
