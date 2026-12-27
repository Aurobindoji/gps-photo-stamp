package com.gpsphotostamp.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import com.gpsphotostamp.app.app
import com.gpsphotostamp.app.core.LatLng
import com.gpsphotostamp.app.core.MapStyle
import com.gpsphotostamp.app.core.Mercator
import com.gpsphotostamp.app.data.TileId
import com.gpsphotostamp.app.data.TileProvider
import com.gpsphotostamp.app.data.providers
import com.gpsphotostamp.app.stamp.MapPin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/**
 * A map with the pin fixed in the middle. Zooming leaves the place under the pin alone; it only
 * changes when the user moves the map or taps a spot.
 */
class MapView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val tiles = context.app.tiles
    private val density = resources.displayMetrics.density
    private val magnify = (density * 0.6f).coerceIn(1f, 2f)      // or the names would be tiny on sharp screens
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val to = RectF()
    private val from = Rect()
    private var scope: CoroutineScope? = null
    private val running = HashMap<TileId, Job>()
    private val failedAt = HashMap<TileId, Long>()
    private val visible = HashSet<TileId>()
    private val scroller = OverScroller(context)
    private var scrolledX = 0
    private var scrolledY = 0

    /** Called with every change of the place under the pin and of the credits. */
    var onChange: (() -> Unit)? = null

    var center = LatLng(22.5, 79.0)            // all of India, until something better is known
        private set
    var zoom = 4.5
        private set
    var style = MapStyle.STREET
        set(value) {
            field = value
            zoom = zoom.coerceAtMost(maxZoom)
            changed()
        }

    /** The providers whose pictures are on the screen right now. */
    var credit = ""
        private set

    private val maxZoom: Double get() = style.providers.first().maxZoom + 1.5

    fun show(place: LatLng, zoom: Double = this.zoom) {
        scroller.forceFinished(true)
        center = place
        this.zoom = zoom.coerceIn(MIN_ZOOM, maxZoom)
        changed()
    }

    fun zoomBy(steps: Double) {
        zoom = (zoom + steps).coerceIn(MIN_ZOOM, maxZoom)
        changed()
    }

    private fun changed() {
        invalidate()
        onChange?.invoke()
    }

    /** Moves the map by screen pixels. */
    private fun moveBy(dx: Float, dy: Float) {
        val world = Mercator.toWorld(center, zoom)
        center = Mercator.toLatLng(world.x + dx / magnify, world.y + dy / magnify, zoom)
        changed()
    }

    // ---- touch ----

    private val gestures = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                scroller.forceFinished(true)
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!pinch.isInProgress && e2.pointerCount == 1) moveBy(dx, dy)
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                glide { scroller.fling(0, 0, -vx.toInt(), -vy.toInt(), -FAR, FAR, -FAR, FAR) }
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                performClick()
                glide { scroller.startScroll(0, 0, (e.x - width / 2f).toInt(), (e.y - height / 2f).toInt(), 220) }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomBy(1.0)
                return true
            }
        },
    )

    private val pinch = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomBy(log2(detector.scaleFactor.toDouble()))
                return true
            }
        },
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private inline fun glide(start: () -> Unit) {
        scrolledX = 0
        scrolledY = 0
        start()
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        val dx = scroller.currX - scrolledX
        val dy = scroller.currY - scrolledY
        scrolledX = scroller.currX
        scrolledY = scroller.currY
        moveBy(dx.toFloat(), dy.toFloat())
        postInvalidateOnAnimation()
    }

    // ---- drawing ----

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(EMPTY)
        val providers = style.providers
        val z = floor(zoom).toInt().coerceIn(0, providers.first().maxZoom)
        val side = Mercator.TILE * magnify * 2.0.pow(zoom - z)
        val middle = Mercator.toWorld(center, z.toDouble())
        val left = middle.x / Mercator.TILE - width / 2.0 / side
        val top = middle.y / Mercator.TILE - height / 2.0 / side
        val count = 1 shl z
        val used = LinkedHashSet<TileProvider>()
        visible.clear()
        for (y in floor(top).toInt()..floor(top + height / side).toInt()) {
            if (y !in 0 until count) continue
            for (x in floor(left).toInt()..floor(left + width / side).toInt()) {
                to.set(
                    ((x - left) * side).toFloat(), ((y - top) * side).toFloat(),
                    ((x + 1 - left) * side).toFloat(), ((y + 1 - top) * side).toFloat(),
                )
                drawTile(canvas, TileId(providers.first(), z, Math.floorMod(x, count), y), providers, used)
            }
        }
        cancelHidden()
        MapPin.draw(canvas, width / 2f, height / 2f, 13 * density)

        val names = used.ifEmpty { providers.take(1) }.joinToString(", ") { it.credit }
        if (names != credit) {
            credit = names
            post { onChange?.invoke() }
        }
    }

    private fun drawTile(canvas: Canvas, id: TileId, providers: List<TileProvider>, used: MutableSet<TileProvider>) {
        for (provider in providers) {
            val bitmap = tiles.peek(id.copy(provider = provider)) ?: continue
            canvas.drawBitmap(bitmap, null, to, paint)
            used += provider
            return
        }
        request(id, providers)
        // Meanwhile, or where the map has no finer picture: the matching part of a coarser one
        var up = id
        for (step in 1..MAX_STEPS_UP) {
            if (up.z == 0) return
            up = up.parent
            val bitmap = tiles.peek(up)
            if (bitmap == null) {
                if (tiles.isMissing(id) && !tiles.isMissing(up)) return request(up, providers)
                continue
            }
            drawPart(canvas, bitmap, id, step)
            used += up.provider
            return
        }
    }

    private fun drawPart(canvas: Canvas, bitmap: Bitmap, id: TileId, step: Int) {
        val parts = 1 shl step
        val size = bitmap.width / parts
        if (size == 0) return
        val x = (id.x and (parts - 1)) * size
        val y = (id.y and (parts - 1)) * size
        from.set(x, y, x + size, y + size)
        canvas.drawBitmap(bitmap, from, to, paint)
    }

    private fun request(id: TileId, providers: List<TileProvider>) {
        visible += id
        if (running.containsKey(id) || tiles.isMissing(id)) return
        val failed = failedAt[id]
        if (failed != null && SystemClock.elapsedRealtime() - failed < RETRY_MS) return
        running[id] = scope?.launch {
            val loaded = providers.filter { id.z <= it.maxZoom }.any { tiles.load(id.copy(provider = it)) != null }
            running.remove(id)
            if (loaded) {
                failedAt.remove(id)
            } else {
                failedAt[id] = SystemClock.elapsedRealtime()
                postInvalidateDelayed(RETRY_MS)
            }
            invalidate()
        } ?: return
    }

    /** Tiles that were scrolled away must not keep the visible ones waiting. */
    private fun cancelHidden() {
        val each = running.iterator()
        while (each.hasNext()) {
            val (id, job) = each.next()
            if (id !in visible) {
                job.cancel()
                each.remove()
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = MainScope()
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        running.clear()
        super.onDetachedFromWindow()
    }

    companion object {
        /** Close enough to recognise buildings. */
        const val STREET_ZOOM = 16.0
        private const val MIN_ZOOM = 2.0
        private const val MAX_STEPS_UP = 6
        private const val RETRY_MS = 8_000L
        private const val FAR = 100_000
        private const val EMPTY = 0xFFE5ECF2.toInt()
    }
}
