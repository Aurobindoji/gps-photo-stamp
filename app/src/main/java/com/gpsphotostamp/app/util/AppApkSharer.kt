package com.gpsphotostamp.app.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shares this app's own installed APK through the system share sheet.
 * The APK is copied into a dedicated cache folder (cache/app_share/) that holds
 * only that one file, and the receiving app gets read-only access to its URI.
 */
object AppApkSharer {

    private const val SHARE_DIR = "app_share"
    private const val APK_MIME = "application/vnd.android.package-archive"

    suspend fun shareOwnApk(context: Context, chooserTitle: String, errorText: String) {
        val file = withContext(Dispatchers.IO) {
            runCatching { copyOwnApk(context) }.getOrNull()
        }
        if (file == null) {
            Toast.makeText(context, errorText, Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = APK_MIME
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, file.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        }.onFailure {
            Toast.makeText(context, errorText, Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyOwnApk(context: Context): File {
        val source = File(context.applicationInfo.sourceDir)
        val dir = File(context.cacheDir, SHARE_DIR)
        if (dir.exists()) dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        val out = File(dir, "GPS-Photo-Stamp-${versionName(context)}.apk")
        source.inputStream().use { input ->
            out.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
        }
        out.setReadable(true, true)
        return out
    }

    @Suppress("DEPRECATION")
    private fun versionName(context: Context): String = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "app"
    }.getOrDefault("app")
}
