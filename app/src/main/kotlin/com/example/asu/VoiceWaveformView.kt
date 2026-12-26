package com.example.asu

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Gelombang suara aSu. Bentuk dan warna berubah sesuai keadaan:
 * IDLE (datar), LISTENING (bergelombang mengikuti suara), SPEAKING (bergelombang),
 * EXECUTING (kuning, menyapu kiri ke kanan), SUCCESS (hijau tegak), FAILED (merah bergetar lalu turun).
 */
class VoiceWaveformView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class State { IDLE, LISTENING, SPEAKING, EXECUTING, SUCCESS, FAILED }

    private val barCount = 31
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private var state = State.IDLE
    private var targetLevel = 0f
    private var smoothLevel = 0f
    private var phase = 0f
    private var stateTime = 0f
    private var lastNanos = 0L
    private var animator: ValueAnimator? = null

    fun setState(newState: State) {
        if (newState == state) return
        state = newState
        stateTime = 0f
        updateAnimator()
        invalidate()
    }

    fun setLevel(value: Float) {
        targetLevel = value.coerceIn(0f, 1f)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimator()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private fun updateAnimator() {
        if (!isAttachedToWindow) return
        if (state == State.IDLE) {
            animator?.cancel()
            animator = null
            return
        }
        if (animator?.isRunning == true) return
        lastNanos = System.nanoTime()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                val now = System.nanoTime()
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                lastNanos = now
                phase += dt * 6f
                stateTime += dt
                smoothLevel += (targetLevel - smoothLevel) * min(1f, dt * 10f)
                invalidate()
            }
            start()
        }
    }

    private fun colorFor(s: State): Int = when (s) {
        State.IDLE -> ContextCompat.getColor(context, R.color.asu_accent_mint)
        State.LISTENING -> ContextCompat.getColor(context, R.color.asu_accent_mint)
        State.SPEAKING -> ContextCompat.getColor(context, R.color.asu_primary)
        State.EXECUTING -> ContextCompat.getColor(context, R.color.asu_status_monitor)
        State.SUCCESS -> ContextCompat.getColor(context, R.color.asu_status_on)
        State.FAILED -> ContextCompat.getColor(context, R.color.asu_status_error)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barW = w / (barCount * 1.9f)
        val gap = (w - barW * barCount) / (barCount - 1)
        val minH = barW
        val maxH = h * 0.95f
        val cy = h / 2f

        paint.color = colorFor(state)
        paint.alpha = if (state == State.IDLE) 150 else 255
        paint.strokeWidth = barW

        for (i in 0 until barCount) {
            val envelope = 0.22f + 0.78f * sin(PI.toFloat() * (i + 0.5f) / barCount).pow(1.3f)
            val wave = 0.5f + 0.5f * (
                0.6f * sin(phase + i * 0.55f) + 0.4f * sin(phase * 1.7f - i * 0.9f)
                )

            val factor: Float = when (state) {
                State.IDLE -> 0f
                State.LISTENING -> {
                    val amp = 0.15f + 0.85f * smoothLevel
                    envelope * wave * amp
                }
                State.SPEAKING -> {
                    val amp = 0.6f + 0.2f * sin(phase * 0.7f)
                    envelope * wave * amp
                }
                State.EXECUTING -> {
                    val cycle = (stateTime * 0.9f) % 1.5f
                    val center = (cycle - 0.25f) * barCount / 1.0f
                    val d = i - center
                    val bump = exp(-(d * d) / (2f * 3.2f * 3.2f))
                    0.12f + 0.88f * bump
                }
                State.SUCCESS -> {
                    val t = min(1f, stateTime / 0.35f)
                    val eased = 1f - (1f - t) * (1f - t)
                    envelope * 0.8f * eased
                }
                State.FAILED -> {
                    val decay = max(0f, 1f - stateTime / 0.6f)
                    val shake = 0.6f + 0.4f * sin(stateTime * 45f + i * 1.7f)
                    envelope * (0.3f + 0.6f * decay * shake)
                }
            }

            val barH = minH + (maxH - minH) * factor.coerceIn(0f, 1f)
            val x = barW / 2f + i * (barW + gap)
            canvas.drawLine(x, cy - barH / 2f, x, cy + barH / 2f, paint)
        }
    }
}
