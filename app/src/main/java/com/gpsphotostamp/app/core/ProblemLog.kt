package com.gpsphotostamp.app.core

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Wording of the problem log. The app's own lines never say where somebody was, but messages of Android
 * and of the network can: an internet address with the position in it, the name of a file, a text
 * somebody typed. All of that is taken out here, so a log can be handed on without a second thought.
 */
object LogText {
    private const val MAX_LENGTH = 300
    private const val MAX_CAUSES = 4

    private val ADDRESS = Regex("([A-Za-z][A-Za-z0-9+.-]*://[^/\\s\"'<>?#]*)[^\\s\"'<>]*")
    private val FILE = Regex("/(storage|sdcard|data|mnt)/[^:\"']*")
    private val QUOTED = Regex("\"([^\"]*)\"|(?<![A-Za-z0-9])'(.*?)'(?![A-Za-z0-9])")
    private val PLUS_CODE = Regex("[2-9CFGHJMPQRVWX]{4,8}\\+[2-9CFGHJMPQRVWX]{2,3}")
    private val DECIMAL = Regex("\\d+(?:[.,]\\d+)+")
    private val NOT_PLAIN = Regex("[^\\x20-\\x7E]+")

    fun clean(message: String): String = message
        .replace(Regex("\\s+"), " ")
        .replace(ADDRESS, "$1/*")
        .replace(FILE, "/$1/*")
        // A single word is a host name or a camera number, several words are something a person wrote
        .replace(QUOTED) { if (' ' in it.value) "\"*\"" else it.value }
        .replace(PLUS_CODE, "#")
        .replace(DECIMAL, "#")
        .replace(NOT_PLAIN, "*")
        .take(MAX_LENGTH)

    /** What kind of error and its message, in one line. */
    fun brief(error: Throwable): String {
        val name = error.javaClass.name.substringAfterLast('.')
        val message = error.message?.let(::clean).orEmpty()
        return if (message.isBlank()) name else "$name: $message"
    }

    /** The error and its causes, each with the nearest [places] in the code. */
    fun describe(error: Throwable, places: Int): String {
        val text = StringBuilder()
        var next: Throwable? = error
        repeat(MAX_CAUSES) {
            val now = next ?: return text.toString()
            if (text.isNotEmpty()) text.append("\n  caused by ")
            text.append(brief(now))
            now.stackTrace.take(places).forEach { text.append("\n    at ").append(it) }
            next = now.cause
        }
        return text.toString()
    }
}

/**
 * The two files of the log. When the newer one is full it takes the place of the older one, so the log
 * never grows beyond about twice [maxBytes]. Something that fails every few seconds would fill it with
 * the same lines; those are only counted.
 */
class LogBook(private val dir: File, private val maxBytes: Long = 64 * 1024) {
    private val newer = File(dir, "log.txt")
    private val older = File(dir, "log.old.txt")
    private val clock = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private val recent = ArrayDeque<String>()
    private var again = 0
    private var againAt = 0L

    /** Never throws: a log that cannot be written is no reason to stop the app. */
    @Synchronized
    fun add(text: String, at: Long = System.currentTimeMillis()) {
        if (text in recent) {
            again++
            againAt = at
            return
        }
        recent.addLast(text)
        if (recent.size > REMEMBERED) recent.removeFirst()
        val entry = repeated() + "${clock.format(Date(at))} $text\n"
        again = 0
        try {
            dir.mkdirs()
            if (newer.length() > maxBytes) {
                older.delete()
                newer.renameTo(older)
            }
            newer.appendText(entry)
        } catch (_: IOException) {
            // Storage full, for example
        }
    }

    @Synchronized
    fun read(): String = content(older) + content(newer) + repeated()

    private fun content(file: File): String = try {
        file.readText()
    } catch (_: IOException) {
        ""                       // not there yet
    }

    private fun repeated(): String = if (again == 0) "" else "${clock.format(Date(againAt))} (the same again, $again times until now)\n"

    private companion object {
        const val REMEMBERED = 4
    }
}
