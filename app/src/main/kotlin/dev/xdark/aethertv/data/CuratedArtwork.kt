package dev.xdark.aethertv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import dev.xdark.aethertv.R

/**
 * Generates crisp 320x180 Apple-TV-grade studio gradient banners for sideloaded Android apps
 * that don't ship an Android TV banner drawable (ByeByeDPI, TorrServe, Vimu, Send Files to TV, etc.),
 * keeping the Home Grid visually cohesive like native tvOS icons.
 */
object CuratedArtwork {

    private data class BrandTileSpec(
        val tileResId: Int,
        val logoResId: Int,
        val logoWidthFraction: Float,
    )

    private val brandTiles: Map<String, BrandTileSpec> = mapOf(
        "top.rootu.lampa" to BrandTileSpec(R.drawable.shield_tile_netflix, R.drawable.shield_logo_netflix, 184f / 264f),
        "watch.kino" to BrandTileSpec(R.drawable.shield_tile_kinopub, R.drawable.shield_logo_kinopub, 108f / 264f),
        "innova.films.android.tv" to BrandTileSpec(R.drawable.shield_tile_kinoflex, R.drawable.shield_logo_kinoflex, 176f / 264f),
        "com.google.android.youtube.tv" to BrandTileSpec(R.drawable.shield_tile_youtube, R.drawable.shield_logo_youtube, 122f / 264f),
    )

    /** Renders a handcrafted SHIELD-style brand tile + proportional centered logo for flagship TV apps. */
    fun createCuratedBrandTile(context: Context, packageName: String): Bitmap? {
        val spec = brandTiles[packageName] ?: return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val tile = BitmapFactory.decodeResource(context.resources, spec.tileResId, opts) ?: return null
            val logo = BitmapFactory.decodeResource(context.resources, spec.logoResId, opts)
            val outW = 396
            val outH = 237
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(tile, null, RectF(0f, 0f, outW.toFloat(), outH.toFloat()), paint)
            tile.recycle()
            if (logo != null) {
                val targetW = outW * spec.logoWidthFraction
                val aspect = if (logo.width > 0) logo.height.toFloat() / logo.width.toFloat() else 1f
                val targetH = (targetW * aspect).coerceAtMost(outH * 0.72f)
                val finalW = if (aspect > 0f) targetH / aspect else targetW
                val left = (outW - finalW) / 2f
                val top = (outH - targetH) / 2f
                canvas.drawBitmap(logo, null, RectF(left, top, left + finalW, top + targetH), paint)
                logo.recycle()
            }
            out
        }.getOrNull()
    }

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
        val cTop = spec?.topColor ?: 0xFF283344.toInt()
        val cBot = spec?.bottomColor ?: 0xFF141E2E.toInt()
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
