package com.notchy.app.island

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils

/** Compact circular progress for the collapsed island. Spins when [indeterminate]. */
class ProgressRingView(context: Context) : View(context) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()
    private var spin = 0f

    private val spinner = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            spin = it.animatedValue as Float
            invalidate()
        }
    }

    var color: Int = 0xFF0A84FF.toInt()
        set(value) {
            field = value
            invalidate()
        }

    /** 0..1 */
    var progress = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    var indeterminate = false
        set(value) {
            if (field == value) return
            field = value
            updateSpinner()
        }

    private fun updateSpinner() {
        if (indeterminate && isAttachedToWindow) spinner.start() else spinner.cancel()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSpinner()
    }

    override fun onDetachedFromWindow() {
        spinner.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = width * 0.14f
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        trackPaint.color = ColorUtils.setAlphaComponent(color, 70)
        arcPaint.color = color
        oval.set(stroke / 2, stroke / 2, width - stroke / 2, height - stroke / 2)
        canvas.drawOval(oval, trackPaint)
        if (indeterminate) {
            canvas.drawArc(oval, spin - 90f, 90f, false, arcPaint)
        } else {
            canvas.drawArc(oval, -90f, 360f * progress, false, arcPaint)
        }
    }
}
