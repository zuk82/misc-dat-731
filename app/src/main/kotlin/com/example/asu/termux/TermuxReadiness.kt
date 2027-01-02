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

    enum class Reason(val message: String) {
        DISABLED("Termux dinonaktifkan. Periksa pengaturan aplikasi Android."),
        NO_SERVICE("Layanan RUN_COMMAND tidak ditemukan. Periksa versi penyedia Termux."),
        INACCESSIBLE("Layanan RUN_COMMAND tidak aktif atau tidak dapat diakses."),
        WRONG_PERMISSION("Konfigurasi izin layanan berbeda. Periksa penyedia sebelum melanjutkan."),
        MISSING_GRANT("Izin RUN_COMMAND belum tersedia. Tinjau izin tambahan aSu di Android."),
        VISIBLE("Layanan dan izin terlihat. Periksa allow-external-apps di Termux. Konfigurasi internal dan eksekusi belum terbukti."),
        NOT_VISIBLE("Termux tidak terlihat. Periksa pemasangan dan profil Android yang aktif."),
        UNKNOWN("Status penyedia Termux tidak dapat diperiksa.")
    }

    fun inspect(context: Context) = assess(context).message
    fun assess(context: Context): Reason {
        return try {
            val pm = context.packageManager
            val app = pm.getApplicationInfo(PACKAGE, 0)
            if (!app.enabled) return Reason.DISABLED
            val service = try {
                pm.getServiceInfo(ComponentName(PACKAGE, SERVICE), PackageManager.MATCH_DISABLED_COMPONENTS)
            } catch (_: PackageManager.NameNotFoundException) {
                return Reason.NO_SERVICE
            }
            when {
                !service.enabled || !service.exported -> Reason.INACCESSIBLE
                service.permission != PERMISSION -> Reason.WRONG_PERMISSION
                context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED ->
                    Reason.MISSING_GRANT
                else -> Reason.VISIBLE
            }
        } catch (_: PackageManager.NameNotFoundException) {
            Reason.NOT_VISIBLE
        } catch (_: RuntimeException) {
            Reason.UNKNOWN
        }
    }
}
