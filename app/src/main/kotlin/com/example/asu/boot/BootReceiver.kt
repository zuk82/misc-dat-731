package com.example.asu.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.MonitorService

/**
 * Dipanggil setelah HP selesai boot.
 * Hanya memulihkan MONITOR kalau mode tersimpan = MONITOR.
 * Tidak pernah menyalakan ON otomatis (ON butuh trigger user).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val store = ModeStore(context.applicationContext)
        val mode = store.get()

        Log.i(TAG, "boot received, saved mode=$mode")

        if (mode == AsuMode.MONITOR) {
            // Coba start MonitorService. Sistem mungkin membatasi;
            // kalau gagal, mode akan tetap MONITOR dan user bisa tap notifikasi.
            try {
                MonitorService.start(context.applicationContext)
                Log.i(TAG, "MONITOR restored")
            } catch (e: Exception) {
                Log.e(TAG, "restore MONITOR failed", e)
            }
        }
        // Kalau mode OFF atau ON — tidak melakukan apa-apa.
    }

    companion object {
        private const val TAG = "aSuBoot"
    }
}
