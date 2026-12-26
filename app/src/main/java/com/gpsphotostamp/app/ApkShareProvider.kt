package com.gpsphotostamp.app

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets the app the user picks in the share sheet read exactly one file: this app's own APK. There are
 * no paths to ask for, so nothing else can ever be read through it.
 */
class ApkShareProvider : ContentProvider() {

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException()
        if (mode != "r" || uri != address(context)) throw FileNotFoundException()
        return ParcelFileDescriptor.open(apk(context), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        val context = context ?: return null
        if (uri != address(context)) return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns, 1).apply {
            addRow(
                columns.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> NAME
                        OpenableColumns.SIZE -> apk(context).length()
                        else -> null
                    }
                },
            )
        }
    }

    override fun getType(uri: Uri): String = MIME
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0

    companion object {
        private const val NAME = "GPS-Photo-Stamp-${BuildConfig.VERSION_NAME}.apk"
        private const val MIME = "application/vnd.android.package-archive"

        private fun apk(context: Context) = File(context.applicationInfo.sourceDir)
        private fun address(context: Context): Uri = Uri.parse("content://${context.packageName}.share/$NAME")

        fun shareIntent(context: Context): Intent = Intent(Intent.ACTION_SEND).apply {
            type = MIME
            putExtra(Intent.EXTRA_STREAM, address(context))
            putExtra(Intent.EXTRA_SUBJECT, NAME)
            clipData = ClipData.newRawUri(null, address(context))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
