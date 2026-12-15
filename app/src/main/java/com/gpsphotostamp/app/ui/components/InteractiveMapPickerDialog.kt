package com.gpsphotostamp.app.ui.components

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val LN2 = 0.6931471805599453

/**
 * 100% Native Jetpack Compose interactive slippy tile map picker.
 * Supports smooth 2-finger pinch-to-zoom (up to Z21 with overzoom), 1-finger pan,
 * double-tap zoom, tap-to-center pin placement, +/- zoom, and non-cancelling tile loading.
 */
@Composable
fun InteractiveMapPickerDialog(
    initialLat: Double,
    initialLng: Double,
    strings: AppStrings,
    initialStyle: MapLayerStyle = MapLayerStyle.STREET,
    onStyleChanged: (MapLayerStyle) -> Unit = {},
    onDismiss: () -> Unit,
    onLocationPicked: (Double, Double) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pickedLat by remember { mutableDoubleStateOf(initialLat) }
    var pickedLng by remember { mutableDoubleStateOf(initialLng) }
    var zoomFloat by remember { mutableDoubleStateOf(MapTileFetcher.DEFAULT_ZOOM.toDouble()) }
    var mapStyle by remember { mutableStateOf(initialStyle) }

    var mapWidthPx by remember { mutableIntStateOf(0) }
    var mapHeightPx by remember { mutableIntStateOf(0) }

    var searchText by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingTiles by remember { mutableStateOf(false) }

    // Cached Compose ImageBitmaps keyed by "style/z/x/y" + version counter to trigger Canvas redraws only
    val loadedTiles = remember { HashMap<String, ImageBitmap>() }
    val fallbackImageCache = remember { HashMap<Bitmap, ImageBitmap>() }
    val activeTileJobs = remember { HashMap<String, Job>() }
    var tileVersion by remember { mutableIntStateOf(0) }

    DisposableEffect(Unit) {
        onDispose {
            activeTileJobs.values.forEach { it.cancel() }
            activeTileJobs.clear()
        }
    }

    // Integer tile zoom capped to the provider's max native zoom; higher zoomFloat smoothly overzooms
    val maxNativeZoom = MapTileFetcher.maxNativeZoom(mapStyle)
    val tileZoom = floor(zoomFloat).toInt().coerceIn(3, maxNativeZoom)
    val tileScale = 2.0.pow(zoomFloat - tileZoom)
    val displayTileSize = MapTileFetcher.TILE_SIZE * tileScale

    // Compute world position at continuous zoomFloat
    val (centerWorldX, centerWorldY) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, zoomFloat)

    val visibleTiles = remember(centerWorldX, centerWorldY, mapWidthPx, mapHeightPx, tileZoom, displayTileSize, mapStyle) {
        if (mapWidthPx <= 0 || mapHeightPx <= 0) {
            emptyList()
        } else {
            val halfW = mapWidthPx / 2.0
            val halfH = mapHeightPx / 2.0
            val minTileX = floor((centerWorldX - halfW) / displayTileSize).toInt()
            val maxTileX = ceil((centerWorldX + halfW) / displayTileSize).toInt()
            val minTileY = floor((centerWorldY - halfH) / displayTileSize).toInt()
            val maxTileY = ceil((centerWorldY + halfH) / displayTileSize).toInt()
            val maxIndex = 1 shl tileZoom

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

    val visibleTileKeys = remember(visibleTiles, tileZoom, mapStyle) {
        visibleTiles.mapTo(HashSet(visibleTiles.size * 2)) { (_, ty, wrappedX) ->
            "${mapStyle.name}/$tileZoom/$wrappedX/$ty"
        }
    }

    // Fetch missing tiles WITHOUT cancelling still-visible in-flight tiles during pan/pinch
    LaunchedEffect(visibleTileKeys) {
        if (visibleTiles.isEmpty()) return@LaunchedEffect

        // Cancel only jobs for tiles that scrolled out of the current viewport
        val staleIter = activeTileJobs.entries.iterator()
        while (staleIter.hasNext()) {
            val entry = staleIter.next()
            if (entry.key !in visibleTileKeys) {
                entry.value.cancel()
                staleIter.remove()
            }
        }

        // Keep loadedTiles bounded so memory stays light during long panning sessions
        if (loadedTiles.size > 180) {
            val iter = loadedTiles.entries.iterator()
            var removed = 0
            while (iter.hasNext() && removed < 60) {
                val entry = iter.next()
                if (entry.key !in visibleTileKeys) {
                    iter.remove()
                    removed++
                }
            }
        }

        var immediateHits = 0
        for ((_, ty, wrappedX) in visibleTiles) {
            val key = "${mapStyle.name}/$tileZoom/$wrappedX/$ty"
            if (loadedTiles.containsKey(key) || activeTileJobs.containsKey(key)) {
                continue
            }
            val cached = MapTileFetcher.getCachedTile(tileZoom, wrappedX, ty, mapStyle)
            if (cached != null) {
                loadedTiles[key] = cached.asImageBitmap()
                immediateHits++
                continue
            }

            val reqZoom = tileZoom
            val reqStyle = mapStyle
            val job = scope.launch {
                val bmp = MapTileFetcher.fetchTile(reqZoom, wrappedX, ty, reqStyle)
                if (bmp != null && !bmp.isRecycled) {
                    loadedTiles[key] = bmp.asImageBitmap()
                    tileVersion++
                }
                activeTileJobs.remove(key)
                isLoadingTiles = activeTileJobs.isNotEmpty()
            }
            activeTileJobs[key] = job
        }

        if (immediateHits > 0) {
            tileVersion++
        }
        isLoadingTiles = activeTileJobs.isNotEmpty()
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
                                    zoomFloat = MapTileFetcher.DEFAULT_ZOOM.toDouble()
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
                        "Lat: %.7f  |  Long: %.7f  (Z%.1f)",
                        pickedLat,
                        pickedLng,
                        zoomFloat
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

                // Interactive Native Slippy Map Canvas with 2-finger pinch-to-zoom, 1-finger pan, tap & double-tap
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
                        .pointerInput(Unit) {
                            detectTransformGestures { centroid, pan, gestureZoom, _ ->
                                if (mapWidthPx <= 0 || mapHeightPx <= 0) return@detectTransformGestures
                                val oldZoom = zoomFloat
                                val zoomDelta = if (gestureZoom > 0f && gestureZoom != 1f) {
                                    ln(gestureZoom.toDouble()) / LN2
                                } else {
                                    0.0
                                }
                                val newZoom = (oldZoom + zoomDelta).coerceIn(
                                    MapTileFetcher.MIN_DISPLAY_ZOOM,
                                    MapTileFetcher.MAX_DISPLAY_ZOOM
                                )
                                val actualScale = 2.0.pow(newZoom - oldZoom)
                                val halfW = mapWidthPx / 2.0
                                val halfH = mapHeightPx / 2.0
                                val dx = centroid.x - halfW
                                val dy = centroid.y - halfH

                                val (cx, cy) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, oldZoom)
                                val newCx = (cx + dx - pan.x) * actualScale - dx
                                val newCy = (cy + dy - pan.y) * actualScale - dy
                                val (newLat, newLng) = MapTileFetcher.worldPxToLatLng(newCx, newCy, newZoom)

                                zoomFloat = newZoom
                                pickedLat = newLat
                                pickedLng = newLng
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { offset ->
                                    if (mapWidthPx > 0 && mapHeightPx > 0) {
                                        val dx = offset.x - (mapWidthPx / 2.0)
                                        val dy = offset.y - (mapHeightPx / 2.0)
                                        val (wx, wy) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, zoomFloat)
                                        val (newLat, newLng) = MapTileFetcher.worldPxToLatLng(
                                            wx + dx,
                                            wy + dy,
                                            zoomFloat
                                        )
                                        pickedLat = newLat
                                        pickedLng = newLng
                                    }
                                },
                                onDoubleTap = { offset ->
                                    if (mapWidthPx > 0 && mapHeightPx > 0) {
                                        val oldZoom = zoomFloat
                                        val newZoom = (oldZoom + 1.0).coerceAtMost(MapTileFetcher.MAX_DISPLAY_ZOOM)
                                        val dx = offset.x - (mapWidthPx / 2.0)
                                        val dy = offset.y - (mapHeightPx / 2.0)
                                        val (wx, wy) = MapTileFetcher.latLngToWorldPx(pickedLat, pickedLng, oldZoom)
                                        val (tapLat, tapLng) = MapTileFetcher.worldPxToLatLng(
                                            wx + dx,
                                            wy + dy,
                                            oldZoom
                                        )
                                        zoomFloat = newZoom
                                        pickedLat = tapLat
                                        pickedLng = tapLng
                                    }
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        // Read version counter so arriving tiles trigger Canvas invalidation cleanly
                        @Suppress("UNUSED_VARIABLE")
                        val renderTick = tileVersion

                        val halfW = size.width / 2.0
                        val halfH = size.height / 2.0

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

                        // Draw visible fetched tiles (smoothly scaled for fractional zoom / overzoom)
                        val filterQuality = if (tileScale > 1.01) FilterQuality.Medium else FilterQuality.Low
                        for ((tx, ty, wrappedX) in visibleTiles) {
                            val key = "${mapStyle.name}/$tileZoom/$wrappedX/$ty"
                            val screenX = (tx * displayTileSize - centerWorldX + halfW).roundToInt()
                            val screenY = (ty * displayTileSize - centerWorldY + halfH).roundToInt()
                            val nextX = ((tx + 1) * displayTileSize - centerWorldX + halfW).roundToInt()
                            val nextY = ((ty + 1) * displayTileSize - centerWorldY + halfH).roundToInt()
                            val dstW = (nextX - screenX).coerceAtLeast(1)
                            val dstH = (nextY - screenY).coerceAtLeast(1)

                            val img = loadedTiles[key]
                            if (img != null) {
                                drawImage(
                                    image = img,
                                    dstOffset = IntOffset(screenX, screenY),
                                    dstSize = IntSize(dstW, dstH),
                                    filterQuality = filterQuality
                                )
                            } else {
                                val fallback = MapTileFetcher.findFallbackTile(tileZoom, wrappedX, ty, mapStyle)
                                if (fallback != null && !fallback.bitmap.isRecycled) {
                                    val fbImg = fallbackImageCache.getOrPut(fallback.bitmap) {
                                        if (fallbackImageCache.size > 48) fallbackImageCache.clear()
                                        fallback.bitmap.asImageBitmap()
                                    }
                                    drawImage(
                                        image = fbImg,
                                        srcOffset = IntOffset(fallback.srcRect.left, fallback.srcRect.top),
                                        srcSize = IntSize(fallback.srcRect.width(), fallback.srcRect.height()),
                                        dstOffset = IntOffset(screenX, screenY),
                                        dstSize = IntSize(dstW, dstH),
                                        filterQuality = FilterQuality.Medium
                                    )
                                }
                            }
                        }

                        // Draw center golden halo + black-amber pin
                        val cx = size.width / 2f
                        val cy = size.height / 2f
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
                                    .clickable {
                                        if (mapStyle != styleOption) {
                                            mapStyle = styleOption
                                            fallbackImageCache.clear()
                                            onStyleChanged(styleOption)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Map credit required by the tile providers
                    Text(
                        text = if (mapStyle == MapLayerStyle.STREET) "© OpenStreetMap contributors" else "© Esri",
                        color = Color(0xFF0B1320),
                        fontSize = 9.sp,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xCCFFFFFF))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )

                    // Subtle loading spinner badge while any visible tile is still loading
                    if (isLoadingTiles) {
                        CircularProgressIndicator(
                            color = SkyAccent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(20.dp)
                        )
                    }

                    // Bottom-right Zoom +/- buttons (up to Z21)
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
                                .clickable {
                                    zoomFloat = (floor(zoomFloat) + 1.0)
                                        .coerceAtMost(MapTileFetcher.MAX_DISPLAY_ZOOM)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("+", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xDD0B1320))
                                .clickable {
                                    zoomFloat = (ceil(zoomFloat) - 1.0)
                                        .coerceAtLeast(MapTileFetcher.MIN_DISPLAY_ZOOM)
                                },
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
