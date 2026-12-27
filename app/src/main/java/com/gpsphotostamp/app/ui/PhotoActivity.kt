package com.gpsphotostamp.app.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.Geo
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.data.PhotoDecoder
import com.gpsphotostamp.app.data.PhotoDetails
import com.gpsphotostamp.app.data.PhotoReader
import com.gpsphotostamp.app.data.PhotoSource
import com.gpsphotostamp.app.data.SavedPhoto
import com.gpsphotostamp.app.databinding.ActivityPhotoBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

/** One saved photo with what its EXIF data says. */
class PhotoActivity : BaseActivity() {
    private lateinit var ui: ActivityPhotoBinding

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = intent.data ?: return finish()
        ui = ActivityPhotoBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.name.text = intent.getStringExtra(NAME)
        ui.back.setOnClickListener { finish() }
        ui.share.setOnClickListener { open(Intent.createChooser(app.photos.shareIntent(uri), null)) }
        ui.delete.setOnClickListener { askToDelete(uri) }
        ui.photo.setOnClickListener {
            open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
        ui.edit.setOnClickListener {
            setResult(RESULT_OK, Intent().setData(uri))
            finish()
        }
        load(PhotoSource.Stored(contentResolver, uri))
    }

    private fun load(source: PhotoSource) = scope.launch {
        // The picture first; reading the details takes no noticeable time
        val picture: Bitmap? = withContext(Dispatchers.IO) {
            try {
                PhotoDecoder.upright(source, PREVIEW_PIXELS)
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
        val details = withContext(Dispatchers.IO) {
            try {
                PhotoReader.details(source.exif())
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
        if (picture == null) return@launch toast(R.string.photo_unreadable)
        ui.photo.setImageBitmap(picture)
        ui.details.text = details?.let(::describe).orEmpty()
    }

    private fun describe(details: PhotoDetails): String {
        val info = details.info
        val lines = ArrayList<Pair<Int, String>>()
        val p = info.position
        if (p == null) {
            lines += R.string.detail_gps to getString(R.string.exif_gps_missing)
        } else {
            lines += R.string.detail_gps to "${Geo.decimal(p)}\n${Geo.dms(p)}"
            info.positionMethod?.let { lines += R.string.detail_method to it }
        }
        info.altitudeMeters?.let { lines += R.string.detail_altitude to String.format(Locale.US, "%.1f m", it) }
        if (info.address.isNotEmpty()) lines += R.string.detail_address to info.address
        if (info.note.isNotEmpty()) lines += R.string.detail_note to info.note
        lines += R.string.detail_time to if (details.hasTime) {
            StampText.time(info.timeMillis, "dd MMM yyyy, hh:mm:ss a Z", StampText.zone(info))
        } else {
            getString(R.string.detail_no_time)
        }
        return lines.joinToString("\n") { (label, value) -> "${getString(label)}: $value" }
    }

    private fun askToDelete(uri: Uri) {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_text)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                scope.launch { if (app.photos.delete(uri)) finish() else toast(R.string.delete_failed) }
            }
            .show()
    }

    companion object {
        private const val NAME = "name"
        private const val PREVIEW_PIXELS = 3_500_000L

        fun intent(context: Context, photo: SavedPhoto): Intent =
            Intent(context, PhotoActivity::class.java).setData(photo.uri).putExtra(NAME, photo.name)
    }
}
