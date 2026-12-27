package com.gpsphotostamp.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.gpsphotostamp.app.core.StampRow
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.stamp.Stamp
import com.gpsphotostamp.app.stamp.StampLayout
import com.gpsphotostamp.app.stamp.StampPainter
import kotlin.math.min
import kotlin.math.roundToInt

/** As large as its parent allows while keeping the shape of the photo. */
class AspectFrame(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    /** Width divided by height. */
    var ratio = 3f / 4
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var w = MeasureSpec.getSize(widthMeasureSpec)
        var h = MeasureSpec.getSize(heightMeasureSpec)
        if (w > h * ratio) w = (h * ratio).roundToInt() else h = (w / ratio).roundToInt()
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
    }
}

/**
 * Shows the stamp with the same code that draws it on the saved photo: over the camera picture, or
 * over [photo] when there is one.
 */
class StampView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val painter = StampPainter(context)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val area = RectF()
    private val place = Matrix()
    private var stamp: Stamp? = null
    private var shown: List<Any?> = emptyList()
    private var layout: StampLayout? = null

    var photo: Bitmap? = null
        set(value) {
            field = value
            layout = null
            requestLayout()
            invalidate()
        }

    /** How far the phone is turned (0, 90, 180, 270). The stamp turns along, as it will on the photo. */
    var quarterTurn = 0
        set(value) {
            if (field == value) return
            field = value
            layout = null
            invalidate()
        }

    /** Shape to take without a photo; 0 fills the space given by the parent. */
    var emptyRatio = 0f

    fun show(stamp: Stamp?) {
        val look = if (stamp == null) emptyList() else StampText.rows(stamp.info, stamp.config).let { rows ->
            contentDescription = describe(rows)
            listOf(rows, stamp.info.position != null, stamp.map, stamp.config.theme, stamp.config.position, stamp.config.applyVisualStamp)
        }
        if (look == shown) return          // the clock ticks every second, but most ticks change nothing visible
        shown = look
        this.stamp = stamp
        layout = null
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val ratio = photo?.let { it.width.toFloat() / it.height } ?: emptyRatio
        if (ratio <= 0f || MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            return super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // A tall photo must leave room for the form below it
        val limit = resources.displayMetrics.heightPixels * 0.5f
        setMeasuredDimension(width, min(width / ratio, limit).roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        layout = null
    }

    override fun onDraw(canvas: Canvas) {
        area.set(0f, 0f, width.toFloat(), height.toFloat())
        photo?.let {
            val scale = min(area.width() / it.width, area.height() / it.height)
            area.inset((area.width() - it.width * scale) / 2, (area.height() - it.height * scale) / 2)
            canvas.drawBitmap(it, null, area, paint)
        }
        val current = stamp ?: return
        val w = area.width()
        val h = area.height()
        val upright = quarterTurn % 180 == 0
        val ready = layout ?: painter.layout(current, (if (upright) w else h).roundToInt(), (if (upright) h else w).roundToInt())
        layout = ready ?: return
        // From the upright photo to this view, which may be turned
        place.reset()
        place.postRotate(-quarterTurn.toFloat())
        place.postTranslate(
            area.left + if (quarterTurn == 180 || quarterTurn == 270) w else 0f,
            area.top + if (quarterTurn == 90 || quarterTurn == 180) h else 0f,
        )
        canvas.save()
        canvas.concat(place)
        ready.draw(canvas)
        canvas.restore()
    }

    /** Only the card itself reacts to touch, not the picture around it. */
    @SuppressLint("ClickableViewAccessibility")     // clicks still go through performClick() in the parent class
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !isOnCard(event.x, event.y)) return false
        return super.onTouchEvent(event)
    }

    private fun isOnCard(x: Float, y: Float): Boolean {
        val card = layout?.card ?: return false
        val back = Matrix()
        if (!place.invert(back)) return false
        val point = floatArrayOf(x, y)
        back.mapPoints(point)
        return card.contains(point[0], point[1])
    }

    private fun describe(rows: List<StampRow>): String = rows.joinToString(". ") { row ->
        when (row) {
            is StampRow.Paragraph -> row.text
            is StampRow.Columns -> row.texts.joinToString(", ")
            is StampRow.Metrics -> row.values.joinToString(", ") { "${it.first.label} ${it.second}" }
        }
    }
}
