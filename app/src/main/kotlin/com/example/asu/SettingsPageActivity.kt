package com.example.asu

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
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
import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.MemoryActionOutcome
import com.example.asu.memory.MemorySettingsActions
import com.example.asu.memory.MemorySettingsView
import com.example.asu.chat.StageChainCheckpointRepository
import androidx.lifecycle.Lifecycle
import com.example.asu.chat.OwnerRemediationApproval
import com.example.asu.chat.RemediationMessages
import com.example.asu.chat.RoomRemediationTransaction
import com.example.asu.chat.StageChainRemediationRepository
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorLivenessStore
import com.example.asu.monitor.userLabel
import com.example.asu.monitor.MonitorService
import com.example.asu.policy.ApprovalStore
import com.example.asu.prefs.UserPrefs
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Menyimpan dan menerapkan tema aplikasi (Sistem / Terang / Gelap).
 * Dipanggil di MainActivity agar pilihan tema tetap berlaku setelah aplikasi dibuka ulang.
 */
object ThemeStore {
    const val SYSTEM = 0
    const val LIGHT = 1
    const val DARK = 2
    private const val FILE = "asu_ui"
    private const val KEY = "theme_mode"

    fun get(context: Context): Int =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getInt(KEY, SYSTEM)

    fun set(context: Context, mode: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putInt(KEY, mode).apply()
        applyMode(mode)
    }

    fun applySaved(context: Context) {
        applyMode(get(context))
    }

    private fun applyMode(mode: Int) {
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}

/**
 * Halaman pengaturan: Umum, Mode Operasi, AI dan Kecerdasan, Memori, Keamanan, Tentang aSu.
 * Satu activity, isinya ditentukan oleh EXTRA_PAGE.
 */
class SettingsPageActivity : AppCompatActivity() {
    /** Guards against a double tap while one confirmation/remediation is in flight. */
    private var remediationInFlight = false
    private var recoveryGeneration = 0L
    private var recoveryDialog: AlertDialog? = null

    override fun onPause() {
        recoveryGeneration++
        recoveryDialog?.dismiss()
        recoveryDialog = null
        super.onPause()
    }


    companion object {
        const val EXTRA_PAGE = "page"
        const val PAGE_GENERAL = "general"
        const val PAGE_MODE = "mode"
        const val PAGE_AI = "ai"
        const val PAGE_MEMORY = "memory"
        const val PAGE_SECURITY = "security"
        const val PAGE_ABOUT = "about"
        const val PAGE_RECOVERY = "recovery"
        private const val LIVENESS_REFRESH_INTERVAL_MS = 5_000L
    }

