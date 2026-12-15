package com.gpsphotostamp.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.ui.EnglishStrings
import com.gpsphotostamp.app.ui.HindiStrings
import com.gpsphotostamp.app.ui.components.AppUpdateDialog
import com.gpsphotostamp.app.ui.components.SplashOverlay
import com.gpsphotostamp.app.ui.components.StampConfigDialog
import com.gpsphotostamp.app.ui.screens.CameraCaptureScreen
import com.gpsphotostamp.app.ui.screens.PhotoEditorScreen
import com.gpsphotostamp.app.ui.screens.SavedGalleryScreen
import com.gpsphotostamp.app.ui.theme.EmeraldOk
import com.gpsphotostamp.app.ui.theme.GpsPhotoTheme
import com.gpsphotostamp.app.ui.theme.MidnightBg
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.SurfaceCard
import com.gpsphotostamp.app.ui.theme.SurfaceDark
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.util.AppUpdater
import com.gpsphotostamp.app.util.LocationTracker
import com.gpsphotostamp.app.util.SettingsStore
import com.gpsphotostamp.app.util.MapTileFetcher
import com.gpsphotostamp.app.util.UpdateCheckResult

class MainActivity : ComponentActivity() {

    private lateinit var locationTracker: LocationTracker

    override fun onStop() {
        super.onStop()
        // Change the launcher icon only while the app is in the background (festival icons).
        FestivalIcon.apply(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FestivalIcon.scheduleNext(applicationContext)
        MapTileFetcher.initDiskCache(applicationContext)
        locationTracker = LocationTracker(applicationContext)

        setContent {
            GpsPhotoTheme {
                GpsPhotoAppRoot(locationTracker = locationTracker)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (locationTracker.hasLocationPermission()) {
            locationTracker.startTracking()
        }
    }

    override fun onPause() {
        super.onPause()
        locationTracker.stopTracking()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GpsPhotoAppRoot(locationTracker: LocationTracker) {
    val context = LocalContext.current

    var isHindi by remember { mutableStateOf(SettingsStore.loadHindi(context)) }
    LaunchedEffect(isHindi) { SettingsStore.saveHindi(context, isHindi) }
    val strings = if (isHindi) HindiStrings else EnglishStrings

    var selectedTab by remember { mutableIntStateOf(0) }
    var stampConfig by remember { mutableStateOf(SettingsStore.loadConfig(context)) }
    LaunchedEffect(stampConfig) { SettingsStore.saveConfig(context, stampConfig) }
    var showStampConfigDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showSplash by remember { mutableStateOf(true) }
    var latestUpdateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var galleryRefreshCounter by remember { mutableIntStateOf(0) }
    var pendingEditorUri by remember { mutableStateOf<Uri?>(null) }
    val currentVersion = BuildConfig.VERSION_NAME

    // Silently check GitHub Releases once on startup to show an update badge if newer exists
    LaunchedEffect(Unit) {
        val result = AppUpdater.checkForUpdate(currentVersion)
        if (result is UpdateCheckResult.UpdateAvailable) {
            latestUpdateResult = result
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPermission by remember {
        mutableStateOf(locationTracker.hasLocationPermission())
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_IMAGES)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCameraPermission = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

        hasLocationPermission = locationTracker.hasLocationPermission()
        if (hasLocationPermission) {
            locationTracker.startTracking()
        }
    }

    LaunchedEffect(showSplash) {
        val missing = requiredPermissions.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (!missing) {
            locationTracker.startTracking()
        } else if (!showSplash) {
            permissionLauncher.launch(requiredPermissions)
        }
    }

    DisposableEffect(locationTracker) {
        onDispose {
            locationTracker.stopTracking()
        }
    }

    val liveLocation by locationTracker.locationState.collectAsState()

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
        containerColor = MidnightBg,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.LocationOn,
                            contentDescription = null,
                            tint = SkyAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = strings.appTitle,
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    val hasUpdate = latestUpdateResult is UpdateCheckResult.UpdateAvailable
                    // 1-tap GitHub Update button with live badge when a new version is available
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (hasUpdate) Color(0x3322C55E) else SurfaceCard)
                            .clickable { showUpdateDialog = true }
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        if (hasUpdate) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldOk)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            text = strings.updateBtn,
                            color = if (hasUpdate) EmeraldOk else TextPrimary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    // Instant Hindi / English toggle
                    Text(
                        text = if (isHindi) "EN" else "हिन्दी",
                        color = SkyAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceCard)
                            .clickable { isHindi = !isHindi }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                    IconButton(onClick = { showStampConfigDialog = true }) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = strings.stampSettings,
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = SurfaceDark) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.LocationOn, contentDescription = strings.tabCamera) },
                    label = { Text(strings.tabCamera, fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.Edit, contentDescription = strings.tabEditor) },
                    label = { Text(strings.tabEditor, fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        selectedTab = 2
                        galleryRefreshCounter++
                    },
                    icon = { Icon(Icons.Filled.List, contentDescription = strings.tabGallery) },
                    label = { Text(strings.tabGallery, fontSize = 11.sp) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> CameraCaptureScreen(
                    hasCameraPermission = hasCameraPermission,
                    hasLocationPermission = hasLocationPermission,
                    liveLocation = liveLocation,
                    stampConfig = stampConfig,
                    strings = strings,
                    onRequestPermissions = { permissionLauncher.launch(requiredPermissions) },
                    onOpenStampConfig = { showStampConfigDialog = true },
                    onMapStyleChanged = { stampConfig = stampConfig.copy(mapStyle = it) },
                    onPhotoSaved = { galleryRefreshCounter++ }
                )
                1 -> PhotoEditorScreen(
                    externalUriToEdit = pendingEditorUri,
                    onExternalUriConsumed = { pendingEditorUri = null },
                    liveLocation = liveLocation,
                    stampConfig = stampConfig,
                    strings = strings,
                    onOpenStampConfig = { showStampConfigDialog = true },
                    onMapStyleChanged = { stampConfig = stampConfig.copy(mapStyle = it) },
                    onPhotoSaved = { galleryRefreshCounter++ }
                )
                2 -> SavedGalleryScreen(
                    refreshSignal = galleryRefreshCounter,
                    strings = strings,
                    onEditPhoto = { uri ->
                        pendingEditorUri = uri
                        selectedTab = 1
                    }
                )
            }
        }
    }

    if (showStampConfigDialog) {
        StampConfigDialog(
            config = stampConfig,
            strings = strings,
            currentVersion = currentVersion,
            onConfigChange = { stampConfig = it },
            onCheckUpdate = {
                showStampConfigDialog = false
                showUpdateDialog = true
            },
            onDismiss = { showStampConfigDialog = false }
        )
    }

    if (showUpdateDialog) {
        AppUpdateDialog(
            currentVersion = currentVersion,
            initialResult = latestUpdateResult,
            strings = strings,
            onResultUpdated = { latestUpdateResult = it },
            onDismiss = { showUpdateDialog = false }
        )
    }

        if (showSplash) {
            SplashOverlay(
                versionName = currentVersion,
                appTitle = "GPS Photo Stamp",
                onFinished = { showSplash = false }
            )
        }
    }
}
