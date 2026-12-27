package com.example.asu.chat

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import com.example.asu.ExecutionControl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/** One opt-in, foreground-only reminder. No user content, execution permission,
 * notification service, alarms, wake locks or persisted mandate. */
internal class ReadyReminder(private val now: () -> Long = SystemClock::elapsedRealtime) {
    enum class Signal { POWER, NETWORK }
    private class Watch(val signal: Signal, val until: Long, val ticket: ExecutionControl.Ticket)
    private val watch = MutableStateFlow<Watch?>(null)
    private val request = Regex("""(?:tolong )?(?:ingatkan|kasih tahu|beri tahu)(?: aku| saya)? (?:saat|jika|kalau|ketika) (internet kembali|internet tersedia|jaringan tersedia|daya tersambung|ponsel dicas|baterai diisi)(?:,? (?:dalam|maksimal|selama) (.+))?[.!]?""")
    private val stop = Regex("""(?:batalkan|hentikan|hapus) pengingat (?:koneksi|daya|kesiapan)""")
    fun matches(text: String): Boolean {
        if (text.length !in 10..160) return false
        val line = text.trim().lowercase()
        return request.matches(line) || stop.matches(line)
    }

    fun handle(ctx: Context,text: String): String {
        val line = text.trim().lowercase().trimEnd('.','!')
        if (stop.matches(line)) {
            val current = watch.value ?: return "Tidak ada pengingat kesiapan aktif."
            val which = when (current.signal) { Signal.POWER -> "daya"; Signal.NETWORK -> "koneksi" }
            if (!line.endsWith(which) && !line.endsWith("kesiapan")) return "Tidak ada pengingat itu."
            watch.compareAndSet(current,null)
            return "Pengingat kesiapan dihentikan."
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
        val prior = watch.value
        if (prior != null && prior.until > now() && ExecutionControl.valid(ctx,prior.ticket))
            return "Masih ada satu pengingat. Ketik batalkan pengingat kesiapan dahulu."
        if (!watch.compareAndSet(prior,Watch(signal,now()+minutes*60000L,ticket))) return "Pengingat berubah. Periksa kembali."
        return "Saya akan memeriksa apakah $condition saat Chat terbuka selama maksimal $minutes menit. Pengingat sekali, hilang jika proses berhenti. Ketik batalkan pengingat kesiapan untuk berhenti."
    }

    internal fun check(ctx: Context, ready: (Signal) -> Boolean): String? {
        val current = watch.value ?: return null
        fun valid() = now() < current.until && ExecutionControl.valid(ctx,current.ticket)
        if (!valid()) { watch.compareAndSet(current,null); return null }
        if (!ready(current.signal) || !valid() || !watch.compareAndSet(current,null)) return null
        return if (current.signal == Signal.POWER) "Ponsel sedang mengisi daya. Tinjau pekerjaan yang tertunda."
            else "Internet tersedia menurut Android. Periksa kembali pekerjaan yang memerlukan jaringan."
    }

    suspend fun monitor(ctx: Context, show: (String) -> Unit) {
        watch.collectLatest { pending ->
            while (pending != null && pending === watch.value) {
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
