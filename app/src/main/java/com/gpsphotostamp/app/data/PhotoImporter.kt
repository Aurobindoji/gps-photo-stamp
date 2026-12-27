package com.gpsphotostamp.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.gpsphotostamp.app.core.LogText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Makes a private copy of a photo the user picked. The right to read the original ends with the
 * screen that asked for it, but editing goes on after a rotation, a restart or while saving.
 */
class PhotoImporter(private val context: Context) {
    private val dir = File(context.cacheDir, "import")

    /** Android 10 and later hide the GPS data of picked photos from apps without this permission. */
    val seesPosition: Boolean
        get() = Build.VERSION.SDK_INT < 29 ||
            context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Throws [IOException] when the photo cannot be read. */
    suspend fun copy(uri: Uri): File = withContext(Dispatchers.IO) {
        dir.deleteRecursively()
        dir.mkdirs()
        val file = File(dir, "photo-${System.currentTimeMillis()}")
        open(uri).use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) throw IOException("File too large")
                    output.write(buffer, 0, n)
                }
                AppLog.i(TAG, "Photo copied, ${total / 1024} KB, position readable $seesPosition")
            }
        }
        file
    }

    private fun open(uri: Uri): InputStream {
        val problems = ArrayList<Exception>()
        for (candidate in originals(uri) + uri) {
            // After an error the next way is tried
            try {
                context.contentResolver.openInputStream(candidate)?.let { return it }
            } catch (e: IOException) {
                problems += e
            } catch (e: SecurityException) {
                problems += e
            } catch (e: UnsupportedOperationException) {
                problems += e
            } catch (e: IllegalArgumentException) {
                problems += e
            }
        }
        AppLog.w(TAG, "Photo from ${uri.authority} cannot be opened: ${problems.joinToString { LogText.brief(it) }}")
        throw IOException("Photo cannot be opened")
    }

    /** Addresses under which Android hands out the photo with its GPS data. */
    private fun originals(uri: Uri): List<Uri> {
        if (Build.VERSION.SDK_INT < 29 || !seesPosition) return emptyList()
        val media = when {
            uri.authority == MediaStore.AUTHORITY -> uri
            DocumentsContract.isDocumentUri(context, uri) -> runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            else -> null
        } ?: return emptyList()
        return listOf(MediaStore.setRequireOriginal(media))
    }

    private companion object {
        const val TAG = "PhotoImporter"
        const val MAX_BYTES = 120L * 1024 * 1024
    }
}
