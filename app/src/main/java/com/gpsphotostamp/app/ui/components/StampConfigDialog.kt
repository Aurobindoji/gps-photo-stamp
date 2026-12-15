package com.gpsphotostamp.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.gpsphotostamp.app.util.AppApkSharer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gpsphotostamp.app.model.CoordinateFormat
import com.gpsphotostamp.app.model.DateFormatOption
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampPosition
import com.gpsphotostamp.app.model.StampTheme
import com.gpsphotostamp.app.ui.AppStrings
import com.gpsphotostamp.app.ui.HindiStrings
import com.gpsphotostamp.app.ui.theme.EmeraldOk
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.SurfaceCard
import com.gpsphotostamp.app.ui.theme.SurfaceDark
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StampConfigDialog(
    config: StampConfig,
    strings: AppStrings,
    currentVersion: String = "",
    onConfigChange: (StampConfig) -> Unit,
    onCheckUpdate: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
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
                    text = strings.stampSettings,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )

                // Position
                Text(strings.positionLabel, color = TextSecondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.position == StampPosition.BOTTOM,
                        onClick = { onConfigChange(config.copy(position = StampPosition.BOTTOM)) },
                        label = { Text(strings.posBottom) }
                    )
                    FilterChip(
                        selected = config.position == StampPosition.TOP,
                        onClick = { onConfigChange(config.copy(position = StampPosition.TOP)) },
                        label = { Text(strings.posTop) }
                    )
                }

                // Theme
                Text(strings.themeLabel, color = TextSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.theme == StampTheme.DARK_GLASS,
                        onClick = { onConfigChange(config.copy(theme = StampTheme.DARK_GLASS)) },
                        label = { Text(strings.themeDark) }
                    )
                    FilterChip(
                        selected = config.theme == StampTheme.CLASSIC_ORANGE,
                        onClick = { onConfigChange(config.copy(theme = StampTheme.CLASSIC_ORANGE)) },
                        label = { Text(strings.themeClassic) }
                    )
                    FilterChip(
                        selected = config.theme == StampTheme.MINIMAL_LIGHT,
                        onClick = { onConfigChange(config.copy(theme = StampTheme.MINIMAL_LIGHT)) },
                        label = { Text(strings.themeLight) }
                    )
                }

                // Coordinate format
                Text(strings.coordFormatLabel, color = TextSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.coordinateFormat == CoordinateFormat.DECIMAL,
                        onClick = { onConfigChange(config.copy(coordinateFormat = CoordinateFormat.DECIMAL)) },
                        label = { Text("Decimal") }
                    )
                    FilterChip(
                        selected = config.coordinateFormat == CoordinateFormat.DMS,
                        onClick = { onConfigChange(config.copy(coordinateFormat = CoordinateFormat.DMS)) },
                        label = { Text("DMS") }
                    )
                    FilterChip(
                        selected = config.coordinateFormat == CoordinateFormat.BOTH,
                        onClick = { onConfigChange(config.copy(coordinateFormat = CoordinateFormat.BOTH)) },
                        label = { Text("Both") }
                    )
                }

                // Date format
                Text(strings.dateFormatLabel, color = TextSecondary, fontSize = 12.sp)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DateFormatOption.entries.forEach { option ->
                        FilterChip(
                            selected = config.dateFormat == option,
                            onClick = { onConfigChange(config.copy(dateFormat = option)) },
                            label = { Text(option.label, fontSize = 11.sp) }
                        )
                    }
                }

                HorizontalDivider()

                SettingToggleRow(
                    label = strings.visualStampToggle,
                    checked = config.applyVisualStamp,
                    onCheckedChange = { onConfigChange(config.copy(applyVisualStamp = it)) }
                )
                SettingToggleRow(
                    label = strings.exifWriteToggle,
                    checked = config.writeExifMetadata,
                    onCheckedChange = { onConfigChange(config.copy(writeExifMetadata = it)) }
                )
                SettingToggleRow(
                    label = strings.showAddressToggle,
                    checked = config.showAddress,
                    onCheckedChange = { onConfigChange(config.copy(showAddress = it)) }
                )
                SettingToggleRow(
                    label = strings.showCoordsToggle,
                    checked = config.showCoordinates,
                    onCheckedChange = { onConfigChange(config.copy(showCoordinates = it)) }
                )
                SettingToggleRow(
                    label = strings.showAltitudeToggle,
                    checked = config.showAltitude,
                    onCheckedChange = { onConfigChange(config.copy(showAltitude = it)) }
                )
                SettingToggleRow(
                    label = strings.showTimeToggle,
                    checked = config.showTimestamp,
                    onCheckedChange = { onConfigChange(config.copy(showTimestamp = it)) }
                )
                SettingToggleRow(
                    label = strings.showWeatherToggle,
                    checked = config.showWeather,
                    onCheckedChange = { onConfigChange(config.copy(showWeather = it)) }
                )

                if (onCheckUpdate != null) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentVersion.isNotBlank()) {
                            Text(
                                text = "${strings.currentVersionLabel}: v$currentVersion",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(onClick = onCheckUpdate) {
                            Text(strings.checkUpdateBtn, fontSize = 12.sp)
                        }
                    }
                }

                // About App & Check Out Other Offline Apps
                run {
                    val context = LocalContext.current
                    val isHi = (strings === HindiStrings)
                    HorizontalDivider()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceCard,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = if (isHi) "ℹ️ ऐप के बारे में · GPS Photo Stamp v$currentVersion" else "ℹ️ About App · GPS Photo Stamp v$currentVersion",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isHi) {
                                    "लाइव GPS कैमरा और गैलरी फ़ोटो पर लोकेशन, कोऑर्डिनेट, समय, मौसम व EXIF मेटाडेटा स्टैम्प लगाने का ऐप।"
                                } else {
                                    "Live GPS camera & gallery photo stamper with editable location, coordinates, timestamp, weather & EXIF metadata."
                                },
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0x1F22C55E),
                                border = BorderStroke(1.dp, Color(0x6622C55E)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (isHi) "कोई विज्ञापन नहीं • कोई account नहीं • जगह सिर्फ़ नक्शा, मौसम और पता लाने के लिए internet पर जाती है" else "No ads • No account • Location goes online only to fetch the map, weather and address",
                                    color = EmeraldOk,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                            Text(
                                text = if (isHi) "नक्शा © OpenStreetMap contributors, © Esri • मौसम: Open-Meteo" else "Maps © OpenStreetMap contributors, © Esri • Weather: Open-Meteo",
                                color = Color(0xFF94A3B8),
                                fontSize = 10.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val shareScope = rememberCoroutineScope()
                            OutlinedButton(
                                onClick = {
                                    shareScope.launch {
                                        AppApkSharer.shareOwnApk(
                                            context,
                                            chooserTitle = if (isHi) "ऐप शेयर करें" else "Share app",
                                            errorText = if (isHi) "ऐप की APK शेयर नहीं हो सकी" else "Could not share the app APK"
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isHi) "ऐप शेयर करें (APK फ़ाइल)" else "Share app (APK file)",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Text(
                                text = if (isHi) {
                                    "अन्य ऐप्स भी देखें — पूर्ण ऑफ़लाइन, शून्य ट्रैकिंग, शून्य विज्ञापन"
                                } else {
                                    "Check out other apps — Full Offline, Zero Telemetry Tracking, Zero Ads"
                                },
                                color = SkyAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 15.sp
                            )
                            val otherApps = listOf(
                                Triple(
                                    "FastPlanPDF",
                                    if (isHi) "बड़े इंजीनियरिंग प्लान और सैकड़ों पेजों की PDF के लिए 60 FPS वेक्टर व HD रास्टर व्यूअर।"
                                    else "60 FPS CAD vector & HD raster PDF viewer for large engineering plans & multi-page docs.",
                                    "https://github.com/Aurobindoji/FastPlanPDF/releases/latest"
                                ),
                                Triple(
                                    "FastPlanDWG",
                                    if (isHi) "लेयर्स, माप (OSNAP), सर्च और 360° रोटेशन के साथ हल्का 60 FPS ऑफ़लाइन AutoCAD .dwg/.dxf व्यूअर।"
                                    else "Lightweight 60 FPS offline AutoCAD .dwg & .dxf viewer with layers, OSNAP measure & 360° rotation.",
                                    "https://github.com/Aurobindoji/FastPlanDWG/releases/latest"
                                ),
                                Triple(
                                    "FileSetu",
                                    if (isHi) "बिना इंटरनेट Wi-Fi/हॉटस्पॉट/USB से PC ↔ Android तेज़ फ़ाइल ट्रांसफ़र (केवल PC ब्राउज़र से) व MB रजिस्टर।"
                                    else "Offline PC ↔ Android file transfer over Wi-Fi/Hotspot/USB using only a PC browser, plus MB Register.",
                                    "https://github.com/Aurobindoji/FileSetu/releases/latest"
                                )
                            )
                            otherApps.forEach { (appName, appDesc, appUrl) ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfaceDark,
                                    border = BorderStroke(1.dp, Color(0x3394A3B8)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(appUrl)))
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(appName, color = TextPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                            Text(appDesc, color = TextSecondary, fontSize = 11.sp, lineHeight = 14.sp)
                                        }
                                        Text("↗", color = SkyAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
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

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