    private lateinit var prefs: UserPrefs
    private lateinit var modeStore: ModeStore
    private lateinit var approvalStore: ApprovalStore
    private lateinit var container: LinearLayout
    private var page = PAGE_GENERAL
    private var pageStarted = false
    private var livenessStateView: TextView? = null
    private var livenessDetailsView: TextView? = null
    private val livenessHandler = Handler(Looper.getMainLooper())
    private val livenessPoll = object : Runnable {
        override fun run() {
            if (!pageStarted || page != PAGE_MODE || isFinishing || isDestroyed) return
            updateMonitorLivenessDisplay()
            livenessHandler.postDelayed(this, LIVENESS_REFRESH_INTERVAL_MS)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun color(res: Int): Int = ContextCompat.getColor(this, res)

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /** Success is reported only for rows the database actually removed. */
    private fun memoryOutcomeMessage(outcome: MemoryActionOutcome, singular: String): String =
        when (outcome) {
            is MemoryActionOutcome.Deleted -> if (outcome.rows > 0) "$singular dihapus (${outcome.rows})" else "$singular tidak ditemukan"
            MemoryActionOutcome.NotFound -> "$singular tidak ditemukan atau sudah dihapus"
            MemoryActionOutcome.ScopeChanged -> "Profil berubah; penghapusan dibatalkan"
            MemoryActionOutcome.Failed -> "Penghapusan gagal"
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = UserPrefs(this)
        modeStore = ModeStore(this)
        approvalStore = ApprovalStore(this)
        page = intent.getStringExtra(EXTRA_PAGE) ?: PAGE_GENERAL

        val titles = when (page) {
            PAGE_MODE -> Pair("Mode Operasi", "ON, MONITOR, dan OFF")
            PAGE_AI -> Pair("AI dan Kecerdasan", "AI online, lokal, dan kunci")
            PAGE_MEMORY -> Pair("Memori", "Preferensi dan ingatan aSu")
            PAGE_SECURITY -> Pair("Keamanan", "Persetujuan dan perlindungan data")
            PAGE_ABOUT -> Pair("Tentang aSu", "Versi, informasi, dan diagnostik")
            PAGE_RECOVERY -> Pair("Pemulihan Checkpoint", "Perbaikan checkpoint tahap yang rusak")
            else -> Pair("Umum", "Tema, nama, suara, dan getaran")
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.asu_bg))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(20), dp(20), dp(12))
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 32f
            gravity = Gravity.CENTER
            setTextColor(color(R.color.asu_text_main))
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setPadding(dp(4), 0, dp(4), 0)
            contentDescription = "Kembali"
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        val titleBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleBox.addView(text(titles.first, 24f, R.color.asu_text_main, true))
        titleBox.addView(text(titles.second, 13f, R.color.asu_text_muted))
        header.addView(back)
        header.addView(titleBox)
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(24))
        }
        scroll.addView(container)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private var modeListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? = null
    override fun onStart() {
        super.onStart()
        pageStarted = true
        if (page == PAGE_MODE) {
            modeListener = modeStore.addListener {
                livenessHandler.post {
                    if (pageStarted && page == PAGE_MODE && !isFinishing && !isDestroyed) {
                        renderPage()
                    }
                }
            }
            livenessHandler.removeCallbacks(livenessPoll)
            livenessHandler.post(livenessPoll)
        }
    }

    override fun onStop() {
        pageStarted = false
        livenessHandler.removeCallbacks(livenessPoll)
        modeListener?.let(modeStore::removeListener)
        modeListener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        renderPage()
    }

    private fun renderPage() {
        livenessStateView = null
        livenessDetailsView = null
        container.removeAllViews()
        when (page) {
            PAGE_MODE -> renderMode()
            PAGE_AI -> renderAi()
            PAGE_MEMORY -> renderMemory()
            PAGE_SECURITY -> renderSecurity()
            PAGE_ABOUT -> renderAbout()
            PAGE_RECOVERY -> renderRecovery()
            else -> renderGeneral()
        }
    }

    // ---------- Bantuan tampilan ----------

    private fun text(
        value: String,
        size: Float,
        colorRes: Int,
        bold: Boolean = false,
        topDp: Int = 0
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color(colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(topDp), 0, 0)
    }

