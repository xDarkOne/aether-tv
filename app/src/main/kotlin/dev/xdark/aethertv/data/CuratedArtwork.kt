package dev.xdark.aethertv.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface

/**
 * Generates crisp 320x180 Apple-TV-grade studio gradient banners for sideloaded Android apps
 * that don't ship an Android TV banner drawable (ByeByeDPI, TorrServe, Vimu, Send Files to TV, etc.),
 * keeping the Home Grid visually cohesive like native tvOS icons.
 */
object CuratedArtwork {

    private data class StyleSpec(
        val topColor: Int,
        val bottomColor: Int,
        val accentColor: Int,
        val subtitle: String? = null,
    )

    private val curatedSpecs: Map<String, StyleSpec> = mapOf(
        "io.github.dovecoteescapee.byedpi" to StyleSpec(0xFF1A3A70.toInt(), 0xFF0A1633.toInt(), 0xFF4CA3FF.toInt(), "DPI"),
        "ru.yourok.torrserve" to StyleSpec(0xFF144E4A.toInt(), 0xFF082226.toInt(), 0xFF2DD4BF.toInt(), "MATRIX"),
        "net.gtvbox.videoplayer" to StyleSpec(0xFF282058.toInt(), 0xFF0F0D28.toInt(), 0xFF818CF8.toInt(), "PLAYER"),
        "com.yablio.sendfilestotv" to StyleSpec(0xFF13466E.toInt(), 0xFF081D33.toInt(), 0xFF38BDF8.toInt(), "TRANSFER"),
        "cm.aptoidetv.pt" to StyleSpec(0xFF7C2D12.toInt(), 0xFF2B0F08.toInt(), 0xFFFB923C.toInt(), "STORE"),
        "com.phlox.tvwebbrowser" to StyleSpec(0xFF0E4D64.toInt(), 0xFF061E2B.toInt(), 0xFF22D3EE.toInt(), "BROWSER"),
        "com.lonelycatgames.Xplore" to StyleSpec(0xFF36332B.toInt(), 0xFF161410.toInt(), 0xFFFBBF24.toInt(), "FILES"),
    )

    fun createSideloadBanner(
        packageName: String,
        label: String,
        iconBitmap: Bitmap?,
        accentColor: Int,
        secondaryColor: Int,
    ): Bitmap {
        val w = 320
        val h = 180
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val spec = curatedSpecs[packageName]
        val cTop = spec?.topColor ?: secondaryColor
        val cBot = spec?.bottomColor ?: 0xFF0B0E17.toInt()
        val cAcc = spec?.accentColor ?: accentColor

        // Studio vertical/diagonal gradient background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                w.toFloat(),
                h.toFloat(),
                cTop,
                cBot,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle luminous accent glow on left-top corner
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, Color.red(cAcc), Color.green(cAcc), Color.blue(cAcc))
        }
        canvas.drawCircle(w * 0.22f, h * 0.48f, h * 0.62f, glowPaint)

        // Draw crisp icon on the left + clean Apple TV typography on the right
        if (iconBitmap != null) {
            val iconSize = 82f
            val iconLeft = 28f
            val iconTop = (h - iconSize) / 2f
            val dst = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
            val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(iconBitmap, null, dst, iconPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = if (label.length > 12) 22f else 26f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            val textX = iconLeft + iconSize + 18f
            val maxW = w - textX - 18f
            val fitted = fitText(label, titlePaint, maxW)
            val titleY = if (spec?.subtitle != null) h * 0.50f else h * 0.56f
            canvas.drawText(fitted, textX, titleY, titlePaint)

            spec?.subtitle?.let { sub ->
                val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(180, 235, 240, 250)
                    textSize = 13f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                }
                canvas.drawText(sub, textX, titleY + 24f, subPaint)
            }
        } else {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 28f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            canvas.drawText(fitText(label, titlePaint, w - 40f), w / 2f, h * 0.56f, titlePaint)
        }

        return out
    }

    private fun fitText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length - 1
        while (end > 2 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(1)) + "…"
    }
}
