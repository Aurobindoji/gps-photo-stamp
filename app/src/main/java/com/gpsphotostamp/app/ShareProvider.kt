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
import com.gpsphotostamp.app.data.ProblemReport
import java.io.File
import java.io.FileNotFoundException

/**
 * Lets the app the user picks in the share sheet read one of exactly two files: this app's own APK and
 * the newest problem report. There are no paths to ask for, so nothing else can ever be read through it.
 */
class ShareProvider : ContentProvider() {

    private class Item(val file: File, val name: String, val mime: String)

    private fun find(uri: Uri): Item? {
        val context = context ?: return null
        return listOfNotNull(apk(context), ProblemReport.latest(context)?.let(::report)).firstOrNull { uri == address(context, it) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val item = if (mode == "r") find(uri) else null
        return ParcelFileDescriptor.open(item?.file ?: throw FileNotFoundException(), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        val item = find(uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns, 1).apply {
            addRow(
                columns.map {
                    when (it) {
                        OpenableColumns.DISPLAY_NAME -> item.name
                        OpenableColumns.SIZE -> item.file.length()
                        else -> null
                    }
                },
            )
        }
    }

    override fun getType(uri: Uri): String? = find(uri)?.mime
    override fun onCreate() = true
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0

    companion object {
        private fun apk(context: Context) = Item(
            File(context.applicationInfo.sourceDir),
            "GPS-Photo-Stamp-${BuildConfig.VERSION_NAME}.apk",
            "application/vnd.android.package-archive",
        )

        private fun report(file: File) = Item(file, file.name, "text/plain")

        private fun address(context: Context, item: Item): Uri = Uri.parse("content://${context.packageName}.share/${item.name}")

        fun apkIntent(context: Context): Intent = intent(context, apk(context))

        /** [file] comes from [ProblemReport.file]. */
        fun reportIntent(context: Context, file: File): Intent = intent(context, report(file))

        private fun intent(context: Context, item: Item) = Intent(Intent.ACTION_SEND).apply {
            val address = address(context, item)
            type = item.mime
            putExtra(Intent.EXTRA_STREAM, address)
            putExtra(Intent.EXTRA_SUBJECT, item.name)
            clipData = ClipData.newRawUri(null, address)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
