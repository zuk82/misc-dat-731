package com.example.asu

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.memory.AppDatabase
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorService
import com.example.asu.policy.ApprovalStore
import com.example.asu.policy.Policy
import com.example.asu.prefs.UserPrefs
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: UserPrefs
    private lateinit var modeStore: ModeStore
    private lateinit var approvalStore: ApprovalStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        prefs = UserPrefs(this)
        modeStore = ModeStore(this)
        approvalStore = ApprovalStore(this)

        findViewById<ImageButton>(R.id.btnBackSettings).setOnClickListener {
            finish()
        }

        bindRow(R.id.catGeneral, R.drawable.ic_set_general, "Umum", "Tema, nama, suara, dan getaran")
        bindRow(R.id.catMode, R.drawable.ic_set_mode, "Mode Operasi", "ON, MONITOR, dan OFF")
        bindRow(R.id.catAi, R.drawable.ic_set_ai, "AI dan Kecerdasan", "AI online, lokal, dan kunci")
        bindRow(R.id.catMemory, R.drawable.ic_set_memory, "Memori", "Preferensi dan ingatan aSu")
        bindRow(R.id.catPermissions, R.drawable.ic_set_permission, "Izin Android", "Akses dan izin aplikasi")
        bindRow(R.id.catTermux, R.drawable.ic_set_terminal, "Termux dan Koneksi", "Eksekusi perintah dan SSH")
        bindRow(R.id.catSecurity, R.drawable.ic_set_security, "Keamanan", "Persetujuan dan perlindungan data")
        bindRow(R.id.catAbout, R.drawable.ic_set_about, "Tentang aSu", "Versi, informasi, dan diagnostik")
        bindRow(R.id.catRecovery, R.drawable.ic_set_security, "Pemulihan Checkpoint", "Perbaikan checkpoint tahap yang rusak")

        findViewById<View>(R.id.catGeneral).setOnClickListener { openPage(SettingsPageActivity.PAGE_GENERAL) }
        findViewById<View>(R.id.catMode).setOnClickListener { openPage(SettingsPageActivity.PAGE_MODE) }
        findViewById<View>(R.id.catAi).setOnClickListener { openPage(SettingsPageActivity.PAGE_AI) }
        findViewById<View>(R.id.catMemory).setOnClickListener { openPage(SettingsPageActivity.PAGE_MEMORY) }
        findViewById<View>(R.id.catPermissions).setOnClickListener { startActivity(Intent(this, PermissionsActivity::class.java)) }
        findViewById<View>(R.id.catTermux).setOnClickListener { startActivity(Intent(this, TermuxActivity::class.java)) }
        findViewById<View>(R.id.catSecurity).setOnClickListener { openPage(SettingsPageActivity.PAGE_SECURITY) }
        findViewById<View>(R.id.catAbout).setOnClickListener { openPage(SettingsPageActivity.PAGE_ABOUT) }
        findViewById<View>(R.id.catRecovery).setOnClickListener { openPage(SettingsPageActivity.PAGE_RECOVERY) }

        if (intent.getBooleanExtra("SCROLL_TO_API_KEY", false)) {
            openPage(SettingsPageActivity.PAGE_AI)
        }
    }

    private fun bindRow(rowId: Int, iconRes: Int, title: String, subtitle: String) {
        val row = findViewById<View>(rowId)
        row.findViewById<android.widget.ImageView>(R.id.rowIcon).setImageResource(iconRes)
        row.findViewById<android.widget.TextView>(R.id.rowTitle).text = title
        row.findViewById<android.widget.TextView>(R.id.rowSubtitle).text = subtitle
    }

    private fun openPage(page: String) {
        startActivity(
            Intent(this, SettingsPageActivity::class.java)
                .putExtra(SettingsPageActivity.EXTRA_PAGE, page)
        )
    }

    // 1. Kategori Umum
    private fun showGeneralSettingsDialog() {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.item_planner_step, null) as LinearLayout
        dialogView.removeAllViews()
        dialogView.setPadding(24, 20, 24, 20)

        val nameLabel = TextView(this).apply {
            text = "Nama Panggilan Pengguna"
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.asu_text_main))
        }
        val etName = EditText(this).apply {
            setText(prefs.userName)
            hint = "Masukkan nama Anda"
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.asu_text_main))
        }

        val themeLabel = TextView(this).apply {
            text = "\nTema Aplikasi"
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.asu_text_main))
        }

        val radioGroupTheme = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        val rbSystem = RadioButton(this).apply { text = "Mengikuti Sistem"; id = View.generateViewId() }
        val rbLight = RadioButton(this).apply { text = "Terang (Light Theme)"; id = View.generateViewId() }
        val rbDark = RadioButton(this).apply { text = "Gelap (Dark Theme)"; id = View.generateViewId() }

        radioGroupTheme.addView(rbSystem)
        radioGroupTheme.addView(rbLight)
        radioGroupTheme.addView(rbDark)
        rbSystem.isChecked = true

        val swVoice = Switch(this).apply {
            text = "Suara TTS Aktif"
            isChecked = prefs.voiceOn
        }

        val swVibrate = Switch(this).apply {
            text = "Getaran Haptic"
            isChecked = prefs.vibrateOn
        }

        dialogView.addView(nameLabel)
        dialogView.addView(etName)
        dialogView.addView(themeLabel)
        dialogView.addView(radioGroupTheme)
        dialogView.addView(swVoice)
        dialogView.addView(swVibrate)

        AlertDialog.Builder(this)
            .setTitle("Pengaturan Umum")
            .setView(dialogView)
            .setPositiveButton("Simpan") { _, _ ->
                val newName = etName.text.toString().trim()
                if (newName.isNotBlank()) prefs.userName = newName
                prefs.voiceOn = swVoice.isChecked
                prefs.vibrateOn = swVibrate.isChecked

                when {
                    rbLight.isChecked -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                    rbDark.isChecked -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                    else -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                }

                Toast.makeText(this, "Pengaturan umum disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // The active mode controls live in SettingsPageActivity.
    override fun onResume() {
        super.onResume()
        val admission = when (ExecutionControl.state(this)) {
            ExecutionControl.State.ACTIVE -> "Izin tetap diperiksa"
            ExecutionControl.State.PAUSED -> "Dijeda di Aktivitas"
            ExecutionControl.State.STOPPED -> "Stop darurat di Aktivitas"
        }
        bindRow(R.id.catMode, R.drawable.ic_set_mode, "Mode Operasi", "Tersimpan: ${modeStore.get().name}")
        bindRow(R.id.catPermissions, R.drawable.ic_set_permission, "Izin Android", admission)
    }

    // 3. Kategori AI & Kecerdasan
    private fun showAiSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 12)
        }

        val tvStatus = TextView(this).apply {
            val hasKeys = prefs.hasGeminiApiKey || prefs.hasGroqApiKey
            text = if (hasKeys) "Status AI: Online (Gemini/Groq Terkonfigurasi)" else "Status AI: Offline / Kunci Belum Diatur"
            setTextColor(ContextCompat.getColor(this@SettingsActivity, if (hasKeys) R.color.asu_status_on else R.color.asu_status_monitor))
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        val etGemini = EditText(this).apply {
            hint = if (prefs.hasGeminiApiKey) "Gemini Key: Terkonfigurasi (••••••••)" else "Gemini API Key"
            textSize = 13f
        }

        val etGroq = EditText(this).apply {
            hint = if (prefs.hasGroqApiKey) "Groq Key: Terkonfigurasi (••••••••)" else "Groq API Key"
            textSize = 13f
        }

        layout.addView(tvStatus)
        layout.addView(etGemini)
        layout.addView(etGroq)
        val consent = android.widget.CheckBox(this@SettingsActivity)
        consent.text = "Izinkan pengiriman permintaan, riwayat, memori dan hasil alat ke Gemini/Groq yang dikonfigurasi, termasuk penyedia cadangan"
        consent.isChecked = prefs.remoteReasoning
        consent.setOnCheckedChangeListener { _, enabled -> if (!enabled) prefs.remoteReasoning = false }
        layout.addView(consent)
        layout.addView(android.widget.Button(this@SettingsActivity).apply {
            text = "Hapus batas penyedia profil dan sesi ini"
            setOnClickListener { prefs.clearProviderLimits() }
        })

        AlertDialog.Builder(this)
            .setTitle("AI & Kecerdasan")
            .setView(layout)
            .setPositiveButton("Simpan Kunci") { _, _ ->
                prefs.remoteReasoning = consent.isChecked
                val newGemini = etGemini.text.toString().trim()
                val newGroq = etGroq.text.toString().trim()
                var updated = false
                if (newGemini.isNotBlank()) {
                    prefs.geminiApiKey = newGemini
                    updated = true
                }
                if (newGroq.isNotBlank()) {
                    prefs.groqApiKey = newGroq
                    updated = true
                }
                if (updated) {
                    Toast.makeText(this, "API Key terenkripsi berhasil disimpan", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Tidak ada perubahan API Key", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Hapus Kunci") { _, _ ->
                prefs.remoteReasoning = false
                prefs.geminiApiKey = ""
                prefs.groqApiKey = ""
                Toast.makeText(this, "Semua API Key dihapus", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // 4. Kategori Memori
    private fun showMemorySettingsDialog() {
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            // Memory is profile-owned: list only the active profile, never a global view.
            val prefs = com.example.asu.prefs.UserPrefs(applicationContext)
            val memory = com.example.asu.memory.ActiveMemoryManager.fromDatabase(
                db,
                { prefs.activeMemoryEnabled },
                { prefs.currentChatHistoryScope() }
            )
            val actions = com.example.asu.memory.MemorySettingsActions(memory) {
                prefs.currentChatHistoryScope()
            }
            val view = withContext(Dispatchers.IO) { actions.loadFacts(50) }
            if (view !is com.example.asu.memory.MemorySettingsView.Ready) {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Memori aSu")
                    .setMessage(
                        if (view == com.example.asu.memory.MemorySettingsView.Stale) {
                            "Profil berubah saat memori dibaca. Buka ulang untuk melihat profil yang aktif."
                        } else {
                            "Profil memori belum tersedia, jadi tidak ada memori yang ditampilkan."
                        }
                    )
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }
            val renderedScope = view.scope
            val facts = view.facts

            if (facts.isEmpty()) {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Memori aSu")
                    .setMessage("Belum ada memori atau fakta aktif yang tersimpan.")
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }

            val items = facts.map { "[${it.category}] ${it.factKey}: ${it.factValue}" }.toTypedArray()

            AlertDialog.Builder(this@SettingsActivity)
                .setTitle("Memori aSu (${facts.size} Fakta)")
                .setItems(items) { _, which ->
                    val selected = facts[which]
                    AlertDialog.Builder(this@SettingsActivity)
                        .setTitle("Hapus Memori?")
                        .setMessage("Hapus '${selected.factKey}' dari memori aSu?")
                        .setPositiveButton("Hapus") { _, _ ->
                            lifecycleScope.launch {
                                // Exact rendered owner; the outcome decides what the user is told.
                                val outcome = withContext(Dispatchers.IO) {
                                    actions.deleteFact(renderedScope, selected.factKey)
                                }
                                Toast.makeText(
                                    this@SettingsActivity,
                                    when (outcome) {
                                        is com.example.asu.memory.MemoryActionOutcome.Deleted ->
                                            "Memori dihapus (${outcome.rows})"
                                        com.example.asu.memory.MemoryActionOutcome.NotFound ->
                                            "Memori tidak ditemukan atau sudah dihapus"
                                        com.example.asu.memory.MemoryActionOutcome.ScopeChanged ->
                                            "Profil berubah; penghapusan dibatalkan"
                                        com.example.asu.memory.MemoryActionOutcome.Failed ->
                                            "Penghapusan gagal"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
                .setPositiveButton("Tutup", null)
                .show()
        }
    }

    // 5. Kategori Izin Android
    private fun showPermissionsSettingsDialog() {
        val isA11y = isAccessibilityServiceEnabled()
        val isAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val isNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

        val message = StringBuilder()
            .append("• Aksesibilitas: ").append(if (isA11y) "Aktif ✅" else "Nonaktif ❌").append("\n")
            .append("• Mikrofon (Audio): ").append(if (isAudio) "Diizinkan ✅" else "Belum ❌").append("\n")
            .append("• Notifikasi: ").append(if (isNotif) "Diizinkan ✅" else "Belum ❌").append("\n")
            .toString()

        AlertDialog.Builder(this)
            .setTitle("Status Izin Android")
            .setMessage(message)
            .setPositiveButton("Buka Aksesibilitas") { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton("Pengaturan Aplikasi") { _, _ ->
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", packageName, null)
                }
                startActivity(intent)
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    // 6. Kategori Termux & Koneksi
    private fun showTermuxSettingsDialog() {
        val isTermuxInstalled = try {
            packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (_: Exception) {
            false
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 12)
        }

        val tvInfo = TextView(this).apply {
            text = "• Termux Terpasang: ${if (isTermuxInstalled) "Ya ✅" else "Tidak Ditemukan ⚠️"}\n" +
                "• Mode Integrasi: Intent RUN_COMMAND aman\n" +
                "• Whitelist: ls, echo, pwd, uname, cat, date, whoami, dsb."
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.asu_text_muted))
        }

        val swSafeMode = Switch(this).apply {
            text = "Termux Safe Mode"
            isChecked = prefs.termuxSafeMode
        }

        layout.addView(tvInfo)
        layout.addView(swSafeMode)

        AlertDialog.Builder(this)
            .setTitle("Termux & Koneksi")
            .setView(layout)
            .setPositiveButton("Simpan") { _, _ ->
                prefs.termuxSafeMode = swSafeMode.isChecked
                Toast.makeText(this, "Safe Mode: ${swSafeMode.isChecked}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    // 7. Kategori Keamanan
    private fun showSecuritySettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle("Kebijakan Keamanan aSu")
            .setMessage(
                "• Persetujuan Individual diwajibkan untuk perintah Termux dan aplikasi sensitif.\n" +
                "• HARD BLOCK berlaku otomatis untuk aplikasi perbankan dan data kritis.\n" +
                "• Persetujuan paket biasa berlaku selama 48 jam dan dapat dicabut sewaktu-waktu."
            )
            .setPositiveButton("Aturan Package") { _, _ ->
                startActivity(Intent(this, PackageRulesActivity::class.java))
            }
            .setNeutralButton("Cabut Semua Izin") { _, _ ->
                approvalStore.revokeAll()
                Toast.makeText(this, "Semua persetujuan 48 jam telah dicabut", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    // 8. Kategori Tentang aSu
    private fun showAboutDialog() {
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val factCount = withContext(Dispatchers.IO) {
                try {
                    com.example.asu.prefs.UserPrefs(applicationContext)
                        .currentChatHistoryScope()?.profileId
                        ?.let { db.factDao().countFactsForProfile(it) } ?: 0
                } catch (_: Exception) { 0 }
            }
            val taskCount = withContext(Dispatchers.IO) {
                try { db.plannerDao().getAllTasks().size } catch (_: Exception) { 0 }
            }

            AlertDialog.Builder(this@SettingsActivity)
                .setTitle("aSu — Autonomous Smart Utility")
                .setMessage(
                    "Versi 0.2\n\n" +
                    "Asisten cerdas otonom Android dengan arsitektur Dua-Otak (Online & Lokal), " +
                    "Active Memory berkesadaran konteks, Multi-Step Planner terstruktur, dan " +
                    "kebijakan keamanan ketat.\n\n" +
                    "Diagnostik Sistem:\n" +
                    "• Total Fakta Memori: $factCount\n" +
                    "• Total Riwayat Tugas: $taskCount\n" +
                    "• Runtime: Android SDK ${Build.VERSION.SDK_INT}\n" +
                    "• Desain: Soft Green Minimal (Material Design 3)"
                )
                .setPositiveButton("Tutup", null)
                .show()
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, ASuAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { flattened ->
            ComponentName.unflattenFromString(flattened.trim()) == expected
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (_: Exception) {
                Toast.makeText(this, "Tidak dapat membuka pengaturan baterai", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
