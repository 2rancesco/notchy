package com.notchy.app.island

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * The squiggly seek bar of the Android 13+ media player (also used by Motorola's Hello UI):
 * the played part is a moving wave while music plays, and a straight line when paused.
 * Meant for [android.widget.SeekBar.setProgressDrawable]; the bar feeds it through its level.
 */
class WavyProgressDrawable(density: Float) : Drawable() {

    private val stroke = 3f * density
    private val amplitude = 2.6f * density
    private val wavelength = 28f * density
    private val height = (20f * density).toInt()

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = stroke
        color = 0x55FFFFFF
    }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = stroke
        color = 0xFFFFFFFF.toInt()
    }
    private val path = Path()
    private var phase = 0f
    private var waving = false

    private val animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
        duration = 1400
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidateSelf()
        }
    }

    /** Moves the wave while [playing]; a paused track is drawn flat. */
    fun setPlaying(playing: Boolean) {
        if (waving == playing) return
        waving = playing
        if (playing) animator.start() else animator.cancel()
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val area = bounds
        if (area.isEmpty) return
        val left = area.left + stroke / 2f
        val right = area.right - stroke / 2f
        val centreY = area.exactCenterY()
        val progressX = left + (right - left) * (level / 10000f)

        canvas.drawLine(progressX, centreY, right, centreY, trackPaint)
        if (progressX <= left) return

        val swing = if (waving) amplitude else 0f
        path.reset()
        var x = left
        path.moveTo(x, centreY + swing * sin(phase))
        while (x < progressX) {
            x = (x + STEP_PX).coerceAtMost(progressX)
            path.lineTo(x, centreY + swing * sin((x - left) / wavelength * 2f * PI.toFloat() + phase))
        }
        canvas.drawPath(path, wavePaint)
    }

    override fun onLevelChange(level: Int): Boolean {
        invalidateSelf()
        return true
    }

    override fun getIntrinsicHeight() = height

    override fun setAlpha(alpha: Int) {
        trackPaint.alpha = alpha * 0x55 / 0xFF
        wavePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        trackPaint.colorFilter = colorFilter
        wavePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    private companion object {
        const val STEP_PX = 3f
    }
}
