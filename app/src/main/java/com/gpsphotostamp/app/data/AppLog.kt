package com.gpsphotostamp.app.data

import android.content.Context
import android.util.Log
import com.gpsphotostamp.app.BuildConfig
import com.gpsphotostamp.app.core.LogBook
import com.gpsphotostamp.app.core.LogText
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Notes what the camera, GPS, saving and the network did, so that a problem on somebody else's phone can
 * be understood. The notes stay in the app's own folder until the user sends or saves them. Never note a
 * position, an address, a typed text or the name of a file; [LogText] takes them out of error messages.
 */
object AppLog {
    // One thread keeps the notes in order and the waiting for the storage away from everything else
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "log").apply { priority = Thread.MIN_PRIORITY } }
    private val states = ConcurrentHashMap<String, String>()
    private var book: LogBook? = null
    private var crashMark: File? = null

    fun start(context: Context) {
        val dir = File(context.filesDir, "log")
        val book = LogBook(dir).also { book = it }
        val mark = File(dir, "crashed").also { crashMark = it }
        val android = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            // The process ends right after this: let the last notes through, then add the crash here and now
            try {
                if (thread.name != "log") worker.submit {}.get(500, TimeUnit.MILLISECONDS)
            } catch (_: Exception) {
            }
            try {
                book.add("E Crash in ${thread.name}: ${LogText.describe(error, CRASH_PLACES)}")
                mark.createNewFile()
            } catch (_: Throwable) {
                // Whatever happens, Android has to hear of the crash
            }
            android?.uncaughtException(thread, error)
        }
        i("App", "Start, version code ${BuildConfig.VERSION_CODE}")
    }

    fun i(tag: String, text: String) {
        Log.i(tag, text)
        worker.execute { book?.add("I $tag: ${LogText.clean(text)}") }
    }

    fun w(tag: String, text: String, error: Throwable? = null) {
        Log.w(tag, text, error)
        worker.execute {
            val reason = if (error != null) " - " + LogText.describe(error, PLACES) else ""
            book?.add("W $tag: ${LogText.clean(text)}$reason")
        }
    }

    /** For what goes on all the time: noted only when the [state] of this [what] is another than before. */
    fun change(tag: String, what: String, state: String, detail: String = "") {
        if (states.put("$tag $what", state) != state) i(tag, "$what: $state$detail")
    }

    /** Everything noted so far. Waits for the storage, so not for the main thread. */
    fun read(): String = worker.submit(Callable { book?.read().orEmpty() }).get()

    /** Whether the app has crashed since this was last asked. */
    fun hasCrashed(): Boolean = crashMark?.delete() == true

    private const val PLACES = 8
    private const val CRASH_PLACES = 30
}
