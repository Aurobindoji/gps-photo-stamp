package com.gpsphotostamp.app.core

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Builds the EXIF block of a JPEG in memory. The block is put into the file while the picture is
 * written, so a photo needs no temporary file and no second pass.
 */
object ExifSegment {
    const val MAKE = 0x010F
    const val MODEL = 0x0110
    const val EXPOSURE_TIME = 0x829A
    const val F_NUMBER = 0x829D
    const val EXPOSURE_PROGRAM = 0x8822
    const val ISO = 0x8827
    const val EXPOSURE_BIAS = 0x9204
    const val METERING_MODE = 0x9207
    const val FLASH = 0x9209
    const val FOCAL_LENGTH = 0x920A
    const val WHITE_BALANCE = 0xA403
    const val FOCAL_LENGTH_35MM = 0xA405
    const val LENS_MAKE = 0xA433
    const val LENS_MODEL = 0xA434

    /** The complete APP1 segment, marker and length included. */
    fun build(
        info: PhotoInfo,
        camera: CameraTags,
        width: Int,
        height: Int,
        software: String,
        zone: TimeZone = TimeZone.getDefault(),
    ): ByteArray {
        val offset = info.utcOffsetMinutes ?: (zone.getOffset(info.timeMillis) / 60_000)
        val taken = ExifTime.format(info.timeMillis, offset)
        val offsetText = ExifTime.formatOffset(offset)

        val main = Ifd().apply {
            ascii(MAKE, camera.texts[MAKE])
            ascii(MODEL, camera.texts[MODEL])
            short(0x0112, 1)                       // Orientation: the pixels are already upright
            rational(0x011A, 72, 1)                // XResolution
            rational(0x011B, 72, 1)                // YResolution
            short(0x0128, 2)                       // ResolutionUnit: inch
            ascii(0x0131, software)
            ascii(0x0132, taken)                   // DateTime
        }
        val exif = Ifd().apply {
            undefined(0x9000, "0232".toByteArray())   // ExifVersion
            ascii(0x9003, taken)                      // DateTimeOriginal
            ascii(0x9004, taken)                      // DateTimeDigitized
            ascii(0x9010, offsetText)                 // OffsetTime, ...Original, ...Digitized
            ascii(0x9011, offsetText)
            ascii(0x9012, offsetText)
            undefined(0x9101, byteArrayOf(1, 2, 3, 0))   // ComponentsConfiguration: YCbCr
            PhotoComment.encode(info.address, info.note)?.let { undefined(0x9286, it) }
            undefined(0xA000, "0100".toByteArray())   // FlashpixVersion
            short(0xA001, 1)                          // ColorSpace: sRGB
            long(0xA002, width.toLong())
            long(0xA003, height.toLong())
            for ((tag, value) in camera.texts) if (tag != MAKE && tag != MODEL) ascii(tag, value)
            for ((tag, value) in camera.integers) short(tag, value)
            for ((tag, value) in camera.decimals) decimal(tag, value, signed = tag == EXPOSURE_BIAS)
        }
        val gps = gpsIfd(info)
        return segment(main, exif, gps)
    }

    private fun gpsIfd(info: PhotoInfo): Ifd? {
        val p = info.position?.takeIf { it.isValid } ?: return null
        val utc = ExifTime.format(info.timeMillis, 0)      // "yyyy:MM:dd HH:mm:ss"
        return Ifd().apply {
            bytes(0x0000, byteArrayOf(2, 3, 0, 0))         // GPSVersionID
            ascii(0x0001, if (p.lat >= 0) "N" else "S")
            degrees(0x0002, p.lat)
            ascii(0x0003, if (p.lng >= 0) "E" else "W")
            degrees(0x0004, p.lng)
            info.altitudeMeters?.takeIf { it.isFinite() && abs(it) < 1_000_000 }?.let {
                bytes(0x0005, byteArrayOf(if (it < 0) 1 else 0))
                rational(0x0006, (abs(it) * 100).roundToLong(), 100)
            }
            val clock = utc.substring(11).split(':').flatMap { listOf(it.toLong(), 1L) }
            rational(0x0007, *clock.toLongArray())         // GPSTimeStamp (UTC)
            ascii(0x0012, "WGS-84")
            info.positionMethod?.let { undefined(0x001B, PhotoComment.ASCII_HEAD + it.toByteArray(Charsets.US_ASCII)) }
            ascii(0x001D, utc.substring(0, 10))            // GPSDateStamp (UTC)
            info.accuracyMeters?.takeIf { it.isFinite() && it >= 0 && it < 1_000_000 }?.let {
                rational(0x001F, (it * 100.0).roundToLong(), 100)   // GPSHPositioningError
            }
        }
    }

