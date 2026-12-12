package com.gpsphotostamp.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpsphotostamp.app.model.CoordinateFormat
import com.gpsphotostamp.app.model.DateFormatOption
import com.gpsphotostamp.app.model.PhotoStampMetadata
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampTheme
import com.gpsphotostamp.app.util.GeoFormatUtils
import com.gpsphotostamp.app.util.MapTileFetcher
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun StampOverlayCard(
    metadata: PhotoStampMetadata,
    config: StampConfig,
    modifier: Modifier = Modifier
) {
    if (!config.applyVisualStamp) return

    var mapThumb by remember { mutableStateOf<Bitmap?>(null) }

    val coordKey = remember(metadata.latitude, metadata.longitude, config.mapStyle) {
        val lat = metadata.latitude
        val lng = metadata.longitude
        if (lat != null && lng != null) {
            String.format(Locale.US, "%s:%.5f,%.5f", config.mapStyle.name, lat, lng)
        } else {
            null
        }
    }

    LaunchedEffect(coordKey) {
        val lat = metadata.latitude
        val lng = metadata.longitude
        if (lat != null && lng != null) {
            val cached = MapTileFetcher.getCachedThumbnail(
                lat = lat,
                lng = lng,
                zoom = MapTileFetcher.DEFAULT_ZOOM,
                style = config.mapStyle
            )
            if (cached != null) {
                mapThumb = cached
            } else {
                // Short debounce avoids spamming network tiles while typing coordinates manually
                delay(150L)
                mapThumb = MapTileFetcher.fetchMapThumbnail(
                    lat = lat,
                    lng = lng,
                    zoom = MapTileFetcher.DEFAULT_ZOOM,
                    outputSizePx = MapTileFetcher.THUMBNAIL_OUTPUT_PX,
                    style = config.mapStyle
                )
            }
        } else {
            mapThumb = null
        }
    }

    val (bg, border, primaryText, secondaryText) = when (config.theme) {
        StampTheme.DARK_GLASS -> OverlayColors(
            bg = Color(0xCE1A1A1A),
            border = Color(0x2DFFFFFF),
            primary = Color(0xFFF5F7FA),
            secondary = Color(0xFFE2E8F0)
        )
        StampTheme.CLASSIC_ORANGE -> OverlayColors(
            bg = Color(0xD6161210),
            border = Color(0x99F97316),
            primary = Color(0xFFFFF7ED),
            secondary = Color(0xFFFDBA74)
        )
        StampTheme.MINIMAL_LIGHT -> OverlayColors(
            bg = Color(0xDEF8FAFC),
            border = Color(0x550F172A),
            primary = Color(0xFF0F172A),
            secondary = Color(0xFF334155)
        )
    }

    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(0.75.dp, border, shape)
            .padding(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left square map thumbnail with golden halo + black/amber pin
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFFF1F5F9)),
            contentAlignment = Alignment.Center
        ) {
            if (mapThumb != null) {
                Image(
                    bitmap = mapThumb!!.asImageBitmap(),
                    contentDescription = "Map location",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                OfflineMapPlaceholder(modifier = Modifier.fillMaxSize())
            }
            MapPinMarker(modifier = Modifier.size(34.dp))
        }

        Spacer(modifier = Modifier.width(8.dp))

        // Right panel matching the exact 5-row reference layout
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (config.showAddress && metadata.address.isNotBlank()) {
                Text(
                    text = metadata.address,
                    color = primaryText,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (config.showCoordinates && metadata.hasCoordinates) {
                val lat = metadata.latitude!!
                val lng = metadata.longitude!!
                when (config.coordinateFormat) {
                    CoordinateFormat.DECIMAL, CoordinateFormat.BOTH -> {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = String.format(Locale.US, "Lat: %.7f", lat),
                                color = primaryText,
                                fontSize = 9.5.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )
                            Text(
                                text = String.format(Locale.US, "Long: %.7f", lng),
                                color = primaryText,
                                fontSize = 9.5.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 1
                            )
                        }
                        if (config.coordinateFormat == CoordinateFormat.BOTH) {
                            Text(
                                text = GeoFormatUtils.formatCoordinatesDms(lat, lng),
                                color = secondaryText,
                                fontSize = 8.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                    CoordinateFormat.DMS -> {
                        Text(
                            text = GeoFormatUtils.formatCoordinatesDms(lat, lng),
                            color = primaryText,
                            fontSize = 9.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }

            if (config.showTimestamp) {
                if (config.dateFormat == DateFormatOption.REFERENCE_DMY) {
                    val datePart = SimpleDateFormat("dd-MM-yyyy", Locale.US)
                        .format(Date(metadata.timestampMillis))
                    val timePart = SimpleDateFormat("hh:mm a", Locale.US)
                        .format(Date(metadata.timestampMillis))
                    val tzPart = SimpleDateFormat("Z", Locale.US)
                        .format(Date(metadata.timestampMillis))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(datePart, color = primaryText, fontSize = 9.5.sp, modifier = Modifier.weight(1.1f))
                        Text(timePart, color = primaryText, fontSize = 9.5.sp, modifier = Modifier.weight(0.95f))
                        Text(tzPart, color = primaryText, fontSize = 9.5.sp, modifier = Modifier.weight(0.95f))
                    }
                } else {
                    Text(
                        text = GeoFormatUtils.formatDisplayDateTime(
                            metadata.timestampMillis,
                            config.dateFormat.pattern
                        ),
                        color = primaryText,
                        fontSize = 9.5.sp
                    )
                }
            }

            if (config.showWeather && metadata.weather.hasAnyData) {
                val windVal = metadata.weather.windKmh?.let { "${it.roundToInt()} km/h" } ?: "--"
                val pressVal = metadata.weather.pressureHpa?.let { "${it.roundToInt()} hPa" } ?: "--"
                val humVal = metadata.weather.humidityPercent?.let { "$it %" } ?: "--"
                val tempVal = metadata.weather.temperatureC?.let { "${it.roundToInt()} °C" } ?: "--"

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Wind", color = primaryText, fontSize = 9.sp)
                        MiniWindIcon()
                        Text(windVal, color = primaryText, fontSize = 9.sp, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier.weight(1.1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Pressure", color = primaryText, fontSize = 9.sp)
                        MiniPressureIcon()
                        Text(pressVal, color = primaryText, fontSize = 9.sp, maxLines = 1)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Humidity", color = primaryText, fontSize = 9.sp)
                        MiniHumidityIcon()
                        Text(humVal, color = primaryText, fontSize = 9.sp, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier.weight(1.1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Temperature", color = primaryText, fontSize = 9.sp)
                        MiniTempIcon()
                        Text(tempVal, color = primaryText, fontSize = 9.sp, maxLines = 1)
                    }
                }
            }

            if (config.showAltitude && metadata.altitudeMeters != null) {
                Text(
                    text = String.format(Locale.US, "Altitude: %.1f m", metadata.altitudeMeters),
                    color = secondaryText,
                    fontSize = 9.sp
                )
            }

            if (config.showNote && metadata.note.isNotBlank()) {
                Text(
                    text = "Note: ${metadata.note}",
                    color = secondaryText,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OfflineMapPlaceholder(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(Color(0xFFF1F5F9))
        drawRect(
            color = Color(0xFFE2E8F0),
            topLeft = Offset(size.width * 0.08f, size.height * 0.08f),
            size = Size(size.width * 0.36f, size.height * 0.28f)
        )
        drawRect(
            color = Color(0xFFE2E8F0),
            topLeft = Offset(size.width * 0.56f, size.height * 0.14f),
            size = Size(size.width * 0.36f, size.height * 0.30f)
        )
        drawLine(
            color = Color.White,
            start = Offset(size.width * 0.52f, 0f),
            end = Offset(size.width * 0.44f, size.height),
            strokeWidth = size.width * 0.05f
        )
        val road = Path().apply {
            moveTo(-4f, size.height * 0.58f)
            quadraticTo(size.width * 0.5f, size.height * 0.54f, size.width + 4f, size.height * 0.36f)
        }
        drawPath(
            path = road,
            color = Color(0xFF6491C6),
            style = Stroke(width = size.width * 0.06f, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun MapPinMarker(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val haloY = size.height * 0.64f
        val haloR = size.width * 0.24f

        // Golden halo under pin tip
        drawCircle(color = Color(0x73FBBF24), radius = haloR, center = Offset(cx, haloY))
        drawCircle(
            color = Color(0xD2F59E0B),
            radius = haloR,
            center = Offset(cx, haloY),
            style = Stroke(width = 1.5f)
        )

        // Black teardrop pin
        val pinR = size.width * 0.25f
        val tipY = haloY + haloR * 0.18f
        val headCy = tipY - pinR * 1.65f
        val pinPath = Path().apply {
            moveTo(cx, tipY)
            cubicTo(
                cx - pinR * 1.18f, tipY - pinR * 0.85f,
                cx - pinR * 1.12f, headCy - pinR * 0.95f,
                cx, headCy - pinR * 0.95f
            )
            cubicTo(
                cx + pinR * 1.12f, headCy - pinR * 0.95f,
                cx + pinR * 1.18f, tipY - pinR * 0.85f,
                cx, tipY
            )
            close()
        }
        drawPath(path = pinPath, color = Color(0xFF111827))
        drawCircle(color = Color(0xFFFBBF24), radius = pinR * 0.44f, center = Offset(cx, headCy))
    }
}

@Composable
private fun MiniWindIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val stroke = Stroke(width = 1.6f, cap = StrokeCap.Round)
        val c = Color(0xFF38BDF8)
        drawLine(c, Offset(1f, size.height * 0.30f), Offset(size.width * 0.75f, size.height * 0.30f), 1.6f, StrokeCap.Round)
        drawLine(c, Offset(0.5f, size.height * 0.54f), Offset(size.width * 0.90f, size.height * 0.54f), 1.6f, StrokeCap.Round)
        drawLine(c, Offset(2f, size.height * 0.78f), Offset(size.width * 0.70f, size.height * 0.78f), 1.6f, StrokeCap.Round)
        drawCircle(c, radius = size.width * 0.12f, center = Offset(size.width * 0.82f, size.height * 0.24f), style = stroke)
    }
}

@Composable
private fun MiniPressureIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val c = Color(0xFF38BDF8)
        drawRoundRect(
            color = c,
            topLeft = Offset(size.width * 0.35f, size.height * 0.12f),
            size = Size(size.width * 0.60f, size.height * 0.35f),
            cornerRadius = CornerRadius(4f, 4f)
        )
        drawRoundRect(
            color = c,
            topLeft = Offset(size.width * 0.05f, size.height * 0.55f),
            size = Size(size.width * 0.60f, size.height * 0.35f),
            cornerRadius = CornerRadius(4f, 4f)
        )
        drawLine(Color.White, Offset(2f, 4f), Offset(5f, 6.5f), 1.2f, StrokeCap.Round)
        drawLine(Color.White, Offset(8f, 7f), Offset(11.5f, 9.5f), 1.2f, StrokeCap.Round)
    }
}

@Composable
private fun MiniHumidityIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val c = Color(0xFF38BDF8)
        drawCircle(c, radius = size.width * 0.22f, center = Offset(size.width * 0.28f, size.height * 0.62f))
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.62f, size.height * 0.08f),
            size = Size(size.width * 0.22f, size.height * 0.68f),
            cornerRadius = CornerRadius(3f, 3f)
        )
        drawCircle(Color.White, radius = size.width * 0.18f, center = Offset(size.width * 0.73f, size.height * 0.78f))
        drawCircle(c, radius = size.width * 0.12f, center = Offset(size.width * 0.73f, size.height * 0.78f))
    }
}

@Composable
private fun MiniTempIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val sun = Color(0xFFFBBF24)
        val cx = size.width * 0.30f
        val cy = size.height * 0.36f
        val r = size.width * 0.16f
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            drawLine(
                color = sun,
                start = Offset(cx + (r * 1.25f * cos(a)).toFloat(), cy + (r * 1.25f * sin(a)).toFloat()),
                end = Offset(cx + (r * 1.75f * cos(a)).toFloat(), cy + (r * 1.75f * sin(a)).toFloat()),
                strokeWidth = 1.2f,
                cap = StrokeCap.Round
            )
        }
        drawCircle(sun, radius = r, center = Offset(cx, cy))

        drawRoundRect(
            color = Color.White,
            topLeft = Offset(size.width * 0.62f, size.height * 0.08f),
            size = Size(size.width * 0.22f, size.height * 0.68f),
            cornerRadius = CornerRadius(3f, 3f)
        )
        drawCircle(Color.White, radius = size.width * 0.18f, center = Offset(size.width * 0.73f, size.height * 0.78f))
        drawCircle(Color(0xFF38BDF8), radius = size.width * 0.12f, center = Offset(size.width * 0.73f, size.height * 0.78f))
    }
}

private data class OverlayColors(
    val bg: Color,
    val border: Color,
    val primary: Color,
    val secondary: Color
)
