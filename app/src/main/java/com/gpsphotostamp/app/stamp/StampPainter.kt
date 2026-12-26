package com.gpsphotostamp.app.stamp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.core.Metric
import com.gpsphotostamp.app.core.PhotoInfo
import com.gpsphotostamp.app.core.StampConfig
import com.gpsphotostamp.app.core.StampPosition
import com.gpsphotostamp.app.core.StampRow
import com.gpsphotostamp.app.core.StampText
import com.gpsphotostamp.app.core.StampTheme
import com.gpsphotostamp.app.data.MiniMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Everything needed to draw the stamp of one photo. */
class Stamp(val info: PhotoInfo, val config: StampConfig, val map: MiniMap?)

/**
 * Draws the stamp card. All sizes are shares of the photo's shorter side, so the preview on the
 * screen and the full-size photo look the same. Not thread-safe: use one painter per thread.
 */
class StampPainter(context: Context) {
    private val icons: Map<Metric, Drawable> = mapOf(
        Metric.WIND to R.drawable.stamp_wind,
        Metric.PRESSURE to R.drawable.stamp_pressure,
        Metric.HUMIDITY to R.drawable.stamp_humidity,
        Metric.TEMPERATURE to R.drawable.stamp_temperature,
    ).mapValues { checkNotNull(context.getDrawable(it.value)).mutate() }

    /** Places the stamp on a photo of this size, or returns null when there is nothing to show. */
    fun layout(stamp: Stamp, width: Int, height: Int): StampLayout? {
        if (!stamp.config.applyVisualStamp || width <= 0 || height <= 0) return null
        val rows = StampText.rows(stamp.info, stamp.config)
        val showMap = stamp.info.position != null
        if (rows.isEmpty() && !showMap) return null
        return StampLayout(stamp, rows, showMap, width.toFloat(), height.toFloat(), icons)
    }
}

