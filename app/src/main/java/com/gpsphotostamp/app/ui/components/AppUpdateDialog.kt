package com.gpsphotostamp.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gpsphotostamp.app.ui.AppStrings
import com.gpsphotostamp.app.ui.theme.EmeraldOk
import com.gpsphotostamp.app.ui.theme.OrangeAccent
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.SurfaceCard
import com.gpsphotostamp.app.ui.theme.SurfaceDark
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.ui.theme.TextSecondary
import com.gpsphotostamp.app.util.AppUpdater
import com.gpsphotostamp.app.util.UpdateCheckResult
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun AppUpdateDialog(
    currentVersion: String,
    initialResult: UpdateCheckResult?,
    strings: AppStrings,
    onResultUpdated: (UpdateCheckResult) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isChecking by remember { mutableStateOf(initialResult == null) }
    var checkResult by remember { mutableStateOf(initialResult) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }

    fun runCheck() {
        isChecking = true
        downloadedApk = null
        scope.launch {
            val res = AppUpdater.checkForUpdate(currentVersion)
            checkResult = res
            onResultUpdated(res)
            isChecking = false
        }
    }

    LaunchedEffect(Unit) {
        if (checkResult == null) {
            runCheck()
        }
    }

    Dialog(onDismissRequest = { if (!isDownloading) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = SurfaceDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = strings.updateDialogTitle,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    text = "${strings.currentVersionLabel}: v$currentVersion",
                    color = TextSecondary,
                    fontSize = 12.sp
                )

                when {
                    isChecking -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceCard, RoundedCornerShape(10.dp))
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                color = SkyAccent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(strings.checkingUpdate, color = TextPrimary, fontSize = 13.sp)
                        }
                    }

                    checkResult is UpdateCheckResult.UpdateAvailable -> {
                        val release = (checkResult as UpdateCheckResult.UpdateAvailable).release
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceCard,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${strings.updateAvailableTitle}: ${release.tagName}",
                                    color = EmeraldOk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (release.apkSizeBytes > 0L) {
                                    val sizeMb = release.apkSizeBytes / (1024.0 * 1024.0)
                                    Text(
                                        text = String.format(Locale.US, "APK: %.1f MB", sizeMb),
                                        color = SkyAccent,
                                        fontSize = 11.sp
                                    )
                                }
                                if (release.releaseNotes.isNotBlank()) {
                                    Text(
                                        text = release.releaseNotes,
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }

                        if (isDownloading) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LinearProgressIndicator(
                                    progress = { downloadProgress / 100f },
                                    color = EmeraldOk,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                )
                                Text(
                                    text = "${strings.downloadingUpdate} $downloadProgress%",
                                    color = SkyAccent,
                                    fontSize = 12.sp
                                )
                            }
                        } else if (downloadedApk != null && downloadedApk!!.exists()) {
                            Button(
                                onClick = {
                                    val launched = AppUpdater.launchApkInstall(context, downloadedApk!!)
                                    if (!launched) {
                                        Toast.makeText(
                                            context,
                                            strings.installPermPrompt,
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk)
                            ) {
                                Text(
                                    text = strings.installUpdateBtn,
                                    color = Color(0xFF042211),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else if (release.apkDownloadUrl != null) {
                            Button(
                                onClick = {
                                    isDownloading = true
                                    downloadProgress = 0
                                    scope.launch {
                                        val file = AppUpdater.downloadApk(
                                            context = context,
                                            downloadUrl = release.apkDownloadUrl,
                                            fileName = release.apkFileName ?: "GPSPhotoStamp-${release.tagName}.apk",
                                            onProgress = { pct -> downloadProgress = pct },
                                            expectedSize = release.apkSizeBytes,
                                            expectedSha256 = release.apkSha256
                                        )
                                        isDownloading = false
                                        if (file != null) {
                                            downloadedApk = file
                                            val launched = AppUpdater.launchApkInstall(context, file)
                                            if (!launched) {
                                                Toast.makeText(
                                                    context,
                                                    strings.installPermPrompt,
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        } else {
                                            Toast.makeText(
                                                context,
                                                strings.updateDownloadFailed,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk)
                            ) {
                                Text(
                                    text = strings.downloadInstallBtn,
                                    color = Color(0xFF042211),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        OutlinedButton(
                            enabled = !isDownloading,
                            onClick = { AppUpdater.openReleasePage(context, release.htmlUrl) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(strings.openGithubRelease)
                        }
                    }

                    checkResult is UpdateCheckResult.UpToDate -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0x2422C55E),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "✓ ${strings.upToDateMessage}",
                                color = EmeraldOk,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { runCheck() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(strings.checkUpdateBtn)
                        }
                    }

                    checkResult is UpdateCheckResult.Error -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0x28F97316),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "⚠ ${strings.updateCheckFailed}",
                                color = OrangeAccent,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { runCheck() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(strings.refreshBtn)
                            }
                            OutlinedButton(
                                onClick = { AppUpdater.openReleasePage(context) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(strings.openGithubRelease, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Button(
                    enabled = !isDownloading,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                ) {
                    Text(strings.closeBtn, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
