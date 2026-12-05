package com.gpsphotostamp.app.ui.components

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gpsphotostamp.app.ui.AppStrings
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.SurfaceCard
import com.gpsphotostamp.app.ui.theme.SurfaceDark
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.ui.theme.TextSecondary
import com.gpsphotostamp.app.util.LocationTracker
import com.gpsphotostamp.app.util.MapLayerStyle
import com.gpsphotostamp.app.util.MapTileFetcher
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 100% Native Jetpack Compose interactive slippy tile map picker.
 * Zero WebView / external JS CDN dependencies — supports smooth drag panning,
 * tap-to-center pin placement, +/- zoom, Street/Satellite switching, and place search.
 */
@Composable
fun InteractiveMapPickerDialog(
    initialLat: Double,
    initialLng: Double,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onLocationPicked: (Double, Double) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pickedLat by remember { mutableDoubleStateOf(initialLat) }
    var pickedLng by remember { mutableDoubleStateOf(initialLng) }
    var zoom by remember { mutableIntStateOf(15) }
    var mapStyle by remember { mutableStateOf(MapLayerStyle.STREET) }

    var mapWidthPx by remember { mutableIntStateOf(0) }
    var mapHeightPx by remember { mutableIntStateOf(0) }

    var searchText by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingTiles by remember { mutableStateOf(true) }
    var anyTileLoaded by remember { mutableStateOf(false) }

    // Loaded tiles keyed by "style/z/x/y"
    val loadedTiles = remember { mutableStateMapOf<String, Bitmap>() }

    // Compute visible tile coordinates whenever viewport, center, zoom, or style changes
    val (centerWorldX, centerWorldY) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, zoom)
    val tileSize = MapTileFetcher.TILE_SIZE

    val visibleTiles = remember(centerWorldX, centerWorldY, mapWidthPx, mapHeightPx, zoom, mapStyle) {
        if (mapWidthPx <= 0 || mapHeightPx <= 0) {
            emptyList()
        } else {
            val halfW = mapWidthPx / 2.0
            val halfH = mapHeightPx / 2.0
            val minTileX = floor((centerWorldX - halfW) / tileSize).toInt()
            val maxTileX = ceil((centerWorldX + halfW) / tileSize).toInt()
            val minTileY = floor((centerWorldY - halfH) / tileSize).toInt()
            val maxTileY = ceil((centerWorldY + halfH) / tileSize).toInt()
            val maxIndex = 1 shl zoom

            buildList {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty >= maxIndex) continue
                    for (tx in minTileX..maxTileX) {
                        val wrappedX = ((tx % maxIndex) + maxIndex) % maxIndex
                        add(Triple(tx, ty, wrappedX))
                    }
                }
            }
        }
    }

    // Fetch missing tiles in parallel whenever visible tile list updates
    LaunchedEffect(visibleTiles, zoom, mapStyle) {
        if (visibleTiles.isEmpty()) return@LaunchedEffect
        var pending = 0
        for ((_, ty, wrappedX) in visibleTiles) {
            val key = "${mapStyle.name}/$zoom/$wrappedX/$ty"
            if (loadedTiles.containsKey(key)) {
                anyTileLoaded = true
                continue
            }
            val cached = MapTileFetcher.getCachedTile(zoom, wrappedX, ty, mapStyle)
            if (cached != null) {
                loadedTiles[key] = cached
                anyTileLoaded = true
                continue
            }
            pending++
            launch {
                val bmp = MapTileFetcher.fetchTile(zoom, wrappedX, ty, mapStyle)
                if (bmp != null) {
                    loadedTiles[key] = bmp
                    anyTileLoaded = true
                }
                pending--
                if (pending <= 0) {
                    isLoadingTiles = false
                }
            }
        }
        isLoadingTiles = pending > 0
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .clip(RoundedCornerShape(18.dp)),
            color = SurfaceDark
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = strings.mapDialogTitle,
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = strings.mapTapInstruction,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )

                // Quick search inside map dialog
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        placeholder = { Text(strings.searchPlaceHint, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !isSearching && searchText.isNotBlank(),
                        onClick = {
                            isSearching = true
                            scope.launch {
                                val res = LocationTracker.searchPlace(context, searchText)
                                isSearching = false
                                if (res != null) {
                                    pickedLat = res.first
                                    pickedLng = res.second
                                    zoom = 16
                                } else {
                                    Toast.makeText(context, strings.placeNotFound, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceCard)
                    ) {
                        if (isSearching) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = strings.searchBtn, tint = SkyAccent)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = String.format(
                        Locale.US,
                        "Lat: %.7f  |  Long: %.7f  (Z%d)",
                        pickedLat,
                        pickedLng,
                        zoom
                    ),
                    color = SkyAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0B1320), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Interactive Native Slippy Map Canvas
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(370.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFE2E8F0))
                        .onSizeChanged { size ->
                            mapWidthPx = size.width
                            mapHeightPx = size.height
                        }
                        .pointerInput(zoom) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val (wx, wy) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, zoom)
                                val (newLat, newLng) = MapTileFetcher.worldPxToLatLng(
                                    wx - dragAmount.x,
                                    wy - dragAmount.y,
                                    zoom
                                )
                                pickedLat = newLat
                                pickedLng = newLng
                            }
                        }
                        .pointerInput(zoom, mapWidthPx, mapHeightPx) {
                            detectTapGestures { offset ->
                                if (mapWidthPx > 0 && mapHeightPx > 0) {
                                    val dx = offset.x - (mapWidthPx / 2f)
                                    val dy = offset.y - (mapHeightPx / 2f)
                                    val (wx, wy) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, zoom)
                                    val (newLat, newLng) = MapTileFetcher.worldPxToLatLng(
                                        wx + dx,
                                        wy + dy,
                                        zoom
                                    )
                                    pickedLat = newLat
                                    pickedLng = newLng
                                }
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val halfW = size.width / 2f
                        val halfH = size.height / 2f

                        // Subtle map grid background before tiles finish loading
                        drawRect(Color(0xFFE5ECF2))
                        val gridStep = 64f
                        var gx = (-(centerWorldX % gridStep)).toFloat()
                        while (gx < size.width) {
                            drawLine(Color(0xFFD3DEE8), Offset(gx, 0f), Offset(gx, size.height), 1f)
                            gx += gridStep
                        }
                        var gy = (-(centerWorldY % gridStep)).toFloat()
                        while (gy < size.height) {
                            drawLine(Color(0xFFD3DEE8), Offset(0f, gy), Offset(size.width, gy), 1f)
                            gy += gridStep
                        }

                        // Draw visible fetched tiles at exact pixel positions
                        for ((tx, ty, wrappedX) in visibleTiles) {
                            val key = "${mapStyle.name}/$zoom/$wrappedX/$ty"
                            val bmp = loadedTiles[key]
                            if (bmp != null && !bmp.isRecycled) {
                                val screenX = (tx * tileSize - centerWorldX + halfW).roundToInt()
                                val screenY = (ty * tileSize - centerWorldY + halfH).roundToInt()
                                drawImage(
                                    image = bmp.asImageBitmap(),
                                    dstOffset = IntOffset(screenX, screenY),
                                    dstSize = IntSize(tileSize + 1, tileSize + 1)
                                )
                            }
                        }

                        // Draw center golden halo + black-amber pin
                        val cx = halfW
                        val cy = halfH
                        val haloR = 24f
                        drawCircle(color = Color(0x73FBBF24), radius = haloR, center = Offset(cx, cy))
                        drawCircle(
                            color = Color(0xD6F59E0B),
                            radius = haloR,
                            center = Offset(cx, cy),
                            style = Stroke(width = 3f)
                        )

                        val pinR = 24f
                        val tipY = cy + 4f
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
                        drawPath(pinPath, Color(0xFF111827))
                        drawCircle(Color(0xFFFBBF24), radius = pinR * 0.44f, center = Offset(cx, headCy))
                    }

                    // Top-left Map / Road / Satellite toggle pills
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xCC0B1320))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            MapLayerStyle.STREET to "Map",
                            MapLayerStyle.ROAD to "Road",
                            MapLayerStyle.SATELLITE to "Satellite"
                        ).forEach { (styleOption, label) ->
                            val selected = mapStyle == styleOption
                            Text(
                                text = label,
                                color = if (selected) Color(0xFF062030) else Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) SkyAccent else Color.Transparent)
                                    .clickable { mapStyle = styleOption }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Loading spinner badge
                    if (isLoadingTiles && !anyTileLoaded) {
                        CircularProgressIndicator(
                            color = SkyAccent,
                            strokeWidth = 3.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(22.dp)
                        )
                    }

                    // Bottom-right Zoom +/- buttons
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xDD0B1320))
                                .clickable { zoom = (zoom + 1).coerceAtMost(18) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("+", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xDD0B1320))
                                .clickable { zoom = (zoom - 1).coerceAtLeast(3) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("−", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.cancelBtn)
                    }
                    Button(
                        onClick = { onLocationPicked(pickedLat, pickedLng) },
                        modifier = Modifier.weight(1.4f),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                    ) {
                        Text(strings.confirmMapLocation, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
