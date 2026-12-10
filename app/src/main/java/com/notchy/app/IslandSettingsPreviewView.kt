package com.notchy.app

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import androidx.core.graphics.ColorUtils
import kotlin.math.min

/** Reactive example of the island card controlled by the Settings category currently open. */
class IslandSettingsPreviewView(context: Context, category: String) : View(context) {
    private enum class Card { MEDIA, NOTIFICATION, LIVE, CONTROLS, CAMERA, STATUS, IDLE }

    private val categoryName = category
    private val cardType = when (category) {
        "Notifications" -> Card.NOTIFICATION
        "Live updates", "Display timing" -> Card.LIVE
        "Quick actions" -> Card.CONTROLS
        "Camera" -> Card.CAMERA
        "Motion & feedback" -> Card.STATUS
        "Gestures", "Island size" -> Card.IDLE
        else -> Card.MEDIA
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frame = RectF()
    private val art = RectF()
    private val track = RectF()
    private val progress = RectF()
    private val glyph = Path()
    private val density = resources.displayMetrics.density
    private var accent = ACCENT_BLUE

    fun refresh() {
        invalidate()
        animate().cancel()
        alpha = 0.9f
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
        val configuredWidth = if (categoryName == "Notifications") {
            Tweaks.f("peek_width")
        } else {
            Tweaks.f("expanded_width")
        }
        val cardWidth = min(w - 8f, configuredWidth.coerceAtLeast(200f))
        val cardHeight = min(h - 8f, 148f)
        val left = (w - cardWidth) / 2f
        val top = (h - cardHeight) / 2f
        frame.set(left, top, left + cardWidth, top + cardHeight)

        accent = when (cardType) {
            Card.MEDIA -> ACCENT_BLUE
            Card.NOTIFICATION -> ACCENT_TEAL
            Card.LIVE -> ACCENT_PURPLE
            Card.CONTROLS -> ACCENT_ORANGE
            Card.CAMERA -> ACCENT_CYAN
            Card.STATUS -> ACCENT_GREEN
            Card.IDLE -> ACCENT_BLUE
        }
        if (cardType == Card.IDLE) drawIdleBackdrop(canvas) else drawFrame(canvas)
        when (cardType) {
            Card.MEDIA -> drawMedia(canvas)
            Card.NOTIFICATION -> drawNotification(canvas)
            Card.LIVE -> drawLiveActivity(canvas)
            Card.CONTROLS -> drawControls(canvas)
            Card.CAMERA -> drawCamera(canvas)
            Card.STATUS -> drawStatus(canvas)
            Card.IDLE -> drawIdle(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun drawFrame(canvas: Canvas) {
        val opacity = Tweaks.f("island_opacity").coerceIn(0f, 100f) / 100f
        val fill = when (Tweaks.i("island_fill_mode")) {
            1 -> ColorUtils.blendARGB(Color.BLACK, accent, 0.22f)
            2 -> Tweaks.i("island_color")
            else -> Color.BLACK
        }
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = ColorUtils.setAlphaComponent(fill, (Color.alpha(fill) * opacity).toInt().coerceIn(0, 255))
        val radius = Tweaks.f("corner_radius").coerceIn(10f, 60f)
        canvas.drawRoundRect(frame, radius, radius, paint)

        val mode = Tweaks.i("keyline_mode")
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val showLine = when (mode) {
            1, 3 -> true
            2 -> false
            else -> night
        }
        if (showLine) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = Tweaks.f("keyline_width").coerceIn(0.5f, 4f)
            val chosen = if (mode == 3) Tweaks.i("keyline_color") else accent
            val strength = Tweaks.f("keyline_opacity").toInt().coerceIn(0, 255)
            paint.color = ColorUtils.setAlphaComponent(chosen, strength)
            canvas.drawRoundRect(frame, radius, radius, paint)
        }
    }

    private fun drawMedia(canvas: Canvas) {
        val pad = Tweaks.f("expanded_margin").coerceIn(8f, 28f)
        val showArtwork = Tweaks.b("media_artwork")
        val artSize = if (showArtwork) 48f else 0f
        val textLeft = frame.left + pad + artSize + if (showArtwork) 12f else 0f

        if (showArtwork) {
            art.set(frame.left + pad, frame.top + 16f, frame.left + pad + artSize, frame.top + 16f + artSize)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF293C61.toInt()
            canvas.drawRoundRect(art, 8f, 8f, paint)
            paint.color = ACCENT_CYAN
            canvas.drawCircle(art.centerX(), art.centerY() - 5f, 9f, paint)
            paint.color = Color.WHITE
            paint.textSize = 13f
            paint.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            canvas.drawText("M", art.centerX() - 4.8f, art.centerY() + 15f, paint)
        }

        val scale = (Tweaks.f("text_scale") / 100f).coerceIn(0.7f, 1.4f)
        drawText(canvas, "Midnight City", textLeft, frame.top + 34f, Tweaks.i("text_primary"), 14f * scale, true)
        drawText(canvas, "M83  ·  Hurry Up, We're Dreaming", textLeft, frame.top + 51f,
            Tweaks.i("text_secondary"), 11.5f * scale)

        val waveRight = frame.right - pad
        val waveLeft = waveRight - 28f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = ACCENT_CYAN
        val bars = floatArrayOf(8f, 15f, 20f, 12f, 17f, 9f, 15f)
        bars.forEachIndexed { index, barHeight ->
            val x = waveLeft + index * 4f
            canvas.drawLine(x, frame.top + 38f - barHeight / 2f, x, frame.top + 38f + barHeight / 2f, paint)
        }

        if (Tweaks.b("media_progress")) drawTrackProgress(canvas, frame.top + 82f, pad)
        drawTransportControls(canvas, frame.centerX(), frame.bottom - 25f, Tweaks.i("text_primary"))
    }

    private fun drawTrackProgress(canvas: Canvas, y: Float, pad: Float) {
        val textColor = Tweaks.i("text_secondary")
        drawText(canvas, "1:08", frame.left + pad, y, textColor, 9f)
        val endLabel = "-2:25"
        paint.textSize = 9f
        val endWidth = paint.measureText(endLabel)
        drawText(canvas, endLabel, frame.right - pad - endWidth, y, textColor, 9f)
        val start = frame.left + pad + 31f
        val end = frame.right - pad - endWidth - 8f
        track.set(start, y - 7f, end, y - 3f)
        paint.style = Paint.Style.FILL
        paint.color = 0x667F858F
        canvas.drawRoundRect(track, 2f, 2f, paint)
        progress.set(track.left, track.top, track.left + track.width() * 0.36f, track.bottom)
        paint.color = Color.WHITE
        canvas.drawRoundRect(progress, 2f, 2f, paint)
    }

    private fun drawNotification(canvas: Canvas) {
        val pad = 18f
        val hasAvatar = Tweaks.b("peek_avatar")
        val avatarSize = if (hasAvatar) Tweaks.f("peek_icon_dp").coerceIn(20f, 56f) else 0f
        val textLeft = frame.left + pad + avatarSize + if (hasAvatar) 12f else 0f
        if (hasAvatar) {
            art.set(frame.left + pad, frame.top + 19f, frame.left + pad + avatarSize, frame.top + 19f + avatarSize)
            paint.style = Paint.Style.FILL
            paint.color = ACCENT_TEAL
            canvas.drawCircle(art.centerX(), art.centerY(), avatarSize / 2f, paint)
            drawText(canvas, "M", art.centerX() - 5f, art.centerY() + 5f, Color.WHITE, 15f, true)
        }

        if (Tweaks.b("peek_context_source")) {
            val corner = when (Tweaks.i("peek_corner_style")) {
                0 -> "WHATSAPP"
                2 -> "MESSAGE"
                else -> "WHATSAPP  ·  MESSAGE"
            }
            drawText(canvas, corner, textLeft, frame.top + 29f, ACCENT_TEAL, Tweaks.f("peek_corner_text_size"), true)
        }
        if (Tweaks.b("peek_title")) {
            drawText(canvas, "Marco", textLeft, frame.top + 49f, Tweaks.i("text_primary"), 15f, true)
        }
        if (Tweaks.b("peek_text")) {
            val sampleLines = listOf(
                "Are we still on for tonight?",
                "Let me know when you're free.",
                "I can send you the details.",
                "Just message me when ready.",
            )
            val count = Tweaks.f("peek_lines").toInt().coerceIn(1, 4)
            sampleLines.take(count).forEachIndexed { index, line ->
                drawText(canvas, line, textLeft, frame.top + 68f + index * 13f,
                    Tweaks.i("text_secondary"), 10.5f)
            }
        }
        if (Tweaks.b("peek_context_time")) {
            drawText(canvas, "16:42", frame.right - pad - 26f, frame.top + 29f,
                Tweaks.i("text_secondary"), Tweaks.f("peek_corner_text_size"))
        }
        if (Tweaks.b("peek_reply")) {
            drawChip(canvas, "Reply", textLeft, frame.bottom - 26f, ACCENT_BLUE)
            drawChip(canvas, "Sure!", textLeft + 58f, frame.bottom - 26f, ACCENT_PURPLE)
        } else if (Tweaks.b("peek_copy_code")) {
            drawChip(canvas, "Copy 482 193", textLeft, frame.bottom - 26f, ACCENT_TEAL)
        }
        if (Tweaks.b("peek_badge")) {
            drawChip(canvas, "2", frame.right - pad - 23f, frame.bottom - 27f, ACCENT_TEAL)
        }
    }

    private fun drawLiveActivity(canvas: Canvas) {
        val pad = 20f
        drawCircleGlyph(canvas, frame.left + pad + 16f, frame.top + 40f, 16f, ACCENT_PURPLE, "↓")
        drawText(canvas, if (Tweaks.b("show_downloads")) "Downloading update" else "Live update preview",
            frame.left + pad + 42f, frame.top + 36f, Tweaks.i("text_primary"), 15f, true)
        drawText(canvas, if (Tweaks.b("show_downloads")) "Notchy  ·  67 MB of 100 MB" else "Progress card example",
            frame.left + pad + 42f, frame.top + 54f, Tweaks.i("text_secondary"), 11f)
        val progressLeft = frame.left + pad
        val progressRight = frame.right - pad
        track.set(progressLeft, frame.top + 82f, progressRight, frame.top + 88f)
        paint.style = Paint.Style.FILL
        paint.color = 0x665F6470
        canvas.drawRoundRect(track, 3f, 3f, paint)
        progress.set(track.left, track.top, track.left + track.width() * 0.67f, track.bottom)
        paint.color = ACCENT_PURPLE
        canvas.drawRoundRect(progress, 3f, 3f, paint)
        drawText(canvas, "67%", progressLeft, frame.bottom - 25f, ACCENT_PURPLE, 13f, true)
        val footer = if (categoryName == "Display timing") {
            "Alert · " + Tweaks.f("alert_s").toInt() + " s"
        } else {
            "Tap to open activity"
        }
        drawText(canvas, footer, frame.right - pad - 112f, frame.bottom - 25f,
            Tweaks.i("text_secondary"), 10f)
    }

    private fun drawControls(canvas: Canvas) {
        drawText(canvas, "Quick actions", frame.left + 18f, frame.top + 25f, Tweaks.i("text_primary"), 14f, true)
        val actions = listOf(
            Triple("ctl_torch", "Flashlight", "ϟ"),
            Triple("ctl_quickshot", "Quick photo", "◎"),
            Triple("ctl_screenshot", "Screenshot", "▣"),
            Triple("ctl_lock", "Lock", "⌑"),
            Triple("ctl_timer", "Timer", "◷"),
            Triple("ctl_stopwatch", "Stopwatch", "◴"),
        )
        val active = actions.filter { Tweaks.b(it.first) }
        val count = active.size.coerceAtLeast(1)
        val gap = 10f
        val itemWidth = (frame.width() - 36f - gap * (count - 1)) / count
        active.forEachIndexed { index, item ->
            val l = frame.left + 18f + index * (itemWidth + gap)
            val top = frame.top + 43f
            val r = l + itemWidth
            val bottom = frame.bottom - 18f
            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(ACCENT_BLUE, 42)
            art.set(l, top, r, bottom)
            canvas.drawRoundRect(art, 12f, 12f, paint)
            drawText(canvas, item.third, l + 12f, top + 25f, itemColor(index), 18f, true)
            drawText(canvas, item.second, l + 9f, bottom - 10f, Tweaks.i("text_primary"), 9f)
        }
        if (active.isEmpty()) drawText(canvas, "No actions enabled", frame.left + 18f, frame.top + 78f,
            Tweaks.i("text_secondary"), 12f)
    }

    private fun drawCamera(canvas: Canvas) {
        val x = frame.left + 54f
        val y = frame.centerY()
        drawCircleGlyph(canvas, x, y, 25f, ACCENT_CYAN, "◎")
        drawText(canvas, "Quick photo", x + 42f, y - 6f, Tweaks.i("text_primary"), 16f, true)
        drawText(canvas, "Camera ready · " + Tweaks.f("qs_quality").toInt() + "% quality",
            x + 42f, y + 13f, Tweaks.i("text_secondary"), 10.5f)
        val delay = Tweaks.f("qs_delay").toInt()
        drawChip(canvas, if (delay == 0) "Ready" else delay.toString() + "s",
            frame.right - 58f, frame.bottom - 19f, ACCENT_CYAN)
    }

    private fun drawStatus(canvas: Canvas) {
        val x = frame.left + 58f
        val y = frame.centerY()
        val modes = listOf(
            "animate_ringer" to ("Ringing" to "♫"),
            "animate_vibrate" to ("Vibrate" to "〰"),
            "animate_silent" to ("Silent" to "◖"),
            "animate_unlock" to ("Unlocked" to "↗"),
        )
        val selected = modes.firstOrNull { Tweaks.b(it.first) }?.second ?: ("Island status" to "●")
        drawCircleGlyph(canvas, x, y, 25f, ACCENT_GREEN, selected.second)
        drawText(canvas, selected.first, x + 42f, y - 4f, Tweaks.i("text_primary"), 16f, true)
        drawText(canvas, "Animation speed · " + Tweaks.f("status_anim_speed").toInt() + "%",
            x + 42f, y + 15f, Tweaks.i("text_secondary"), 10.5f)
    }

    private fun drawIdleBackdrop(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFF343A45.toInt()
        canvas.drawRoundRect(frame, 16f, 16f, paint)
    }

    private fun drawIdle(canvas: Canvas) {
        val h = (38f * Tweaks.f("compact_height_scale") / 100f).coerceIn(30f, 54f)
        val width = min(frame.width() - 42f, 190f * Tweaks.f("size_scale").coerceIn(0.5f, 2f))
        val left = frame.centerX() - width / 2f
        val top = frame.top + 38f
        art.set(left, top, left + width, top + h)
        val opacity = Tweaks.f("island_opacity").coerceIn(0f, 100f) / 100f
        val fill = when (Tweaks.i("island_fill_mode")) {
            1 -> ColorUtils.blendARGB(Color.BLACK, ACCENT_BLUE, 0.22f)
            2 -> Tweaks.i("island_color")
            else -> Color.BLACK
        }
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(fill, (Color.alpha(fill) * opacity).toInt().coerceIn(0, 255))
        canvas.drawRoundRect(art, h / 2f, h / 2f, paint)
        val borderMode = Tweaks.i("keyline_mode")
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val showLine = when (borderMode) {
            1, 3 -> true
            2 -> false
            else -> night
        }
        if (showLine) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = Tweaks.f("keyline_width").coerceIn(0.5f, 4f)
            val color = if (borderMode == 3) Tweaks.i("keyline_color") else ACCENT_BLUE
            paint.color = ColorUtils.setAlphaComponent(color, Tweaks.f("keyline_opacity").toInt().coerceIn(0, 255))
            canvas.drawRoundRect(art, h / 2f, h / 2f, paint)
        }
        val gap = (54f + Tweaks.f("camera_spacing") * 2f).coerceAtMost(width * 0.55f)
        paint.style = Paint.Style.FILL
        paint.color = Color.BLACK
        val cutout = RectF(frame.centerX() - gap / 2f, top - 4f, frame.centerX() + gap / 2f, top + h + 4f)
        canvas.drawRoundRect(cutout, h / 2f, h / 2f, paint)
        if (categoryName == "Island size") {
            val iconSize = (18f * Tweaks.f("compact_icon_scale") / 100f).coerceIn(12f, 27f)
            val iconLeft = art.left + 12f
            val iconTop = art.centerY() - iconSize / 2f
            val iconRect = RectF(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
            paint.color = ACCENT_BLUE
            canvas.drawRoundRect(iconRect, 5f, 5f, paint)
            drawText(canvas, "♪", iconRect.centerX() - 4f, iconRect.centerY() + 5f, Color.WHITE, 13f, true)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.8f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = ACCENT_CYAN
            val waveStart = cutout.right + 13f
            floatArrayOf(8f, 15f, 10f, 18f, 12f).forEachIndexed { index, bar ->
                val x = waveStart + index * 5f
                canvas.drawLine(x, art.centerY() - bar / 2f, x, art.centerY() + bar / 2f, paint)
            }
        }
        drawText(canvas, "CAMERA", cutout.left + 5f, top + h + 15f, ACCENT_CYAN, 7f, true)
        val caption = if (categoryName == "Gestures") {
            val gestures = listOf(
                "gesture_tap" to "Tap",
                "gesture_long_press" to "Hold",
                "gesture_swipe_up" to "Swipe",
            ).filter { Tweaks.b(it.first) }.joinToString("  ·  ") { it.second }
            gestures.ifBlank { "No gestures enabled" }
        } else {
            if (categoryName == "Island size") "Compact media island preview" else "Compact island preview"
        }
        paint.textSize = 10f
        val captionWidth = paint.measureText(caption)
        drawText(canvas, caption, frame.centerX() - captionWidth / 2f, frame.bottom - 20f,
            Tweaks.i("text_secondary"), 10f)
    }

    private fun drawCircleGlyph(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, label: String) {
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(color, 48)
        canvas.drawCircle(x, y, radius, paint)
        drawText(canvas, label, x - 7f, y + 7f, color, 18f, true)
    }

    private fun drawChip(canvas: Canvas, label: String, x: Float, baseline: Float, color: Int) {
        paint.textSize = 10f
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val width = paint.measureText(label) + 18f
        val rect = RectF(x, baseline - 17f, x + width, baseline + 3f)
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(color, 52)
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        drawText(canvas, label, rect.left + 9f, baseline - 3f, color, 10f, true)
    }

    private fun drawTransportControls(canvas: Canvas, center: Float, y: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = color
        glyph.reset()
        glyph.moveTo(center - 59f, y)
        glyph.lineTo(center - 45f, y - 9f)
        glyph.lineTo(center - 45f, y + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        glyph.reset()
        glyph.moveTo(center - 45f, y)
        glyph.lineTo(center - 31f, y - 9f)
        glyph.lineTo(center - 31f, y + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        canvas.drawRoundRect(center - 5f, y - 12f, center + 1f, y + 12f, 2f, 2f, paint)
        canvas.drawRoundRect(center + 7f, y - 12f, center + 13f, y + 12f, 2f, 2f, paint)
        glyph.reset()
        glyph.moveTo(center + 32f, y - 9f)
        glyph.lineTo(center + 46f, y)
        glyph.lineTo(center + 32f, y + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
        glyph.reset()
        glyph.moveTo(center + 46f, y - 9f)
        glyph.lineTo(center + 60f, y)
        glyph.lineTo(center + 46f, y + 9f)
        glyph.close()
        canvas.drawPath(glyph, paint)
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        color: Int,
        size: Float,
        bold: Boolean = false,
    ) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = color
        paint.textSize = size
        paint.typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        canvas.drawText(text, x, y, paint)
    }

    private fun itemColor(index: Int) = when (index % 4) {
        0 -> ACCENT_BLUE
        1 -> ACCENT_TEAL
        2 -> ACCENT_PURPLE
        else -> ACCENT_ORANGE
    }

    companion object {
        private const val ACCENT_BLUE = 0xFF0A84FF.toInt()
        private const val ACCENT_TEAL = 0xFF00B8A9.toInt()
        private const val ACCENT_PURPLE = 0xFF9B6DFF.toInt()
        private const val ACCENT_ORANGE = 0xFFFF9F0A.toInt()
        private const val ACCENT_CYAN = 0xFF64D2FF.toInt()
        private const val ACCENT_GREEN = 0xFF30D158.toInt()
    }
}
