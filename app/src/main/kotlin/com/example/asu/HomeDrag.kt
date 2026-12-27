package com.example.asu

/** The native pager remains responsible for short swipes, flings and accessibility actions. */
internal class HomeDrag(private val x: Float, private val y: Float, val width: Int, private val start: Long) {
    fun accepts(currentY: Float, at: Long) = width > 0 && at - start in 0L..1800L &&
        kotlin.math.abs(currentY - y) <= width * 0.18f

    fun destination(endX: Float, rtl: Boolean): Int? {
        val travel = if (rtl) endX - x else x - endX
        if (width <= 0 || kotlin.math.abs(travel) < width * 0.55f) return null
        return if (travel > 0) 2 else 0
    }
}
