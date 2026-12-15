package com.gpsphotostamp.app.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.gpsphotostamp.app.model.CoordinateFormat
import com.gpsphotostamp.app.model.DateFormatOption
import com.gpsphotostamp.app.model.PhotoStampMetadata
import com.gpsphotostamp.app.model.StampConfig
import com.gpsphotostamp.app.model.StampPosition
import com.gpsphotostamp.app.model.StampTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object PhotoStampRenderer {

    // Photos keep their full resolution up to this many pixels (a 12 MP or 16 MP camera photo
    // is not touched); only very large images are sampled down, so memory stays bounded.
    private const val MAX_DIMENSION = 8192
    private const val MAX_PIXELS = 25_000_000L

    suspend fun loadBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDim: Int = MAX_DIMENSION,
        mutable: Boolean = false
    ): Bitmap? {
        return withContext(Dispatchers.IO) {
            try {
                val orientation = ExifMetadataManager.readOrientation(context, uri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = mutable
                }
                val raw = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: return@withContext null

                applyOrientation(raw, orientation)
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun decodeJpegBytes(
        bytes: ByteArray,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false,
        mutable: Boolean = false
    ): Bitmap? {
        return withContext(Dispatchers.IO) {
            try {
                val exifOrientation = try {
                    ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_UNDEFINED
                    )
                } catch (_: Exception) {
                    ExifInterface.ORIENTATION_UNDEFINED
                }

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inMutable = mutable
                }
                val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: return@withContext null

                // The camera asks for sensor-orientation pixels and passes the rotation it needs.
                // A tag the HAL wrote anyway is applied first, then the requested rotation once.
                val upright = if (exifOrientation != ExifInterface.ORIENTATION_UNDEFINED &&
                    exifOrientation != ExifInterface.ORIENTATION_NORMAL
                ) applyOrientation(raw, exifOrientation) else raw
                if (rotationDegrees % 360 != 0 || mirrorHorizontal) {
                    rotateBitmap(upright, rotationDegrees.toFloat(), mirrorHorizontal)
                } else {
                    upright
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    fun renderStampedBitmap(
        source: Bitmap,
        metadata: PhotoStampMetadata,
        config: StampConfig,
        mapThumbnail: Bitmap? = null,
        mutateInPlace: Boolean = false
    ): Bitmap {
        val output = if (mutateInPlace && source.isMutable) {
            source
        } else {
            source.copy(Bitmap.Config.ARGB_8888, true)
        }
        if (!config.applyVisualStamp) return output

        val canvas = Canvas(output)
        val w = output.width.toFloat()
        val h = output.height.toFloat()
        val cardMarginX = (w * 0.032f).coerceIn(14f, 64f)
        val cardMarginY = (min(w, h) * 0.032f).coerceIn(14f, 64f)
        val cardWidth = w - cardMarginX * 2f

        val pad = (cardWidth * 0.018f).coerceIn(10f, 36f)
        val cornerRadius = (cardWidth * 0.024f).coerceIn(14f, 44f)
        val mapSize = (cardWidth * 0.255f).coerceIn(96f, 460f)
        val gapAfterMap = (cardWidth * 0.022f).coerceIn(12f, 42f)

        val textAreaWidth = (cardWidth - pad * 2f - mapSize - gapAfterMap).coerceAtLeast(160f)
        val textSize = (cardWidth * 0.0225f).coerceIn(14f, 42f)
        val smallTextSize = textSize * 0.94f
        val rowGap = (textSize * 0.56f).coerceIn(6f, 24f)

        val palette = when (config.theme) {
            StampTheme.DARK_GLASS -> ThemePalette(
                bg = Color.argb(206, 26, 26, 26),
                border = Color.argb(45, 255, 255, 255),
                primary = Color.rgb(245, 247, 250),
                secondary = Color.rgb(226, 232, 240)
            )
            StampTheme.CLASSIC_ORANGE -> ThemePalette(
                bg = Color.argb(214, 22, 18, 16),
                border = Color.argb(150, 249, 115, 22),
                primary = Color.rgb(255, 247, 237),
                secondary = Color.rgb(253, 186, 116)
            )
            StampTheme.MINIMAL_LIGHT -> ThemePalette(
                bg = Color.argb(222, 248, 250, 252),
                border = Color.argb(80, 15, 23, 42),
                primary = Color.rgb(15, 23, 42),
                secondary = Color.rgb(51, 65, 85)
            )
        }

        val primaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.primary
            this.textSize = textSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val secondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.secondary
            this.textSize = smallTextSize
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val fm = primaryPaint.fontMetrics
        val singleLineH = fm.descent - fm.ascent

        // Measure Address layout (wraps cleanly across 1-2 lines)
        val addressText = metadata.address.trim()
        val addressLayout = if (config.showAddress && addressText.isNotEmpty()) {
            StaticLayout.Builder.obtain(
                addressText,
                0,
                addressText.length,
                primaryPaint,
                textAreaWidth.roundToInt()
            )
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.06f)
                .setMaxLines(2)
                .setIncludePad(false)
                .build()
        } else {
            null
        }

        val hasCoordsRow = config.showCoordinates && metadata.hasCoordinates
        val hasDmsSecondRow = hasCoordsRow && config.coordinateFormat == CoordinateFormat.BOTH
        val hasTimeRow = config.showTimestamp
        val hasWeatherRows = config.showWeather && metadata.weather.hasAnyData
        val hasAltRow = config.showAltitude && metadata.altitudeMeters != null
        val hasNoteRow = config.showNote && metadata.note.isNotBlank()

        var totalTextH = 0f
        fun addBlock(height: Float) {
            if (totalTextH > 0f) totalTextH += rowGap
            totalTextH += height
        }

        if (addressLayout != null) addBlock(addressLayout.height.toFloat())
        if (hasCoordsRow) addBlock(singleLineH)
        if (hasDmsSecondRow) addBlock(singleLineH * 0.92f)
        if (hasTimeRow) addBlock(singleLineH)
        if (hasWeatherRows) {
            addBlock(singleLineH * 1.25f) // Wind + Pressure
            addBlock(singleLineH * 1.25f) // Humidity + Temperature
        }
        if (hasAltRow) addBlock(singleLineH * 0.92f)
        if (hasNoteRow) addBlock(singleLineH * 0.92f)

        val contentHeight = max(mapSize, totalTextH)
        val cardHeight = contentHeight + pad * 2f

        val cardLeft = cardMarginX
        val cardTop = when (config.position) {
            StampPosition.BOTTOM -> h - cardMarginY - cardHeight
            StampPosition.TOP -> cardMarginY
        }.coerceIn(cardMarginY, max(cardMarginY, h - cardMarginY - cardHeight))

        val cardRect = RectF(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight)

        // Draw translucent dark charcoal rounded card
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.bg
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.border
            style = Paint.Style.STROKE
            strokeWidth = max(1f, cardWidth * 0.0014f)
        }
        canvas.drawRoundRect(cardRect, cornerRadius, cornerRadius, borderPaint)

        // Draw left square map thumbnail + golden-halo black-amber pin
        val mapLeft = cardLeft + pad
        val mapTop = cardTop + (cardHeight - mapSize) / 2f
        val mapRect = RectF(mapLeft, mapTop, mapLeft + mapSize, mapTop + mapSize)
        drawMapThumbnailWithPin(canvas, mapRect, mapThumbnail)

        // Draw right-hand text columns
        val textLeft = mapLeft + mapSize + gapAfterMap
        val col2Left = textLeft + textAreaWidth * 0.48f
        var cursorY = cardTop + (cardHeight - totalTextH) / 2f

        fun baselineFromTop(top: Float, paint: Paint): Float {
            return top - paint.fontMetrics.ascent
        }

        // Row 1: Full Address
        if (addressLayout != null) {
            canvas.save()
            canvas.translate(textLeft, cursorY)
            addressLayout.draw(canvas)
            canvas.restore()
            cursorY += addressLayout.height + rowGap
        }

        // Row 2: Lat / Long (exact reference layout: "Lat: 25.3861345"  |  "Long: 83.0084178")
        if (hasCoordsRow) {
            val lat = metadata.latitude!!
            val lng = metadata.longitude!!
            val baseY = baselineFromTop(cursorY, primaryPaint)
            when (config.coordinateFormat) {
                CoordinateFormat.DECIMAL, CoordinateFormat.BOTH -> {
                    canvas.drawText(
                        String.format(Locale.US, "Lat: %.7f", lat),
                        textLeft,
                        baseY,
                        primaryPaint
                    )
                    canvas.drawText(
                        String.format(Locale.US, "Long: %.7f", lng),
                        col2Left,
                        baseY,
                        primaryPaint
                    )
                }
                CoordinateFormat.DMS -> {
                    canvas.drawText(
                        GeoFormatUtils.formatCoordinatesDms(lat, lng),
                        textLeft,
                        baseY,
                        primaryPaint
                    )
                }
            }
            cursorY += singleLineH + rowGap

            if (hasDmsSecondRow) {
                canvas.drawText(
                    GeoFormatUtils.formatCoordinatesDms(lat, lng),
                    textLeft,
                    baselineFromTop(cursorY, secondaryPaint),
                    secondaryPaint
                )
                cursorY += singleLineH * 0.92f + rowGap
            }
        }

        // Row 3: Date   Time   Timezone Offset ("04-12-2026    12:48 PM    +0530")
        if (hasTimeRow) {
            val baseY = baselineFromTop(cursorY, primaryPaint)
            if (config.dateFormat == DateFormatOption.REFERENCE_DMY) {
                val datePart = SimpleDateFormat("dd-MM-yyyy", Locale.US)
                    .format(Date(metadata.timestampMillis))
                val timePart = SimpleDateFormat("hh:mm a", Locale.US)
                    .format(Date(metadata.timestampMillis))
                val tzPart = SimpleDateFormat("Z", Locale.US)
                    .format(Date(metadata.timestampMillis))

                canvas.drawText(datePart, textLeft, baseY, primaryPaint)
                canvas.drawText(timePart, textLeft + textAreaWidth * 0.36f, baseY, primaryPaint)
                canvas.drawText(tzPart, textLeft + textAreaWidth * 0.65f, baseY, primaryPaint)
            } else {
                val formatted = GeoFormatUtils.formatDisplayDateTime(
                    metadata.timestampMillis,
                    config.dateFormat.pattern
                )
                canvas.drawText(formatted, textLeft, baseY, primaryPaint)
            }
            cursorY += singleLineH + rowGap
        }

        // Row 4 & 5: Weather icons + values matching reference image
        if (hasWeatherRows) {
            val iconSize = singleLineH * 1.22f
            val rowH = singleLineH * 1.25f

            // Row 4: Wind | Pressure
            val row4CenterY = cursorY + rowH / 2f
            val row4BaseY = baselineFromTop(cursorY + (rowH - singleLineH) / 2f, primaryPaint)

            val windVal = metadata.weather.windKmh?.let { "${it.roundToInt()} km/h" } ?: "--"
            canvas.drawText("Wind", textLeft, row4BaseY, primaryPaint)
            val windIconX = textLeft + textAreaWidth * 0.135f
            drawWindIcon(canvas, RectF(windIconX, row4CenterY - iconSize / 2f, windIconX + iconSize, row4CenterY + iconSize / 2f))
            canvas.drawText(windVal, windIconX + iconSize * 1.32f, row4BaseY, primaryPaint)

            val pressureVal = metadata.weather.pressureHpa?.let { "${it.roundToInt()} hPa" } ?: "--"
            canvas.drawText("Pressure", col2Left, row4BaseY, primaryPaint)
            val pressIconX = col2Left + textAreaWidth * 0.195f
            drawPressureIcon(canvas, RectF(pressIconX, row4CenterY - iconSize / 2f, pressIconX + iconSize, row4CenterY + iconSize / 2f))
            canvas.drawText(pressureVal, pressIconX + iconSize * 1.32f, row4BaseY, primaryPaint)

            cursorY += rowH + rowGap

            // Row 5: Humidity | Temperature
            val row5CenterY = cursorY + rowH / 2f
            val row5BaseY = baselineFromTop(cursorY + (rowH - singleLineH) / 2f, primaryPaint)

            val humVal = metadata.weather.humidityPercent?.let { "$it %" } ?: "--"
            canvas.drawText("Humidity", textLeft, row5BaseY, primaryPaint)
            val humIconX = textLeft + textAreaWidth * 0.185f
            drawHumidityIcon(canvas, RectF(humIconX, row5CenterY - iconSize / 2f, humIconX + iconSize, row5CenterY + iconSize / 2f))
            canvas.drawText(humVal, humIconX + iconSize * 1.25f, row5BaseY, primaryPaint)

            val tempVal = metadata.weather.temperatureC?.let { "${it.roundToInt()} °C" } ?: "--"
            canvas.drawText("Temperature", col2Left, row5BaseY, primaryPaint)
            val tempIconX = col2Left + textAreaWidth * 0.245f
            drawTemperatureIcon(canvas, RectF(tempIconX, row5CenterY - iconSize / 2f, tempIconX + iconSize, row5CenterY + iconSize / 2f))
            canvas.drawText(tempVal, tempIconX + iconSize * 1.25f, row5BaseY, primaryPaint)

            cursorY += rowH + rowGap
        }

        if (hasAltRow) {
            canvas.drawText(
                String.format(Locale.US, "Altitude: %.1f m", metadata.altitudeMeters!!),
                textLeft,
                baselineFromTop(cursorY, secondaryPaint),
                secondaryPaint
            )
            cursorY += singleLineH * 0.92f + rowGap
        }

        if (hasNoteRow) {
            canvas.drawText(
                "Note: ${metadata.note.trim()}",
                textLeft,
                baselineFromTop(cursorY, secondaryPaint),
                secondaryPaint
            )
        }

        return output
    }

    private fun drawMapThumbnailWithPin(
        canvas: Canvas,
        rect: RectF,
        mapBitmap: Bitmap?
    ) {
        val corner = rect.width() * 0.03f
        canvas.save()
        val clip = Path().apply { addRoundRect(rect, corner, corner, Path.Direction.CW) }
        canvas.clipPath(clip)

        if (mapBitmap != null && !mapBitmap.isRecycled) {
            canvas.drawBitmap(
                mapBitmap,
                Rect(0, 0, mapBitmap.width, mapBitmap.height),
                rect,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        } else {
            // Clean light street-map fallback when offline
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(241, 245, 249) }
            canvas.drawRect(rect, bg)

            val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(226, 232, 240) }
            canvas.drawRect(
                rect.left + rect.width() * 0.08f,
                rect.top + rect.height() * 0.08f,
                rect.left + rect.width() * 0.42f,
                rect.top + rect.height() * 0.34f,
                blockPaint
            )
            canvas.drawRect(
                rect.left + rect.width() * 0.56f,
                rect.top + rect.height() * 0.14f,
                rect.right - rect.width() * 0.06f,
                rect.top + rect.height() * 0.44f,
                blockPaint
            )
            canvas.drawRect(
                rect.left + rect.width() * 0.14f,
                rect.top + rect.height() * 0.64f,
                rect.left + rect.width() * 0.52f,
                rect.bottom - rect.height() * 0.1f,
                blockPaint
            )

            // Secondary light roads
            val minorRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                strokeWidth = rect.width() * 0.045f
            }
            canvas.drawLine(
                rect.left + rect.width() * 0.52f, rect.top,
                rect.left + rect.width() * 0.44f, rect.bottom,
                minorRoad
            )
            canvas.drawLine(
                rect.left, rect.top + rect.height() * 0.34f,
                rect.right, rect.top + rect.height() * 0.28f,
                minorRoad
            )

            // Main blue highway curve (echoing reference map look)
            val mainRoad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(100, 145, 198)
                style = Paint.Style.STROKE
                strokeWidth = rect.width() * 0.055f
                strokeCap = Paint.Cap.ROUND
            }
            val roadPath = Path().apply {
                moveTo(rect.left - rect.width() * 0.05f, rect.top + rect.height() * 0.58f)
                quadTo(
                    rect.centerX(), rect.top + rect.height() * 0.55f,
                    rect.right + rect.width() * 0.05f, rect.top + rect.height() * 0.36f
                )
            }
            canvas.drawPath(roadPath, mainRoad)
        }

        // Draw golden glow halo at center
        val cx = rect.centerX()
        val cy = rect.centerY() + rect.height() * 0.01f
        val haloR = rect.width() * 0.105f
        val haloFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(115, 251, 191, 36)
            style = Paint.Style.FILL
        }
        val haloStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(210, 245, 158, 11)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, rect.width() * 0.014f)
        }
        canvas.drawCircle(cx, cy, haloR, haloFill)
        canvas.drawCircle(cx, cy, haloR, haloStroke)

        // Draw black teardrop pin with golden-amber inner dot
        val pinR = rect.width() * 0.115f
        val tipY = cy + haloR * 0.18f
        val headCy = tipY - pinR * 1.65f
        val pinPath = Path().apply {
            moveTo(cx, tipY)
            cubicTo(
                cx - pinR * 1.18f, tipY - pinR * 0.85f,
                cx - pinR * 1.12f, headCy - pinR * 0.95f,
                cx, headCy - pinR * 0.95f
            )
            cubicTo(
                cx + pinR * 1.12f, headCy - pinR * 0.95f,
                cx + pinR * 1.18f, tipY - pinR * 0.85f,
                cx, tipY
            )
            close()
        }
        val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(17, 24, 39)
            style = Paint.Style.FILL
        }
        canvas.drawPath(pinPath, pinPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(251, 191, 36)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, headCy, pinR * 0.44f, dotPaint)

        canvas.restore()
    }

    private fun drawWindIcon(canvas: Canvas, bounds: RectF) {
        val w = bounds.width()
        val h = bounds.height()
        val stroke = max(2f, h * 0.09f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
        }
        // Top swirl
        val y1 = bounds.top + h * 0.32f
        canvas.drawLine(bounds.left + w * 0.08f, y1, bounds.left + w * 0.72f, y1, p)
        canvas.drawArc(
            RectF(bounds.left + w * 0.56f, bounds.top + h * 0.10f, bounds.left + w * 0.84f, y1),
            -180f, 270f, false, p
        )
        // Middle long swirl
        val y2 = bounds.top + h * 0.54f
        canvas.drawLine(bounds.left + w * 0.04f, y2, bounds.left + w * 0.86f, y2, p)
        canvas.drawArc(
            RectF(bounds.left + w * 0.72f, bounds.top + h * 0.34f, bounds.left + w * 0.96f, y2),
            -160f, 250f, false, p
        )
        // Bottom swirl curling down
        val y3 = bounds.top + h * 0.74f
        canvas.drawLine(bounds.left + w * 0.16f, y3, bounds.left + w * 0.68f, y3, p)
        canvas.drawArc(
            RectF(bounds.left + w * 0.56f, y3, bounds.left + w * 0.80f, bounds.top + h * 0.95f),
            -90f, 250f, false, p
        )
    }

    private fun drawPressureIcon(canvas: Canvas, bounds: RectF) {
        val w = bounds.width()
        val h = bounds.height()
        val cloudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.FILL
        }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, h * 0.05f)
        }
        // Upper right cloud
        val c1 = RectF(bounds.left + w * 0.36f, bounds.top + h * 0.12f, bounds.right - w * 0.06f, bounds.top + h * 0.48f)
        canvas.drawRoundRect(c1, h * 0.16f, h * 0.16f, cloudPaint)
        canvas.drawCircle(bounds.left + w * 0.62f, bounds.top + h * 0.22f, h * 0.16f, cloudPaint)
        canvas.drawRoundRect(c1, h * 0.16f, h * 0.16f, outline)

        // Lower left cloud
        val c2 = RectF(bounds.left + w * 0.04f, bounds.top + h * 0.56f, bounds.left + w * 0.64f, bounds.bottom - h * 0.08f)
        canvas.drawRoundRect(c2, h * 0.16f, h * 0.16f, cloudPaint)
        canvas.drawCircle(bounds.left + w * 0.32f, bounds.top + h * 0.62f, h * 0.15f, cloudPaint)
        canvas.drawRoundRect(c2, h * 0.16f, h * 0.16f, outline)

        // Small air-pressure arrows
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, h * 0.06f)
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(bounds.left + w * 0.16f, bounds.top + h * 0.26f, bounds.left + w * 0.34f, bounds.top + h * 0.42f, arrowPaint)
        canvas.drawLine(bounds.left + w * 0.68f, bounds.top + h * 0.56f, bounds.left + w * 0.88f, bounds.top + h * 0.72f, arrowPaint)
    }

    private fun drawHumidityIcon(canvas: Canvas, bounds: RectF) {
        val w = bounds.width()
        val h = bounds.height()
        // Blue water droplet on left
        val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.FILL
        }
        val dx = bounds.left + w * 0.30f
        val dropPath = Path().apply {
            moveTo(dx, bounds.top + h * 0.22f)
            cubicTo(
                dx - w * 0.26f, bounds.top + h * 0.58f,
                dx - w * 0.20f, bounds.top + h * 0.84f,
                dx, bounds.top + h * 0.84f
            )
            cubicTo(
                dx + w * 0.20f, bounds.top + h * 0.84f,
                dx + w * 0.26f, bounds.top + h * 0.58f,
                dx, bounds.top + h * 0.22f
            )
            close()
        }
        canvas.drawPath(dropPath, dropPaint)

        // Small '%' inside droplet
        val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = h * 0.28f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("%", dx, bounds.top + h * 0.70f, pctPaint)

        // Thermometer on right
        val tx = bounds.left + w * 0.68f
        val tubeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(tx - w * 0.10f, bounds.top + h * 0.08f, tx + w * 0.10f, bounds.top + h * 0.76f),
            w * 0.10f, w * 0.10f, tubeBg
        )
        canvas.drawCircle(tx, bounds.top + h * 0.78f, w * 0.18f, tubeBg)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(tx - w * 0.06f, bounds.top + h * 0.34f, tx + w * 0.06f, bounds.top + h * 0.76f),
            w * 0.06f, w * 0.06f, fill
        )
        canvas.drawCircle(tx, bounds.top + h * 0.78f, w * 0.13f, fill)
    }

    private fun drawTemperatureIcon(canvas: Canvas, bounds: RectF) {
        val w = bounds.width()
        val h = bounds.height()
        // Golden sun on top-left
        val sx = bounds.left + w * 0.30f
        val sy = bounds.top + h * 0.34f
        val sr = w * 0.16f
        val sunPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(251, 191, 36)
            style = Paint.Style.FILL
        }
        val rayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(251, 191, 36)
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, h * 0.06f)
            strokeCap = Paint.Cap.ROUND
        }
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            canvas.drawLine(
                sx + (sr * 1.25f * cos(angle)).toFloat(),
                sy + (sr * 1.25f * sin(angle)).toFloat(),
                sx + (sr * 1.75f * cos(angle)).toFloat(),
                sy + (sr * 1.75f * sin(angle)).toFloat(),
                rayPaint
            )
        }
        canvas.drawCircle(sx, sy, sr, sunPaint)

        // Thermometer on right
        val tx = bounds.left + w * 0.68f
        val tubeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(tx - w * 0.10f, bounds.top + h * 0.08f, tx + w * 0.10f, bounds.top + h * 0.76f),
            w * 0.10f, w * 0.10f, tubeBg
        )
        canvas.drawCircle(tx, bounds.top + h * 0.78f, w * 0.18f, tubeBg)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(56, 189, 248)
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(tx - w * 0.06f, bounds.top + h * 0.32f, tx + w * 0.06f, bounds.top + h * 0.76f),
            w * 0.06f, w * 0.06f, fill
        )
        canvas.drawCircle(tx, bounds.top + h * 0.78f, w * 0.13f, fill)
    }

    /**
     * Optimized gallery-photo save pipeline: decodes full-res photo, fetches/reuses
     * the map thumbnail, and resolves weather in parallel, then renders in-place
     * without duplicating the full-resolution bitmap.
     */
    suspend fun saveUriPhotoToGallery(
        context: Context,
        sourceUri: Uri,
        metadata: PhotoStampMetadata,
        config: StampConfig,
        filePrefix: String = "GPS_STAMP_EDIT",
        maxDim: Int = MAX_DIMENSION
    ): Uri? {
        return withContext(Dispatchers.IO) {
            coroutineScope {
                val bitmapDeferred = async {
                    loadBitmapFromUri(context, sourceUri, maxDim = maxDim, mutable = true)
                }
                val mapThumbDeferred = async {
                    if (config.applyVisualStamp && metadata.hasCoordinates) {
                        val lat = metadata.latitude!!
                        val lng = metadata.longitude!!
                        MapTileFetcher.getCachedThumbnail(
                            lat = lat,
                            lng = lng,
                            zoom = MapTileFetcher.DEFAULT_ZOOM,
                            style = config.mapStyle
                        ) ?: withTimeoutOrNull(4000L) {
                            MapTileFetcher.fetchMapThumbnail(
                                lat = lat,
                                lng = lng,
                                zoom = MapTileFetcher.DEFAULT_ZOOM,
                                outputSizePx = MapTileFetcher.THUMBNAIL_OUTPUT_PX,
                                style = config.mapStyle
                            )
                        }
                    } else {
                        null
                    }
                }
                val weatherDeferred = async {
                    if (config.showWeather && !metadata.weather.hasAnyData && metadata.hasCoordinates &&
                        WeatherFetcher.isCurrentFor(metadata.timestampMillis)
                    ) {
                        val lat = metadata.latitude!!
                        val lng = metadata.longitude!!
                        WeatherFetcher.getCachedWeather(lat, lng) ?: withTimeoutOrNull(2500L) {
                            WeatherFetcher.fetchCurrentWeather(lat, lng)
                        }
                    } else {
                        null
                    }
                }

                val fullResBitmap = bitmapDeferred.await() ?: return@coroutineScope null
                val mapThumb = mapThumbDeferred.await()
                val fetchedWeather = weatherDeferred.await()
                val enrichedMeta = if (fetchedWeather != null) {
                    metadata.copy(weather = fetchedWeather)
                } else {
                    metadata
                }

                try {
                    savePreparedPhotoToGallery(
                        context = context,
                        bitmap = fullResBitmap,
                        metadata = enrichedMeta,
                        config = config,
                        mapThumb = mapThumb,
                        filePrefix = filePrefix,
                        mutateInPlace = true
                    )
                } finally {
                    if (!fullResBitmap.isRecycled) {
                        fullResBitmap.recycle()
                    }
                }
            }
        }
    }

    suspend fun savePhotoToGallery(
        context: Context,
        bitmap: Bitmap,
        metadata: PhotoStampMetadata,
        config: StampConfig,
        filePrefix: String = "GPS_STAMP",
        mutateInPlace: Boolean = false
    ): Uri? {
        return withContext(Dispatchers.IO) {
            coroutineScope {
                val mapThumbDeferred = async {
                    if (config.applyVisualStamp && metadata.hasCoordinates) {
                        val lat = metadata.latitude!!
                        val lng = metadata.longitude!!
                        MapTileFetcher.getCachedThumbnail(
                            lat = lat,
                            lng = lng,
                            zoom = MapTileFetcher.DEFAULT_ZOOM,
                            style = config.mapStyle
                        ) ?: withTimeoutOrNull(4000L) {
                            MapTileFetcher.fetchMapThumbnail(
                                lat = lat,
                                lng = lng,
                                zoom = MapTileFetcher.DEFAULT_ZOOM,
                                outputSizePx = MapTileFetcher.THUMBNAIL_OUTPUT_PX,
                                style = config.mapStyle
                            )
                        }
                    } else {
                        null
                    }
                }

                val weatherDeferred = async {
                    if (config.showWeather && !metadata.weather.hasAnyData && metadata.hasCoordinates &&
                        WeatherFetcher.isCurrentFor(metadata.timestampMillis)
                    ) {
                        val lat = metadata.latitude!!
                        val lng = metadata.longitude!!
                        WeatherFetcher.getCachedWeather(lat, lng) ?: withTimeoutOrNull(2500L) {
                            WeatherFetcher.fetchCurrentWeather(lat, lng)
                        }
                    } else {
                        null
                    }
                }

                val mapThumb = mapThumbDeferred.await()
                val fetchedWeather = weatherDeferred.await()
                val enrichedMeta = if (fetchedWeather != null) {
                    metadata.copy(weather = fetchedWeather)
                } else {
                    metadata
                }

                savePreparedPhotoToGallery(
                    context = context,
                    bitmap = bitmap,
                    metadata = enrichedMeta,
                    config = config,
                    mapThumb = mapThumb,
                    filePrefix = filePrefix,
                    mutateInPlace = mutateInPlace
                )
            }
        }
    }

    private fun savePreparedPhotoToGallery(
        context: Context,
        bitmap: Bitmap,
        metadata: PhotoStampMetadata,
        config: StampConfig,
        mapThumb: Bitmap?,
        filePrefix: String,
        mutateInPlace: Boolean
    ): Uri? {
        val tempFile = File(context.cacheDir, "temp_stamp_${System.currentTimeMillis()}.jpg")
        return try {
            val finalBitmap = renderStampedBitmap(
                source = bitmap,
                metadata = metadata,
                config = config,
                mapThumbnail = mapThumb,
                mutateInPlace = mutateInPlace
            )

            val nameStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                .format(Date(metadata.timestampMillis))
            val fileName = "${filePrefix}_${nameStamp}.jpg"

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.DATE_TAKEN, metadata.timestampMillis)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/GPSPhotoStamp"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            if (!config.writeExifMetadata) {
                // Fast path: stream JPEG directly into MediaStore without a temp file
                val insertedUri = resolver.insert(collection, values) ?: return null
                resolver.openOutputStream(insertedUri)?.use { out ->
                    BufferedOutputStream(out, 65536).use { bos ->
                        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                        bos.flush()
                    }
                }
                if (finalBitmap !== bitmap) {
                    finalBitmap.recycle()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, done, null, null)
                }
                return insertedUri
            }

            BufferedOutputStream(FileOutputStream(tempFile), 65536).use { bos ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, bos)
                bos.flush()
            }
            if (finalBitmap !== bitmap) {
                finalBitmap.recycle()
            }

            ExifMetadataManager.writeMetadata(tempFile, metadata)

            val insertedUri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(insertedUri)?.use { out ->
                BufferedInputStream(FileInputStream(tempFile), 65536).use { input ->
                    input.copyTo(out, bufferSize = 65536)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val done = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(insertedUri, done, null, null)
            }

            insertedUri
        } catch (_: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    internal fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while ((largest / inSampleSize) > maxDim ||
            (width.toLong() / inSampleSize) * (height.toLong() / inSampleSize) > MAX_PIXELS
        ) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Float, mirrorHorizontal: Boolean): Bitmap {
        val matrix = Matrix()
        if (degrees != 0f) matrix.postRotate(degrees)
        if (mirrorHorizontal) matrix.postScale(-1f, 1f)
        val result = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (result !== bitmap) bitmap.recycle()
        return result
    }

    private data class ThemePalette(
        val bg: Int,
        val border: Int,
        val primary: Int,
        val secondary: Int
    )
}
