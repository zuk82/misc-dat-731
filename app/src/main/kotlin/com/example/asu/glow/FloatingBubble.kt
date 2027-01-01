package com.example.asu.glow

import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import com.example.asu.core.DiagnosticLog as Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.appcompat.widget.AppCompatTextView

/**
 * Bubble mengapung seperti Facebook Messenger:
 * - Tap = trigger callback.
 * - Drag ke penanda X di bawah = hilang.
 * - Memperbaiki kebocoran partial addView dengan rollback otomatis jika view kedua gagal ditambahkan.
 */
class FloatingBubble(
    private val context: Context,
    private val onTap: () -> Unit,
) {
    private var bubbleView: AppCompatTextView? = null
    private var xView: View? = null
    private lateinit var wm: WindowManager
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var xParams: WindowManager.LayoutParams

    private var initialX = 0
    private var initialY = 0
    private var touchStartX = 0f
    private var touchStartY = 0f
    private var isDragging = false
    private var bubbleSizePx = 0
    private var xSizePx = 0
    private var xCenterY = 0
    private var screenW = 0

    fun show() {
        if (bubbleView != null) return
        wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = context.resources.displayMetrics
        val density = dm.density
        screenW = dm.widthPixels
        val screenH = dm.heightPixels
        bubbleSizePx = (56 * density).toInt()
        xSizePx = (72 * density).toInt()
        xCenterY = screenH - (180 * density).toInt()

        val bubble = object : AppCompatTextView(context) {
            override fun performClick(): Boolean {
                if (bubbleView !== this) return false
                return super.performClick()
            }
        }.apply {
            contentDescription = "Aktifkan aSu"
            setOnClickListener { onTap() }
            text = "aSu"
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF2196F3.toInt())
                setStroke((2 * density).toInt(), 0xFFFFFFFF.toInt())
            }
            alpha = 0.92f
            elevation = 8f * density
        }

        bubbleParams = WindowManager.LayoutParams(
            bubbleSizePx, bubbleSizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = screenH / 2
        }

        val xMarker = object : View(context) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f * density
                color = 0xFFFF5555.toInt()
            }
            override fun onDraw(canvas: Canvas) {
                val r = (width / 2f) - paint.strokeWidth
                canvas.drawCircle(width / 2f, height / 2f, r, paint)
                val d = r * 0.5f
                canvas.drawLine(width / 2f - d, height / 2f - d, width / 2f + d, height / 2f + d, paint)
                canvas.drawLine(width / 2f + d, height / 2f - d, width / 2f - d, height / 2f + d, paint)
            }
        }
        xMarker.visibility = View.GONE

        xParams = WindowManager.LayoutParams(
            xSizePx, xSizePx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW / 2) - (xSizePx / 2)
            y = xCenterY
        }

        bubble.setOnTouchListener { target, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = bubbleParams.x
                    initialY = bubbleParams.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (!isDragging && (Math.abs(dx) > 15f || Math.abs(dy) > 15f)) {
                        isDragging = true
                        xMarker.visibility = View.VISIBLE
                    }
                    if (isDragging) {
                        bubbleParams.x = (initialX + dx).toInt()
                        bubbleParams.y = (initialY + dy).toInt()
                        try {
                            wm.updateViewLayout(bubble, bubbleParams)
                        } catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuBubble", "BUBBLE_LAYOUT_UPDATE_ALREADY_DETACHED", error)
            } catch (e: Exception) {
                            Log.w(TAG, "BUBBLE_LAYOUT_UPDATE_FAILED (${e.javaClass.simpleName})")
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    xMarker.visibility = View.GONE
                    if (!isDragging) {
                        target.performClick()
                    } else {
                        val bcx = bubbleParams.x + bubbleSizePx / 2
                        val bcy = bubbleParams.y + bubbleSizePx / 2
                        val xcx = screenW / 2
                        val xcy = xCenterY + xSizePx / 2
                        val dx = (bcx - xcx).toDouble()
                        val dy = (bcy - xcy).toDouble()
                        val dist = Math.sqrt(dx * dx + dy * dy).toInt()
                        if (dist < xSizePx) hide()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    isDragging = false
                    xMarker.visibility = View.GONE
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(bubble, bubbleParams)
            bubbleView = bubble
        } catch (e: Exception) {
            Log.e(TAG, "addView bubble gagal", e)
            return
        }

        try {
            wm.addView(xMarker, xParams)
            xView = xMarker
        } catch (e: Exception) {
            Log.e(TAG, "addView xMarker gagal, melakukan rollback bubble", e)
            try {
                wm.removeView(bubble)
            } catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuBubble", "BUBBLE_ROLLBACK_ALREADY_DETACHED", error)
            } catch (e: Exception) {
                Log.w(TAG, "BUBBLE_ROLLBACK_REMOVE_FAILED (${e.javaClass.simpleName})")
            }
            bubbleView = null
            xView = null
        }
    }

    fun hide() {
        val b = bubbleView
        val x = xView
        bubbleView = null
        xView = null
        if (b != null) {
            try { wm.removeView(b) }
            catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuBubble", "BUBBLE_WINDOW_ALREADY_DETACHED", error)
            }
            catch (e: Exception) { Log.w(TAG, "BUBBLE_REMOVE_FAILED (${e.javaClass.simpleName})") }
        }
        if (x != null) {
            try { wm.removeView(x) }
            catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuBubble", "BUBBLE_MARKER_ALREADY_DETACHED", error)
            }
            catch (e: Exception) { Log.w(TAG, "BUBBLE_MARKER_REMOVE_FAILED (${e.javaClass.simpleName})") }
        }
    }

    fun isVisible(): Boolean = bubbleView != null

    companion object {
        private const val TAG = "aSuBubble"
    }
}