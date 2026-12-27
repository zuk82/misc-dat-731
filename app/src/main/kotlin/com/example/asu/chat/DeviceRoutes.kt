package com.example.asu.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.asu.ExecutionControl
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.monitor.ModeStore
import com.example.asu.termux.TermuxReadiness

/** Read-only capability discovery, bounded to the requested type. No network, names
 * of installed apps, generated grants or claims about remote availability. */
internal object DeviceRoutes {
    private val inquiry = Regex("""(?i)(?:/kemampuan|(?:cek|periksa|lihat|tampilkan) (?:kesiapan|kemampuan|akses) (?:aplikasi|perangkat|asu)|apa (?:saja )?yang bisa (?:dilakukan|dikerjakan) (?:secara )?offline)[?.!]?""")
    private val offline = Regex("""(?i)(?:(?:internet|jaringan) (?:mati|putus|hilang),? )?(?:jangan (?:coba|pakai) web(?: lagi)?,? )?(?:sebutkan kemampuan|apa saja kemampuan|bisa (?:apa|ngapain)(?: saja| aja)?)(?: pas| saat| ketika)? (?:offline|luring|(?:nggak|tidak|gak) ada (?:sinyal|internet))(?: perangkat| asu)?[?.!]?""")
    fun matches(text: String) = text.length < 180 && (inquiry.matches(text.trim()) || offline.matches(text.trim()))

    fun inspect(ctx: Context): String {
        fun advertised(intent: Intent): String = try {
            val usable = ctx.packageManager.queryIntentActivities(intent, 0).any { item ->
                val a = item.activityInfo
                a != null && a.enabled && a.exported && a.applicationInfo.enabled &&
                    (a.permission == null || ctx.checkSelfPermission(a.permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            }
            if (usable) "ada handler yang terlihat" else "belum terlihat handler yang sesuai"
        } catch (_: RuntimeException) { "katalog belum tersedia" }
        val launch = advertised(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
        val uri = advertised(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE))
        val connected = ASuAccessibilityService.instance?.isConnected() == true
        val a11y = if (connected) "terhubung" else "belum terhubung"
        val shell = TermuxReadiness.inspect(ctx)
        val mode = runCatching { ModeStore(ctx).get().name }.getOrDefault("belum terbaca")
        val control = ExecutionControl.state(ctx)
        return listOf(
            "Mode $mode • Kontrol $control. Daftar ini tidak memberikan izin.",
            "Offline • Cek baterai, tinjau tugas dan susun draf agenda lokal.",
            "Intent • $launch. Tautan HTTPS • $uri. Tujuan spesifik diperiksa sebelum peluncuran.",
            "Aksesibilitas • $a11y. Web memerlukan jaringan, koneksi tidak diuji.",
            "Shell • $shell",
            "AppFunctions, Vendor API dan MCP belum memiliki jalur eksekusi terverifikasi di versi ini."
        ).joinToString("\n")
    }
}
