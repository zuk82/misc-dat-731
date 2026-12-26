package com.example.asu

import android.view.View
import android.os.Bundle
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.asu.accessibility.ASuAccessibilityService

/** This legacy screen owns only a transient display, never the archive. */
class HistoryFragment : Fragment(R.layout.fragment_history) {
    private var generation = 0L
    private var access: Pair<Boolean, Boolean>? = null

    private fun clearDisplay() {
        generation++
        view?.findViewById<TextView>(R.id.historyResultView)?.text = "Belum ada aktivitas scan."
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        clearDisplay()
        view.findViewById<View>(R.id.btnClearHistory).setOnClickListener {
            if (this.view === view) clearDisplay()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onPause() {
        clearDisplay()
        super.onPause()
    }

    override fun onDestroyView() {
        view?.findViewById<View>(R.id.btnClearHistory)?.setOnClickListener(null)
        clearDisplay()
        access = null
        super.onDestroyView()
    }

    fun refreshStatus() {
        val root = view ?: return
        val enabled = (activity as? MainActivity)?.isAccessibilityServiceEnabled() == true
        val connected = ASuAccessibilityService.instance != null
        val current = enabled to connected
        if (access != current || !enabled || !connected) clearDisplay()
        access = current
        root.findViewById<TextView>(R.id.historyStatusAccessibility).text =
            "Accessibility: " + if (enabled) "aktif" else "nonaktif"
        root.findViewById<TextView>(R.id.historyStatusService).text =
            "Koneksi Accessibility: " + if (connected) "terhubung" else "terputus"
    }

    // An uncorrelated callback cannot establish ownership after clear or rotation.
    @Deprecated("Use a display generation and an already redacted projection")
    fun updateResult(@Suppress("UNUSED_PARAMETER") text: String) = Unit

    internal fun beginDisplay(): Long = ++generation

    internal fun displayResult(ticket: Long, maskedText: String): Boolean {
        if (!isResumed || ticket != generation) return false
        refreshStatus()
        if (ticket != generation || access != (true to true)) return false
        val target = view?.findViewById<TextView>(R.id.historyResultView) ?: return false
        generation++
        target.text = maskedText
        return true
    }
}
