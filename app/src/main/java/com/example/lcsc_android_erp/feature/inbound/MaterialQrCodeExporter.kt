package com.example.lcsc_android_erp.feature.inbound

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
import com.example.lcsc_android_erp.domain.model.ComponentDetail
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object MaterialQrCodeExporter {
    private const val PIXELS_PER_MM = 24

    suspend fun createPreviewBitmap(
        context: Context,
        component: ComponentDetail,
        labelWidthMm: Int = PrintSettings.DEFAULT_LABEL_WIDTH_MM,
        labelHeightMm: Int = PrintSettings.DEFAULT_LABEL_HEIGHT_MM
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = "{on:,pc:${component.partNumber.trim()},pm:,qty:,mc:,cc:,pdi:,hp:}"
            createLabelBitmap(
                context = context,
                component = component,
                qrBitmap = createQrBitmap(payload, size = 720),
                labelWidthMm = labelWidthMm,
                labelHeightMm = labelHeightMm
            )
        }
    }

    suspend fun saveBitmapToGallery(
        context: Context,
        partNumber: String,
        bitmap: Bitmap
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = buildFileName(partNumber)
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/LCSC ERP"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: error("无法创建相册文件。")

            resolver.openOutputStream(uri)?.use { outputStream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)) {
                    "二维码写入失败。"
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

    suspend fun saveToGallery(
        context: Context,
        component: ComponentDetail
    ): Result<String> = withContext(Dispatchers.IO) {
        createPreviewBitmap(context, component).fold(
            onSuccess = { bitmap -> saveBitmapToGallery(context, component.partNumber, bitmap) },
            onFailure = { Result.failure(it) }
        )
    }

    private fun buildFileName(partNumber: String): String {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "material_qr_${partNumber.trim()}_$timestamp.png"
    }

    private fun createLabelBitmap(
        context: Context,
        component: ComponentDetail,
        qrBitmap: Bitmap,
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
        val qrInset = 18f * scale

        val subtitle = listOfNotNull(component.brand, component.packageName, component.category)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        val secondarySummary = exporterSecondarySummary(component)
        val detailLine = "${context.getString(R.string.inbound_component_number)}: ${component.partNumber}"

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

        canvas.drawBitmap(
            qrBitmap,
            null,
            RectF(
                mediaLeft + qrInset,
                mediaTop + qrInset,
                mediaRight - qrInset,
                mediaBottom - qrInset
            ),
            null
        )

        var currentY = textTop
        currentY += drawTextBlock(
            canvas = canvas,
            text = component.name ?: component.mpn ?: component.partNumber,
            paint = titlePaint,
            x = textLeft,
            y = currentY,
            width = textWidth,
            maxLines = 3
        )
        if (subtitle.isNotBlank()) {
            currentY += 8f * scale
            currentY += drawTextBlock(
                canvas = canvas,
                text = subtitle,
                paint = subtitlePaint,
                x = textLeft,
                y = currentY,
                width = textWidth,
                maxLines = 3
            )
        }
        secondarySummary?.let {
            currentY += 10f * scale
            currentY += drawTextBlock(
                canvas = canvas,
                text = it,
                paint = bodyPaint,
                x = textLeft,
                y = currentY,
                width = textWidth,
                maxLines = 3
            )
        }
        currentY += 12f * scale
        drawTextBlock(
            canvas = canvas,
            text = detailLine,
            paint = bodyPaint,
            x = textLeft,
            y = currentY,
            width = textWidth,
            maxLines = 3
        )
        return bitmap
    }

    private fun createQrBitmap(content: String, size: Int): Bitmap {
        val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
        return bitmap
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

    private fun exporterSecondarySummary(component: ComponentDetail): String? {
        val preferredKeys = listOf("电阻类型", "阻值", "容值", "精度", "功率")
        return buildList {
            preferredKeys.forEach { key ->
                component.specifications[key]
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let(::add)
            }
            component.specifications
                .filterKeys { it !in preferredKeys }
                .toSortedMap()
                .values
                .map(String::trim)
                .filter { it.isNotEmpty() }
                .forEach(::add)
        }.distinct().joinToString(" · ").takeIf { it.isNotBlank() }
    }
}
