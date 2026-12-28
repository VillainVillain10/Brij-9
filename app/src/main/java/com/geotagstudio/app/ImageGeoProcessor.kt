package com.geotagstudio.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

data class PhotoExifInfo(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitude: Double? = null,
    val timestampMillis: Long? = null
)

suspend fun readPhotoExif(context: Context, uri: Uri): PhotoExifInfo =
    withContext(Dispatchers.IO) {
        val originalUri = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.setRequireOriginal(uri)
            } else {
                uri
            }
        } catch (_: Exception) {
            uri
        }

        val stream = try {
            context.contentResolver.openInputStream(originalUri)
        } catch (_: Exception) {
            try {
                context.contentResolver.openInputStream(uri)
            } catch (_: Exception) {
                null
            }
        } ?: return@withContext PhotoExifInfo()

        stream.use { input ->
            try {
                val exif = ExifInterface(input)
                val latLong = exif.latLong
                val alt = exif.getAltitude(Double.NaN).takeIf { !it.isNaN() }
                val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                val millis = rawDate?.let { parseExifDate(it) }
                PhotoExifInfo(
                    latitude = latLong?.getOrNull(0),
                    longitude = latLong?.getOrNull(1),
                    altitude = alt,
                    timestampMillis = millis
                )
            } catch (_: Exception) {
                PhotoExifInfo()
            }
        }
    }

private fun parseExifDate(raw: String): Long? = try {
    SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw.trim())?.time
} catch (_: Exception) {
    null
}

suspend fun loadOrientedBitmap(
    context: Context,
    uri: Uri,
    maxSidePx: Int = 2560
): Bitmap? = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    val boundsStream = resolver.openInputStream(uri) ?: return@withContext null
    boundsStream.use {
        BitmapFactory.decodeStream(it, null, bounds)
    }

    val rawMax = max(bounds.outWidth, bounds.outHeight)
    if (rawMax <= 0) return@withContext null

    var sampleSize = 1
    while (rawMax / sampleSize > maxSidePx) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOpts)
    } ?: return@withContext null

    val orientation = try {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.preScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.preScale(-1f, 1f)
        }
        else -> return@withContext decoded
    }

    val rotated = Bitmap.createBitmap(
        decoded,
        0,
        0,
        decoded.width,
        decoded.height,
        matrix,
        true
    )
    if (rotated !== decoded) decoded.recycle()
    rotated
}

fun renderStampedBitmap(
    source: Bitmap,
    data: GeoStampData,
    miniMap: Bitmap?,
    logoBitmap: Bitmap?
): Bitmap {
    if (data.stampStyle == StampStyle.CLASSIC_GPS) {
        return renderClassicGpsStamp(source, data, miniMap, logoBitmap)
    }
    return renderModernCardStamp(source, data, miniMap, logoBitmap)
}

