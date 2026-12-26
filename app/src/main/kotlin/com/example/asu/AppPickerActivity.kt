package com.example.asu

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import com.google.android.material.button.MaterialButton

class AppPickerActivity : AppCompatActivity() {

    private lateinit var rules: PackageRulesStore
    private lateinit var listView: ListView
    private lateinit var adapter: AppListAdapter
    private lateinit var targetTier: PackageRulesStore.Tier

    private val selected = mutableSetOf<String>()
    private val initialSelected = mutableSetOf<String>()

    private data class AppEntry(
        val label: String,
        val packageName: String,
        val icon: Drawable?,
        val currentTier: PackageRulesStore.Tier?,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_picker)

        val tierName = intent.getStringExtra(EXTRA_TIER) ?: run { finish(); return }
        targetTier = runCatching { PackageRulesStore.Tier.valueOf(tierName) }
            .getOrDefault(PackageRulesStore.Tier.SOFT_BLOCK)

        rules = PackageRulesStore(this)
        listView = findViewById(R.id.appList)
        val searchBox = findViewById<EditText>(R.id.searchBox)
        val title = findViewById<TextView>(R.id.pickerTitle)
        val doneBtn = findViewById<MaterialButton>(R.id.btnDone)

        title.text = "Pilih aplikasi → ${targetTier.label}"

        loadApps()
        updateDoneButton(doneBtn)
        doneBtn.setOnClickListener { applySelection() }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                adapter.filter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun loadApps() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)

        val apps = mutableListOf<AppEntry>()
        val seen = mutableSetOf<String>()

        for (info in resolved) {
            val pkg = info.activityInfo.packageName
            if (!seen.add(pkg)) continue
            val label = info.loadLabel(pm).toString()
            val icon = runCatching { info.loadIcon(pm) }.getOrNull()
            val currentTier = rules.tierOf(pkg)
            apps.add(AppEntry(label, pkg, icon, currentTier))

            // Check if current rule matches targetTier
            if (currentTier == targetTier && !Policy.isCoreHardBlocked(pkg)) {
                selected.add(pkg)
                initialSelected.add(pkg)
            }
        }

        apps.sortBy { it.label.lowercase() }
        adapter = AppListAdapter(apps)
        listView.adapter = adapter

        listView.setOnItemClickListener { _, _, position, _ ->
            val app = adapter.getItem(position) as AppEntry
            if (Policy.isCoreHardBlocked(app.packageName)) {
                Toast.makeText(this, "Aplikasi ini dilindungi (Hard Block)", Toast.LENGTH_SHORT).show()
                return@setOnItemClickListener
            }
            if (app.currentTier != null && app.currentTier != targetTier) {
                Toast.makeText(
                    this,
                    "Aplikasi sudah terdaftar di ${app.currentTier.label}. Hapus dari aturan tersebut terlebih dahulu.",
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnItemClickListener
            }
            if (!selected.remove(app.packageName)) {
                selected.add(app.packageName)
            }
            adapter.notifyDataSetChanged()
            updateDoneButton(findViewById(R.id.btnDone))
        }
    }

    private fun updateDoneButton(btn: MaterialButton) {
        val n = selected.size
        btn.text = if (n == 0) "SELESAI (0 aplikasi dipilih)" else "SELESAI ($n aplikasi dipilih)"
        btn.isEnabled = true
    }

    private fun applySelection() {
        val toRemove = initialSelected - selected
        for (pkg in toRemove) {
            rules.removeRule(pkg)
        }
        for (pkg in selected) {
            if (!Policy.isCoreHardBlocked(pkg)) {
                rules.setTier(pkg, targetTier)
            }
        }
        Toast.makeText(this, "${selected.size} aplikasi → ${targetTier.label}", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun getTierColor(tier: PackageRulesStore.Tier): Int = when (tier) {
        PackageRulesStore.Tier.HARD_BLOCK -> 0xFFD32F2F.toInt()
        PackageRulesStore.Tier.SOFT_BLOCK -> 0xFFF57C00.toInt()
        PackageRulesStore.Tier.ALLOW -> 0xFF388E3C.toInt()
    }

    private inner class AppListAdapter(
        private val allItems: List<AppEntry>,
    ) : BaseAdapter() {

        private var filtered: List<AppEntry> = allItems

        fun filter(query: String) {
            filtered = if (query.isBlank()) allItems
            else allItems.filter {
                it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
            }
            notifyDataSetChanged()
        }

        override fun getCount() = filtered.size
        override fun getItem(position: Int) = filtered[position]
        override fun getItemId(position: Int) = filtered[position].packageName.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: LayoutInflater.from(this@AppPickerActivity)
                .inflate(R.layout.item_app, parent, false)

            val app = filtered[position]
            val isHardBlocked = Policy.isCoreHardBlocked(app.packageName)

            val iconView = v.findViewById<ImageView>(R.id.appIcon)
            val labelView = v.findViewById<TextView>(R.id.appLabel)
            val pkgView = v.findViewById<TextView>(R.id.appPackage)
            val cb = v.findViewById<CheckBox>(R.id.appCheck)
            val tierBadge = v.findViewById<TextView>(R.id.appTier)

            iconView.setImageDrawable(app.icon)
            labelView.text = app.label
            pkgView.text = app.packageName

            if (isHardBlocked) {
                cb.isEnabled = false
                cb.isChecked = false
                labelView.setTextColor(0xFF9E9E9E.toInt())
                pkgView.setTextColor(0xFFBDBDBD.toInt())
                tierBadge.visibility = View.VISIBLE
                tierBadge.text = "HARD BLOCK"
                tierBadge.setTextColor(0xFFD32F2F.toInt())
            } else if (app.currentTier != null && app.currentTier != targetTier) {
                cb.isEnabled = false
                cb.isChecked = false
                labelView.setTextColor(ContextCompat.getColor(this@AppPickerActivity, R.color.asu_text_muted))
                pkgView.setTextColor(0xFFBDBDBD.toInt())
                tierBadge.visibility = View.VISIBLE
                tierBadge.text = app.currentTier.label
                tierBadge.setTextColor(getTierColor(app.currentTier))
            } else {
                cb.isEnabled = true
                cb.isChecked = selected.contains(app.packageName)
                labelView.setTextColor(ContextCompat.getColor(this@AppPickerActivity, R.color.asu_text_main))
                pkgView.setTextColor(ContextCompat.getColor(this@AppPickerActivity, R.color.asu_text_muted))

                if (app.currentTier != null) {
                    tierBadge.visibility = View.VISIBLE
                    tierBadge.text = app.currentTier.label
                    tierBadge.setTextColor(getTierColor(app.currentTier))
                } else {
                    tierBadge.visibility = View.GONE
                }
            }

            return v
        }
    }

    companion object {
        const val EXTRA_TIER = "tier"
    }
}
