package com.example.asu

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.asu.core.AsuMode
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Rounded, shared operation-mode picker used by Home and Chat. */
internal object ModeSelectionSheet {
    fun show(context: Context, selectedMode: AsuMode, onSelected: (AsuMode) -> Unit): BottomSheetDialog {
        val dialog = BottomSheetDialog(context)
        val content = LayoutInflater.from(context)
            .inflate(R.layout.sheet_mode_selection, null, false)
        dialog.setContentView(content)

        val options = listOf(
            Triple(R.id.modeOptionOn, R.id.radioModeOn, AsuMode.ON),
            Triple(R.id.modeOptionMonitor, R.id.radioModeMonitor, AsuMode.MONITOR),
            Triple(R.id.modeOptionOff, R.id.radioModeOff, AsuMode.OFF)
        )
        options.forEach { (rowId, radioId, mode) ->
            val row = content.findViewById<View>(rowId)
            content.findViewById<RadioButton>(radioId).isChecked = mode == selectedMode
            row.background = ContextCompat.getDrawable(
                context,
                if (mode == selectedMode) R.drawable.bg_mode_option_selected
                else R.drawable.bg_mode_option
            )
            row.contentDescription = "Mode ${mode.name}" + if (mode == selectedMode) ", dipilih" else ""
            row.setOnClickListener {
                if (!dialog.isShowing) return@setOnClickListener
                dialog.dismiss()
                if (mode != selectedMode) onSelected(mode)
            }
        }
        content.findViewById<TextView>(R.id.btnCloseModeSheet).setOnClickListener { dialog.dismiss() }
        dialog.setOnShowListener {
            dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
                ?.apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    clipToOutline = false
                }
        }
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        return dialog
    }
}
