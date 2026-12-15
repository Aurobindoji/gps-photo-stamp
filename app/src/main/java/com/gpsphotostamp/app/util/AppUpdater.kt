package com.gpsphotostamp.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val apkSha256: String? = null   // from the GitHub asset "digest" ("sha256:..."), when GitHub provides it
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdater {

    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/Aurobindoji/gps-photo-stamp/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/Aurobindoji/gps-photo-stamp/releases"

    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 8000

    /**
     * Compares two semantic version strings (optional leading 'v').
     * Returns > 0 if [remote] is newer than [local], 0 if equal, < 0 if older.
     */
    fun compareVersions(remote: String, local: String): Int {
        val rParts = parseVersionParts(remote)
        val lParts = parseVersionParts(local)
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val rv = rParts.getOrElse(i) { 0 }
            val lv = lParts.getOrElse(i) { 0 }
            if (rv != lv) return rv.compareTo(lv)
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        if (cleaned.isBlank()) return listOf(0)
        return cleaned.split('.').map { seg ->
            seg.filter { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult {
        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "GPSPhotoStamp/$currentVersion (Android)")
                }

                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    return@withContext UpdateCheckResult.Error("HTTP $code")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                val tagName = root.optString("tag_name", "").trim()
                if (tagName.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Invalid release response")
                }

                val latestVersion = tagName.removePrefix("v").removePrefix("V")
                val title = root.optString("name", tagName).ifBlank { tagName }
                val notes = root.optString("body", "").trim()
                val htmlUrl = root.optString("html_url", RELEASES_PAGE_URL)
                    .ifBlank { RELEASES_PAGE_URL }

                var apkUrl: String? = null
                var apkName: String? = null
                var apkSize = 0L
                var apkSha: String? = null
                val assets = root.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url", "").ifBlank { null }
                            apkName = name
                            apkSize = asset.optLong("size", 0L)
                            apkSha = asset.optString("digest", "").removePrefix("sha256:").lowercase()
                                .takeIf { it.length == 64 && it.all { c -> c in "0123456789abcdef" } }
                            break
                        }
                    }
                }

                val release = GitHubReleaseInfo(
                    tagName = tagName,
                    versionName = latestVersion,
                    title = title,
                    releaseNotes = notes,
                    htmlUrl = htmlUrl,
                    apkDownloadUrl = apkUrl,
                    apkFileName = apkName,
                    apkSizeBytes = apkSize,
                    apkSha256 = apkSha
                )

                if (compareVersions(latestVersion, currentVersion) > 0) {
                    UpdateCheckResult.UpdateAvailable(release)
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersion,
                        latestVersion = latestVersion
                    )
                }
            } catch (e: Exception) {
                UpdateCheckResult.Error(e.message ?: "Network error")
            } finally {
                conn?.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        fileName: String,
        onProgress: (Int) -> Unit,
        expectedSize: Long = 0L,
        expectedSha256: String? = null
    ): File? {
        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val updatesDir = File(context.cacheDir, "updates").apply {
                    if (!exists()) mkdirs()
                }
                // Remove older downloaded APKs to save space
                updatesDir.listFiles()?.forEach { old ->
                    if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
                        old.delete()
                    }
                }

                val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val targetFile = File(updatesDir, safeName)
                val tempFile = File(updatesDir, "$safeName.part")

                // Manually follow up to 5 redirects (GitHub redirects to Azure/S3 CDN)
                var currentUrl = downloadUrl
                var redirects = 0
                while (redirects < 5) {
                    conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        // One of GitHub's download addresses may not answer on some networks: try the next one after ~4 s
                        connectTimeout = 4_000
                        readTimeout = 20_000
                        instanceFollowRedirects = false
                        requestMethod = "GET"
                        setRequestProperty("User-Agent", "GPSPhotoStamp/Android")
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (loc.isNullOrBlank()) return@withContext null
                        currentUrl = loc
                        redirects++
                    } else {
                        break
                    }
                }

                val activeConn = conn ?: return@withContext null
                if (activeConn.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext null
                }

                val totalBytes = activeConn.contentLengthLong
                var downloaded = 0L
                var lastPct = -1

                BufferedInputStream(activeConn.inputStream, 32768).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buf = ByteArray(32768)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (tempFile.length() <= 0L) {
                    tempFile.delete()
                    return@withContext null
                }
                // The file must be exactly the one GitHub lists for this release
                if (expectedSize > 0L && tempFile.length() != expectedSize) {
                    tempFile.delete()
                    return@withContext null
                }
                if (expectedSha256 != null) {
                    val md = java.security.MessageDigest.getInstance("SHA-256")
                    tempFile.inputStream().use { ins ->
                        val b = ByteArray(65536)
                        while (true) { val n = ins.read(b); if (n <= 0) break; md.update(b, 0, n) }
                    }
                    val got = md.digest().joinToString("") { "%02x".format(it) }
                    if (got != expectedSha256) {
                        tempFile.delete()
                        return@withContext null
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(100)
                targetFile
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }
    }

    /**
     * Launches Android's APK installer for [apkFile].
     * Returns true if the installer intent was launched, or false if the user was directed
     * to grant "Install unknown apps" permission first.
     */
    fun launchApkInstall(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    fun openReleasePage(context: Context, url: String = RELEASES_PAGE_URL) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