    private fun button(label: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(
            this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = label
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }

    private fun addCard(title: String?, build: LinearLayout.() -> Unit) {
        val card = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(color(R.color.asu_surface))
            strokeColor = color(R.color.asu_border)
            strokeWidth = dp(1)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        if (title != null) {
            body.addView(text(title, 16f, R.color.asu_text_main, true))
        }
        body.build()
        card.addView(body)
        container.addView(card)
    }

    private fun switchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            text = label
            isChecked = checked
            setTextColor(color(R.color.asu_text_main))
            setOnCheckedChangeListener { _, value -> onChange(value) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

    // ---------- 1. Umum ----------

    private fun renderGeneral() {
        addCard("Nama panggilan") {
            val etName = EditText(this@SettingsPageActivity).apply {
                setText(prefs.userName)
                hint = "Masukkan nama Anda"
                textSize = 14f
                setSingleLine()
                setTextColor(color(R.color.asu_text_main))
            }
            addView(etName)
            addView(button("Simpan nama") {
                val newName = etName.text.toString().trim()
                if (newName.isBlank()) {
                    toast("Nama tidak boleh kosong")
                } else {
                    prefs.userName = newName
                    toast("Nama disimpan")
                }
            })
        }

        addCard("Tema aplikasi") {
            val group = RadioGroup(this@SettingsPageActivity).apply {
                orientation = RadioGroup.VERTICAL
            }
            val current = ThemeStore.get(this@SettingsPageActivity)
            val options = listOf(
                "Mengikuti sistem" to ThemeStore.SYSTEM,
                "Terang" to ThemeStore.LIGHT,
                "Gelap" to ThemeStore.DARK
            )
            options.forEach { (label, mode) ->
                val rb = RadioButton(this@SettingsPageActivity).apply {
                    id = View.generateViewId()
                    text = label
                    tag = mode
                    setTextColor(color(R.color.asu_text_main))
                    isChecked = (mode == current)
                }
                group.addView(rb)
            }
            group.setOnCheckedChangeListener { g, checkedId ->
                val mode = g.findViewById<RadioButton>(checkedId)?.tag as? Int
                if (mode != null) ThemeStore.set(this@SettingsPageActivity, mode)
            }
            addView(group)
        }

        addCard("Suara dan getaran") {
            addView(switchRow("Suara TTS aktif", prefs.voiceOn) { prefs.voiceOn = it })
            addView(switchRow("Getaran haptic", prefs.vibrateOn) { prefs.vibrateOn = it })
            addView(switchRow("Aktifkan Shake 3x", prefs.shakeOn) { enabled ->
                prefs.shakeOn = enabled
                ASuAccessibilityService.instance?.setShakeEnabled(enabled)
                MonitorService.refreshShakeState(this@SettingsPageActivity)
            })
            addView(text("Goyangkan perangkat tiga kali untuk memanggil aSu.", 13f, R.color.asu_text_muted))
        }
    }

    // ---------- 2. Mode Operasi ----------

    private fun renderMode() {
        val current = modeStore.get()
        addCard("Mode tersimpan · ${current.name}") {
            val group = RadioGroup(this@SettingsPageActivity).apply {
                orientation = RadioGroup.VERTICAL
            }
            val options = listOf(
                "Aktif (ON)" to "ON",
                "Monitor (MONITOR)" to "MONITOR",
                "Mati (OFF)" to "OFF"
            )
            options.forEach { (label, name) ->
                val rb = RadioButton(this@SettingsPageActivity).apply {
                    id = View.generateViewId()
                    text = label
                    tag = name
                    setTextColor(color(R.color.asu_text_main))
                    isChecked = (name == current.name)
                }
                group.addView(rb)
            }
            group.setOnCheckedChangeListener { g, checkedId ->
                val name = g.findViewById<RadioButton>(checkedId)?.tag as? String
                if (name != null && g.isAttachedToWindow && name != modeStore.get().name) {
                    if (name != "OFF" && current != modeStore.get()) renderPage()
                    else applyMode(name, current)
                }
            }
            addView(group)
        }
        addCard("Riwayat kontrol perangkat") {
            addView(text("Maksimal 20 perubahan mode dan 20 perubahan aturan aplikasi. Nama aplikasi dan isi tugas tidak dicatat. Izin sistem Android terpisah.", 13f, R.color.asu_text_muted))
            addView(button("Lihat riwayat") {
                android.app.AlertDialog.Builder(this@SettingsPageActivity)
                    .setTitle("Perubahan terakhir di perangkat")
                    .setMessage(PolicyHistory.display(this@SettingsPageActivity))
                    .setPositiveButton("Tutup", null)
                    .setNeutralButton("Hapus riwayat") { _, _ -> PolicyHistory.clear(this@SettingsPageActivity) }
                    .show()
            })
        }
        addCard("Liveness layanan monitor") {
            livenessStateView = text("", 14f, R.color.asu_text_main, true).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }.also { addView(it) }
            livenessDetailsView = text("", 12f, R.color.asu_text_muted).also { addView(it) }
        }
        updateMonitorLivenessDisplay()
        addCard("Baterai") {
            addView(text("Agar mode MONITOR tidak dimatikan sistem, longgarkan optimasi baterai.", 13f, R.color.asu_text_muted, false, 6))
            addView(button("Optimasi baterai") { openBatterySettings() })
        }
    }

    private fun updateMonitorLivenessDisplay() {
        val snapshot = MonitorLivenessStore.snapshot()
        livenessStateView?.text = snapshot.state.userLabel()
        livenessDetailsView?.text =
            getString(R.string.monitor_revision, snapshot.revision.toString())
    }

    private fun applyMode(name: String, observed: AsuMode) {
        when (name) {
            "ON" -> {
                if (modeStore.setIfCurrent(observed, AsuMode.ON) == true) {
                    MonitorService.stopServiceOnly(this)
                    ASuAccessibilityService.instance?.refreshModeState()
                    toast("Mode ON tersimpan")
                } else toast("Mode ON tidak terkonfirmasi")
            }
            "MONITOR" -> {
                toast(if (MonitorService.start(this)) "Permintaan MONITOR diajukan. Layanan belum terkonfirmasi."
                    else "Permintaan MONITOR gagal. Periksa mode tersimpan.")
            }
            else -> {
                toast(if (MonitorService.stop(this)) "Mode OFF tersimpan" else "Mode OFF tidak tersimpan")
            }
        }
        container.post { if (!isFinishing && !isDestroyed) renderPage() }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (_: Exception) {
                toast("Tidak dapat membuka pengaturan baterai")
            }
        }
    }

