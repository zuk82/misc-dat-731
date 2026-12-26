package com.example.asu

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.asu.policy.PackageRulesStore
import com.google.android.material.button.MaterialButton

class PackageRulesActivity : AppCompatActivity() {

    private lateinit var rules: PackageRulesStore
    private lateinit var container: LinearLayout

    private val expanded = mutableMapOf(
        PackageRulesStore.Tier.HARD_BLOCK to false,
        PackageRulesStore.Tier.SOFT_BLOCK to false,
        PackageRulesStore.Tier.ALLOW to false,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_package_rules)
        rules = PackageRulesStore(this)
        container = findViewById(R.id.rulesContainer)

        findViewById<MaterialButton>(R.id.btnPickHard).setOnClickListener {
            openAppPicker(PackageRulesStore.Tier.HARD_BLOCK)
        }
        findViewById<MaterialButton>(R.id.btnPickSoft).setOnClickListener {
            openAppPicker(PackageRulesStore.Tier.SOFT_BLOCK)
        }
        findViewById<MaterialButton>(R.id.btnPickAllow).setOnClickListener {
            openAppPicker(PackageRulesStore.Tier.ALLOW)
        }
        findViewById<MaterialButton>(R.id.btnReset).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Kembalikan ke bawaan?")
                .setMessage("Semua aturan Anda akan dihapus.")
                .setPositiveButton("Kembalikan") { _, _ ->
                    rules.resetToDefault()
                    refresh()
                }
                .setNegativeButton("Batal", null)
                .show()
        }

        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::rules.isInitialized) refresh()
    }

    private fun refresh() {
        container.removeAllViews()

        val all = rules.allRules()
        val byTier = all.entries.groupBy({ it.value }, { it.key })

        renderTier(PackageRulesStore.Tier.HARD_BLOCK, byTier[PackageRulesStore.Tier.HARD_BLOCK].orEmpty())
        renderTier(PackageRulesStore.Tier.SOFT_BLOCK, byTier[PackageRulesStore.Tier.SOFT_BLOCK].orEmpty())
        renderTier(PackageRulesStore.Tier.ALLOW, byTier[PackageRulesStore.Tier.ALLOW].orEmpty())
    }

    private fun renderTier(tier: PackageRulesStore.Tier, packages: List<String>) {
        val isExpanded = expanded[tier] == true
        val arrow = if (isExpanded) "▼" else "▶"
        val label = "${tier.label} (${packages.size})  $arrow"

        val header = TextView(this).apply {
            text = label
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(16, 24, 16, 16)
            setBackgroundColor(0x22FFFFFF)
            setTextColor(0xFFB39DDB.toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener {
                expanded[tier] = !isExpanded
                refresh()
            }
        }
        container.addView(header)

        if (!isExpanded) return

        if (packages.isEmpty()) {
            val empty = TextView(this).apply {
                text = "  (kosong)"
                textSize = 12f
                setPadding(24, 12, 16, 12)
                setTextColor(0xFF888888.toInt())
            }
            container.addView(empty)
            return
        }

        for (pkg in packages.sorted()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(24, 12, 12, 12)
            }

            val tv = TextView(this).apply {
                text = pkg
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(tv)

            val btnRemove = MaterialButton(this).apply {
                text = "Hapus"
                textSize = 11f
                setOnClickListener {
                    rules.removeRule(pkg)
                    Toast.makeText(this@PackageRulesActivity, "Aturan $pkg dihapus", Toast.LENGTH_SHORT).show()
                    refresh()
                }
            }
            row.addView(btnRemove)

            container.addView(row)
        }
    }

    private fun openAppPicker(tier: PackageRulesStore.Tier) {
        val i = Intent(this, AppPickerActivity::class.java)
        i.putExtra(AppPickerActivity.EXTRA_TIER, tier.name)
        startActivity(i)
    }
}
