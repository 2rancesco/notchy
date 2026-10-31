package com.notchy.app.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.sin

/** Little "now playing" equaliser bars. Animates while [playing], rests flat otherwise. */
class WaveformView(context: Context) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val bars = 4
    private val phases = floatArrayOf(0f, 1.7f, 0.9f, 2.6f)
    private val speeds = floatArrayOf(1.0f, 1.45f, 0.8f, 1.2f)
    private var time = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            // Wall time rather than per-frame steps, so the speed is the same at 60 and 120 Hz.
            time = (SystemClock.uptimeMillis() % 100_000L) / 1000f
            invalidate()
        }
    }

    var color: Int
        get() = paint.color
        set(value) {
            paint.color = value
            invalidate()
        }

    var playing = false
        set(value) {
            if (field == value) return
            field = value
            updateAnimation()
            invalidate()
        }

    private fun updateAnimation() {
        if (playing && isAttachedToWindow && isShown) animator.start() else animator.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = w / (bars * 2.2f)
        val barW = (w - gap * (bars - 1)) / bars
        val radius = barW / 2
        for (i in 0 until bars) {
            val level = if (playing) {
                0.3f + 0.7f * (0.5f + 0.5f * sin(time * 2 * PI.toFloat() * speeds[i] + phases[i]))
            } else {
                0.2f
            }
            val barH = (h * level).coerceAtLeast(barW)
            val left = i * (barW + gap)
            val top = (h - barH) / 2
            canvas.drawRoundRect(left, top, left + barW, top + barH, radius, radius, paint)
        }
    }
}
