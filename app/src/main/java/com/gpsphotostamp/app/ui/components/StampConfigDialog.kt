package com.gpsphotostamp.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gpsphotostamp.app.model.CoordinateFormat
import com.gpsphotostamp.app.model.DateFormatOption
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampPosition
import com.gpsphotostamp.app.model.StampTheme
import com.gpsphotostamp.app.ui.AppStrings
import com.gpsphotostamp.app.ui.theme.SkyAccent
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
