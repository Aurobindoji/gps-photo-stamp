package com.gpsphotostamp.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.Http
import com.gpsphotostamp.app.data.LocationSource
import com.gpsphotostamp.app.data.MiniMaps
import com.gpsphotostamp.app.data.PhotoImporter
import com.gpsphotostamp.app.data.PhotoStore
import com.gpsphotostamp.app.data.Places
import com.gpsphotostamp.app.data.Settings
import com.gpsphotostamp.app.data.TileStore
import com.gpsphotostamp.app.data.Updater
import com.gpsphotostamp.app.data.WeatherService
import com.gpsphotostamp.app.stamp.PhotoSaver
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Holds the parts that all screens share. Each is only created when it is first used. */
class App : Application() {

    /** For work that must finish even when its screen is gone, such as saving a photo. */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, e -> AppLog.w("App", "Background work failed", e) },
    )

    val settings by lazy { Settings(this) }
    val location by lazy { LocationSource(this) }
    val places by lazy { Places(this) }
    val weather by lazy { WeatherService(http) }
    val tiles by lazy { TileStore(cacheDir, http) }
    val miniMaps by lazy { MiniMaps(tiles) }
    val photos by lazy { PhotoStore(this) }
    val importer by lazy { PhotoImporter(this) }
    val saver by lazy { PhotoSaver(this, photos, miniMaps, weather) }
    val updater by lazy { Updater(this, http, settings, scope) }

    // The map servers ask every app to say who it is and where its makers can be reached
    private val http by lazy {
        Http("GPSPhotoStamp/${BuildConfig.VERSION_NAME} (Android; +https://github.com/Aurobindoji/gps-photo-stamp)")
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.start(this)
        scope.launch(Dispatchers.IO) {
            delay(5_000)              // not while the app is starting
            FestivalIcon.scheduleNext(this@App)
            // Left behind by version 1
            for (old in arrayOf("map_tiles", "map_tiles_v2", "updates", "app_share", "shared")) File(cacheDir, old).deleteRecursively()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) tiles.trimMemory()
    }
}

val Context.app: App get() = applicationContext as App