    private fun Ifd.degrees(tag: Int, value: Double) {
        // Whole ten-thousandths of a second (3 mm), so the seconds never round up to 60
        val total = (abs(value) * 36_000_000).roundToLong()
        rational(tag, total / 36_000_000, 1, total / 600_000 % 60, 1, total % 600_000, 10_000)
    }

    private fun Ifd.decimal(tag: Int, value: Double, signed: Boolean) {
        if (!value.isFinite() || abs(value) > 1_000_000 || (value < 0 && !signed)) return
        val inverse = if (value > 0 && value < 1) (1 / value).roundToLong() else 0L
        // Exposure times are usually 1/n: keep them exactly so
        if (inverse > 0 && abs(1.0 / inverse - value) < value * 0.005) rational(tag, 1, inverse, signed = signed)
        else rational(tag, (value * 1000).roundToLong(), 1000, signed = signed)
    }

    private fun segment(main: Ifd, exif: Ifd, gps: Ifd?): ByteArray {
        main.long(0x8769, 0)
        if (gps != null) main.long(0x8825, 0)
        val exifAt = 8 + main.size
        val gpsAt = exifAt + exif.size
        main.long(0x8769, exifAt.toLong())
        if (gps != null) main.long(0x8825, gpsAt.toLong())

        val tiff = ByteArrayOutputStream()
        DataOutputStream(tiff).apply {
            writeShort(0x4D4D)       // big endian
            writeShort(42)
            writeInt(8)
            main.writeTo(this, 8)
            exif.writeTo(this, exifAt)
            gps?.writeTo(this, gpsAt)
        }
        val out = ByteArrayOutputStream(tiff.size() + 10)
        val length = 2 + 6 + tiff.size()
        check(length <= 0xFFFF) { "EXIF block too large" }
        DataOutputStream(out).apply {
            writeShort(0xFFE1)
            writeShort(length)
            writeBytes("Exif\u0000\u0000")
            tiff.writeTo(this)
        }
        return out.toByteArray()
    }

    /** One table of tags. Entries are kept sorted by tag number, as the format requires. */
    private class Ifd {
        private class Entry(val type: Int, val count: Int, val data: ByteArray)

        private val entries = TreeMap<Int, Entry>()

        /** Table plus the values that do not fit into it (padded to even length). */
        val size: Int
            get() = 2 + entries.size * 12 + 4 + entries.values.sumOf { if (it.data.size > 4) it.data.size + it.data.size % 2 else 0 }

        fun ascii(tag: Int, text: String?) {
            // The type is 7-bit ASCII; anything else would be misread by other programs
            val clean = text?.filter { it.code in 0x20..0x7E }?.trim()?.take(200)
            if (!clean.isNullOrEmpty()) put(tag, 2, clean.length + 1, clean.toByteArray(Charsets.US_ASCII) + 0)
        }

        fun bytes(tag: Int, value: ByteArray) = put(tag, 1, value.size, value)
        fun undefined(tag: Int, value: ByteArray) = put(tag, 7, value.size, value)
        fun short(tag: Int, value: Int) {
            if (value in 0..0xFFFF) put(tag, 3, 1, byteArrayOf((value shr 8).toByte(), value.toByte()))
        }
        fun long(tag: Int, value: Long) = put(tag, 4, 1, ints(value))
        fun rational(tag: Int, vararg parts: Long, signed: Boolean = false) =
            put(tag, if (signed) 10 else 5, parts.size / 2, ints(*parts))

        private fun put(tag: Int, type: Int, count: Int, data: ByteArray) {
            entries[tag] = Entry(type, count, data)
        }

        private fun ints(vararg values: Long): ByteArray {
            val out = ByteArrayOutputStream(values.size * 4)
            DataOutputStream(out).apply { values.forEach { writeInt(it.toInt()) } }
            return out.toByteArray()
        }

        fun writeTo(out: DataOutputStream, start: Int) {
            var dataAt = start + 2 + entries.size * 12 + 4
            out.writeShort(entries.size)
            for ((tag, e) in entries) {
                out.writeShort(tag)
                out.writeShort(e.type)
                out.writeInt(e.count)
                if (e.data.size <= 4) {
                    out.write(e.data.copyOf(4))
                } else {
                    out.writeInt(dataAt)
                    dataAt += e.data.size + e.data.size % 2
                }
            }
            out.writeInt(0)          // no further table
            for (e in entries.values) if (e.data.size > 4) out.write(e.data.copyOf(e.data.size + e.data.size % 2))
        }
    }
}

