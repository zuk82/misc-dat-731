package com.example.asu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.example.asu.accessibility.ASuAccessibilityService
import com.google.android.material.button.MaterialButton

class HistoryFragment : Fragment() {

    private lateinit var statusAccessibility: TextView
    private lateinit var statusService: TextView
    private lateinit var resultView: TextView
    private var lastResultText: String = "Belum ada aktivitas scan."

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_history, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        statusAccessibility = view.findViewById(R.id.historyStatusAccessibility)
        statusService = view.findViewById(R.id.historyStatusService)
        resultView = view.findViewById(R.id.historyResultView)

        resultView.text = lastResultText

        view.findViewById<MaterialButton>(R.id.btnClearHistory).setOnClickListener {
            lastResultText = "Belum ada aktivitas scan."
            resultView.text = lastResultText
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    fun refreshStatus() {
        if (!isAdded) return
        val mainAct = activity as? MainActivity
        val enabled = mainAct?.isAccessibilityServiceEnabled() ?: false
        val connected = ASuAccessibilityService.instance != null

        statusAccessibility.text = "Accessibility: ${if (enabled) "aktif" else "nonaktif"}"
        statusService.text = "Service: ${if (connected) "ya" else "tidak"}"
    }

    fun updateResult(text: String) {
        lastResultText = text
        if (isAdded && ::resultView.isInitialized) {
            resultView.text = text
        }
    }
}
