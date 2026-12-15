package com.gpsphotostamp.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.TextureView
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.gpsphotostamp.app.camera.Camera2Controller
import com.gpsphotostamp.app.camera.FlashMode
import com.gpsphotostamp.app.model.GeoLocationData
import com.gpsphotostamp.app.model.PhotoStampMetadata
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampPosition
import com.gpsphotostamp.app.model.WeatherData
import com.gpsphotostamp.app.ui.AppStrings
import com.gpsphotostamp.app.ui.components.InteractiveMapPickerDialog
import com.gpsphotostamp.app.ui.components.StampOverlayCard
import com.gpsphotostamp.app.ui.theme.EmeraldOk
import com.gpsphotostamp.app.ui.theme.OrangeAccent
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.SurfaceCard
import com.gpsphotostamp.app.ui.theme.SurfaceDark
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.ui.theme.TextSecondary
import com.gpsphotostamp.app.util.GeoFormatUtils
import com.gpsphotostamp.app.util.LocationTracker
import com.gpsphotostamp.app.util.MapLayerStyle
import com.gpsphotostamp.app.util.PhotoStampRenderer
import com.gpsphotostamp.app.util.WeatherFetcher
import com.gpsphotostamp.app.util.AppScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

@Composable
fun CameraCaptureScreen(
    hasCameraPermission: Boolean,
    hasLocationPermission: Boolean,
    liveLocation: GeoLocationData,
    stampConfig: StampConfig,
    strings: AppStrings,
    onRequestPermissions: () -> Unit,
    onOpenStampConfig: () -> Unit,
    onMapStyleChanged: (MapLayerStyle) -> Unit = {},
    onPhotoSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var liveTimeMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            liveTimeMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    // Optional manual override for camera capture (geolocation + timestamp + note)
    var useManualOverride by remember { mutableStateOf(false) }
    var manualLat by remember { mutableStateOf<Double?>(null) }
    var manualLng by remember { mutableStateOf<Double?>(null) }
    var manualAlt by remember { mutableStateOf<Double?>(null) }
    var manualAddress by remember { mutableStateOf("") }
    var manualNote by remember { mutableStateOf("") }
    var manualTimeMillis by remember { mutableStateOf<Long?>(null) }

    var showOverrideDialog by remember { mutableStateOf(false) }
    var isSavingCapture by remember { mutableStateOf(false) }
    var flashMode by remember { mutableStateOf(FlashMode.AUTO) }
    var flashSupported by remember { mutableStateOf(true) }
    var liveWeather by remember { mutableStateOf(WeatherData()) }

    val activeLat = if (useManualOverride && manualLat != null) manualLat else liveLocation.latitude
    val activeLng = if (useManualOverride && manualLng != null) manualLng else liveLocation.longitude

    LaunchedEffect(activeLat, activeLng) {
        if (activeLat != null && activeLng != null) {
            val fetched = WeatherFetcher.fetchCurrentWeather(activeLat, activeLng)
            if (fetched != null) liveWeather = fetched
        }
    }

    val effectiveMetadata = PhotoStampMetadata(
        latitude = activeLat,
        longitude = activeLng,
        altitudeMeters = if (useManualOverride && manualAlt != null) manualAlt else liveLocation.altitudeMeters,
        address = if (useManualOverride && manualAddress.isNotBlank()) manualAddress else liveLocation.address,
        timestampMillis = if (useManualOverride && manualTimeMillis != null) manualTimeMillis!! else liveTimeMillis,
        note = manualNote,
        // Today's weather is not stamped on a photo whose time was set back by hand
        weather = if (WeatherFetcher.isCurrentFor(if (useManualOverride && manualTimeMillis != null) manualTimeMillis!! else liveTimeMillis)) liveWeather else WeatherData()
    )

    if (!hasCameraPermission) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Filled.LocationOn,
                contentDescription = null,
                tint = SkyAccent,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = strings.cameraPermNeeded,
                color = TextPrimary,
                fontSize = 16.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onRequestPermissions,
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
            ) {
                Text(strings.grantPermissions, fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    val controller = remember { Camera2Controller(context) }
    val lifecycleOwner = LocalLifecycleOwner.current

    // Release the camera when the app goes to the background (Home, another app) and open it again
    // on return; a camera kept open across onPause comes back as a black preview
    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    controller.closeCamera()
                    isSavingCapture = false
                }
                Lifecycle.Event.ON_RESUME -> controller.startIfReady()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(controller) {
        controller.onCameraStateChanged = { _, flash, supported ->
            flashMode = flash
            flashSupported = supported
        }
        controller.onCameraError = { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
        onDispose {
            controller.closeCamera()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Live Camera2 TextureView
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).also { tv ->
                    controller.attachTextureView(tv)
                }
            },
            update = {
                controller.startIfReady()
            }
        )

        // Top HUD Status Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // GPS status pill: "locked" only for an accurate and recent fix
            var nowElapsed by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
            LaunchedEffect(Unit) {
                while (true) {
                    kotlinx.coroutines.delay(2000L)
                    nowElapsed = android.os.SystemClock.elapsedRealtime()
                }
            }
            val gpsLocked = LocationTracker.isLocked(liveLocation, nowElapsed)
            val gpsText = when {
                useManualOverride -> strings.gpsManual
                !hasLocationPermission -> strings.noLocationPerm
                gpsLocked -> {
                    val acc = liveLocation.accuracyMeters?.let { " ±${it.toInt()}m" }.orEmpty()
                    "${strings.gpsLocked}$acc"
                }
                liveLocation.hasCoordinates -> {
                    val acc = liveLocation.accuracyMeters?.let { " ±${it.toInt()}m" }.orEmpty()
                    "${strings.gpsWeak}$acc"
                }
                else -> strings.gpsSearching
            }
            val gpsDotColor = when {
                useManualOverride -> OrangeAccent
                gpsLocked -> EmeraldOk
                else -> Color(0xFFFACC15)
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xAA0B1320))
                    .clickable {
                        if (!hasLocationPermission) onRequestPermissions() else showOverrideDialog = true
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(gpsDotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = gpsText,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // Flash + Settings buttons
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (flashSupported) {
                    val flashLabel = when (flashMode) {
                        FlashMode.AUTO -> "⚡ ${strings.flashAuto}"
                        FlashMode.ON -> "⚡ ${strings.flashOn}"
                        FlashMode.OFF -> "⚡ ${strings.flashOff}"
                    }
                    Text(
                        text = flashLabel,
                        color = if (flashMode == FlashMode.ON) OrangeAccent else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xAA0B1320))
                            .clickable { controller.cycleFlash() }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                IconButton(
                    onClick = onOpenStampConfig,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA0B1320))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = strings.stampSettings,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Live Stamp Preview Overlay (Top or Bottom)
        val overlayAlignment = if (stampConfig.position == StampPosition.TOP) {
            Alignment.TopCenter
        } else {
            Alignment.BottomCenter
        }
        val overlayPaddingTop = if (stampConfig.position == StampPosition.TOP) 56.dp else 0.dp
        val overlayPaddingBottom = if (stampConfig.position == StampPosition.BOTTOM) 118.dp else 0.dp

        StampOverlayCard(
            metadata = effectiveMetadata,
            config = stampConfig,
            modifier = Modifier
                .align(overlayAlignment)
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    top = overlayPaddingTop,
                    bottom = overlayPaddingBottom
                )
                .clickable { showOverrideDialog = true }
        )

        // Bottom Capture Controls Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color(0xB80B1320))
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Quick Edit Location / Time button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showOverrideDialog = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = strings.editCameraStamp,
                    tint = if (useManualOverride) OrangeAccent else SkyAccent,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = if (useManualOverride) strings.gpsManual else strings.editCameraStamp,
                    color = Color.White,
                    fontSize = 10.sp
                )
            }

            // Shutter Button
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .border(4.dp, Color.White, CircleShape)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (isSavingCapture) SkyAccent else Color.White)
                    .clickable(enabled = !isSavingCapture) {
                        isSavingCapture = true
                        val snapshotMetadata = effectiveMetadata
                        val snapshotConfig = stampConfig
                        controller.capturePhoto(
                            onCaptured = { bytes, rotation, isFront ->
                                // App-wide scope: switching tabs right after the shutter must not lose the photo
                                val appCtx = context.applicationContext
                                AppScope.main.launch {
                                    val bmp = PhotoStampRenderer.decodeJpegBytes(
                                        bytes = bytes,
                                        rotationDegrees = rotation,
                                        mirrorHorizontal = isFront,
                                        mutable = true
                                    )
                                    val savedUri = if (bmp != null) {
                                        val uri = PhotoStampRenderer.savePhotoToGallery(
                                            context = appCtx,
                                            bitmap = bmp,
                                            metadata = snapshotMetadata,
                                            config = snapshotConfig,
                                            filePrefix = "GPS_STAMP_CAM",
                                            mutateInPlace = true
                                        )
                                        if (!bmp.isRecycled) bmp.recycle()
                                        uri
                                    } else {
                                        null
                                    }
                                    isSavingCapture = false
                                    if (savedUri != null) {
                                        Toast.makeText(appCtx, strings.captureSaved, Toast.LENGTH_SHORT).show()
                                        onPhotoSaved()
                                    } else {
                                        Toast.makeText(appCtx, strings.captureFailed, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onError = { err ->
                                scope.launch {
                                    isSavingCapture = false
                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isSavingCapture) {
                    CircularProgressIndicator(
                        color = Color(0xFF0B1320),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Switch Camera Button
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { controller.switchCamera() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Flip",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "Flip",
                    color = Color.White,
                    fontSize = 10.sp
                )
            }
        }
    }

    if (showOverrideDialog) {
        CameraOverrideDialog(
            currentMetadata = effectiveMetadata,
            currentMapStyle = stampConfig.mapStyle,
            onMapStyleChanged = onMapStyleChanged,
            strings = strings,
            onDismiss = { showOverrideDialog = false },
            onResetToLive = {
                useManualOverride = false
                manualLat = null
                manualLng = null
                manualAlt = null
                manualAddress = ""
                manualTimeMillis = null
                showOverrideDialog = false
            },
            onApply = { lat, lng, alt, addr, note, timeMillis ->
                manualLat = lat
                manualLng = lng
                manualAlt = alt
                manualAddress = addr
                manualNote = note
                manualTimeMillis = timeMillis
                useManualOverride = true
                showOverrideDialog = false
            }
        )
    }
}

@Composable
private fun CameraOverrideDialog(
    currentMetadata: PhotoStampMetadata,
    currentMapStyle: MapLayerStyle,
    onMapStyleChanged: (MapLayerStyle) -> Unit,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onResetToLive: () -> Unit,
    onApply: (Double?, Double?, Double?, String, String, Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var latText by remember {
        mutableStateOf(currentMetadata.latitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty())
    }
    var lngText by remember {
        mutableStateOf(currentMetadata.longitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty())
    }
    var altText by remember {
        mutableStateOf(currentMetadata.altitudeMeters?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }
    var addrText by remember { mutableStateOf(currentMetadata.address) }
    var noteText by remember { mutableStateOf(currentMetadata.note) }
    var timeMillis by remember { mutableLongStateOf(currentMetadata.timestampMillis) }
    var showMap by remember { mutableStateOf(false) }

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
                    text = strings.customOverrideTitle,
                    color = TextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text(strings.latitudeLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text(strings.longitudeLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedButton(
                    onClick = { showMap = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.pickOnMap)
                }

                OutlinedTextField(
                    value = altText,
                    onValueChange = { altText = it },
                    label = { Text(strings.altitudeLabel, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = addrText,
                    onValueChange = { addrText = it },
                    label = { Text(strings.addressLabel, fontSize = 12.sp) },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(strings.noteLabel, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = GeoFormatUtils.formatDisplayDateTime(timeMillis, "dd MMM yyyy, hh:mm:ss a"),
                    color = SkyAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = timeMillis }
                            DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    cal.set(Calendar.YEAR, y)
                                    cal.set(Calendar.MONTH, m)
                                    cal.set(Calendar.DAY_OF_MONTH, d)
                                    timeMillis = cal.timeInMillis
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.pickDate, fontSize = 12.sp)
                    }

                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = timeMillis }
                            TimePickerDialog(
                                context,
                                { _, h, min ->
                                    cal.set(Calendar.HOUR_OF_DAY, h)
                                    cal.set(Calendar.MINUTE, min)
                                    timeMillis = cal.timeInMillis
                                },
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE),
                                false
                            ).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.pickTime, fontSize = 12.sp)
                    }
                }

                OutlinedButton(
                    onClick = onResetToLive,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(strings.resetToLive, color = EmeraldOk)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(strings.cancelBtn)
                    }
                    Button(
                        onClick = {
                            val parsedLat = GeoFormatUtils.parseCoordinateInput(latText)
                            val parsedLng = GeoFormatUtils.parseCoordinateInput(lngText)
                            if ((parsedLat != null || parsedLng != null) &&
                                (parsedLat == null || parsedLng == null || !GeoFormatUtils.isValidLatLng(parsedLat, parsedLng))
                            ) {
                                Toast.makeText(context, strings.invalidCoords, Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val parsedAlt = GeoFormatUtils.parseCoordinateInput(altText)
                            onApply(parsedLat, parsedLng, parsedAlt, addrText, noteText, timeMillis)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
                    ) {
                        Text(strings.applyBtn, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showMap) {
        val initLat = GeoFormatUtils.parseCoordinateInput(latText) ?: 28.613939
        val initLng = GeoFormatUtils.parseCoordinateInput(lngText) ?: 77.209021
        InteractiveMapPickerDialog(
            initialLat = initLat,
            initialLng = initLng,
            strings = strings,
            initialStyle = currentMapStyle,
            onStyleChanged = onMapStyleChanged,
            onDismiss = { showMap = false },
            onLocationPicked = { lat, lng ->
                latText = String.format(Locale.US, "%.6f", lat)
                lngText = String.format(Locale.US, "%.6f", lng)
                showMap = false
                scope.launch {
                    val resolved = LocationTracker.reverseGeocode(context, lat, lng)
                    if (resolved.isNotBlank()) addrText = resolved
                }
            }
        )
    }
}
