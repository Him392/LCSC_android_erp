package com.example.lcsc_android_erp.feature.inventory

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.example.lcsc_android_erp.R
import com.example.lcsc_android_erp.core.printer.PrintSettings
import com.example.lcsc_android_erp.core.printer.PrintTypeface
import com.example.lcsc_android_erp.domain.model.StockLocationCell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object LocationLabelExporter {
    private const val PIXELS_PER_MM = 24

    suspend fun createPreviewBitmap(
        context: Context,
        cell: StockLocationCell,
        inventoryCount: Int,
        labelWidthMm: Int = PrintSettings.DEFAULT_LABEL_WIDTH_MM,
        labelHeightMm: Int = PrintSettings.DEFAULT_LABEL_HEIGHT_MM
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            createLabelBitmap(
                context = context,
                cell = cell,
                inventoryCount = inventoryCount,
                labelWidthMm = labelWidthMm,
                labelHeightMm = labelHeightMm
            )
        }
    }

    suspend fun saveBitmapToGallery(
        context: Context,
        locationCode: String,
        bitmap: Bitmap
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = buildFileName(locationCode)
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/LCSC ERP")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: error("无法创建相册文件。")

            resolver.openOutputStream(uri)?.use { outputStream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)) {
                    "标签写入失败。"
                }
            } ?: error("无法打开相册输出流。")

            resolver.update(
                uri,
                ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) },
                null,
                null
            )
            fileName
        }
    }

    private fun buildFileName(locationCode: String): String {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "location_label_${locationCode.trim()}_$timestamp.png"
    }

    private fun createLabelBitmap(
        context: Context,
        cell: StockLocationCell,
        inventoryCount: Int,
        labelWidthMm: Int,
        labelHeightMm: Int
    ): Bitmap {
        val safeWidthMm = labelWidthMm.coerceIn(
            PrintSettings.MIN_LABEL_WIDTH_MM,
            PrintSettings.MAX_LABEL_WIDTH_MM
        )
        val safeHeightMm = labelHeightMm.coerceIn(
            PrintSettings.MIN_LABEL_HEIGHT_MM,
            PrintSettings.MAX_LABEL_HEIGHT_MM
        )
        val width = safeWidthMm * PIXELS_PER_MM
        val height = safeHeightMm * PIXELS_PER_MM
        val scale = min(width / 1200f, height / 720f).coerceIn(0.45f, 1.3f)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#F5F7FA"))

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCE3EA")
            style = Paint.Style.STROKE
            strokeWidth = (2f * scale).coerceAtLeast(1.5f)
        }
        val mediaBackgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EEF2F6")
            style = Paint.Style.FILL
        }
        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 460f * scale
            textAlign = Paint.Align.CENTER
            typeface = PrintTypeface.bold
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 74f * scale
            typeface = PrintTypeface.bold
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5B6470")
            textSize = 48f * scale
            typeface = PrintTypeface.regular
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 48f * scale
            typeface = PrintTypeface.regular
        }

        val outerPadding = 12f * scale
        val cardRadius = 28f * scale
        val contentPadding = 22f * scale
        val sectionGap = 22f * scale
        val cardLeft = outerPadding
        val cardTop = outerPadding
        val cardRight = width - outerPadding
        val cardBottom = height - outerPadding
        val innerWidth = (cardRight - cardLeft) - contentPadding * 2f
        val innerHeight = (cardBottom - cardTop) - contentPadding * 2f
        val isHorizontal = width >= height * 1.15f

        val mediaLeft: Float
        val mediaTop: Float
        val mediaSize: Float
        val textLeft: Float
        val textTop: Float
        val textWidth: Int

        if (isHorizontal) {
            mediaSize = min(innerHeight, innerWidth * 0.58f)
            mediaLeft = cardLeft + contentPadding
            mediaTop = cardTop + contentPadding + (innerHeight - mediaSize) / 2f
            textLeft = mediaLeft + mediaSize + sectionGap
            textTop = cardTop + contentPadding
            textWidth = (cardRight - contentPadding - textLeft).toInt().coerceAtLeast(1)
        } else {
            mediaSize = min(innerWidth, innerHeight * 0.52f)
            mediaLeft = cardLeft + contentPadding + (innerWidth - mediaSize) / 2f
            mediaTop = cardTop + contentPadding
            textLeft = cardLeft + contentPadding
            textTop = mediaTop + mediaSize + sectionGap
            textWidth = innerWidth.toInt().coerceAtLeast(1)
        }
        val mediaRight = mediaLeft + mediaSize
        val mediaBottom = mediaTop + mediaSize

        val title = cell.displayName?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.inventory_location_label_type)
        val subtitle = context.getString(R.string.inventory_location_label_type)
        val countLine = context.getString(R.string.inventory_location_label_count, inventoryCount)
        val quantityLine = context.getString(
            R.string.inventory_location_label_quantity,
            displayQuantityText(context, cell.totalQuantity)
        )

        canvas.drawRoundRect(
            RectF(cardLeft, cardTop, cardRight, cardBottom),
            cardRadius,
            cardRadius,
            cardPaint
        )
        canvas.drawRoundRect(
            RectF(cardLeft, cardTop, cardRight, cardBottom),
            cardRadius,
            cardRadius,
            borderPaint
        )
        canvas.drawRoundRect(
            RectF(mediaLeft, mediaTop, mediaRight, mediaBottom),
            22f * scale,
            22f * scale,
            mediaBackgroundPaint
        )
        val codeText = cell.code.trim().ifBlank { "-" }
        val codeInset = 36f * scale
        codePaint.textSize = fitSingleLineTextSize(
            paint = codePaint,
            text = codeText,
            maxWidth = (mediaSize - codeInset * 2f).coerceAtLeast(1f),
            maxHeight = (mediaSize - codeInset * 2f).coerceAtLeast(1f),
            minSize = 48f * scale,
            maxSize = 460f * scale
        )
        val codeBaseline = mediaTop + mediaSize / 2f - (codePaint.descent() + codePaint.ascent()) / 2f
        canvas.drawText(
            codeText,
            mediaLeft + mediaSize / 2f,
            codeBaseline,
            codePaint
        )

        var currentY = textTop
        currentY += drawTextBlock(canvas, title, titlePaint, textLeft, currentY, textWidth, 3)
        currentY += 8f * scale
        currentY += drawTextBlock(canvas, subtitle, subtitlePaint, textLeft, currentY, textWidth, 2)
        currentY += 10f * scale
        currentY += drawTextBlock(canvas, countLine, bodyPaint, textLeft, currentY, textWidth, 2)
        currentY += 10f * scale
        drawTextBlock(canvas, quantityLine, bodyPaint, textLeft, currentY, textWidth, 2)
        return bitmap
    }

    private fun displayQuantityText(context: Context, quantity: Int): String {
        return if (quantity == 0) {
            context.getString(R.string.inventory_unknown_quantity)
        } else {
            quantity.toString()
        }
    }

    private fun drawTextBlock(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        x: Float,
        y: Float,
        width: Int,
        maxLines: Int
    ): Float {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }

    private fun fitSingleLineTextSize(
        paint: TextPaint,
        text: String,
        maxWidth: Float,
        maxHeight: Float,
        minSize: Float,
        maxSize: Float
    ): Float {
        if (text.isBlank()) {
            return minSize
        }

        var low = minSize
        var high = maxSize
        var best = minSize
        repeat(24) {
            val mid = (low + high) / 2f
            paint.textSize = mid
            val width = paint.measureText(text)
            val height = paint.fontMetrics.let { it.descent - it.ascent }
            if (width <= maxWidth && height <= maxHeight) {
                best = mid
                low = mid
            } else {
                high = mid
            }
        }
        return best
    }
}
