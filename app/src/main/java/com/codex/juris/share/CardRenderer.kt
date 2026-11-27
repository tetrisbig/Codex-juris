package com.codex.juris.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.codex.juris.data.Article
import com.codex.juris.data.Norm
import java.io.File
import java.io.FileOutputStream

/**
 * Desenha o card de citação direto em Bitmap (android.graphics), sem depender
 * de WebView nem de screenshot de composable — o resultado sai igual em
 * qualquer aparelho e em resolução fixa.
 */
object CardRenderer {

    private const val TEXT = 0xFFE6E8EC.toInt()
    private const val MUTED = 0xFF9DA3AF.toInt()

    fun render(
        context: Context,
        norm: Norm,
        article: Article,
        format: ShareFormat,
        theme: ShareTheme,
        showUrn: Boolean
    ): File {
        val story = format == ShareFormat.STORY
        val width = 1080
        val height = if (story) 1920 else 1080

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                theme.top, theme.bottom,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)

        val margin = 64f
        val padding = 56f
        val contentLeft = margin + padding
        val contentWidth = (width - 2 * margin - 2 * padding).toInt()

        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = (theme.accent and 0x00FFFFFF) or 0x33000000
        }
        canvas.drawRoundRect(
            RectF(margin, margin, width - margin, height - margin),
            48f, 48f, frame
        )

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT
            textSize = 34f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.08f
        }
        val smallPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MUTED
            textSize = 24f
            typeface = Typeface.MONOSPACE
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accent
            textSize = 28f
            typeface = Typeface.MONOSPACE
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT
            textSize = if (story) 50f else 44f
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }
        val footerTitle = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT
            textSize = 32f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val footerSmall = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MUTED
            textSize = 24f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val accentPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accent
            textSize = 26f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }

        val body = fitBody(
            article.text,
            bodyPaint,
            contentWidth,
            maxHeight = if (story) 900 else 520
        )

        val bodyLayout = layoutOf(body, bodyPaint, contentWidth)
        val quoteHeight = bodyLayout.height

        val blockHeight = 96f + 70f + 40f + quoteHeight + 60f + 150f
        val startY = if (story) {
            ((height - blockHeight) / 2f).coerceAtLeast(margin + padding)
        } else {
            margin + padding + 10f
        }

        var y = startY

        // Marca
        canvas.drawText("CODEX JURIS", contentLeft, y + 30f, brandPaint)
        val brandWidth = brandPaint.measureText("CODEX JURIS")
        canvas.drawText(
            "·  CITAÇÃO",
            contentLeft + brandWidth + 12f,
            y + 30f,
            smallPaint
        )
        y += 74f

        // Etiqueta da norma
        val badgeText = "${norm.shortName} • ${article.label.uppercase()}"
        val badgeWidth = labelPaint.measureText(badgeText) + 40f
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (theme.accent and 0x00FFFFFF) or 0x22000000
        }
        canvas.drawRoundRect(
            RectF(contentLeft, y, contentLeft + badgeWidth, y + 52f),
            26f, 26f, badgePaint
        )
        canvas.drawText(badgeText, contentLeft + 20f, y + 36f, labelPaint)
        y += 86f

        // Texto
        canvas.save()
        canvas.translate(contentLeft, y)
        bodyLayout.draw(canvas)
        canvas.restore()
        y += quoteHeight + 46f

        // Rodapé
        val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (theme.accent and 0x00FFFFFF) or 0x33000000
            strokeWidth = 1.5f
        }
        canvas.drawLine(contentLeft, y, width - contentLeft, y, rulePaint)
        y += 42f

        canvas.drawText(norm.title, contentLeft, y, footerTitle)
        y += 38f
        canvas.drawText(norm.citation, contentLeft, y, footerSmall)
        y += 36f
        canvas.drawText(
            "Texto compilado — não substitui o publicado no DOU.",
            contentLeft, y, footerSmall
        )

        if (showUrn) {
            val urn = norm.uid
            val maxUrnWidth = width - contentLeft * 2
            val ellipsized = android.text.TextUtils.ellipsize(
                urn, smallPaint, maxUrnWidth, android.text.TextUtils.TruncateAt.MIDDLE
            )
            canvas.drawText(ellipsized.toString(), contentLeft, y + 40f, smallPaint)
        }

        // Selo
        val sealPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.accent
            textSize = 22f
            typeface = Typeface.MONOSPACE
        }
        canvas.drawText(
            "LEXML",
            width - contentLeft - sealPaint.measureText("LEXML"),
            height - margin - 40f,
            sealPaint
        )

        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "codex-citacao-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        return file
    }

    private fun layoutOf(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.4f)
            .setIncludePad(false)
            .build()

    private fun fitBody(text: String, paint: TextPaint, width: Int, maxHeight: Int): String {
        val clean = text.replace("**", "").trim()
        var candidate = clean
        var layout = layoutOf(candidate, paint, width)
        var guard = 0
        while (layout.height > maxHeight && candidate.length > 120 && guard < 16) {
            candidate = candidate.take((candidate.length * 0.9f).toInt()).trimEnd()
            if (!candidate.endsWith("…")) candidate += "…"
            layout = layoutOf(candidate, paint, width)
            guard++
        }
        return candidate
    }
}