    // ---------- 3. AI dan Kecerdasan ----------

    private fun renderAi() {
        val hasKeys = prefs.hasGeminiApiKey || prefs.hasGroqApiKey
        addCard("Status AI") {
            val statusText = if (hasKeys) {
                "Online: kunci Gemini/Groq terpasang"
            } else {
                "Offline: kunci belum diatur"
            }
            val statusColor = if (hasKeys) R.color.asu_status_on else R.color.asu_status_monitor
            addView(text(statusText, 14f, statusColor, true, 6))
            addView(
                text(
                    "aSu memakai dua otak: online (butuh kunci dan internet) dan lokal.",
                    13f, R.color.asu_text_muted, false, 6
                )
            )
        }
        addCard("Kunci API") {
            val etGemini = EditText(this@SettingsPageActivity).apply {
                hint = if (prefs.hasGeminiApiKey) "Gemini: terpasang (••••••••)" else "Gemini API Key"
                textSize = 13f
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            val etGroq = EditText(this@SettingsPageActivity).apply {
                hint = if (prefs.hasGroqApiKey) "Groq: terpasang (••••••••)" else "Groq API Key"
                textSize = 13f
                setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            addView(etGemini)
            addView(etGroq)
            val consent = android.widget.CheckBox(this@SettingsPageActivity)
            consent.text = "Izinkan pengiriman permintaan, riwayat, memori dan hasil alat ke Gemini/Groq yang dikonfigurasi, termasuk penyedia cadangan"
            consent.isChecked = prefs.remoteReasoning
            consent.setOnCheckedChangeListener { _, enabled -> prefs.remoteReasoning = enabled }
            addView(consent)
            addView(android.widget.Button(this@SettingsPageActivity).apply {
                text = "Hapus batas penyedia profil dan sesi ini"
                setOnClickListener { prefs.clearProviderLimits() }
            })
            addView(button("Simpan kunci") {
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
                    toast("Kunci tersimpan terenkripsi")
                    renderPage()
                } else {
                    toast("Tidak ada perubahan kunci")
                }
            })
            addView(button("Hapus semua kunci") {
                AlertDialog.Builder(this@SettingsPageActivity)
                    .setTitle("Hapus semua kunci?")
                    .setMessage("Kunci Gemini dan Groq akan dihapus. aSu kembali ke mode lokal.")
                    .setPositiveButton("Hapus") { _, _ ->
                        prefs.remoteReasoning = false
                        prefs.geminiApiKey = ""
                        prefs.groqApiKey = ""
                        toast("Semua kunci dihapus")
                        renderPage()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            })
        }
    }

    // ---------- 4. Memori ----------

    private fun renderMemory() {
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            // Use the same live profile/session authority as the chat context builder and
            // E1 memory manager; never render D-attested task experience from an old scope.
            val memory = ActiveMemoryManager.fromDatabase(
                db,
                { prefs.activeMemoryEnabled },
                { prefs.currentChatHistoryScope() }
            )
            // One snapshot, one owner: every action below is bound to this exact scope.
            val actions = MemorySettingsActions(memory) { prefs.currentChatHistoryScope() }
            val view = withContext(Dispatchers.IO) { actions.loadFacts(50) }
            container.removeAllViews()
            val renderedScope = when (view) {
                is MemorySettingsView.Ready -> view.scope
                // No usable owner or an obsolete snapshot: show a stable placeholder and stop.
                // Never re-enter renderPage() here, and never fall back to global memory.
                MemorySettingsView.Unavailable, MemorySettingsView.Stale -> {
                    val message = if (view == MemorySettingsView.Stale) {
                        "Profil atau sesi berubah saat halaman ini dimuat. Muat ulang untuk melihat memori profil yang sekarang aktif."
                    } else {
                        "Profil memori belum tersedia di perangkat ini, jadi tidak ada memori yang ditampilkan atau dihapus."
                    }
                    addCard("Memori aSu") {
                        addView(text(message, 13f, R.color.asu_text_muted, false, 6))
                        addView(button("Muat ulang") { renderMemory() })
                    }
                    return@launch
                }
            }
            val facts = (view as MemorySettingsView.Ready).facts
            addCard("Kontrol memori") {
                addView(text(
                    "Matikan untuk menghentikan pengambilan memori ke konteks model dan penulisan baru. Penghapusan hanya menyentuh catatan memori Room.",
                    13f, R.color.asu_text_muted, false, 6
                ))
                addView(text(
                    "Memori tugas hanya ditampilkan untuk profil dan sesi aktif. Fakta/preferensi lama tanpa pemilik profil dikarantina: tetap tersimpan tetapi tidak dipakai ke konteks model.",
                    12f, R.color.asu_text_muted, false, 4
                ))
                val memorySwitch = Switch(this@SettingsPageActivity).apply {
                    setText(R.string.active_memory_label)
                    isChecked = prefs.activeMemoryEnabled
                    var restoring = false
                    setOnCheckedChangeListener { _, enabled ->
                        if (!restoring) {
                            lifecycleScope.launch {
                                val stored = try {
                                    withContext(Dispatchers.IO) { memory.setMemoryEnabled(enabled) }
                                } catch (_: Exception) { false }
                                if (stored) {
                                    try {
                                        prefs.activeMemoryEnabled = enabled
                                        toast(if (enabled) "Memori diaktifkan" else "Memori dinonaktifkan")
                                    } catch (_: Exception) {
                                        toast("Status Room tersimpan, tetapi preferensi perangkat gagal disinkronkan")
                                    }
                                } else {
                                    restoring = true
                                    isChecked = prefs.activeMemoryEnabled
                                    restoring = false
                                    toast("Pengaturan memori tidak dapat disimpan")
                                }
                            }
                        }
                    }
                }
                addView(memorySwitch)
                addView(button("Hapus semua memori") {
                    AlertDialog.Builder(this@SettingsPageActivity)
                        .setTitle("Hapus semua memori?")
                        .setMessage("Semua catatan memori Room untuk profil aktif akan dihapus. Riwayat chat dan checkpoint tugas tidak termasuk.")
                        .setPositiveButton("Hapus") { _, _ ->
                            lifecycleScope.launch {
                                // Bound to the rendered owner; a stale page clears nothing and says so.
                                val outcome = withContext(Dispatchers.IO) { actions.clearAll(renderedScope) }
                                toast(memoryOutcomeMessage(outcome, singular = "catatan memori"))
                                renderPage()
                            }
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                })
            }
            if (facts.isEmpty()) {
                addCard("Memori aSu") {
                    addView(text("Belum ada memori atau fakta aktif yang tersimpan.", 13f, R.color.asu_text_muted, false, 6))
                }
                return@launch
            }
            addCard("${facts.size} fakta tersimpan") {
                addView(text("Ketuk Hapus untuk melupakan satu fakta.", 13f, R.color.asu_text_muted, false, 6))
            }
            facts.forEach { fact ->
                addCard(fact.category) {
                    addView(text(fact.factKey, 14f, R.color.asu_text_main, true, 6))
                    addView(text(fact.factValue, 13f, R.color.asu_text_muted, false, 4))
                    addView(button("Hapus") {
                        AlertDialog.Builder(this@SettingsPageActivity)
                            .setTitle("Hapus memori?")
                            .setMessage("Hapus '${fact.factKey}' dari memori aSu?")
                            .setPositiveButton("Hapus") { _, _ ->
                                lifecycleScope.launch {
                                    val outcome = withContext(Dispatchers.IO) {
                                        actions.deleteFact(renderedScope, fact.factKey)
                                    }
                                    toast(memoryOutcomeMessage(outcome, singular = "memori"))
                                    renderPage()
                                }
                            }
                            .setNegativeButton("Batal", null)
                            .show()
                    })
                }
            }
        }
    }

    // ---------- 7. Keamanan ----------

    private fun renderSecurity() {
        addCard("Kebijakan keamanan aSu") {
            addView(text("• Blokir Total: tidak pernah disentuh aSu (sandi, 2FA, crypto, bank, dompet digital).", 13f, R.color.asu_text_muted, false, 8))
            addView(text("• Blokir Lunak: belanja/e-commerce, pesan, email, dan sistem. Perlu persetujuan, berlaku 48 jam.", 13f, R.color.asu_text_muted, false, 6))
            addView(text("• Izin Penuh: semua aplikasi lain, termasuk Termux, dikendalikan langsung.", 13f, R.color.asu_text_muted, false, 6))
        }
        addCard("Aturan paket") {
            addView(text("Atur aplikasi mana yang boleh dan tidak boleh disentuh aSu.", 13f, R.color.asu_text_muted, false, 6))
            addView(button("Buka aturan paket") {
                startActivity(Intent(this@SettingsPageActivity, PackageRulesActivity::class.java))
            })
        }
        addCard("Cabut persetujuan") {
            addView(text("Menghapus semua persetujuan 48 jam yang masih berlaku.", 13f, R.color.asu_text_muted, false, 6))
            addView(button("Cabut semua izin") {
                AlertDialog.Builder(this@SettingsPageActivity)
                    .setTitle("Cabut semua persetujuan?")
                    .setMessage("Semua persetujuan 48 jam akan dihapus. aSu akan meminta persetujuan lagi.")
                    .setPositiveButton("Cabut") { _, _ ->
                        approvalStore.revokeAll()
                        toast("Semua persetujuan 48 jam dicabut")
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            })
        }
    }

    // ---------- 8. Tentang aSu ----------

    /**
     * Owner remediation surface for corrupt stage-chain checkpoints.
     *
     * Candidates are identified from trusted Room columns plus D's ledger; the unreadable JSON
     * is never used as identity. Nothing runs automatically: the owner must type the task ID,
     * and the result shown is the durable outcome, never an optimistic message.
     */
    private fun renderRecovery() {
        val generation = ++recoveryGeneration
        val scope = prefs.recoveryScope()
        fun current() = generation == recoveryGeneration && scope == prefs.recoveryScope()
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val repository = StageChainRemediationRepository(
                db.plannerDao(),
                StageChainCheckpointRepository(db.plannerDao()),
                db.stageChainRemediationDao(),
                RoomRemediationTransaction(db)
            )
            val scan = withContext(Dispatchers.IO) {
                try { repository.scan(applicationContext) } catch (_: Exception) { null }
            }
            if (generation != recoveryGeneration) return@launch
            container.removeAllViews()
            if (scan == null || scan.unavailable || !current()) {
                addCard("Pemulihan checkpoint") {
                    addView(text("Status checkpoint tidak dapat dibaca saat ini.", 13f, R.color.asu_text_muted, false, 6))
                    addView(button("Muat ulang") { renderRecovery() })
                }
                return@launch
            }
            addCard("Status pemulihan") {
                addView(
                    text(
                        if (scan.recoveryBlocked) {
                            "Pemulihan otomatis sedang DITAHAN karena ada checkpoint tahap yang rusak. " +
                                "Rantai yang masih valid tidak akan dilanjutkan sampai semua baris rusak diselesaikan."
                        } else {
                            "Tidak ada checkpoint tahap yang rusak dalam pemeriksaan ini."
                        },
                        13f, R.color.asu_text_muted, false, 6
                    )
                )
                addView(button("Muat ulang") { renderRecovery() })
            }
            if (scan.hidden > 0) {
                addCard("Pemilik belum terverifikasi") {
                    addView(text("Gunakan profil pemilik tugas. Tugas lama tanpa bukti kepemilikan tetap ditahan.",
                        13f, R.color.asu_text_muted, false, 6))
                }
            }
            if (scan.candidates.isEmpty()) return@launch
            val statuses = withContext(Dispatchers.IO) {
                scan.candidates.associate { it.taskId to repository.statusFor(it.taskId, it.evidenceSha256) }
            }
            if (!current()) return@launch
            scan.candidates.forEach { candidate ->
                addCard("Checkpoint rusak") {
                    addView(text(candidate.taskId, 14f, R.color.asu_text_main, true, 6))
                    addView(
                        text(
                            "Status tugas: ${candidate.taskStatus} • ${candidate.evidenceBytes} byte • " +
                                "SHA-256 ${candidate.evidenceSha256.take(16)}…",
                            12f, R.color.asu_text_muted, false, 4
                        )
                    )
                    val discovery = candidate.discovery
                    when (discovery) {
                        is StageChainRemediationRepository.Discovery.Found -> addView(
                            text(
                                "Operasi D terkait (dari ledger D): ${discovery.ids.size}",
                                12f, R.color.asu_text_muted, false, 4
                            )
                        )
                        is StageChainRemediationRepository.Discovery.Ambiguous -> addView(
                            text("TIDAK BISA DIPULIHKAN: ${discovery.reason}", 12f, R.color.asu_text_muted, false, 4)
                        )
                        StageChainRemediationRepository.Discovery.Unproven -> addView(
                            text(
                                "TIDAK BISA DIPULIHKAN: checkpoint tidak terbaca, identitas operasi tidak dapat dibuktikan",
                                12f, R.color.asu_text_muted, false, 4
                            )
                        )
                        StageChainRemediationRepository.Discovery.Unavailable -> addView(
                            text("TIDAK BISA DIPULIHKAN: ledger D tidak dapat dibaca", 12f, R.color.asu_text_muted, false, 4)
                        )
                    }
                    val record = statuses[candidate.taskId]
                    if (record != null) {
                        addView(
                            text(
                                RemediationMessages.progress(
                                    if (record.state == "RESOLVED") "UNKNOWN" else record.state,
                                    repository.parseIds(record.revokedIds).size,
                                    repository.parseIds(record.failedIds).size
                                ),
                                12f, R.color.asu_text_muted, false, 4
                            )
                        )
                    }
                    if (scope == null) {
                        addView(text("Profil tidak tersedia. Pemulihan ditahan.", 12f, R.color.asu_text_muted, false, 4))
                    } else if (discovery is StageChainRemediationRepository.Discovery.Found) {
                        val busy = record?.state == StageChainRemediationRepository.State.REVOKING.name
                        addView(
                            button(
                                if (busy) "Lanjutkan pemulihan" else "Perbaiki checkpoint ini"
                            ) {
                                if (current()) confirmRemediation(repository, candidate, scope)
                                else renderRecovery()
                            }
                        )
                    }
                }
            }
        }
    }

    private fun confirmRemediation(
        repository: StageChainRemediationRepository,
        candidate: StageChainRemediationRepository.Candidate,
        scope: com.example.asu.prefs.ChatHistoryScope
    ) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            toast("Layar tidak aktif; buka kembali layar Pemulihan Checkpoint")
            return
        }
        // Block double submission while a confirmation is open.
        if (remediationInFlight || recoveryDialog?.isShowing == true) return
        val input = android.widget.EditText(this).apply {
            hint = candidate.taskId
            setSingleLine()
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(text("Ketik ID tugas persis di bawah untuk mengonfirmasi. Tindakan ini mencabut semua operasi D " +
                "terkait dan mengeluarkan checkpoint rusak dari jalur pemulihan. Bukti asli tetap diarsipkan.",
                12f, R.color.asu_text_muted, false, 6))
            addView(input)
        }
        recoveryDialog = AlertDialog.Builder(this)
            .setTitle("Pulihkan checkpoint rusak?")
            .setView(box)
            .setPositiveButton("Pulihkan") { _, _ ->
                if (remediationInFlight) return@setPositiveButton
                val approval = OwnerRemediationApproval.request(
                    context = applicationContext,
                    taskId = candidate.taskId,
                    evidenceSha256 = candidate.evidenceSha256,
                    typedConfirmation = input.text?.toString().orEmpty(),
                    activity = this,
                    scope = scope
                )
                remediationInFlight = true
                lifecycleScope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        try {
                            when (approval) {
                                is OwnerRemediationApproval.Issue.Rejected ->
                                    StageChainRemediationRepository.Result(
                                        StageChainRemediationRepository.Outcome.REJECTED, null, approval.reason
                                    )
                                is OwnerRemediationApproval.Issue.Issued ->
                                    repository.remediate(
                                        context = applicationContext,
                                        request = StageChainRemediationRepository.Request(
                                            taskId = candidate.taskId,
                                            evidenceSha256 = candidate.evidenceSha256,
                                            approval = approval.ticket,
                                            reason = "owner remediation dari layar Pemulihan Checkpoint"
                                        )
                                    )
                            }
                        } catch (_: Exception) {
                            StageChainRemediationRepository.Result(
                                StageChainRemediationRepository.Outcome.UNKNOWN, null,
                                "kesalahan tak terduga"
                            )
                        }
                    }
                    remediationInFlight = false
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                    if (prefs.recoveryScope() == scope) toast(RemediationMessages.forResult(outcome))
                    else toast("Ditolak: profil atau sesi berubah. Muat ulang status.")
                    renderRecovery()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun renderAbout() {
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(applicationContext)
            val factCount = withContext(Dispatchers.IO) {
                try {
                    prefs.currentChatHistoryScope()?.profileId
                        ?.let { db.factDao().countFactsForProfile(it) } ?: 0
                } catch (_: Exception) { 0 }
            }
            val taskCount = withContext(Dispatchers.IO) {
                try { db.plannerDao().getAllTasks().size } catch (_: Exception) { 0 }
            }
            val version = try {
                packageManager.getPackageInfo(packageName, 0).versionName ?: "0.2"
            } catch (_: Exception) {
                "0.2"
            }
            container.removeAllViews()
            addCard("aSu — Autonomous Smart Utility") {
                addView(text("Versi $version", 14f, R.color.asu_text_main, true, 6))
                addView(
                    text(
                        "Asisten cerdas otonom Android dengan dua otak (online dan lokal), memori aktif, perencana tugas bertahap, dan kebijakan keamanan ketat.",
                        13f, R.color.asu_text_muted, false, 6
                    )
                )
            }
            addCard("Diagnostik sistem") {
                addView(text("• Total fakta memori: $factCount", 13f, R.color.asu_text_muted, false, 8))
                addView(text("• Total riwayat tugas: $taskCount", 13f, R.color.asu_text_muted, false, 6))
                addView(text("• Android SDK: ${Build.VERSION.SDK_INT}", 13f, R.color.asu_text_muted, false, 6))
                addView(text("• Desain: Soft Green Minimal", 13f, R.color.asu_text_muted, false, 6))
            }
        }
    }
}
