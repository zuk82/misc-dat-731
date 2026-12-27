package com.example.asu

import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.example.asu.prefs.UserPrefs
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/**
 * Halaman Termux dan Koneksi.
 * Basic: status Termux, koneksi perintah, diagnostik dasar.
 * Advanced: Safe Mode, aturan perintah, SSH, direktori dan dependensi.
 */
class TermuxActivity : AppCompatActivity() {

    private enum class Kind(val label: String, val colorRes: Int) {
        READY("Siap", R.color.asu_status_on),
        NEEDS("Perlu diaktifkan", R.color.asu_status_monitor),
        UNSUPPORTED("Tidak didukung", R.color.asu_status_off)
    }

    private lateinit var prefs: UserPrefs
    private lateinit var content: LinearLayout
    private lateinit var btnBasic: MaterialButton
    private lateinit var btnAdvanced: MaterialButton
    private var advanced = false

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun color(res: Int): Int = ContextCompat.getColor(this, res)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = UserPrefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.asu_bg))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(20), dp(20), dp(8))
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
        titleBox.addView(TextView(this).apply {
            text = "Termux dan Koneksi"
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color(R.color.asu_text_main))
        })
        titleBox.addView(TextView(this).apply {
            text = "Status, proses, SSH, dan lanjutan"
            textSize = 13f
            setTextColor(color(R.color.asu_text_muted))
        })
        header.addView(back)
        header.addView(titleBox)
        root.addView(header)

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(20), dp(4), dp(20), dp(8))
        }
        btnBasic = MaterialButton(this).apply {
            text = "Basic"
            setOnClickListener { advanced = false; render() }
        }
        btnAdvanced = MaterialButton(this).apply {
            text = "Advanced"
            setOnClickListener { advanced = true; render() }
        }
        tabs.addView(btnBasic, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        tabs.addView(btnAdvanced, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        root.addView(tabs)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(24))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun styleTab(button: MaterialButton, selected: Boolean) {
        if (selected) {
            button.backgroundTintList = ColorStateList.valueOf(color(R.color.asu_nav_active_bg))
            button.setTextColor(color(R.color.asu_nav_active_text))
        } else {
            button.backgroundTintList = ColorStateList.valueOf(color(R.color.asu_nav_inactive_bg))
            button.setTextColor(color(R.color.asu_nav_inactive_text))
        }
    }

    private fun render() {
        styleTab(btnBasic, !advanced)
        styleTab(btnAdvanced, advanced)
        content.removeAllViews()
        if (advanced) buildAdvanced() else buildBasic()
    }

    private fun termuxVersion(): String? = try {
        packageManager.getPackageInfo("com.termux", 0).versionName ?: "tidak diketahui"
    } catch (_: Exception) {
        null
    }

    private fun buildBasic() {
        val version = termuxVersion()
        val granted = ContextCompat.checkSelfPermission(
            this, "com.termux.permission.RUN_COMMAND"
        ) == PackageManager.PERMISSION_GRANTED

        if (version == null) {
            content.addView(card("Termux", Kind.UNSUPPORTED, listOf("Termux belum terpasang di perangkat ini.")))
            content.addView(card("Koneksi perintah", Kind.UNSUPPORTED, listOf("Tidak tersedia tanpa Termux.")))
        } else {
            content.addView(card("Termux", Kind.READY, listOf("Terpasang. Versi $version.")))
            if (granted) {
                content.addView(card("Izin perintah", Kind.READY, listOf("Izin Android diberikan. Layanan belum diuji. Periksa allow-external-apps pada Termux.")))
            } else {
                content.addView(
                    card(
                        "Koneksi perintah", Kind.NEEDS,
                        listOf("Izin menjalankan perintah belum diberikan. Buka Pengaturan > Izin Android.")
                    )
                )
            }
        }

        val safe = if (prefs.termuxSafeMode) "Aktif" else "Nonaktif"
        content.addView(
            card(
                "Diagnostik dasar", null,
                listOf(
                    "Versi Termux: ${version ?: "tidak ada"}",
                    "Safe Mode: $safe",
                    "Android SDK: ${Build.VERSION.SDK_INT}",
                    "Termux termasuk Izin Penuh: perintah dijalankan langsung setelah lolos filter keamanan."
                )
            )
        )
    }

    private fun buildAdvanced() {
        // Pengaturan eksekusi
        val sw = Switch(this).apply {
            text = "Safe Mode"
            isChecked = prefs.termuxSafeMode
            setTextColor(color(R.color.asu_text_main))
            setOnCheckedChangeListener { _, checked ->
                prefs.termuxSafeMode = checked
                render()
            }
        }
        val modeText = if (prefs.termuxSafeMode) {
            "Aktif: hanya perintah di daftar aman yang boleh dijalankan."
        } else {
            "Nonaktif: perintah lain boleh, kecuali yang berbahaya."
        }
        content.addView(card("Pengaturan eksekusi", null, listOf(modeText), sw))

        content.addView(
            card(
                "Daftar perintah aman", null,
                listOf("ls, pwd, echo, date, whoami, uptime, cat, termux-battery-status")
            )
        )
        content.addView(
            card(
                "Aturan perintah", null,
                listOf(
                    "Maksimal 1024 karakter.",
                    "Ditolak: titik koma, pipe, &, tanda dolar, backtick, kurung, tanda kutip, dan garis miring terbalik.",
                    "Ditolak: path yang memakai '..'.",
                    "Perintah berbahaya (rm -rf /, su, mkfs) selalu ditolak."
                )
            )
        )
        content.addView(
            card(
                "SSH", null,
                listOf(
                    "Format user@host:port otomatis diubah menjadi ssh -p port user@host.",
                    "Perlu paket openssh di Termux (pkg install openssh)."
                )
            )
        )
        content.addView(
            card(
                "Direktori dan dependensi", null,
                listOf(
                    "Folder program Termux: /data/data/com.termux/files/usr/bin",
                    "Dependensi SSH: openssh."
                )
            )
        )
    }

    private fun card(title: String, kind: Kind?, lines: List<String>, extra: View? = null): MaterialCardView {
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
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            TextView(this).apply {
                text = title
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(color(R.color.asu_text_main))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (kind != null) {
            val stateColor = color(kind.colorRes)
            top.addView(TextView(this).apply {
                text = kind.label
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(stateColor)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(ColorUtils.setAlphaComponent(stateColor, 36))
                }
            })
        }
        body.addView(top)
        lines.forEach { line ->
            body.addView(TextView(this).apply {
                text = line
                textSize = 13f
                setTextColor(color(R.color.asu_text_muted))
                setPadding(0, dp(6), 0, 0)
            })
        }
        if (extra != null) {
            body.addView(
                extra,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            )
        }
        card.addView(body)
        return card
    }
}