/** Passes a JPEG through and adds [segment] right after the two bytes that start the file. */
class SegmentInserter(out: OutputStream, private val segment: ByteArray) : FilterOutputStream(out) {
    private var seen = 0

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var from = off
        val end = off + len
        while (seen < 2 && from < end) {
            out.write(b[from++].toInt())
            if (++seen == 2) out.write(segment)
        }
        if (from < end) out.write(b, from, end - from)
    }
}

/** Address and note, kept in the EXIF user comment. Readable by version 1 of the app and vice versa. */
object PhotoComment {
    internal val ASCII_HEAD = "ASCII\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
    private val UNICODE_HEAD = "UNICODE\u0000".toByteArray(Charsets.US_ASCII)
    private const val SEPARATOR = " | "
    private const val ADDRESS = "ADDR="
    private const val NOTE = "NOTE="
    private const val MAX_CHARS = 2000

    fun encode(address: String, note: String): ByteArray? {
        val text = listOf(ADDRESS to address, NOTE to note)
            .map { (key, value) -> key to value.replace(Regex("\\s*[|\\r\\n]\\s*"), " ").trim().take(MAX_CHARS) }
            .filter { it.second.isNotEmpty() }
            .joinToString(SEPARATOR) { it.first + it.second }
        return when {
            text.isEmpty() -> null
            text.all { it.code in 0x20..0x7E } -> ASCII_HEAD + text.toByteArray(Charsets.US_ASCII)
            else -> UNICODE_HEAD + text.toByteArray(Charsets.UTF_16BE)
        }
    }

    /** Address and note; both empty when the comment was not written by this app. */
    fun decode(raw: ByteArray?): Pair<String, String> {
        var address = ""
        var note = ""
        for (part in text(raw ?: return "" to "").split(SEPARATOR)) {
            when {
                part.startsWith(ADDRESS) -> address = part.removePrefix(ADDRESS).trim()
                part.startsWith(NOTE) -> note = part.removePrefix(NOTE).trim()
            }
        }
        return address to note
    }

    private fun text(raw: ByteArray): String = when {
        raw.startsWith(UNICODE_HEAD) -> {
            val body = raw.copyOfRange(UNICODE_HEAD.size, raw.size)
            // The byte order is that of the file; our text always starts with a plain letter, which shows it
            val little = body.size >= 2 && body[0].toInt() != 0 && body[1].toInt() == 0
            String(body, if (little) Charsets.UTF_16LE else Charsets.UTF_16BE)
        }
        raw.startsWith(ASCII_HEAD) -> String(raw, ASCII_HEAD.size, raw.size - ASCII_HEAD.size, Charsets.UTF_8)
        else -> String(raw, Charsets.UTF_8)         // version 1 wrote plain text without a head
    }.substringBefore('\u0000')

    private fun ByteArray.startsWith(head: ByteArray) = size >= head.size && head.indices.all { this[it] == head[it] }
}

object ExifTime {
    class Moment(val millis: Long, val offsetMinutes: Int?)

    private const val PATTERN = "yyyy:MM:dd HH:mm:ss"

    fun format(millis: Long, offsetMinutes: Int): String =
        SimpleDateFormat(PATTERN, Locale.US).apply { timeZone = SimpleTimeZone(offsetMinutes * 60_000, "") }.format(Date(millis))

    /** Reads an EXIF date. Without a stored offset the time is taken as local time in [zone]. */
    fun parse(text: String?, offset: String? = null, zone: TimeZone = TimeZone.getDefault()): Moment? {
        val clean = text?.trim()?.trim('\u0000') ?: return null
        if (clean.startsWith("0000")) return null
        val minutes = parseOffset(offset)
        for (pattern in arrayOf(PATTERN, "yyyy-MM-dd HH:mm:ss", "yyyy:MM:dd HH:mm")) {
            val format = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = minutes?.let { SimpleTimeZone(it * 60_000, "") } ?: zone
            }
            format.parse(clean, ParsePosition(0))?.let { return Moment(it.time, minutes) }
        }
        return null
    }

    fun formatOffset(minutes: Int): String =
        String.format(Locale.US, "%c%02d:%02d", if (minutes < 0) '-' else '+', abs(minutes) / 60, abs(minutes) % 60)

    private val OFFSET = Regex("([+-])(\\d{2}):?(\\d{2})")

    fun parseOffset(text: String?): Int? {
        val clean = text?.trim()?.trim('\u0000') ?: return null
        if (clean == "Z") return 0
        val (sign, hours, minutes) = OFFSET.matchEntire(clean)?.destructured ?: return null
        val total = hours.toInt() * 60 + minutes.toInt()
        return if (total > 14 * 60 || minutes.toInt() > 59) null else if (sign == "-") -total else total
    }
}
