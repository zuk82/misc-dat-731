package com.example.asu.glow

import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import com.example.asu.core.DiagnosticLog as Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** Teks berjalan (marquee) di bawah status bar. Muncul saat suara aSu dimatikan. */
class MarqueeOverlay(private val context: Context) {
    private var view: TextView? = null
    private val handler = Handler(Looper.getMainLooper())

    fun show(text: String, durationMs: Long) {
        handler.removeCallbacksAndMessages(null)
        hide()

        val tv = TextView(context).apply {
            this.text = text
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xCC000000.toInt())
            setPadding(32, 16, 32, 16)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = 80
        }

        try {
            wm.addView(tv, p)
            view = tv
        } catch (e: Exception) {
            Log.e("aSuMarquee", "addView failed", e)
            return
        }
        handler.postDelayed({ hide() }, durationMs)
    }

    fun hide() {
        val v = view ?: return
        try {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm.removeView(v)
        } catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuMarquee", "MARQUEE_OVERLAY_ALREADY_DETACHED", error)
            } catch (e: Exception) {
            Log.w("aSuMarquee", "OVERLAY_REMOVE_FAILED (${e.javaClass.simpleName})")
        }
        view = null
    }
}
