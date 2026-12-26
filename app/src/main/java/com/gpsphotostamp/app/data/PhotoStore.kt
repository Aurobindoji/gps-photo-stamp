package com.gpsphotostamp.app.data

import android.content.ClipData
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Environment.DIRECTORY_PICTURES
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream

data class SavedPhoto(val id: Long, val uri: Uri, val name: String)

/** The stamped photos in Pictures/GPSPhotoStamp. Needs no permission on Android 10 and later. */
class PhotoStore(private val context: Context) {
    private val resolver = context.contentResolver
    private val thumbnails = object : LruCache<Long, Bitmap>(THUMBNAILS_KB) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount / 1024
    }

    /**
     * Saves a photo. It only becomes visible to other apps when it is complete, and nothing is left
     * behind when [write] fails. Throws [IOException].
     */
    fun save(name: String, takenAt: Long, write: (OutputStream) -> Unit): Uri =
        if (Build.VERSION.SDK_INT >= 29) saveScoped(name, takenAt, write) else saveFile(name, takenAt, write)

    private fun saveScoped(name: String, takenAt: Long, write: (OutputStream) -> Unit): Uri {
        val values = ContentValues().apply {
            put(Media.DISPLAY_NAME, name)
            put(Media.MIME_TYPE, MIME)
            put(Media.DATE_TAKEN, takenAt)
            put(Media.RELATIVE_PATH, "$DIRECTORY_PICTURES/$FOLDER")
            put(Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("No place for the photo")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Photo cannot be written")).buffered(BUFFER).use(write)
            val done = ContentValues().apply { put(Media.IS_PENDING, 0) }
            if (resolver.update(uri, done, null, null) != 1) throw IOException("Photo was not finished")
            return uri
        } catch (e: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")   // the way before Android 10
    private fun saveFile(name: String, takenAt: Long, write: (OutputStream) -> Unit): Uri {
        val dir = File(Environment.getExternalStoragePublicDirectory(DIRECTORY_PICTURES), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("No access to the pictures folder")
        val base = name.removeSuffix(".jpg")
        val file = generateSequence(0) { it + 1 }
            .map { File(dir, if (it == 0) name else "$base ($it).jpg") }
            .first { !it.exists() }
        val part = File(dir, ".$name.part")
        try {
            part.outputStream().buffered(BUFFER).use(write)
            if (!part.renameTo(file)) throw IOException("Photo was not finished")
        } finally {
            part.delete()
        }
        val values = ContentValues().apply {
            put(Media.DATA, file.path)
            put(Media.DISPLAY_NAME, file.name)
            put(Media.MIME_TYPE, MIME)
            put(Media.DATE_TAKEN, takenAt)
            put(Media.SIZE, file.length())
        }
        return resolver.insert(Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Photo not registered")
    }

    /** Newest first. */
    suspend fun list(): List<SavedPhoto> = withContext(Dispatchers.IO) {
        @Suppress("DEPRECATION")
        val pathColumn = if (Build.VERSION.SDK_INT >= 29) Media.RELATIVE_PATH else Media.DATA
        val photos = ArrayList<SavedPhoto>()
        try {
            resolver.query(
                Media.EXTERNAL_CONTENT_URI,
                arrayOf(Media._ID, Media.DISPLAY_NAME),
                "$pathColumn LIKE ? OR ${Media.DISPLAY_NAME} LIKE ?",
                arrayOf("%/$FOLDER/%", "GPS_STAMP%"),       // by name: version 1 used another folder before Android 10
                "${Media.DATE_ADDED} DESC, ${Media._ID} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    photos += SavedPhoto(id, ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id), c.getString(1).orEmpty())
                }
            }
        } catch (_: SecurityException) {
            // Android 9 and older without the storage permission: nothing to show yet
        }
        photos
    }

    fun cachedThumbnail(photo: SavedPhoto): Bitmap? = thumbnails[photo.id]

    suspend fun thumbnail(photo: SavedPhoto, sidePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.loadThumbnail(photo.uri, Size(sidePx, sidePx), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(resolver, photo.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
            }
        } catch (_: IOException) {
            null
        }?.also { thumbnails.put(photo.id, it) }
    }

    suspend fun delete(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            resolver.delete(uri, null, null) > 0
        } catch (_: SecurityException) {
            false
        }
    }

    fun shareIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).apply {
        type = MIME
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)      // carries the read permission to the chosen app
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    /** Calls [onChange] on the main thread whenever pictures on the phone change. Close it when done. */
    fun observe(onChange: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        resolver.registerContentObserver(Media.EXTERNAL_CONTENT_URI, true, observer)
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }

    private companion object {
        const val FOLDER = "GPSPhotoStamp"
        const val MIME = "image/jpeg"
        const val BUFFER = 64 * 1024
        val THUMBNAILS_KB = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceIn(8 * 1024, 40 * 1024)
    }
}
