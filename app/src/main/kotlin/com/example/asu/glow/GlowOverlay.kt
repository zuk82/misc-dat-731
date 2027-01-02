package com.example.asu.glow

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import com.example.asu.core.DiagnosticLog as Log
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator

/**
 * Representasi status visual internal aSu untuk animasi gelombang tepi (Edge Lighting).
 */
enum class AsuVisualState(val color: Int, val isWave: Boolean, val defaultDurationMs: Long) {
    IDLE(0x8000E5FF.toInt(), true, 18_000L),            // Tipis memudar setelah 18 detik
    LISTENING(0xFF00E5FF.toInt(), true, 10_000L),       // Cyan bergelombang
    THINKING(0xFFD500F9.toInt(), true, 15_000L),        // Magenta/Ungu berdenyut
    PLANNING(0xFFFFD600.toInt(), true, 15_000L),        // Kuning/Emas bergelombang
    EXECUTING(0xFF2979FF.toInt(), true, 20_000L),       // Biru Elektrik
    SPEAKING(0xFF00E676.toInt(), true, 8_000L),         // Hijau toska bergelombang
    SUCCEEDED(0xFF00C853.toInt(), false, 3_000L),       // Hijau mantap
    FAILED(0xFFFF1744.toInt(), false, 3_000L),          // Merah
    WAITING_APPROVAL(0xFFFF9100.toInt(), true, 25_000L), // Jingga berkedip
    WAITING_RESULT(0xFF448AFF.toInt(), true, 20_000L),    // Menunggu hasil proses latar
    RESULT_UNKNOWN(0xFFFFAB00.toInt(), false, 3_000L)     // Hasil belum dapat dipastikan
}

/**
 * Overlay pencahayaan tepi layar (Edge Lighting / Wave Animation) aSu.
 * - Menampilkan garis tipis/gelombang di tepi layar saat aSu aktif.
 * - Memudar dengan halus setelah 15-20 detik tanpa interaksi.
 * - Menghilangnya animasi TIDAK mengubah mode, mematikan sensor, atau membatalkan tugas.
 */
class GlowOverlay(private val context: Context) {

    private var view: GlowWaveView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var currentVisualState: AsuVisualState = AsuVisualState.IDLE

    fun showState(state: AsuVisualState, customDurationMs: Long = state.defaultDurationMs) {
        currentVisualState = state
        show(state.color, customDurationMs, state.isWave)
    }

    fun show(color: Int, durationMs: Long, isWave: Boolean = true) {
        handler.removeCallbacksAndMessages(null)

        if (view == null) {
            val v = GlowWaveView(context)
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(v, p)
                view = v
            } catch (e: Exception) {
                Log.e(TAG, "addView failed", e)
                return
            }
        }

        view?.alpha = 1f
        view?.setVisualProperties(color, isWave)

        // Jadwalkan fade out halus setelah durasi interaksi
        handler.postDelayed({
            smoothFadeOut()
        }, durationMs)
    }

    private fun smoothFadeOut() {
        val v = view ?: return
        v.animate()
            .alpha(0f)
            .setDuration(1000L)
            .withEndAction {
                hide()
            }
            .start()
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        val v = view ?: return
        try {
            v.stopAnimation()
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (e: Exception) {
            Log.e(TAG, "removeView failed", e)
        }
        view = null
    }

    private class GlowWaveView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = context.resources.displayMetrics.density * 3.5f
        }
        private val rect = RectF()
        private val path = Path()
        private var waveOffset = 0f
        private var isWaveMode = true
        private var waveAnimator: ValueAnimator? = null

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
            startWaveAnimation()
        }

        private fun startWaveAnimation() {
            waveAnimator?.cancel()
            waveAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { animator ->
                    waveOffset = animator.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stopAnimation() {
            waveAnimator?.cancel()
            waveAnimator = null
        }

        fun setVisualProperties(color: Int, isWave: Boolean) {
            paint.color = color
            paint.setShadowLayer(24f, 0f, 0f, color)
            isWaveMode = isWave
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val strokeW = paint.strokeWidth
            val inset = strokeW / 2 + 2f
            val w = width.toFloat()
            val h = height.toFloat()

            if (w <= 0f || h <= 0f) return

            rect.set(inset, inset, w - inset, h - inset)

            if (!isWaveMode) {
                canvas.drawRoundRect(rect, 40f, 40f, paint)
                return
            }

            // Garis gelombang halus di tepi layar
            path.reset()
            path.addRoundRect(rect, 40f, 40f, Path.Direction.CW)
            canvas.drawPath(path, paint)
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }
    }

    companion object {
        private const val TAG = "aSuGlow"
    }
}
