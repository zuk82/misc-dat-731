package com.example.asu.chat

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A continuation can only request new observations. It never holds a command, grant or payload. */
internal class FileContinuation private constructor(
    private val route: Route,
    private val yesterday: Boolean = false,
    private val backup: String? = null
) {
    private enum class Route { CHECK, PENDING, NEXT, COMPARE, THEN_COMPARE, CLARIFY }
    val explicitSelection get() = yesterday || route == Route.PENDING

    companion object {
        private const val WHEN = "(tadi|terakhir|sebelumnya|kemarin|barusan)"
        private const val WORK = "(?:hasil )?(?:pekerjaan|kerjaan|tugas)(?: berkas| file)?(?: termux)?"
        private const val PREFIX = "(?i)(?:tolong |coba |mohon )?"
        private const val PATH = "((?-i:~/asu-[a-zA-Z0-9_-]{1,48}[.]txt))"
        private const val COMPARE = "(?:bandingkan|cocokkan)"
        private val action = Regex("${PREFIX}(cek|periksa|pastikan|verifikasi|lanjutkan|teruskan|$COMPARE)(?: lagi| ulang)? $WORK $WHEN(.*)")
        private val pending = Regex("${PREFIX}(?:cek|periksa|lanjutkan|teruskan) $WORK(?: $WHEN)? (?:yang )?(?:belum (?:pasti|terverifikasi|selesai)|tertunda)")
        private val noReplay = Regex("(?i) (?:(?:tapi|tetapi|namun) )?(?:tanpa (?:menulis ulang|membuat ulang|mengulang)|jangan (?:tulis ulang|ulangi|ulang))(?: (?:langkah|bagian))?(?: yang (?:sudah|telah) (?:berhasil|selesai))?$")
        private val condition = Regex("(?i)(?:kalau|jika|bila) (?:hasilnya |berkasnya |isinya )?(?:sudah )?(?:benar|sesuai|cocok) (.+)")
        private val backupCheck = Regex("(?i)(?:lanjutkan |teruskan )?(?:periksa|cek|pemeriksaan|pengecekan) (?:berkas |file )?cadangan(?:nya)?")
        private val next = Regex("(?i)(?:lanjutkan|teruskan|lanjut) (?:ke )?(?:pemeriksaan|pengecekan|pekerjaan) (?:berikutnya|selanjutnya|yang tertunda)")
        private val compare = Regex("(?i)$COMPARE(?: hasilnya| berkasnya)? (?:dengan|dan) (?:cadangan|salinan|backup)(?: $PATH)?(?: (?:ralat|maksudku|koreksi) $PATH)?(?: di termux)?(?: (?:dan )?jelaskan (?:mana|yang mana) yang (?:cocok|sesuai|benar))?")
        private val fileContext = Regex("""(?i)\b(?:berkas(?:nya)?|file|cadangan|backup|salinan|menulis ulang|jangan ulangi)\b""")
        private val separators = Regex("""[,\s]+|[.]\s+""")

        fun parse(input: String): FileContinuation? {
            if (input.length > 400 || !fileContext.containsMatchIn(input)) return null
            val words = input.trim().trimEnd('.', '?', '!').replace(separators, " ").replace(noReplay, "")
            pending.matchEntire(words)?.let { return FileContinuation(Route.PENDING, it.groupValues[1].equals("kemarin", true)) }
            val (verb, time, rest) = action.matchEntire(words)?.destructured ?: return null
            val yesterday = time.equals("kemarin", true)
            val tail = rest.trim()
            fun comparison(s: String, conditional: Boolean): FileContinuation {
                val (original, corrected) = compare.matchEntire(s)?.destructured ?: return FileContinuation(Route.CLARIFY)
                return FileContinuation(if (conditional) Route.THEN_COMPARE else Route.COMPARE, yesterday,
                    corrected.ifEmpty { original }.ifEmpty { null })
            }
            return when (verb.lowercase()) {
                "bandingkan", "cocokkan" -> comparison("$verb $tail", false)
                "lanjutkan", "teruskan" -> if (tail.isEmpty()) FileContinuation(Route.PENDING, yesterday)
                    else FileContinuation(Route.CLARIFY)
                else -> {
                    if (tail.isEmpty()) return FileContinuation(Route.CHECK, yesterday)
                    val then = condition.matchEntire(tail)?.groupValues?.get(1) ?: return FileContinuation(Route.CLARIFY)
                    if (backupCheck.matches(then)) return FileContinuation(Route.THEN_COMPARE, yesterday)
                    if (next.matches(then)) FileContinuation(Route.NEXT, yesterday) else comparison(then, true)
                }
            }
        }
    }

    // Input is the active session's bounded newest-first index. Do not substitute an older
    // record for the latest when a provider changes or a newer operation supersedes a target.
    suspend fun inspect(records: List<JSONObject>, provider: String,
                        observe: suspend (String, String) -> String?, fresh: () -> Boolean): String {
        if (route == Route.CLARIFY) return "Ditahan. Sebutkan satu pemeriksaan berkas atau jalur cadangan Termux."
        val zone = ZoneId.systemDefault()
        val date = LocalDate.now(zone).minusDays(1)
        val scoped = records.distinctBy { it.getString("path") }.filter {
            !yesterday || Instant.ofEpochMilli(it.getLong("time")).atZone(zone).toLocalDate() == date
        }
        val pending = scoped.filter { it.getString("status") == "belum terverifikasi" }
        val unknown = "Hasil belum pasti. Periksa akses, sesi dan perubahan berkas."
        val note = "Hanya kondisi saat ini. Asal perubahan tidak disimpulkan. Tidak ada penulisan ulang."
        var step = 0
        suspend fun stable(paths: List<String>): List<String>? {
            val first = mutableListOf<String>()
            repeat(2) { pass ->
                for ((index, path) in paths.withIndex()) {
                    if (!fresh()) return null
                    val value = observe(path, "resume-${++step}") ?: return null
                    if (pass == 0) first.add(value) else if (value != first[index]) return null
                }
            }
            return first.takeIf { fresh() }
        }
        suspend fun check(row: JSONObject): Boolean? {
            if (row.getString("provider") != provider) return null
            val paths = listOf(row.getString("path"), row.getString("source")).filter { it.isNotEmpty() }
            return stable(paths)?.all { it == row.getString("expected") }
        }
        fun describe(row: JSONObject, result: Boolean?) = row.getString("path") + " · " + when (result) {
            true -> "kondisi sesuai pada dua pemeriksaan"
            false -> "kondisi berbeda dari tujuan"
            null -> unknown
        }
        if (route == Route.PENDING) {
            if (pending.isEmpty()) return "Tidak ada pekerjaan berkas yang belum terverifikasi dalam catatan sesi yang tersedia."
            val reports = mutableListOf<String>()
            for (row in pending.take(3)) {
                if (!fresh()) return unknown
                reports.add(describe(row, check(row)))
            }
            if (pending.size > 3) reports.add("Masih ada ${pending.size - 3} pekerjaan yang belum diperiksa.")
            return if (fresh()) reports.joinToString("\n", postfix = "\n$note") else unknown
        }
        val row = scoped.firstOrNull() ?: return "Tidak ada bukti berkas Termux untuk waktu tersebut dalam sesi ini."
        if (row.getString("provider") != provider) return unknown
        val path = row.getString("path")
        val expected = row.getString("expected")
        if (route != Route.COMPARE) {
            val result = check(row)
            if (!fresh()) return unknown
            val report = describe(row, result)
            if (result != true || route == Route.CHECK) return "$report\n$note"
            if (route == Route.NEXT) {
                val candidates = pending.filter { it !== row }
                val next = candidates.singleOrNull()
                val follow = when {
                    next != null -> describe(next, check(next))
                    candidates.isEmpty() -> "Tidak ada pemeriksaan tertunda lainnya."
                    else -> "Ada ${candidates.size} pekerjaan tertunda. Pilih satu dari riwayat hasil berkas Termux."
                }
                return if (fresh()) "$report.\n$follow\n$note" else unknown
            }
        }
        if (expected == FileGoal.ABSENT) return "Tujuan sebelumnya adalah penghapusan. Tidak ada isi acuan untuk pembandingan."
        val other = backup ?: scoped
            .filter { it.getString("provider") == provider && it.getString("kind") == "COPY" }
            .mapNotNull {
                when (path) {
                    it.getString("path") -> it.getString("source")
                    it.getString("source") -> it.getString("path")
                    else -> null
                }
            }.distinct().singleOrNull()
        if (other == null || other == path) return "Sebutkan satu jalur cadangan berbeda untuk $path."
        val values = stable(listOf(path, other)) ?: return unknown
        if (route == Route.THEN_COMPARE && values.first() != expected) return unknown
        fun verdict(value: String) = when (value) {
            expected -> "sesuai"
            FileGoal.ABSENT -> "tidak ditemukan"
            else -> "berbeda"
        }
        return "Dua pemeriksaan terhadap SHA-256 tujuan terakhir.\n$path · ${verdict(values[0])}\n$other · ${verdict(values[1])}\n$note"
    }
}
