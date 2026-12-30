package com.example.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * Lightweight, zero-allocation Canvas equalizer bar view for the system IME.
 * Driven strictly by real normalized RMS audio levels from SpeechRecognizer.
 */
class WaveformMeterView(context: Context) : View(context) {

    private val barCount = 19
    private val barHeights = FloatArray(barCount) { 0.10f }
    private val rect = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var phase = 0f
    private var targetLevel = 0f
    private var isActive = false
    private var activeColor = 0xFF22E3B6.toInt()
    private var idleColor = 0xFF2E3A4D.toInt()

    fun updateEnergy(level: Float, active: Boolean, color: Int? = null) {
        targetLevel = level.coerceIn(0f, 1f)
        isActive = active
        if (color != null) activeColor = color
        phase += if (active) 0.48f else 0.08f
        for (i in 0 until barCount) {
            val centerDist = kotlin.math.abs(i - (barCount - 1) / 2f) / ((barCount - 1) / 2f)
            val envelope = 1f - (centerDist * 0.65f)
            val wave = if (active) {
                val harmonic = (sin(phase + i * 0.62f) * 0.5f + 0.5f).toFloat()
                val ripple = (sin(phase * 1.4f - i * 0.35f) * 0.5f + 0.5f).toFloat()
                val floor = 0.14f
                val peak = max(targetLevel, 0.22f)
                (floor + peak * envelope * (0.45f + 0.55f * (0.6f * harmonic + 0.4f * ripple))).coerceIn(0.10f, 1f)
            } else {
                0.08f + (envelope * 0.08f)
            }
            barHeights[i] = barHeights[i] * 0.45f + wave * 0.55f
        }
        invalidate()
    }

    fun resetIdle() {
        updateEnergy(0f, active = false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val slotW = w / barCount
        val barW = (slotW * 0.44f).coerceAtLeast(3f)
        val radius = barW / 2f
        val centerY = h / 2f
        val maxBarH = h * 0.84f

        for (i in 0 until barCount) {
            val frac = barHeights[i]
            val bh = (maxBarH * frac).coerceAtLeast(barW * 1.2f)
            val left = i * slotW + (slotW - barW) / 2f
            val top = centerY - bh / 2f
            rect.set(left, top, left + barW, top + bh)
            paint.color = if (isActive) activeColor else idleColor
            paint.alpha = if (isActive) {
                val centerFactor = 1f - (kotlin.math.abs(i - barCount / 2f) / barCount) * 0.45f
                (255 * centerFactor).toInt().coerceIn(130, 255)
            } else {
                180
            }
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        if (isActive) {
            postInvalidateDelayed(48L)
        }
    }
}