private fun renderClassicGpsStamp(
    source: Bitmap,
    data: GeoStampData,
    miniMap: Bitmap?,
    logoBitmap: Bitmap?
): Bitmap {
    val result = source.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(result)
    val w = result.width.toFloat()
    val h = result.height.toFloat()
    val s = (w / 1080f).coerceIn(0.42f, 3.0f)

    val margin = 22f * s
    val gap = 16f * s
    val cardPadX = 18f * s
    val cardPadY = 14f * s
    val radius = 10f * s
    val alphaInt = (data.cardOpacity.coerceIn(0.25f, 0.96f) * 255).roundToInt()

    val showMap = data.showMiniMap
    val mapW = if (showMap) (w * 0.21f).coerceIn(130f * s, 260f * s) else 0f
    val cardLeft = if (showMap) margin + mapW + gap else margin
    val cardRight = w - margin
    val cardWidth = cardRight - cardLeft

    val hasRightCol = data.showStampLogo ||
        (data.showTelemetry && data.temperature.isNotBlank()) ||
        (data.showCompassMagnetic && (data.compassText.isNotBlank() || data.magneticField.isNotBlank()))
    val rightColW = if (hasRightCol) (195f * s).coerceAtMost(cardWidth * 0.30f) else 0f
    val textWidth = (cardWidth - cardPadX * 2f - rightColW - if (hasRightCol) 12f * s else 0f)
        .roundToInt()
        .coerceAtLeast(120)

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 38f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1F5F9")
        textSize = 20f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 19f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    data class TextBlock(val layout: StaticLayout, val topGap: Float)
    val blocks = mutableListOf<TextBlock>()
    fun addBlock(text: String, paint: TextPaint, topGap: Float) {
        if (text.isBlank()) return
        val layout = StaticLayout.Builder
            .obtain(text.trim(), 0, text.trim().length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f * s, 1.04f)
            .build()
        blocks += TextBlock(layout, if (blocks.isEmpty()) 0f else topGap)
    }

    val headline = data.placeTitle.ifBlank {
        if (data.hasValidCoordinates()) "Pinned Location" else "GeoTag Studio"
    }
    addBlock(headline, titlePaint, 0f)
    if (data.showAddress && data.address.isNotBlank()) {
        addBlock(data.address, bodyPaint, 6f * s)
    }
    if (data.showLatLong && (data.latitude.isNotBlank() || data.longitude.isNotBlank())) {
        val latStr = data.latitude.trim().let { if (it.endsWith("°") || it.isEmpty()) it else "${it}°" }
        val lonStr = data.longitude.trim().let { if (it.endsWith("°") || it.isEmpty()) it else "${it}°" }
        val altSuffix = data.altitude.trim().takeIf { it.isNotEmpty() }?.let { "  Alt ${it}m" }.orEmpty()
        addBlock("Lat $latStr Long $lonStr$altSuffix", subPaint, 5f * s)
    }
    if (data.showPlusCode && data.plusCode.isNotBlank()) {
        addBlock("Plus Code : ${data.plusCode.trim()}", subPaint, 4f * s)
    }
    if (data.showDateTime && data.dateTimeText.isNotBlank()) {
        addBlock(data.dateTimeText, subPaint, 5f * s)
    }
    if (data.showNote) {
        if (data.noteLine1.isNotBlank()) addBlock(data.noteLine1, subPaint, 4f * s)
        if (data.noteLine2.isNotBlank()) addBlock(data.noteLine2, subPaint, 3f * s)
    }

    val leftTextHeight = blocks.sumOf { (it.topGap + it.layout.height).toDouble() }.toFloat()

    // Bottom telemetry row items
    val bottomItems = mutableListOf<Pair<String, String>>()
    if (data.showTelemetry) {
        if (data.windSpeed.isNotBlank()) bottomItems += "wind" to data.windSpeed.trim()
        if (data.humidity.isNotBlank()) bottomItems += "humidity" to data.humidity.trim()
        if (data.pressure.isNotBlank()) bottomItems += "pressure" to data.pressure.trim()
    }
    val bottomRowHeight = if (bottomItems.isNotEmpty() || (data.showCompassMagnetic && data.magneticField.isNotBlank())) {
        44f * s
    } else {
        0f
    }

    // Right column estimated height
    var rightColMinH = 0f
    if (data.showStampLogo && logoBitmap != null) rightColMinH += 88f * s
    if (data.showTelemetry && data.temperature.isNotBlank()) rightColMinH += 46f * s
    if (data.showCompassMagnetic && data.compassText.isNotBlank()) rightColMinH += 44f * s
    if (data.showCompassMagnetic && data.magneticField.isNotBlank()) rightColMinH += 42f * s

    val mainBodyHeight = max(leftTextHeight + if (bottomRowHeight > 0f) bottomRowHeight + 10f * s else 0f, rightColMinH)
    val cardHeight = max(mainBodyHeight + cardPadY * 2f, if (showMap) mapW * 1.10f else 170f * s)
    val cardBottom = h - margin
    val cardTop = (cardBottom - cardHeight).coerceAtLeast(margin + 54f * s)

    // 1. Floating top-right badge (sits right on top of the main card)
    if (data.showTopBadge && data.badgeTitle.isNotBlank()) {
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f * s
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bIconSize = if (logoBitmap != null) 28f * s else 0f
        val bPadX = 14f * s
        val bGap = if (logoBitmap != null) 8f * s else 0f
        val textW = badgeTextPaint.measureText(data.badgeTitle.trim())
        val badgeW = bPadX * 2f + bIconSize + bGap + textW
        val badgeH = 44f * s
        val badgeRect = RectF(cardRight - badgeW, cardTop - badgeH, cardRight, cardTop)

        val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alphaInt + 18).coerceAtMost(245), 14, 18, 26)
        }
        val badgePath = Path().apply {
            addRoundRect(
                badgeRect,
                floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f),
                Path.Direction.CW
            )
        }
        canvas.drawPath(badgePath, badgeBg)

        var bx = badgeRect.left + bPadX
        if (logoBitmap != null) {
            val iconTop = badgeRect.centerY() - bIconSize / 2f
            val iconRect = RectF(bx, iconTop, bx + bIconSize, iconTop + bIconSize)
            val iconClip = Path().apply { addRoundRect(iconRect, 5f * s, 5f * s, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(iconClip)
            canvas.drawBitmap(logoBitmap, null, iconRect, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            bx += bIconSize + bGap
        }
        val fm = badgeTextPaint.fontMetrics
        val baseline = badgeRect.centerY() - (fm.ascent + fm.descent) / 2f
        canvas.drawText(data.badgeTitle.trim(), bx, baseline, badgeTextPaint)
    }

    // 2. Left Mini-Map Box (full height matching card)
    if (showMap) {
        val mapRect = RectF(margin, cardTop, margin + mapW, cardBottom)
        val clipPath = Path().apply { addRoundRect(mapRect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        if (miniMap != null) {
            // Center-crop fill
            val srcRatio = miniMap.width.toFloat() / miniMap.height.toFloat()
            val dstRatio = mapRect.width() / mapRect.height()
            val drawRect = if (srcRatio > dstRatio) {
                val scaledW = mapRect.height() * srcRatio
                val dx = (scaledW - mapRect.width()) / 2f
                RectF(mapRect.left - dx, mapRect.top, mapRect.right + dx, mapRect.bottom)
            } else {
                val scaledH = mapRect.width() / srcRatio
                val dy = (scaledH - mapRect.height()) / 2f
                RectF(mapRect.left, mapRect.top - dy, mapRect.right, mapRect.bottom + dy)
            }
            canvas.drawBitmap(miniMap, null, drawRect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            drawOfflineMapPlaceholder(canvas, mapRect, s)
        }
        canvas.restore()
    }

    // 3. Main Dark Translucent Card
    val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)
    val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(alphaInt, 14, 18, 26)
    }
    val topRightRadius = if (data.showTopBadge && data.badgeTitle.isNotBlank()) 0f else radius
    val cardPath = Path().apply {
        addRoundRect(
            cardRect,
            floatArrayOf(radius, radius, topRightRadius, topRightRadius, radius, radius, radius, radius),
            Path.Direction.CW
        )
    }
    canvas.drawPath(cardPath, cardBg)

    // 4. Draw Left Text Column
    var cursorY = cardTop + cardPadY
    val textLeft = cardLeft + cardPadX
    for (block in blocks) {
        cursorY += block.topGap
        canvas.save()
        canvas.translate(textLeft, cursorY)
        block.layout.draw(canvas)
        canvas.restore()
        cursorY += block.layout.height
    }

    // 5. Draw Right Telemetry & Logo Column
    val metricPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val rightColLeft = cardRight - cardPadX - rightColW
    var rightY = cardTop + cardPadY + 4f * s

    if (data.showStampLogo && logoBitmap != null) {
        val logoSz = 78f * s
        val logoLeft = cardRight - cardPadX - logoSz - 16f * s
        val logoRect = RectF(logoLeft, rightY, logoLeft + logoSz, rightY + logoSz)
        val logoClip = Path().apply { addRoundRect(logoRect, 12f * s, 12f * s, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(logoClip)
        canvas.drawBitmap(logoBitmap, null, logoRect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        rightY += logoSz + 16f * s
    }

    if (data.showTelemetry && data.temperature.isNotBlank()) {
        drawSunIcon(canvas, rightColLeft + 18f * s, rightY + 14f * s, 14f * s)
        val fm = metricPaint.fontMetrics
        canvas.drawText(
            data.temperature.trim(),
            rightColLeft + 44f * s,
            rightY + 14f * s - (fm.ascent + fm.descent) / 2f,
            metricPaint
        )
        rightY += 44f * s
    }

    if (data.showCompassMagnetic && data.compassText.isNotBlank()) {
        drawCompassIcon(canvas, rightColLeft + 18f * s, rightY + 14f * s, 14f * s)
        val fm = metricPaint.fontMetrics
        canvas.drawText(
            data.compassText.trim(),
            rightColLeft + 44f * s,
            rightY + 14f * s - (fm.ascent + fm.descent) / 2f,
            metricPaint
        )
    }

    // 6. Bottom Telemetry Bar (Wind, Humidity, Pressure, Magnetic Field)
    if (bottomRowHeight > 0f) {
        val rowCenterY = cardBottom - cardPadY - 14f * s
        val fm = metricPaint.fontMetrics
        val baseline = rowCenterY - (fm.ascent + fm.descent) / 2f

        val leftBarW = (if (data.showCompassMagnetic && data.magneticField.isNotBlank()) {
            rightColLeft - textLeft - 12f * s
        } else {
            cardRight - cardPadX - textLeft
        }).coerceAtLeast(100f * s)

        if (bottomItems.isNotEmpty()) {
            val slotW = leftBarW / bottomItems.size.toFloat()
            bottomItems.forEachIndexed { idx, (kind, value) ->
                val sx = textLeft + idx * slotW
                when (kind) {
                    "wind" -> drawWindIcon(canvas, sx + 14f * s, rowCenterY, 13f * s)
                    "humidity" -> drawHumidityIcon(canvas, sx + 14f * s, rowCenterY, 13f * s)
                    "pressure" -> drawPressureIcon(canvas, sx + 14f * s, rowCenterY, 13f * s)
                }
                canvas.drawText(value, sx + 36f * s, baseline, metricPaint)
            }
        }

        if (data.showCompassMagnetic && data.magneticField.isNotBlank()) {
            drawMagneticIcon(canvas, rightColLeft + 18f * s, rowCenterY, 14f * s)
            canvas.drawText(data.magneticField.trim(), rightColLeft + 44f * s, baseline, metricPaint)
        }
    }

    return result
}

private fun renderModernCardStamp(
    source: Bitmap,
    data: GeoStampData,
    miniMap: Bitmap?,
    logoBitmap: Bitmap?
): Bitmap {
    val result = source.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(result)
    val w = result.width.toFloat()
    val h = result.height.toFloat()
    val s = (w / 1080f).coerceIn(0.45f, 3.0f)

    val outerMargin = 24f * s
    val pad = 20f * s
    val cornerRadius = 22f * s
    val mapGap = 18f * s
    val alphaInt = (data.cardOpacity.coerceIn(0.3f, 0.96f) * 255).roundToInt()

    val isLight = data.stampStyle == StampStyle.LIGHT_CARD
    val isMinimal = data.stampStyle == StampStyle.MINIMAL_LINE

    val titleColor = if (isLight) Color.parseColor("#0F172A") else Color.WHITE
    val bodyColor = if (isLight) Color.parseColor("#334155") else Color.parseColor("#E2E8F0")
    val metaColor = if (isLight) Color.parseColor("#0F766E") else Color.parseColor("#5EEAD4")

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = titleColor
        textSize = 31f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val addressPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bodyColor
        textSize = 22f * s
    }
    val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = metaColor
        textSize = 20f * s
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val detailPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bodyColor
        textSize = 20f * s
    }

    val cardLeft = outerMargin
    val cardRight = w - outerMargin
    val cardWidth = cardRight - cardLeft

    val showMapBox = data.showMiniMap
    val mapSize = if (showMapBox) (190f * s).coerceAtMost(cardWidth * 0.30f) else 0f
    val logoRightReserve = if (data.showStampLogo && logoBitmap != null) 74f * s else 0f
    val textLeft = if (showMapBox) cardLeft + pad + mapSize + mapGap else cardLeft + pad
    val textWidth = (cardRight - pad - textLeft - logoRightReserve).roundToInt().coerceAtLeast(100)

    data class TextBlock(val layout: StaticLayout, val topGap: Float)
    val blocks = mutableListOf<TextBlock>()
    fun addBlock(text: String, paint: TextPaint, topGap: Float) {
        if (text.isBlank()) return
        val layout = StaticLayout.Builder
            .obtain(text.trim(), 0, text.trim().length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f * s, 1.05f)
            .build()
        blocks += TextBlock(layout, if (blocks.isEmpty()) 0f else topGap)
    }

    val headline = data.placeTitle.ifBlank {
        if (data.hasValidCoordinates()) "Pinned Location" else data.badgeTitle.ifBlank { "GeoTag Studio" }
    }
    addBlock(headline, titlePaint, 0f)
    if (data.showAddress && data.address.isNotBlank()) addBlock(data.address, addressPaint, 6f * s)
    if (data.showLatLong && (data.latitude.isNotBlank() || data.longitude.isNotBlank())) {
        val altPart = data.altitude.trim().takeIf { it.isNotEmpty() }?.let { " • Alt ${it}m" }.orEmpty()
        addBlock("Lat ${data.latitude.trim()} • Lon ${data.longitude.trim()}$altPart", metaPaint, 7f * s)
    }
    if (data.showPlusCode && data.plusCode.isNotBlank()) {
        addBlock("Plus Code: ${data.plusCode.trim()}", detailPaint, 4f * s)
    }
    if (data.showDateTime && data.dateTimeText.isNotBlank()) {
        addBlock(data.dateTimeText, detailPaint, 5f * s)
    }
    val telemetrySummary = buildList {
        if (data.showTelemetry) {
            if (data.temperature.isNotBlank()) add(data.temperature.trim())
            if (data.windSpeed.isNotBlank()) add(data.windSpeed.trim())
            if (data.humidity.isNotBlank()) add("RH ${data.humidity.trim()}")
            if (data.pressure.isNotBlank()) add(data.pressure.trim())
        }
        if (data.showCompassMagnetic) {
            if (data.compassText.isNotBlank()) add(data.compassText.trim())
            if (data.magneticField.isNotBlank()) add(data.magneticField.trim())
        }
    }.joinToString(" • ")
    if (telemetrySummary.isNotBlank()) addBlock(telemetrySummary, detailPaint, 5f * s)

    if (data.showNote) {
        val combinedNote = listOf(data.noteLine1, data.noteLine2).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" • ")
        if (combinedNote.isNotEmpty()) addBlock(combinedNote, detailPaint, 5f * s)
    }

    val textHeight = blocks.sumOf { (it.topGap + it.layout.height).toDouble() }.toFloat()
    val contentHeight = max(textHeight, if (showMapBox) mapSize else 0f)
    val cardHeight = contentHeight + pad * 2f
    val cardBottom = h - outerMargin
    val cardTop = (cardBottom - cardHeight).coerceAtLeast(outerMargin)

    if (isMinimal) {
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                (cardTop - 90f * s).coerceAtLeast(0f),
                0f,
                h,
                Color.TRANSPARENT,
                Color.argb(220, 10, 14, 22),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, (cardTop - 90f * s).coerceAtLeast(0f), w, h, scrimPaint)
    } else {
        val bgRect = RectF(cardLeft, cardTop, cardRight, cardBottom)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isLight) Color.argb(alphaInt.coerceAtLeast(200), 255, 255, 255)
            else Color.argb(alphaInt, 15, 23, 42)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * s
            color = if (isLight) Color.argb(75, 15, 23, 42) else Color.argb(70, 255, 255, 255)
        }
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint)
        canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, borderPaint)
    }

    if (showMapBox) {
        val mapTop = cardTop + (cardHeight - mapSize) / 2f
        val mapRect = RectF(cardLeft + pad, mapTop, cardLeft + pad + mapSize, mapTop + mapSize)
        val clipPath = Path().apply { addRoundRect(mapRect, 14f * s, 14f * s, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        if (miniMap != null) {
            canvas.drawBitmap(miniMap, null, mapRect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            drawOfflineMapPlaceholder(canvas, mapRect, s)
        }
        canvas.restore()
    }

    if (data.showStampLogo && logoBitmap != null) {
        val sz = 58f * s
        val logoRect = RectF(cardRight - pad - sz, cardTop + pad, cardRight - pad, cardTop + pad + sz)
        val clip = Path().apply { addRoundRect(logoRect, 10f * s, 10f * s, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(logoBitmap, null, logoRect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }

    var cursorY = cardTop + (cardHeight - textHeight) / 2f
    for (block in blocks) {
        cursorY += block.topGap
        canvas.save()
        canvas.translate(textLeft, cursorY)
        block.layout.draw(canvas)
        canvas.restore()
        cursorY += block.layout.height
    }

    return result
}

private fun drawSunIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FACC15")
        strokeWidth = r * 0.22f
        strokeCap = Paint.Cap.ROUND
    }
    canvas.drawCircle(cx, cy, r * 0.55f, p)
    for (i in 0 until 8) {
        val a = i * Math.PI / 4.0
        val x1 = cx + (cos(a) * r * 0.78).toFloat()
        val y1 = cy + (sin(a) * r * 0.78).toFloat()
        val x2 = cx + (cos(a) * r * 1.08).toFloat()
        val y2 = cy + (sin(a) * r * 1.08).toFloat()
        canvas.drawLine(x1, y1, x2, y2, p)
    }
}

private fun drawCompassIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#38BDF8") }
    val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val needleN = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
    val needleS = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
    canvas.drawCircle(cx, cy, r, ring)
    canvas.drawCircle(cx, cy, r * 0.76f, inner)
    val northPath = Path().apply {
        moveTo(cx, cy - r * 0.6f)
        lineTo(cx - r * 0.24f, cy)
        lineTo(cx + r * 0.24f, cy)
        close()
    }
    val southPath = Path().apply {
        moveTo(cx, cy + r * 0.6f)
        lineTo(cx - r * 0.24f, cy)
        lineTo(cx + r * 0.24f, cy)
        close()
    }
    canvas.drawPath(northPath, needleN)
    canvas.drawPath(southPath, needleS)
}

private fun drawWindIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = r * 0.22f
        strokeCap = Paint.Cap.ROUND
    }
    canvas.drawLine(cx - r, cy - r * 0.45f, cx + r * 0.5f, cy - r * 0.45f, p)
    canvas.drawLine(cx - r * 0.8f, cy, cx + r * 0.9f, cy, p)
    canvas.drawLine(cx - r * 0.6f, cy + r * 0.45f, cx + r * 0.4f, cy + r * 0.45f, p)
}

