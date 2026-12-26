package com.gpsphotostamp.app.ui

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import com.gpsphotostamp.app.MainActivity
import com.gpsphotostamp.app.Page
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.data.SavedPhoto
import com.gpsphotostamp.app.databinding.PageGalleryBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The stamped photos on this phone. The list follows every change by itself. */
class GalleryPage(private val host: MainActivity, parent: ViewGroup) : Page {
    private val app = host.app
    private val ui = PageGalleryBinding.inflate(host.layoutInflater, parent, false)
    override val view: View get() = ui.root

    private var photos: List<SavedPhoto> = emptyList()
    private val adapter = Adapter()
    private var watching: AutoCloseable? = null
    private var loading: Job? = null

    init {
        ui.grid.adapter = adapter
        ui.grid.setOnItemClickListener { _, _, position, _ -> host.openPhoto(photos[position]) }
    }

    override fun onShow() {
        load(0)
        watching = app.photos.observe { load(CHANGES_PAUSE_MS) }
    }

    override fun onHide() {
        watching?.close()
        watching = null
    }

    override fun onDestroy() = onHide()

    private fun load(waitMs: Long) {
        loading?.cancel()
        loading = host.scope.launch {
            delay(waitMs)                       // several changes usually come together
            val now = app.photos.list()
            ui.empty.shown = now.isEmpty()
            if (now == photos) return@launch
            photos = now
            adapter.notifyDataSetChanged()
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = photos.size
        override fun getItem(position: Int) = photos[position]
        override fun getItemId(position: Int) = photos[position].id
        override fun hasStableIds() = true

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val side = (parent as GridView).columnWidth
            val tile = old as? ImageView ?: ImageView(host).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.color.card)
                layoutParams = android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side)
            }
            val photo = photos[position]
            tile.contentDescription = photo.name
            if (tile.layoutParams.height != side) tile.layoutParams.height = side
            (tile.tag as? Job)?.cancel()        // this view showed another photo before
            val known = app.photos.cachedThumbnail(photo)
            tile.setImageBitmap(known)
            tile.tag = if (known != null) null else host.scope.launch {
                val bitmap: Bitmap? = app.photos.thumbnail(photo, side.coerceAtLeast(1))
                tile.setImageBitmap(bitmap)
            }
            return tile
        }
    }

    private companion object {
        const val CHANGES_PAUSE_MS = 400L
    }
}
