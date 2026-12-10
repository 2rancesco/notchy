package com.notchy.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.min

/**
 * Compact, reactive rendering of the expanded media island used while editing settings.
 * It reads the same Tweaks values as the overlay and redraws immediately as they change.
 */
class IslandSettingsPreviewView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = RectF()
    private val art = RectF()
    private val track = RectF()
    private val progress = RectF()
    private val glyph = Path()
    private val density = resources.displayMetrics.density

    fun refresh() {
        invalidate()
        animate().cancel()
        alpha = 0.88f
        scaleX = 0.995f
        scaleY = 0.995f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180L).start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val save = canvas.save()
        canvas.scale(density, density)
        val w = width / density
        val h = height / density
        val radius = Tweaks.f("corner_radius").coerceIn(14f, 48f)
        val cardWidth = min(w - 8f, Tweaks.f("expanded_width").coerceAtLeast(240f))
        val cardHeight = min(h - 8f, 148f)
        val left = (w - cardWidth) / 2f
        val top = (h - cardHeight) / 2f
        card.set(left, top, left + cardWidth, top + cardHeight)

        val opacity = Tweaks.f("island_opacity").coerceIn(0f, 100f) / 100f
        val fill = when (Tweaks.i("island_fill_mode")) {
            1 -> ColorUtils.blendARGB(Color.BLACK, 0xFFFF4E83.toInt(), 0.22f)
            2 -> Tweaks.i("island_color")
            else -> Color.BLACK
        }
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = ColorUtils.setAlphaComponent(fill, (Color.alpha(fill) * opacity).toInt().coerceIn(0, 255))
        canvas.drawRoundRect(card, radius, radius, paint)

        val borderMode = Tweaks.i("keyline_mode")
        if (borderMode != 2 && Tweaks.f("keyline_opacity") > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = Tweaks.f("keyline_width").coerceIn(0.5f, 4f)
            if (borderMode == 3) {
                paint.color = ColorUtils.setAlphaComponent(Tweaks.i("keyline_color"), 210)
                paint.shader = null
            } else {
                paint.shader = LinearGradient(
                    card.left, card.top, card.right, card.top,
                    intArrayOf(0xFFFF4F76.toInt(), 0xFFFF8A45.toInt(), 0xFF61D8CA.toInt(), 0xFF64A8FF.toInt()),
                    null,
                    Shader.TileMode.CLAMP,
                )
                paint.color = Color.WHITE
            }
            canvas.drawRoundRect(card, radius, radius, paint)
            paint.shader = null
        }

        val pad = Tweaks.f("expanded_margin").coerceIn(8f, 28f)
        val showArtwork = Tweaks.b("media_artwork")
        val artSize = if (showArtwork) 48f else 0f
        val textLeft = card.left + pad + artSize + if (showArtwork) 12f else 0f
        if (showArtwork) {
            art.set(card.left + pad, card.top + 16f, card.left + pad + artSize, card.top + 16f + artSize)
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(art.left, art.top, art.right, art.bottom,
                intArrayOf(0xFFEE6B69.toInt(), 0xFFFFB45C.toInt(), 0xFF6D69B8.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(art, 8f, 8f, paint)
            paint.shader = null
            paint.color = 0xAAFFFFFF.toInt()
            canvas.drawCircle(art.centerX(), art.centerY() - 5f, 9f, paint)
            paint.color = 0xFFFFFFFF.toInt()
            paint.textSize = 13f
            paint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            canvas.drawText("M", art.centerX() - 4.8f, art.centerY() + 15f, paint)
        }

        val scale = (Tweaks.f("text_scale") / 100f).coerceIn(0.7f, 1.4f)
        val titleColor = Tweaks.i("text_primary")
        val secondaryColor = Tweaks.i("text_secondary")
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = titleColor
        paint.textSize = 14f * scale
        paint.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        canvas.drawText("Midnight City", textLeft, card.top + 34f, paint)
        paint.color = secondaryColor
        paint.textSize = 11.5f * scale
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        canvas.drawText("M83  ·  Hurry Up, We're Dreaming", textLeft, card.top + 51f, paint)

        // Animated-looking waveform, matching the artwork accent but remaining a static preview.
        val waveRight = card.right - pad
        val waveLeft = waveRight - 28f
        paint.color = 0xFFFFD6E4.toInt()
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        val bars = floatArrayOf(8f, 15f, 20f, 12f, 17f, 9f, 15f)
        bars.forEachIndexed { index, barHeight ->
            val x = waveLeft + index * 4f
            canvas.drawLine(x, card.top + 38f - barHeight / 2f, x, card.top + 38f + barHeight / 2f, paint)
        }

        if (Tweaks.b("media_progress")) {
            val timeY = card.top + 82f
            paint.textSize = 9f
            paint.color = secondaryColor
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            canvas.drawText("1:08", card.left + pad, timeY, paint)
            val endLabel = "-2:25"
            val endWidth = paint.measureText(endLabel)
            canvas.drawText(endLabel, card.right - pad - endWidth, timeY, paint)
            val start = card.left + pad + 31f
            val end = card.right - pad - endWidth - 8f
            track.set(start, timeY - 7f, end, timeY - 3f)
            paint.color = 0x667F858F
            canvas.drawRoundRect(track, 2f, 2f, paint)
            progress.set(track.left, track.top, track.left + track.width() * 0.36f, track.bottom)
            paint.color = 0xFFF4F4F7.toInt()
            canvas.drawRoundRect(progress, 2f, 2f, paint)
        }

        val center = card.centerX()
        val controlY = card.bottom - 25f
        paint.color = titleColor
        paint.style = Paint.Style.FILL
        // Previous
        glyph.reset()
        glyph.moveTo(center - 59f, controlY)
        glyph.lineTo(center - 45f, controlY - 9f)
        glyph.lineTo(center - 45f, controlY + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        glyph.reset()
        glyph.moveTo(center - 45f, controlY)
        glyph.lineTo(center - 31f, controlY - 9f)
        glyph.lineTo(center - 31f, controlY + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        // Pause
        canvas.drawRoundRect(center - 5f, controlY - 12f, center + 1f, controlY + 12f, 2f, 2f, paint)
        canvas.drawRoundRect(center + 7f, controlY - 12f, center + 13f, controlY + 12f, 2f, 2f, paint)
        // Next
        glyph.reset()
        glyph.moveTo(center + 32f, controlY - 9f)
        glyph.lineTo(center + 46f, controlY)
        glyph.lineTo(center + 32f, controlY + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        glyph.reset()
        glyph.moveTo(center + 46f, controlY - 9f)
        glyph.lineTo(center + 60f, controlY)
        glyph.lineTo(center + 46f, controlY + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)

        // The lower-right corner is intentionally empty when there is no external output route.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.TRANSPARENT
        canvas.restoreToCount(save)
    }
}
