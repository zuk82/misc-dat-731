package com.example.asu.chat

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.asu.ExecutionControl
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.ChatHistoryScope

/** Parse complete clauses before committing a cancellation. Never pass trailing text
 * to the executor, including when the user combines a correction with another task. */
internal data class RecoveryTurn(
    val cancelSend: Boolean = false,
    val offlineOnly: Boolean = false,
    val inspect: BriefPlan? = null,
    val reviewLinks: Boolean = false,
    val nextLink: Boolean = false,
    val interrupted: Boolean = false,
    val clarify: Boolean = false
) {
    companion object {
        private val cancel = Regex("""(?:batal(?:kan)?|hentikan) (?:bagian |langkah )?pengiriman(?: pesan)?(?: saja)?|jangan (?:kirim|kirimkan)(?: pesan)?(?: dulu)?""")
        private val keep = Regex("""(?:pertahankan|biarkan|jaga) (?:saja )?draf(?:nya)?(?: tetap (?:ada|utuh))?|(?:jangan|tanpa) (?:meng)?hapus draf(?:nya)?""")
        private val others = Regex("""(?:teruskan|lanjutkan|tinjau|periksa|cek|ringkas) (?:sisa )?(?:pekerjaan|tugas|kerjaan)(?: yang)? (?:lain(?:nya)?|tersisa)""")
        private val links = Regex("""(?:lanjutkan|teruskan|tinjau) (?:rangkaian )?tautan(?: berikutnya)?""")
        private val offline = Regex("""^(?:jika|kalau|bila|saat) (?:(?:jaringan|koneksi|internet)(?: internet)? (?:belum tersedia|tidak tersedia|terputus|mati|belum ada)|(?:tidak|belum) ada (?:koneksi|internet|jaringan)|(?:sedang )?(?:offline|luring))[, ]+""")
        private val local = Regex("""(?:kerjakan|lanjutkan|teruskan|periksa) (?:bagian|tugas|pekerjaan|yang)(?: yang)?(?: bisa| dapat)?(?: diselesaikan| dikerjakan)?(?: secara)? (?:lokal|luring|offline)(?: dulu| saja)?""")
        private val separator = Regex("""\s*(?:[,;.]\s*(?:(?:dan|lalu|kemudian|tapi|tetapi|serta) )?| (?:dan|lalu|kemudian|tapi|tetapi|serta) )""")
        private val work = BriefPlan(setOf(BriefPlan.Topic.WORK), null)

        // Every remaining clause must be an independent inspection. An interrupted
        // action is never taken as an instruction to repeat it or change provider.
        private val interruption = Regex("""(?:(?:hasil|pengiriman|aplikasi|transaksi|proses|pekerjaan|tugas|peluncuran|termux) (?:tadi|sebelumnya) (?:belum (?:pasti|jelas)|macet|terputus|gagal|terhenti)|jangan (?:ulangi|ulang)(?: (?:transaksi|pengiriman|proses|peluncuran)(?: tadi)?)?)""")
        private val observation = Regex("""(?:(?:sekarang|cukup|tetap|tolong) )?(?:(?:cek|lihat|periksa|tinjau|ringkas|rangkum) )?(baterai|batre|daya ponsel|pekerjaan|tugas|kerjaan|hasil termux terakhir)(?: (?:tersisa|tertunda|aktif|saja|dulu))?""")
        private fun independent(line: String): RecoveryTurn? {
            val clauses = line.split(separator)
            if (clauses.size !in 2..6 || !interruption.matches(clauses.first())) return null
            val topics = linkedSetOf(BriefPlan.Topic.WORK)
            var allWork = false
            val reads = clauses.dropWhile(interruption::matches)
            if (reads.isEmpty() || !Regex("""\b(?:cek|lihat|periksa|tinjau|ringkas|rangkum)\b""").containsMatchIn(reads.first())) return null
            for (part in reads) when (observation.matchEntire(part)?.groupValues?.get(1) ?: return null) {
                "tugas","kerjaan","pekerjaan" -> allWork = true
                "hasil termux terakhir" -> topics.add(BriefPlan.Topic.SHELL)
                else -> topics.add(BriefPlan.Topic.BATTERY)
            }
            return RecoveryTurn(interrupted=true, inspect=BriefPlan(topics,null,
                filters=setOf(if (allWork) WorkFilter.ALL else WorkFilter.UNCERTAIN)))
        }

        fun parse(input: String): RecoveryTurn? {
            if (input.length !in 12..320) return null
            val line = input.trim().lowercase().trimEnd('.', '!').replace(Regex("""\s+"""), " ").removePrefix("tolong ")
            independent(line)?.let { return it }
            val condition = offline.find(line)
            if (condition != null) {
                val request = line.drop(condition.value.length)
                if (local.matches(request)) return RecoveryTurn(offlineOnly = true, inspect = work, reviewLinks = true)
                val plan = BriefPlan.parse(request)
                if (plan != null && plan.topics.all { it in setOf(BriefPlan.Topic.WORK, BriefPlan.Topic.BATTERY, BriefPlan.Topic.SHELL) } &&
                    WorkReview().boundary(request) == null && !WorkReview().quoted(request))
                    return RecoveryTurn(offlineOnly = true, inspect = plan)
                return RecoveryTurn(clarify = true)
            }
            if (!cancel.containsMatchIn(line) || !keep.containsMatchIn(line)) return null
            val clauses = line.split(separator)
            if (clauses.count(cancel::matches) != 1 || clauses.count(keep::matches) != 1 ||
                clauses.any { !cancel.matches(it) && !keep.matches(it) && !others.matches(it) && !links.matches(it) })
                return RecoveryTurn(clarify = true)
            val rest = clauses.any(others::matches)
            return RecoveryTurn(cancelSend = true, inspect = if (rest) work else null,
                reviewLinks = rest, nextLink = clauses.any(links::matches))
        }

        /** Use Android's last validation without sending a probe or tracking the network. */
        fun connected(context: Context): Boolean? = runCatching {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val network = manager.activeNetwork ?: return false
            manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrNull()
    }

    suspend fun run(context: Context, db: AppDatabase, owner: ChatHistoryScope, links: LinkSequence,
                    brief: suspend (BriefPlan) -> String): String {
        if (clarify) return "Pisahkan instruksi yang bertentangan atau sebutkan pemeriksaan lokal yang diinginkan. Tidak ada tindakan."
        val output = mutableListOf<String>()
        if (interrupted) output.add("Hasil terdahulu belum pasti. Saya hanya meninjau catatan profil dan pemeriksaan terpisah. Cocokkan hasil dengan tujuan sebelum mencoba lagi.")
        if (offlineOnly) when (connected(context)) {
            null -> return "Status jaringan belum pasti. Perintah bersyarat ditahan."
            true -> return "Android mendeteksi jaringan tervalidasi. Syarat luring belum terpenuhi."
            false -> output.add("Android tidak mendeteksi jaringan tervalidasi. Saya hanya memeriksa data lokal.")
        }
        if (cancelSend) output.add(withCancellationSafeFallback("Status pembatalan belum pasti. Periksa Aktivitas.") {
            PendingSend.cancel(context, db, owner)
        })
        if (inspect != null && ExecutionControl.allowed(context)) output.add(brief(inspect))
        if ((reviewLinks || nextLink) && ExecutionControl.allowed(context)) {
            val status = links.turn(context, if (nextLink) "lanjutkan tautan" else "status rangkaian tautan")
            output.add(status)
        }
        return output.joinToString("\n\n")
    }
}
