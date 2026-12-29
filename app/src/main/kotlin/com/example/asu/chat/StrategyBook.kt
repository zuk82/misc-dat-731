package com.example.asu.chat

import android.os.SystemClock
import android.util.AtomicFile
import com.example.asu.chat.ReadStrategy.Goal
import com.example.asu.chat.ReadStrategy.Method
import com.example.asu.chat.ReadStrategy.Status
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.abs

/** App-private, no backup. One current and one undo slot. No results or grants. */
internal class StrategyBook(
    dir: File, profile: String, binding: String,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
    private val wall: () -> Long = { System.currentTimeMillis() },
    private val audit: ReadAudit? = null
) {
    private val path = File(dir,"strategy-v1-" + digest(profile))
    private val scope = digest(binding)
    private val data = AtomicFile(path)
    internal data class Hint(val method: Method, val reason: Status, val elapsed: Long, val utc: Long, val id: String = java.util.UUID.randomUUID().toString())
    private fun live(h: Hint): Boolean {
        val age = now() - h.elapsed
        val actual = wall() - h.utc
        return age in 0L until 60_000 && actual in 0L until 60_000 && abs(actual-age) < 5000
    }

    inner class Snapshot(
        val version: Long = 0, val enabled: Boolean = false,
        val current: List<Hint> = emptyList(), val previous: List<Hint> = emptyList()
    ) {
        val owner = scope
        val file = path
        fun pick(goal: Goal) = current.singleOrNull { enabled && it.method.goal == goal && live(it) }?.method
    }

    private fun read(): Snapshot {
        audit?.filesRead = (audit?.filesRead ?: 0)+1
        if (!path.exists() && !File(path.path+".bak").exists()) return Snapshot()
        return DataInputStream(data.openRead()).use { input ->
            val format = input.readInt().also { require(it in 1..2) }
            val version = input.readLong().also { require(it>0) }
            // v1 mixed inferred and explicit choices. Neither metadata nor its
            // enabled bit proves opt-in. Keep its revision to fence old snapshots.
            val enabled = input.readBoolean() && format == 2
            val same = input.readUTF()==scope
            fun slot(): List<Hint> = List(input.readInt().also { require(it in 0..2) }) {
                val method = Method.valueOf(input.readUTF()).also { require(it in alternatives) }
                val reason = Status.valueOf(input.readUTF()).also { require(it in retryable) }
                Hint(method,reason,input.readLong(),input.readLong(),if (format==2) input.readUTF() else "")
            }.filter { same && enabled && live(it) }
            Snapshot(version,enabled,slot(),slot()).also { require(input.read()==-1) }
        }
    }

    private fun save(state: Snapshot, valid: () -> Boolean) {
        val stream = data.startWrite()
        try {
            val output = DataOutputStream(stream)
            output.writeInt(2)
            output.writeLong(state.version)
            output.writeBoolean(state.enabled)
            output.writeUTF(scope)
            for (slot in listOf(state.current,state.previous)) {
                output.writeInt(slot.size)
                for (hint in slot) {
                    output.writeUTF(hint.method.name)
                    output.writeUTF(hint.reason.name)
                    output.writeLong(hint.elapsed)
                    output.writeLong(hint.utc)
                    output.writeUTF(hint.id)
                }
            }
            output.flush()
            stream.fd.sync()
            check(valid())
            data.finishWrite(stream)
            audit?.filesWritten = (audit?.filesWritten ?: 0)+1
        } catch (failure: Exception) {
            data.failWrite(stream)
            throw failure
        }
        check(read().version==state.version)
    }

    private fun <T> locked(block: (Snapshot) -> T): T? = try {
        if (!lock.tryLock()) null else try {
            RandomAccessFile(path.path+".lock","rw").use { file ->
                file.channel.tryLock()?.use { block(read()) }
            }
        } finally { lock.unlock() }
    } catch (cancel: kotlinx.coroutines.CancellationException) {
        throw cancel
    } catch (_: Exception) { null }

    fun load() = locked { it }

    fun preferred(base: Snapshot, goal: Goal, valid: () -> Boolean): Method? = locked { s ->
        if (base.file==path && base.owner==scope && base.version==s.version && valid()) s.pick(goal) else null
    }

    fun learn(base: Snapshot, method: Method, reason: Status, valid: () -> Boolean = { true }): Boolean =
        locked { state ->
            if (base.file!=path || base.owner!=scope || state.version!=base.version || !state.enabled || !valid() ||
                method !in alternatives || reason !in retryable) return@locked false
            val updated = state.current.filterNot { it.method.goal==method.goal } + Hint(method,reason,now(),wall())
            save(Snapshot(state.version+1,true,updated,state.current),valid)
            true
        } == true

    // An alternative that stopped working loses priority, including in the undo slot.
    fun invalidate(base: Snapshot, method: Method, valid: () -> Boolean) {
        locked { s ->
            // locked() performs one current read. A change to the other family
            // need not invalidate this decision. Never match a relearned hint.
            val failed = base.current.singleOrNull { it.method==method } ?: return@locked
            if (base.file==path && base.owner==scope && s.enabled && failed in s.current && valid()) {
                save(Snapshot(s.version+1,true,s.current.filterNot { it==failed },
                    s.previous.filterNot { it==failed }),valid)
            }
        }
    }

    fun command(action: String, valid: () -> Boolean = { true }): String = locked { s ->
        if (!valid()) return@locked "Sesi berubah."
        fun change(text: String, enable: Boolean = s.enabled, hints: List<Hint> = emptyList()): String {
            save(Snapshot(s.version+1,enable,hints),valid)
            return "Strategi v${s.version+1} $text."
        }
        when (action) {
            "cabut" -> change("dicabut dan dihapus",false)
            "nonaktif" -> change("dinonaktifkan dan dikosongkan",false)
            "hapus" -> change("dihapus")
            "aktif" -> if (!s.enabled) change("aktif",true) else "Strategi v${s.version} sudah aktif."
            "pulihkan" -> if (s.enabled && s.previous.isNotEmpty()) change("dipulihkan",true,s.previous)
                else "Tidak ada preferensi lama yang masih berlaku."
            else -> buildString {
                if (s.version==0L && !s.enabled) append("Hanya konteks Chat sementara. Gunakan /strategi aktif untuk menyimpan preferensi. ")
                append("Strategi v${s.version} ${if (s.enabled) "aktif" else "nonaktif"}. ")
                append("Dasar: properti baterai dan StatFs. Baca ulang setiap kali.")
                for (h in s.current) append("\n${h.method.goal}: ${h.method} karena metode utama ${h.reason} (maks. 60 detik).")
                append("\n/strategi status | aktif | nonaktif | cabut | hapus | pulihkan")
            }
        }
    } ?: "Memori strategi tidak tersedia. Perubahan belum terkonfirmasi."

    companion object {
        private val lock = java.util.concurrent.locks.ReentrantLock()
        private val alternatives = setOf(Method.FILE,Method.BROADCAST)
        private val retryable = setOf(Status.INVALID,Status.UNAVAILABLE,Status.TEMPORARY,Status.FAILED)
        private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
        fun matches(text: String) = text.trim().substringBefore(' ').equals("/strategi",true)
    }
}