private fun drawHumidityIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val drop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#38BDF8") }
    val path = Path().apply {
        moveTo(cx, cy - r)
        cubicTo(cx + r * 0.95f, cy + r * 0.05f, cx + r * 0.8f, cy + r, cx, cy + r)
        cubicTo(cx - r * 0.8f, cy + r, cx - r * 0.95f, cy + r * 0.05f, cx, cy - r)
        close()
    }
    canvas.drawPath(path, drop)
    val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = r * 0.95f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    canvas.drawText("%", cx, cy + r * 0.5f, txt)
}

private fun drawPressureIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
    val dial = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
        strokeWidth = r * 0.2f
        strokeCap = Paint.Cap.ROUND
    }
    canvas.drawCircle(cx, cy, r, ring)
    canvas.drawCircle(cx, cy, r * 0.72f, dial)
    canvas.drawLine(cx, cy, cx + r * 0.45f, cy - r * 0.4f, needle)
}

private fun drawMagneticIcon(canvas: Canvas, cx: Float, cy: Float, r: Float) {
    val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        style = Paint.Style.STROKE
        strokeWidth = r * 0.16f
    }
    canvas.drawArc(RectF(cx - r, cy - r * 0.8f, cx - r * 0.2f, cy + r * 0.8f), 110f, 140f, false, arc)
    canvas.drawArc(RectF(cx + r * 0.2f, cy - r * 0.8f, cx + r, cy + r * 0.8f), -70f, 140f, false, arc)
    val mag = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.STROKE
        strokeWidth = r * 0.28f
        strokeCap = Paint.Cap.ROUND
    }
    canvas.drawArc(RectF(cx - r * 0.35f, cy - r * 0.45f, cx + r * 0.35f, cy + r * 0.45f), 0f, 180f, false, mag)
}