class StampLayout internal constructor(
    stamp: Stamp,
    rows: List<StampRow>,
    private val showMap: Boolean,
    width: Float,
    height: Float,
    private val icons: Map<Metric, Drawable>,
) {
    private val palette = Palette.of(stamp.config.theme)
    private val map: MiniMap? = stamp.map

    private val short = min(width, height)
    // Small pictures get a slightly larger card, or its text could not be read
    private val u = short / 100f * (600f / short).coerceIn(1f, 1.35f)

    private val normal = textPaint(2.3f * u, palette.primary)
    private val quiet = textPaint(2.1f * u, palette.secondary)
    private val mapSide = if (showMap) 24f * u else 0f
    private val textWidth: Float
    private val placed: List<Placed>

    /** The card, in photo pixels. */
    val card: RectF

    init {
        val margin = 2.6f * u
        val padding = 1.9f * u
        val gap = if (showMap && rows.isNotEmpty()) 2.4f * u else 0f
        val cardWidth = min(width - 2 * margin, 150f * u)
        textWidth = max(cardWidth - 2 * padding - mapSide - gap, 10f * u)

        val blocks = rows.map { measure(it) }
        val spacing = 1.15f * u
        val textHeight = blocks.sumOf { it.height.toDouble() }.toFloat() + spacing * max(blocks.size - 1, 0)
        val cardHeight = max(mapSide, textHeight) + 2 * padding
        val top = if (stamp.config.position == StampPosition.TOP) margin else height - margin - cardHeight
        card = RectF(margin, top, margin + cardWidth, top + cardHeight)

        var y = card.top + (cardHeight - textHeight) / 2
        placed = blocks.map { block -> Placed(block, y).also { y += block.height + spacing } }
    }

    private val textLeft = card.right - 1.9f * u - textWidth

    fun draw(canvas: Canvas) {
        val corner = 2.2f * u
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = palette.card
        canvas.drawRoundRect(card, corner, corner, paint)
        paint.color = palette.border
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.14f * u
        canvas.drawRoundRect(card, corner, corner, paint)

        if (showMap) {
            val top = card.centerY() - mapSide / 2
            val left = card.left + 1.9f * u
            drawMap(canvas, RectF(left, top, left + mapSide, top + mapSide))
        }
        for (p in placed) p.block.draw(canvas, p.top)
    }

    // ---- text ----

    private abstract inner class Block(val height: Float) {
        abstract fun draw(canvas: Canvas, top: Float)
    }

    private class Placed(val block: Block, val top: Float)

    private fun measure(row: StampRow): Block = when (row) {
        is StampRow.Paragraph -> paragraph(row.text, if (row.quiet) quiet else normal, row.maxLines)
        is StampRow.Columns -> columns(row, if (row.quiet) quiet else normal)
        is StampRow.Metrics -> metrics(row)
    }

    private fun paragraph(text: String, paint: TextPaint, maxLines: Int): Block {
        // Handles line breaks and the taller Hindi letters
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth.roundToInt())
            .setIncludePad(false)
            .setLineSpacing(0f, 1.05f)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        return object : Block(layout.height.toFloat()) {
            override fun draw(canvas: Canvas, top: Float) {
                canvas.save()
                canvas.translate(textLeft, top)
                layout.draw(canvas)
                canvas.restore()
            }
        }
    }

    private fun columns(row: StampRow.Columns, paint: TextPaint): Block = object : Block(lineHeight(paint)) {
        override fun draw(canvas: Canvas, top: Float) {
            for ((i, text) in row.texts.withIndex()) {
                val end = row.starts.getOrElse(i + 1) { 1f }
                val room = (end - row.starts[i]) * textWidth - if (end < 1f) u else 0f
                drawFitted(canvas, text, textLeft + row.starts[i] * textWidth, top - paint.fontMetrics.ascent, room, paint)
            }
        }
    }

    private fun metrics(row: StampRow.Metrics): Block {
        val icon = lineHeight(normal) * 1.12f
        return object : Block(icon) {
            override fun draw(canvas: Canvas, top: Float) {
                val baseline = top + (icon - lineHeight(normal)) / 2 - normal.fontMetrics.ascent
                for ((i, entry) in row.values.withIndex()) {
                    val (metric, value) = entry
                    var x = textLeft + i * StampText.HALF * textWidth
                    canvas.drawText(metric.label, x, baseline, normal)
                    x += normal.measureText(metric.label) + 0.7f * u
                    icons.getValue(metric).apply {
                        setBounds(x.roundToInt(), top.roundToInt(), (x + icon).roundToInt(), (top + icon).roundToInt())
                        draw(canvas)
                    }
                    canvas.drawText(value, x + icon + 0.8f * u, baseline, normal)
                }
            }
        }
    }

    /** Squeezes a text that is slightly too wide instead of letting it run into its neighbour. */
    private fun drawFitted(canvas: Canvas, text: String, x: Float, baseline: Float, room: Float, paint: TextPaint) {
        val width = paint.measureText(text)
        if (width > room) paint.textScaleX = max(room / width, 0.6f)
        canvas.drawText(text, x, baseline, paint)
        paint.textScaleX = 1f
    }

    private fun lineHeight(paint: Paint): Float = paint.fontMetrics.run { descent - ascent }

    private fun textPaint(size: Float, color: Int) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            textSize = size
            this.color = color
        }

    // ---- map ----

    private fun drawMap(canvas: Canvas, r: RectF) {
        val corner = 0.8f * u
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(r, corner, corner, Path.Direction.CW) })
        val bitmap: Bitmap? = map?.bitmap
        if (bitmap != null) {
            canvas.drawBitmap(bitmap, null, r, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            drawEmptyMap(canvas, r)
        }
        MapPin.draw(canvas, r.centerX(), r.centerY(), r.width() * 0.115f)
        map?.let { drawCredit(canvas, r, it.credit) }
        canvas.restore()
    }

    /** Offline: a plain grid. It must not look like a real street map. */
    private fun drawEmptyMap(canvas: Canvas, r: RectF) {
        canvas.drawColor(0xFFE8EDF3.toInt())
        val line = Paint().apply {
            color = 0xFFD2DAE4.toInt()
            strokeWidth = 0.12f * u
        }
        for (i in 1..5) {
            val x = r.left + r.width() * i / 6
            val y = r.top + r.height() * i / 6
            canvas.drawLine(x, r.top, x, r.bottom, line)
            canvas.drawLine(r.left, y, r.right, y, line)
        }
    }

    private fun drawCredit(canvas: Canvas, r: RectF, credit: String) {
        val paint = textPaint(1.15f * u, 0xFF1E293B.toInt())
        val pad = 0.35f * u
        val height = lineHeight(paint) + pad
        val width = paint.measureText(credit) + 2 * pad
        canvas.drawRect(r.right - width, r.bottom - height, r.right, r.bottom, Paint().apply { color = 0xC8FFFFFF.toInt() })
        canvas.drawText(credit, r.right - width + pad, r.bottom - pad / 2 - paint.fontMetrics.descent, paint)
    }

    private class Palette(val card: Int, val border: Int, val primary: Int, val secondary: Int) {
        companion object {
            fun of(theme: StampTheme) = when (theme) {
                StampTheme.DARK_GLASS -> Palette(
                    Color.argb(206, 26, 26, 26), Color.argb(45, 255, 255, 255), Color.rgb(245, 247, 250), Color.rgb(226, 232, 240),
                )
                StampTheme.CLASSIC_ORANGE -> Palette(
                    Color.argb(214, 22, 18, 16), Color.argb(150, 249, 115, 22), Color.rgb(255, 247, 237), Color.rgb(253, 186, 116),
                )
                StampTheme.MINIMAL_LIGHT -> Palette(
                    Color.argb(222, 248, 250, 252), Color.argb(80, 15, 23, 42), Color.rgb(15, 23, 42), Color.rgb(51, 65, 85),
                )
            }
        }
    }
}

/** The black pin with the amber dot, used on the stamp and in the map picker. */
object MapPin {
    /** [x], [y] is the place the tip points to; [r] is about half the width of the head. */
    fun draw(canvas: Canvas, x: Float, y: Float, r: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.argb(115, 251, 191, 36)
        canvas.drawCircle(x, y, r * 0.92f, paint)
        paint.color = Color.argb(210, 245, 158, 11)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.12f
        canvas.drawCircle(x, y, r * 0.92f, paint)

        val head = y - r * 1.65f
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(17, 24, 39)
        canvas.drawPath(
            Path().apply {
                moveTo(x, y)
                cubicTo(x - r * 1.18f, y - r * 0.85f, x - r * 1.12f, head - r * 0.95f, x, head - r * 0.95f)
                cubicTo(x + r * 1.12f, head - r * 0.95f, x + r * 1.18f, y - r * 0.85f, x, y)
                close()
            },
            paint,
        )
        paint.color = Color.rgb(251, 191, 36)
        canvas.drawCircle(x, head, r * 0.44f, paint)
    }
}
