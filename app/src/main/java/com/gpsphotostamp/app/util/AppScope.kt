package com.gpsphotostamp.app.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Lives as long as the app process. Saving a photo runs here, so switching tabs (which removes
 * the screen and cancels its own coroutine scope) can no longer stop a save half-way.
 */
object AppScope {
    val main: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
