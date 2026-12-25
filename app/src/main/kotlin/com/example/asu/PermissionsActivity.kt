package com.example.asu

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.accessibility.NotificationAccessStatus
import com.example.asu.accessibility.NotificationObservationStore
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.metrics.LocalMetrics
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView

/**
 * Halaman Izin Android: memeriksa izin DAN apakah fiturnya benar-benar berfungsi.
 * Label status baku: Siap, Perlu diaktifkan, Bermasalah, Tidak didukung.
 */
class PermissionsActivity : AppCompatActivity() {

    private enum class PermState(val label: String, val colorRes: Int) {
        READY("Siap", R.color.asu_status_on),
        NEEDS("Perlu diaktifkan", R.color.asu_status_monitor),
        PROBLEM("Bermasalah", R.color.asu_status_error),
        UNSUPPORTED("Tidak didukung", R.color.asu_status_off),
        INFO("Metrik", R.color.asu_text_muted)
    }

    private class PermItem(
        val title: String,
        val purpose: String,
        val state: PermState,
        val detail: String,
        val actionLabel: String?,
        val action: (() -> Unit)?
    )

    private lateinit var listContainer: LinearLayout

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun color(res: Int): Int = ContextCompat.getColor(this, res)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
        titleBox.addView(TextView(this).apply {
            text = "aSu Doctor"
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(color(R.color.asu_text_main))
        })
        titleBox.addView(TextView(this).apply {
            text = "Kesiapan sistem dan tugas otonom"
            textSize = 13f
            setTextColor(color(R.color.asu_text_muted))
        })
        header.addView(back)
        header.addView(titleBox)
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(24))
        }
        scroll.addView(listContainer)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        listContainer.removeAllViews()
        buildItems().forEach { listContainer.addView(buildCard(it)) }
    }

    private fun openAppDetails() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        })
    }

    private fun buildItems(): List<PermItem> {
        val items = mutableListOf<PermItem>()

        // 0. Mode operasi aSu
        val currentMode = ModeStore(this).get()
        items.add(
            when (currentMode) {
                AsuMode.ON -> PermItem(
                    "Mode aSu", "Mode ON mengizinkan aSu menjalankan tugas sesuai kebijakan.",
                    PermState.READY, "Mode ON aktif.", null, null
                )
                AsuMode.MONITOR -> PermItem(
                    "Mode aSu", "Mode ON diperlukan untuk menjalankan tugas otonom.",
                    PermState.NEEDS, "Saat ini mode MONITOR; tugas baru tidak akan dijalankan.", "Aktifkan ON"
                ) { activateOnMode() }
                AsuMode.OFF -> PermItem(
                    "Mode aSu", "Mode ON diperlukan untuk menjalankan tugas otonom.",
                    PermState.NEEDS, "aSu sedang OFF.", "Aktifkan ON"
                ) { activateOnMode() }
            }
        )

        // Metrik privasi lokal: tidak mengirim telemetri dan tidak menyimpan isi pesan.
        val metrics = LocalMetrics.snapshot(this)
        items.add(
            PermItem(
                "Metrik lokal", "Catatan penggunaan aSu di perangkat ini saja.",
                PermState.INFO,
                "Permintaan persetujuan: ${metrics.approvalRequests}\n" +
                    "Klaim sukses yang dicegah: ${metrics.unverifiedSuccessesPrevented}\n" +
                    "Tugas planner berhasil: ${metrics.plannerTasksCompleted}",
                null, null
            )
        )

        // 1. Aksesibilitas
        val a11yEnabled = isAccessibilityServiceEnabled()
        val a11yRunning = ASuAccessibilityService.instance != null
        items.add(
            when {
                !a11yEnabled -> PermItem(
                    "Aksesibilitas", "Dipakai aSu untuk membaca layar dan menjalankan aksi.",
                    PermState.NEEDS, "Belum diaktifkan di pengaturan Android.",
                    "Buka Aksesibilitas"
                ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                !a11yRunning -> PermItem(
                    "Aksesibilitas", "Dipakai aSu untuk membaca layar dan menjalankan aksi.",
                    PermState.PROBLEM,
                    "Sudah diaktifkan, tetapi layanan belum berjalan. Matikan lalu nyalakan lagi.",
                    "Buka Aksesibilitas"
                ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                else -> PermItem(
                    "Aksesibilitas", "Dipakai aSu untuk membaca layar dan menjalankan aksi.",
                    PermState.READY, "Layanan aktif dan berjalan.", null, null
                )
            }
        )

        // 2. Mikrofon
        val micGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        items.add(
            if (micGranted) PermItem(
                "Mikrofon", "Dipakai untuk perintah suara.",
                PermState.READY, "Izin diberikan.", null, null
            ) else PermItem(
                "Mikrofon", "Dipakai untuk perintah suara.",
                PermState.NEEDS, "Izin belum diberikan.", "Buka Izin Aplikasi"
            ) { openAppDetails() }
        )

        // 2b. Galeri: bukti foto MediaStore untuk tap rana kamera.
        val readImagesPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val imagesGranted = ContextCompat.checkSelfPermission(
            this, readImagesPermission
        ) == PackageManager.PERMISSION_GRANTED
        items.add(
            if (imagesGranted) PermItem(
                "Galeri (baca gambar)", "Dipakai untuk membuktikan foto hasil tombol rana tersimpan di galeri (MediaStore).",
                PermState.READY, "Izin diberikan; hasil foto dapat diverifikasi.", null, null
            ) else PermItem(
                "Galeri (baca gambar)", "Dipakai untuk membuktikan foto hasil tombol rana tersimpan di galeri (MediaStore).",
                PermState.NEEDS, "Izin belum diberikan; hasil foto tetap dilaporkan tidak pasti.", "Buka Izin Aplikasi"
            ) { openAppDetails() }
        )

        // 3. Notifikasi
        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val notifEnabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        items.add(
            if (notifGranted && notifEnabled) PermItem(
                "Notifikasi aSu", "Dipakai untuk persetujuan aksi dan status tugas yang dikirim aSu.",
                PermState.READY, "Notifikasi aktif.", null, null
            ) else PermItem(
                "Notifikasi aSu", "Dipakai untuk persetujuan aksi dan status tugas yang dikirim aSu.",
                PermState.NEEDS, "Notifikasi aplikasi belum diizinkan atau dimatikan.", "Buka Izin Aplikasi"
            ) { openAppDetails() }
        )

        // 4. Akses baca notifikasi (opsional; izin khusus Android)
        val notificationAccessEnabled = NotificationAccessStatus.isEnabled(this)
        val notificationListenerConnected = NotificationObservationStore.isListenerConnected()
        items.add(
            when {
                !notificationAccessEnabled -> PermItem(
                    "Akses baca notifikasi",
                    "Opsional: aSu dapat mengamati notifikasi masuk saat mode ON atau sesi MONITOR aktif.",
                    PermState.NEEDS,
                    "Belum diaktifkan. Maksimal 30 ringkasan disimpan di RAM selama 5 menit; notifikasi SECRET dilewati. Konten hanya diberikan ke AI saat alat observeNotifications dipanggil dan dapat diproses provider AI yang kamu pilih.",
                    "Atur akses"
                ) { openNotificationListenerSettings() }
                !notificationListenerConnected -> PermItem(
                    "Akses baca notifikasi",
                    "Opsional: aSu dapat mengamati notifikasi masuk saat mode ON atau sesi MONITOR aktif.",
                    PermState.PROBLEM,
                    "Izin tercatat aktif, tetapi layanan belum tersambung. Periksa atau aktifkan ulang akses notifikasi Android.",
                    "Periksa akses"
                ) { openNotificationListenerSettings() }
                else -> PermItem(
                    "Akses baca notifikasi",
                    "Opsional: aSu dapat mengamati notifikasi masuk saat mode ON atau sesi MONITOR aktif.",
                    PermState.READY,
                    "Layanan tersambung. Maksimal 30 ringkasan disimpan sementara di RAM selama 5 menit; tidak disimpan ke database atau log.",
                    null, null
                )
            }
        )

        // 5. Baterai
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        val batteryFree = powerManager.isIgnoringBatteryOptimizations(packageName)
        items.add(
            if (batteryFree) PermItem(
                "Baterai", "Agar mode MONITOR tidak dimatikan sistem.",
                PermState.READY, "Tidak dibatasi optimasi baterai.", null, null
            ) else PermItem(
                "Baterai", "Agar mode MONITOR tidak dimatikan sistem.",
                PermState.NEEDS, "Masih dibatasi optimasi baterai.", "Atur Baterai"
            ) { openBatterySettings() }
        )

        // 6. Termux
        val termuxInstalled = try {
            packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (_: Exception) {
            false
        }
        val termuxGranted = ContextCompat.checkSelfPermission(
            this, "com.termux.permission.RUN_COMMAND"
        ) == PackageManager.PERMISSION_GRANTED
        items.add(
            when {
                !termuxInstalled -> PermItem(
                    "Termux", "Dipakai untuk menjalankan perintah terminal.",
                    PermState.UNSUPPORTED, "Termux belum terpasang di perangkat ini.", null, null
                )
                !termuxGranted -> PermItem(
                    "Termux", "Dipakai untuk menjalankan perintah terminal.",
                    PermState.NEEDS, "Izin menjalankan perintah belum diberikan.", "Buka Izin Aplikasi"
                ) { openAppDetails() }
                else -> PermItem(
                    "Termux", "Dipakai untuk menjalankan perintah terminal.",
                    PermState.READY, "Terpasang dan izin diberikan.", null, null
                )
            }
        )
        return items
    }

    private fun buildCard(item: PermItem): MaterialCardView {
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
                text = item.title
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(color(R.color.asu_text_main))
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val stateColor = color(item.state.colorRes)
        top.addView(TextView(this).apply {
            text = item.state.label
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(stateColor)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(ColorUtils.setAlphaComponent(stateColor, 36))
            }
        })
        body.addView(top)

        body.addView(TextView(this).apply {
            text = item.purpose
            textSize = 13f
            setTextColor(color(R.color.asu_text_muted))
            setPadding(0, dp(6), 0, 0)
        })
        body.addView(TextView(this).apply {
            text = item.detail
            textSize = 13f
            setTextColor(color(R.color.asu_text_main))
            setPadding(0, dp(6), 0, 0)
        })

        val act = item.action
        val label = item.actionLabel
        if (act != null && label != null) {
            body.addView(
                MaterialButton(
                    this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    text = label
                    setOnClickListener { act() }
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            )
        }

        card.addView(body)
        return card
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, ASuAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { flattened ->
            ComponentName.unflattenFromString(flattened.trim()) == expected
        }
    }

    private fun activateOnMode() {
        val changed = ModeStore(this).set(AsuMode.ON)
        ASuAccessibilityService.instance?.refreshModeState()
        if (!changed) {
            android.widget.Toast.makeText(this, "Mode ON gagal disimpan. Periksa penyimpanan aplikasi.", android.widget.Toast.LENGTH_LONG).show()
        }
        render()
    }

    private fun openNotificationListenerSettings() {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: Exception) {
            openAppDetails()
        }
    }

    private fun openBatterySettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                if (request.resolveActivity(packageManager) != null) {
                    startActivity(request)
                } else {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            } else {
                openAppDetails()
            }
        } catch (_: Exception) {
            openAppDetails()
        }
    }
}
