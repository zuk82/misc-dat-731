package com.example.asu.chat

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import com.example.asu.ExecutionControl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** One per signal, opt-in, foreground-only reminder. No user content, execution permission,
 * notification service, alarms, wake locks or persisted mandate. */
internal class ReadyReminder(private val now: () -> Long = SystemClock::elapsedRealtime) {
    enum class Signal { POWER, NETWORK }
    private class Watch(val signal: Signal, val until: Long, val ticket: ExecutionControl.Ticket)
    private val watch = MutableStateFlow<Map<Signal, Watch>>(emptyMap())
    private val request = Regex("""(?:tolong )?(?:ingatkan|kasih tahu|beri tahu)(?: aku| saya)? (?:saat|jika|kalau|ketika) (internet kembali|internet tersedia|jaringan tersedia|daya tersambung|ponsel dicas|baterai diisi)(?:,? (?:dalam|maksimal|selama) (.+))?[.!]?""")
    private val stop = Regex("""(?:batalkan|hentikan|hapus) pengingat (?:koneksi|daya|kesiapan)""")
    fun matches(text: String): Boolean {
        if (text.length !in 10..160) return false
        val line = text.trim().lowercase().trimEnd('.','!')
        return request.matches(line) || stop.matches(line)
    }

    @Synchronized fun handle(ctx: Context,text: String): String {
        val line = text.trim().lowercase().trimEnd('.','!')
        if (stop.matches(line)) {
            val valid = active(ctx)
            val keep = valid.filterKeys { signal ->
                !line.endsWith("kesiapan") && !line.endsWith(if (signal == Signal.POWER) "daya" else "koneksi")
            }
            watch.value = keep
            return if (valid.size == keep.size) "Tidak ada pengingat itu." else "Pengingat kesiapan dihentikan."
        }
        val match = request.matchEntire(line) ?: return "Sebutkan kondisi dan batas waktu."
        val condition = match.groupValues[1]
        val signal = if (condition.startsWith("internet") || condition.startsWith("jaringan")) Signal.NETWORK else Signal.POWER
        val raw = match.groupValues[2]
        val minutes = if (raw.isEmpty()) 30 else TimeBudget.parse(raw)?.minutes
        if (minutes == null || minutes !in 1..120 || raw.isNotEmpty() &&
            !Regex("""(?:[\d.,]|satu|dua|tiga|empat|lima|enam|tujuh|delapan|sembilan|sepuluh|belas|puluh|jam|menit|mnt|sejam|setengah|seperempat|dan|lebih| )+""").matches(raw))
            return "Pilih batas pengingat 1 sampai 120 menit."
        val ticket = ExecutionControl.ticket(ctx)
        if (ticket.owner == null || !ExecutionControl.valid(ctx,ticket)) return "Periksa sesi dan kontrol."
        val prior = active(ctx)
        val which = if (signal == Signal.POWER) "daya" else "koneksi"
        if (signal in prior) return "Pengingat $which masih aktif. Ketik batalkan pengingat $which untuk menggantinya."
        watch.value = prior + (signal to Watch(signal,now()+minutes*60000L,ticket))
        return "Saya akan memeriksa apakah $condition saat Chat terbuka selama maksimal $minutes menit. Pengingat sekali, hilang jika proses berhenti. Ketik batalkan pengingat $which untuk berhenti."
    }

    private fun active(ctx: Context) = watch.value.filterValues {
        now() < it.until && ExecutionControl.valid(ctx,it.ticket)
    }

    internal fun check(ctx: Context, ready: (Signal) -> Boolean): String? {
        val snapshot = synchronized(this) { active(ctx).also { watch.value = it } }
        for ((signal, current) in snapshot) {
            val available = try { ready(signal) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: RuntimeException) { false }
            if (!available) continue
            synchronized(this) {
                if (active(ctx)[signal] === current) {
                    watch.value = watch.value - signal
                    return if (signal == Signal.POWER) "Ponsel sedang mengisi daya. Tinjau pekerjaan yang tertunda."
                        else "Internet tersedia menurut Android. Periksa kembali pekerjaan yang memerlukan jaringan."
                }
            }
        }
        return null
    }

    suspend fun monitor(ctx: Context, show: (String) -> Unit) {
        watch.collectLatest { pending ->
            while (pending.isNotEmpty() && pending === watch.value) {
                check(ctx) { signal ->
                    try {
                        when (signal) {
                            Signal.NETWORK -> RecoveryTurn.connected(ctx) == true
                            Signal.POWER -> ctx.getSystemService(BatteryManager::class.java)?.isCharging == true
                        }
                    } catch (_: SecurityException) { false }
                }?.let(show)
                delay(30_000)
            }
        }
    }
}
