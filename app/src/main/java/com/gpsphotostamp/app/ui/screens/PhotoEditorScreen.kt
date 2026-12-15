package com.gpsphotostamp.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.gpsphotostamp.app.util.ExifMetadataManager
import com.gpsphotostamp.app.util.GeoFormatUtils
import com.gpsphotostamp.app.util.LocationTracker
import com.gpsphotostamp.app.util.MapLayerStyle
import com.gpsphotostamp.app.util.MapTileFetcher
import com.gpsphotostamp.app.util.PhotoStampRenderer
import com.gpsphotostamp.app.util.WeatherFetcher
import com.gpsphotostamp.app.util.AppScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

@Composable
fun PhotoEditorScreen(
    externalUriToEdit: Uri?,
    onExternalUriConsumed: () -> Unit,
    liveLocation: GeoLocationData,
    stampConfig: StampConfig,
    strings: AppStrings,
    onOpenStampConfig: () -> Unit,
    onMapStyleChanged: (MapLayerStyle) -> Unit = {},
    onPhotoSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoadingPhoto by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isSearchingPlace by remember { mutableStateOf(false) }

    var hadOriginalGps by remember { mutableStateOf(false) }
    var hadOriginalTime by remember { mutableStateOf(false) }

    var latText by remember { mutableStateOf("") }
    var lngText by remember { mutableStateOf("") }
    var altText by remember { mutableStateOf("") }
    var addressText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var timestampMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    var windText by remember { mutableStateOf("") }
    var pressureText by remember { mutableStateOf("") }
    var humidityText by remember { mutableStateOf("") }
    var tempText by remember { mutableStateOf("") }
    var isFetchingWeather by remember { mutableStateOf(false) }

    var showMapPicker by remember { mutableStateOf(false) }

    fun populateWeatherFor(lat: Double, lng: Double) {
        // A photo from another day must not get today's weather; the fields stay editable by hand
        if (!WeatherFetcher.isCurrentFor(timestampMillis)) return
        isFetchingWeather = true
        scope.launch {
            val w = WeatherFetcher.fetchCurrentWeather(lat, lng)
            isFetchingWeather = false
            if (w != null) {
                w.windKmh?.let { windText = String.format(Locale.US, "%.0f", it) }
                w.pressureHpa?.let { pressureText = String.format(Locale.US, "%.0f", it) }
                w.humidityPercent?.let { humidityText = it.toString() }
                w.temperatureC?.let { tempText = String.format(Locale.US, "%.0f", it) }
            }
        }
    }

    fun loadUriIntoEditor(uri: Uri) {
        selectedUri = uri
        isLoadingPhoto = true
        scope.launch {
            val (bmp, meta) = coroutineScope {
                val bmpJob = async { PhotoStampRenderer.loadBitmapFromUri(context, uri, maxDim = 1600) }
                val metaJob = async {
                    withContext(Dispatchers.IO) { ExifMetadataManager.readMetadata(context, uri) }
                }
                bmpJob.await() to metaJob.await()
            }
            previewBitmap = bmp
            hadOriginalGps = meta.hasExistingGps
            hadOriginalTime = meta.hasExistingTimestamp

            latText = meta.latitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty()
            lngText = meta.longitude?.let { String.format(Locale.US, "%.6f", it) }.orEmpty()
            altText = meta.altitudeMeters?.let { String.format(Locale.US, "%.1f", it) }.orEmpty()
            addressText = meta.address
            noteText = meta.note
            timestampMillis = meta.timestampMillis
            isLoadingPhoto = false

            // Auto-reverse geocode & weather in parallel if EXIF had lat/lng
            if (meta.latitude != null && meta.longitude != null) {
                populateWeatherFor(meta.latitude, meta.longitude)
                if (meta.address.isBlank()) {
                    launch {
                        val resolved = LocationTracker.reverseGeocode(context, meta.latitude, meta.longitude)
                        if (resolved.isNotBlank()) {
                            addressText = resolved
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(externalUriToEdit) {
        if (externalUriToEdit != null) {
            loadUriIntoEditor(externalUriToEdit)
            onExternalUriConsumed()
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            loadUriIntoEditor(uri)
        }
    }

    val parsedLat = GeoFormatUtils.parseCoordinateInput(latText)
    val parsedLng = GeoFormatUtils.parseCoordinateInput(lngText)
    val parsedAlt = GeoFormatUtils.parseCoordinateInput(altText)
    val validCoords = parsedLat != null && parsedLng != null &&
        GeoFormatUtils.isValidLatLng(parsedLat, parsedLng)

    val parsedWeather = WeatherData(
        windKmh = GeoFormatUtils.parseCoordinateInput(windText),
        pressureHpa = GeoFormatUtils.parseCoordinateInput(pressureText),
        humidityPercent = GeoFormatUtils.parseCoordinateInput(humidityText)?.toInt(),
        temperatureC = GeoFormatUtils.parseCoordinateInput(tempText)
    )

    val currentPreviewMetadata = PhotoStampMetadata(
        latitude = if (validCoords) parsedLat else null,
        longitude = if (validCoords) parsedLng else null,
        altitudeMeters = parsedAlt,
        address = addressText,
        timestampMillis = timestampMillis,
        note = noteText,
        weather = parsedWeather,
        hasExistingGps = hadOriginalGps,
        hasExistingTimestamp = hadOriginalTime
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Import button row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { galleryPicker.launch("image/*") },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = SkyAccent)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.importFromGallery, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onOpenStampConfig) {
                Icon(Icons.Filled.Settings, contentDescription = strings.stampSettings, modifier = Modifier.size(18.dp))
            }
        }

        if (selectedUri == null) {
            // Empty prompt card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceCard,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocationOn,
                        contentDescription = null,
                        tint = SkyAccent,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = strings.pickPhotoPrompt,
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.pickPhotoSubPrompt,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return
        }

        // Photo Live Preview with real-time stamp overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(
                    previewBitmap?.let {
                        (it.width.toFloat() / it.height.toFloat()).coerceIn(0.65f, 1.8f)
                    } ?: 1.1f
                )
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(1.dp, Color(0xFF283A56), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (isLoadingPhoto) {
                CircularProgressIndicator(color = SkyAccent)
            } else if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap!!.asImageBitmap(),
                    contentDescription = "Selected photo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                StampOverlayCard(
                    metadata = currentPreviewMetadata,
                    config = stampConfig,
                    modifier = Modifier
                        .align(
                            if (stampConfig.position == StampPosition.TOP) {
                                Alignment.TopCenter
                            } else {
                                Alignment.BottomCenter
                            }
                        )
                        .padding(8.dp)
                )
            }
        }

        // EXIF detection status badge
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (hadOriginalGps) Color(0x2822C55E) else Color(0x28F97316),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Text(
                    text = if (hadOriginalGps) "✓ ${strings.existingExifFound}" else "⚠ ${strings.noExifGps}",
                    color = if (hadOriginalGps) EmeraldOk else OrangeAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (!hadOriginalTime) {
                    Text(
                        text = "• ${strings.noExifTime}",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        // Geolocation Editing Section
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceDark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Quick GPS & Map buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val lat = liveLocation.latitude
                            val lng = liveLocation.longitude
                            if (lat != null && lng != null) {
                                latText = String.format(Locale.US, "%.6f", lat)
                                lngText = String.format(Locale.US, "%.6f", lng)
                                liveLocation.altitudeMeters?.let {
                                    altText = String.format(Locale.US, "%.1f", it)
                                }
                                if (liveLocation.address.isNotBlank()) {
                                    addressText = liveLocation.address
                                } else {
                                    scope.launch {
                                        val addr = LocationTracker.reverseGeocode(context, lat, lng)
                                        if (addr.isNotBlank()) addressText = addr
                                    }
                                }
                                populateWeatherFor(lat, lng)
                            } else {
                                Toast.makeText(context, strings.gpsSearching, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.useCurrentGps, fontSize = 12.sp, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { showMapPicker = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.pickOnMap, fontSize = 12.sp, maxLines = 1)
                    }
                }

                // Place search bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(strings.searchPlaceHint, fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !isSearchingPlace && searchQuery.isNotBlank(),
                        onClick = {
                            isSearchingPlace = true
                            scope.launch {
                                val found = LocationTracker.searchPlace(context, searchQuery)
                                isSearchingPlace = false
                                if (found != null) {
                                    latText = String.format(Locale.US, "%.6f", found.first)
                                    lngText = String.format(Locale.US, "%.6f", found.second)
                                    val plusCode = com.gpsphotostamp.app.util.PlusCodeUtils.encodeShort(found.first, found.second)
                                    addressText = if (found.third.isBlank()) {
                                        "$plusCode, $searchQuery"
                                    } else if (found.third.contains("+")) {
                                        found.third
                                    } else {
                                        "$plusCode, ${found.third}"
                                    }
                                    populateWeatherFor(found.first, found.second)
                                } else {
                                    Toast.makeText(context, strings.placeNotFound, Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceCard)
                    ) {
                        if (isSearchingPlace) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = strings.searchBtn, tint = SkyAccent)
                        }
                    }
                }

                // Lat / Lng inputs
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

                OutlinedTextField(
                    value = altText,
                    onValueChange = { altText = it },
                    label = { Text(strings.altitudeLabel, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    label = { Text(strings.addressLabel, fontSize = 12.sp) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(strings.noteLabel, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Weather Editing Section (Wind, Pressure, Humidity, Temperature)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceDark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.weatherSection,
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        enabled = validCoords && !isFetchingWeather,
                        onClick = {
                            if (parsedLat != null && parsedLng != null) {
                                populateWeatherFor(parsedLat, parsedLng)
                            }
                        }
                    ) {
                        if (isFetchingWeather) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Text(strings.fetchWeatherBtn, fontSize = 11.sp)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = windText,
                        onValueChange = { windText = it },
                        label = { Text(strings.windLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = pressureText,
                        onValueChange = { pressureText = it },
                        label = { Text(strings.pressureLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = humidityText,
                        onValueChange = { humidityText = it },
                        label = { Text(strings.humidityLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = tempText,
                        onValueChange = { tempText = it },
                        label = { Text(strings.tempLabel, fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Timestamp Editing Section
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = SurfaceDark,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.DateRange,
                        contentDescription = null,
                        tint = SkyAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.timestampSection,
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = GeoFormatUtils.formatDisplayDateTime(
                        timestampMillis,
                        stampConfig.dateFormat.pattern
                    ),
                    color = SkyAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard, RoundedCornerShape(8.dp))
                        .padding(10.dp)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                            DatePickerDialog(
                                context,
                                { _, y, m, d ->
                                    cal.set(Calendar.YEAR, y)
                                    cal.set(Calendar.MONTH, m)
                                    cal.set(Calendar.DAY_OF_MONTH, d)
                                    timestampMillis = cal.timeInMillis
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
                            val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
                            TimePickerDialog(
                                context,
                                { _, h, min ->
                                    cal.set(Calendar.HOUR_OF_DAY, h)
                                    cal.set(Calendar.MINUTE, min)
                                    timestampMillis = cal.timeInMillis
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

                    OutlinedButton(
                        onClick = { timestampMillis = System.currentTimeMillis() }
                    ) {
                        Text(strings.setNow, fontSize = 12.sp)
                    }
                }
            }
        }

        // Save Final Stamped Photo Button
        Button(
            enabled = !isSaving && selectedUri != null,
            onClick = {
                val uri = selectedUri ?: return@Button
                val hasPartialCoords = (latText.isNotBlank() || lngText.isNotBlank()) && !validCoords
                if (hasPartialCoords) {
                    Toast.makeText(context, strings.invalidCoords, Toast.LENGTH_LONG).show()
                    return@Button
                }
                isSaving = true
                val appCtx = context.applicationContext
                // App-wide scope: leaving this tab must not cancel the save
                AppScope.main.launch {
                    val saved = PhotoStampRenderer.saveUriPhotoToGallery(
                        context = appCtx,
                        sourceUri = uri,
                        metadata = currentPreviewMetadata,
                        config = stampConfig,
                        filePrefix = "GPS_STAMP_EDIT"
                    )
                    isSaving = false
                    if (saved != null) {
                        Toast.makeText(appCtx, strings.savedSuccess, Toast.LENGTH_LONG).show()
                        onPhotoSaved()
                    } else {
                        Toast.makeText(appCtx, strings.saveError, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldOk)
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.savingText, color = Color.White, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    text = strings.saveStampedPhoto,
                    color = Color(0xFF042211),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showMapPicker) {
        val initLat = parsedLat ?: liveLocation.latitude ?: 28.613939
        val initLng = parsedLng ?: liveLocation.longitude ?: 77.209021
        InteractiveMapPickerDialog(
            initialLat = initLat,
            initialLng = initLng,
            strings = strings,
            initialStyle = stampConfig.mapStyle,
            onStyleChanged = onMapStyleChanged,
            onDismiss = { showMapPicker = false },
            onLocationPicked = { lat, lng ->
                latText = String.format(Locale.US, "%.6f", lat)
                lngText = String.format(Locale.US, "%.6f", lng)
                showMapPicker = false
                // Pre-warm map thumbnail, address, and weather in parallel immediately
                scope.launch {
                    MapTileFetcher.fetchMapThumbnail(
                        lat = lat,
                        lng = lng,
                        zoom = MapTileFetcher.DEFAULT_ZOOM,
                        outputSizePx = MapTileFetcher.THUMBNAIL_OUTPUT_PX,
                        style = stampConfig.mapStyle
                    )
                }
                scope.launch {
                    val resolved = LocationTracker.reverseGeocode(context, lat, lng)
                    if (resolved.isNotBlank()) addressText = resolved
                }
                populateWeatherFor(lat, lng)
            }
        )
    }
}
