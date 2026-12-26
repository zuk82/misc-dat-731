package com.example.asu.monitor

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.asu.glow.AsuVisualState

/**
 * Panel ambient ringan saat pengguna mengaktifkan aSu sebagai Screen saver Android.
 * Tidak menyalakan layar; hanya berjalan ketika sistem memulai DreamService.
 */
class AsuAmbientDreamService : DreamService() {
    private lateinit var root: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var progressView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var shiftIndex = 0

    private val refreshTask = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, REFRESH_INTERVAL_MS)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setInteractive(false)
        setFullscreen(true)
        setScreenBright(false)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        statusView = TextView(this).apply {
            textSize = 22f
            setTextColor(0xFF80DEEA.toInt())
            gravity = Gravity.CENTER
        }
        progressView = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFF9E9E9E.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(statusView)
        content.addView(progressView)
        root.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        setContentView(root)
        refreshStatus()
        handler.postDelayed(refreshTask, REFRESH_INTERVAL_MS)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    private fun refreshStatus() {
        val prefs = getSharedPreferences("asu_ambient_status", MODE_PRIVATE)
        val label = prefs.getString("label", "aSu Siaga") ?: "aSu Siaga"
        val stateName = prefs.getString("visual_state", AsuVisualState.IDLE.name)
        val state = runCatching { AsuVisualState.valueOf(stateName ?: "") }
            .getOrDefault(AsuVisualState.IDLE)
        val completed = prefs.getInt("completed", 0)
        val total = prefs.getInt("total", 0)

        statusView.text = label
        statusView.setTextColor(state.color)
        progressView.text = if (total > 0) "$completed / $total langkah" else "Menunggu perintah"

        // Geser perlahan tiap menit untuk mengurangi risiko burn-in pada panel OLED.
        val shifts = arrayOf(0 to 0, 10 to 0, 0 to 10, -10 to 0, 0 to -10)
        val (x, y) = shifts[shiftIndex % shifts.size]
        content.translationX = dp(x).toFloat()
        content.translationY = dp(y).toFloat()
        shiftIndex++
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val REFRESH_INTERVAL_MS = 60_000L
    }
}
