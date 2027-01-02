package com.example.asu

import com.example.asu.core.ControlWrite
import com.example.asu.core.DeliveryAuthority
import android.content.Context
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.OpenClaim
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.asContextElement
import java.util.UUID

/** Admission only. A sent effect still needs independent reconciliation. */
internal object ExecutionControl {
    enum class State { ACTIVE, PAUSED, STOPPED }
    private fun store(c: Context) = c.getSharedPreferences("dispatch_control", Context.MODE_PRIVATE)
    // Independent file, checked even if an old primary record still says ACTIVE.
    private fun recovery(c: Context) = c.getSharedPreferences("dispatch_recovery", Context.MODE_PRIVATE)
    // Crash during a control change or both preference files failing must not expose
    // the previous ACTIVE snapshot. A separate marker has no payload to replay.
    private fun marker(c: Context) = java.io.File(requireNotNull(c.noBackupFilesDir), "dispatch-changing")
    // Also fence an old process whose SharedPreferences still cache ACTIVE.
    // The stamp authorizes nothing. Missing (after migration), unreadable, or
    // different revisions require explicit recovery, never a replay.
    private fun stamp(c: Context) = java.io.File(requireNotNull(c.noBackupFilesDir), "dispatch-revision")
    // A revision is a 36-byte UUID. Read it afresh without a general-purpose
    // text reader. Check EOF too, in case the stamp changed after length().
    private fun readRevision(file: java.io.File): String =
        java.io.DataInputStream(file.inputStream()).use { input ->
            val bytes = ByteArray(36)
            input.readFully(bytes)
            check(input.read() == -1)
            bytes.decodeToString(throwOnInvalidSequence = true)
        }

    private fun needsRecovery(c: Context): Boolean {
        if (recovery(c).getBoolean("hold", false)) return true
        if (!real(c)) return false
        val saved = store(c)
        val file = stamp(c)
        if (marker(c).exists()) return true
        if (!file.exists()) return saved.getBoolean("stamped", false)
        return file.length() != 36L || readRevision(file) != saved.getString("revision", null) ||
            marker(c).exists()
    }
    private fun markChanging(c: Context) = runCatching {
        if (real(c)) {
            // Reuse a pre-existing directory entry even when allocation fails.
            val pending = marker(c)
            if (!pending.exists() && !stamp(c).renameTo(pending))
                java.io.FileOutputStream(pending).use { it.write(1); it.fd.sync() }
        }
        true
    }.getOrDefault(false)
    private fun finishChange(c: Context, revision: String): Boolean {
        if (!real(c)) return true
        val file = stamp(c)
        java.io.FileOutputStream(file).use {
            it.write(revision.toByteArray())
            it.fd.sync()
        }
        return readRevision(file) == revision && marker(c).delete()
    }
    private val consultations = mutableSetOf<Job>()
    private fun scope(c: Context) = UserPrefs(c).recoveryScope()?.let {
        listOf(it.profileId, it.sessionId, it.generation).joinToString("/")
    }

    // A failed commit may have changed the preferences in RAM, including on resume.
    @Volatile private var storageFence = false
    fun state(c: Context): State = if (storageFence || !ChatOwner.primary(c)) State.STOPPED else try {
        if (needsRecovery(c)) {
            DeliveryAuthority.revoke()
            State.STOPPED
        } else State.valueOf(store(c).getString("state", "ACTIVE") ?: "STOPPED")
    } catch (_: Exception) { DeliveryAuthority.revoke(); State.STOPPED }

    // A pause invalidates outstanding work tickets. A stop also retires the
    // durable task namespace. Neither decision depends on the device clock.
    data class Ticket(val revision: String, val owner: String?)
    private val inherited = ThreadLocal<Ticket?>()
    private val unavailable = Ticket("unavailable", null)
    private fun real(c: Context) = c.applicationContext is android.app.Application
    private fun epoch(c: Context): String {
        val prefs = store(c)
        // Upgrade a WO-004 stop conservatively. No pre-upgrade task is readmitted.
        return if (prefs.contains("cutoff")) "legacy" else prefs.getString("epoch", "") ?: error("epoch")
    }

    fun ticket(c: Context): Ticket = inherited.get() ?: snapshot(c)
    fun element(c: Context) = element(ticket(c))
    fun element(ticket: Ticket) = inherited.asContextElement(ticket)
    fun <T> bound(ticket: Ticket, action: () -> T): T {
        val old = inherited.get()
        inherited.set(old ?: ticket)
        return try { action() } finally { inherited.set(old) }
    }
    private fun snapshot(c: Context): Ticket = try {
        if (!real(c)) Ticket("", null)
        else if (state(c) != State.ACTIVE) unavailable
        else Ticket(store(c).getString("revision", "") ?: error("revision"), scope(c))
    } catch (_: Exception) { unavailable }