private fun drawOfflineMapPlaceholder(canvas: Canvas, rect: RectF, s: Float) {
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
    canvas.drawRect(rect, bg)
    val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 148, 163, 184)
        strokeWidth = 1.5f * s
    }
    val step = rect.width() / 4f
    for (i in 1..3) {
        canvas.drawLine(rect.left + i * step, rect.top, rect.left + i * step, rect.bottom, grid)
    }
    val stepY = rect.height() / 4f
    for (i in 1..3) {
        canvas.drawLine(rect.left, rect.top + i * stepY, rect.right, rect.top + i * stepY, grid)
    }
    val cx = rect.centerX()
    val cy = rect.centerY()
    canvas.drawCircle(cx, cy, 18f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(65, 20, 184, 166) })
    canvas.drawCircle(cx, cy, 10f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    canvas.drawCircle(cx, cy, 6.5f * s, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") })
}

suspend fun saveStampedJpegWithExif(
    context: Context,
    stampedBitmap: Bitmap,
    data: GeoStampData
): Uri? = withContext(Dispatchers.IO) {
    val tempFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.jpg")
    val fileName = "GeoTag_${System.currentTimeMillis()}.jpg"
    try {
        FileOutputStream(tempFile).use { out ->
            stampedBitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }

        if (data.writeExif) {
            val exif = ExifInterface(tempFile.absolutePath)
            val lat = data.parsedLatitude()
            val lon = data.parsedLongitude()
            if (lat != null && lon != null) {
                exif.setLatLong(lat, lon)
            }
            data.parsedAltitude()?.let { alt ->
                exif.setAltitude(alt)
            }
            val exifDate = formatExifDate(data.timestampMillis)
            exif.setAttribute(ExifInterface.TAG_DATETIME, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, exifDate)
            exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, exifDate)
            exif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            val description = listOf(data.placeTitle, data.address, data.plusCode, data.noteLine1, data.noteLine2)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" | ")
            if (description.isNotEmpty()) {
                exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, description)
            }
            exif.saveAttributes()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/GeoTagStudio"
                )
                put(MediaStore.Images.Media.DATE_TAKEN, data.timestampMillis)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val savedUri = resolver.insert(collection, values) ?: return@withContext null
            resolver.openOutputStream(savedUri)?.use { out ->
                tempFile.inputStream().use { input -> input.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(savedUri, values, null, null)
            savedUri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "GeoTagStudio"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            tempFile.copyTo(dest, overwrite = true)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("image/jpeg"), null)
            Uri.fromFile(dest)
        }
    } catch (_: Exception) {
        null
    } finally {
        tempFile.delete()
    }
}
