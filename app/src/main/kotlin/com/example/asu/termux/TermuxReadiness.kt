package com.example.asu.termux

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Inspection only. Package visibility cannot prove that a device has no installation.
 * The provider's allow-external-apps setting is private to Termux. */
internal object TermuxReadiness {
    private const val PACKAGE = "com.termux"
    private const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    private const val SERVICE = "com.termux.app.RunCommandService"

    fun inspect(context: Context): String {
        return try {
            val pm = context.packageManager
            val app = pm.getApplicationInfo(PACKAGE, 0)
            if (!app.enabled) return "Termux dinonaktifkan. Periksa pengaturan aplikasi Android."
            val service = try {
                pm.getServiceInfo(ComponentName(PACKAGE, SERVICE), PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (_: PackageManager.NameNotFoundException) {
                return "Layanan RUN_COMMAND tidak ditemukan. Periksa versi penyedia Termux."
            }
            when {
                !service.enabled || !service.exported -> "Layanan RUN_COMMAND tidak aktif atau tidak dapat diakses."
                service.permission != PERMISSION -> "Konfigurasi izin layanan berbeda. Periksa penyedia sebelum melanjutkan."
                context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED ->
                    "Izin RUN_COMMAND belum tersedia. Tinjau izin tambahan aSu di Android."
                else -> "Layanan dan izin terlihat. Periksa allow-external-apps di Termux. Konfigurasi internal dan eksekusi belum terbukti."
            }
        } catch (_: PackageManager.NameNotFoundException) {
            "Termux tidak terlihat. Periksa pemasangan dan profil Android yang aktif."
        } catch (_: RuntimeException) {
            "Status penyedia Termux tidak dapat diperiksa."
        }
    }
}