    fun valid(c: Context, ticket: Ticket) = ticket != unavailable && ticket == snapshot(c)
    fun allowed(c: Context): Boolean = inherited.get()?.let { valid(c, it) }
        ?: (!real(c) || state(c) == State.ACTIVE)

    fun newTaskId(c: Context, id: String): String? = runCatching {
        if (!allowed(c)) return null
        val generation = if (real(c)) epoch(c) else ""
        if (generation.isEmpty()) id else "plan_" + generation + "_" + id.removePrefix("plan_")
    }.getOrNull()

    fun allowedTask(c: Context, id: String): Boolean = runCatching {
        if (!allowed(c)) return false
        val generation = if (real(c)) epoch(c) else ""
        if (generation.isEmpty()) !id.matches(Regex("plan_(?:legacy|[a-f0-9]{32})_.*"))
        else id.startsWith("plan_" + generation + "_")
    }.getOrDefault(false)

    @Synchronized fun attach(c: Context, job: Job): Boolean {
        if (!allowed(c)) return false
        consultations.add(job)
        return true
    }

    @Synchronized fun detach(job: Job) { consultations.remove(job) }

    fun change(c: Context, expected: State, next: State): String {
        if (!ChatOwner.primary(c)) return ChatControlProvider.request(c, expected, next)
        return synchronized(this) { ControlWrite.changing { changeState(c, expected, next) } }
    }

    private fun changeState(c: Context, expected: State, next: State): String {
        if (state(c) != expected || next == expected || next == State.PAUSED && expected != State.ACTIVE)
            return "Status berubah. Periksa kembali Aktivitas."
        val prefs = store(c)
        // Establish a current session before a first pause, never on recovery.
        if (next == State.PAUSED && scope(c) == null) runCatching { UserPrefs(c).currentChatHistoryScope() }
        val session = scope(c)
        if (next == State.ACTIVE && expected == State.PAUSED &&
            (session == null || session != prefs.getString("owner", null)))
            return "Sesi berubah. Gunakan stop darurat lalu mulai permintaan baru."
        val recovering = runCatching { needsRecovery(c) }.getOrDefault(true)
        val saved = OpenClaim.change {
            try {
                check(markChanging(c))
                val edit = prefs.edit().putString("state", next.name).putString("owner", session)
                val revision = UUID.randomUUID().toString()
                edit.putString("revision", revision).putBoolean("stamped", real(c))
                if (next == State.STOPPED || storageFence || recovering) {
                    edit.remove("cutoff").putString("epoch", UUID.randomUUID().toString().replace("-", ""))
                }
                edit.commit() && prefs.getString("revision", null) == revision && prefs.getString("state", null) == next.name &&
                    (!recovering || (next == State.ACTIVE && recovery(c).edit().remove("hold").commit())) && finishChange(c, revision)
            } catch (_: Exception) { false }.also { storageFence = !it }
        }
        if (saved && next == State.ACTIVE)
            return "Jeda berakhir. Periksa mode dan izin. Tidak ada tugas yang dijalankan oleh tombol ini."

        consultations.toList().forEach { it.cancel() }
        ActionApprovalManager.clearAll()
        val cleared = runCatching { com.example.asu.monitor.OneShotGrantStore(c).clear() }.getOrDefault(false)
        if (!saved) {
            runCatching { markChanging(c) }
            val marked = runCatching { recovery(c).edit().putBoolean("hold", true).commit() }.getOrDefault(false)
            val fenced = OpenClaim.change {
                runCatching {
                    prefs.edit().putString("state", State.STOPPED.name).remove("cutoff")
                        .putString("revision", UUID.randomUUID().toString())
                        .putString("epoch", UUID.randomUUID().toString().replace("-", "")).commit()
                }.getOrDefault(false)
            }
            storageFence = !fenced && !marked
            val off = runCatching { ModeStore(c).set(AsuMode.OFF) }.getOrDefault(false)
            if (!fenced || !off) return "Penyimpanan gagal. Jangan buka kembali akses sebelum memeriksa mode dan tugas."
            return "Status gagal disimpan. Periksa mode sebelum melanjutkan."
        }
        if (next == State.STOPPED) {
            if (!ModeStore(c).set(AsuMode.OFF)) return "Pengiriman ditahan. Mode OFF gagal disimpan. Periksa pengaturan."
            return "Stop darurat. Tugas lama ditahan. Tindakan yang sudah terkirim mungkin tetap selesai."
        }
        if (!cleared) return "Dijeda. Izin lama diblokir tetapi gagal dihapus dari penyimpanan."
        return "Dijeda. Izin tertunda dihapus. Tindakan yang sudah terkirim mungkin tetap selesai."
    }
}
