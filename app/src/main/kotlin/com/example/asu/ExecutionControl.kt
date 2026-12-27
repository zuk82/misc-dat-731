package com.example.asu

import android.content.Context
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.OpenClaim
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Job

/** Admission only. A sent effect still needs independent reconciliation. */
internal object ExecutionControl {
    enum class State { ACTIVE, PAUSED, STOPPED }
    private fun store(c: Context) = c.getSharedPreferences("dispatch_control", Context.MODE_PRIVATE)
    private val consultations = mutableSetOf<Job>()
    private fun scope(c: Context) = UserPrefs(c).recoveryScope()?.let {
        listOf(it.profileId, it.sessionId, it.generation).joinToString("/")
    }

    fun state(c: Context): State = try {
        State.valueOf(store(c).getString("state", "ACTIVE") ?: "STOPPED")
    } catch (_: Exception) { State.STOPPED }

    fun allowed(c: Context, created: Long? = null): Boolean {
        if (c.applicationContext !is android.app.Application) return true
        return try {
            state(c) == State.ACTIVE && (created == null || created > store(c).getLong("cutoff", Long.MIN_VALUE))
        } catch (_: Exception) { false }
    }

    @Synchronized fun attach(c: Context, job: Job): Boolean {
        if (!allowed(c)) return false
        consultations.add(job)
        return true
    }

    @Synchronized fun detach(job: Job) { consultations.remove(job) }

    @Synchronized fun change(c: Context, expected: State, next: State): String {
        if (state(c) != expected || next == expected || next == State.PAUSED && expected != State.ACTIVE)
            return "Status berubah. Periksa kembali Aktivitas."
        val prefs = store(c)
        val session = scope(c)
        if (next == State.ACTIVE && expected == State.PAUSED &&
            (session == null || session != prefs.getString("owner", null)))
            return "Sesi berubah. Gunakan stop darurat lalu mulai permintaan baru."
        val edit = prefs.edit().putString("state", next.name).putString("owner", session)
        if (next == State.STOPPED) edit.putLong("cutoff", maxOf(System.currentTimeMillis(), prefs.getLong("cutoff", 0)))
        val saved = OpenClaim.change { edit.commit() }
        if (!saved) {
            prefs.edit().putString("state", State.STOPPED.name).commit()
            ModeStore(c).set(AsuMode.OFF)
            return "Status gagal disimpan. Periksa mode sebelum melanjutkan."
        }
        if (next == State.ACTIVE) return "Jeda berakhir. Periksa mode dan izin. Tidak ada tugas yang dijalankan oleh tombol ini."
        consultations.toList().forEach { it.cancel() }
        ActionApprovalManager.clearAll()
        com.example.asu.monitor.OneShotGrantStore(c).clear()
        if (next == State.STOPPED) {
            if (!ModeStore(c).set(AsuMode.OFF)) return "Pengiriman ditahan. Mode OFF gagal disimpan. Periksa pengaturan."
            return "Stop darurat. Tugas lama ditahan. Tindakan yang sudah terkirim mungkin tetap selesai."
        }
        return "Dijeda. Izin tertunda dihapus. Tindakan yang sudah terkirim mungkin tetap selesai."
    }
}
