package com.example.asu.specialist

import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.RequestedAction
import com.example.asu.specialist.DraftConversation.Draft
import com.example.asu.specialist.DraftConversation.Task
import com.example.asu.specialist.DraftConversation.Turn
import com.example.asu.specialist.DraftConversation.Outcome

/** Read-only decomposition. No returned text is ever treated as a tool mandate. */
internal object DraftReasoning {
    private val sequences = Regex("""(?i)\s+(?:lalu|kemudian|setelah itu|terus)\s+""")
    private val reviewOnly = Regex("""(?i)\b(?:(?:belum|tidak|nggak|gak|jangan)(?: mau)? (?:jalan|eksekusi|laku|kirim)|(?:lihat|tampilkan|jelaskan|buat) (?:dulu )?(?:rencana|langkah|risiko)|rencana saja|tanpa eksekusi)""")
    fun preview(text: String): String? {
        if (!reviewOnly.containsMatchIn(text)) return null
        val line = text.lowercase()
        if (Regex("""\b(?:arsip|salin|cadangkan)\b""").containsMatchIn(line) &&
            Regex("""\b(?:sha256|hash|checksum)\b""").containsMatchIn(line) && "hapus" in line)
            return "Pratinjau saja. Salin sumber ke tujuan baru tanpa menimpa. Bandingkan SHA-256 sumber dan salinan, periksa ulang keduanya. Jika berbeda atau belum pasti, berhenti. Hapus sumber hanya setelah bukti cocok dan ada izin penghapusan terpisah."
        val sequence = Regex("""(?i)(?:buat|bikin|susun) rencana (?:saja|tanpa eksekusi) (?:untuk )?buka ([\p{L} ]+?) (?:lalu|kemudian) (?:buka )?([\p{L} ]+?) (?:jika|kalau) (?:yang pertama|\1) berhasil[.!]?""").matchEntire(text)
        if (sequence != null) {
            val (first,second) = sequence.destructured
            return "Pratinjau saja. Buka $first, periksa apakah aplikasi itu benar-benar terlihat di depan. Hanya jika berhasil, buka $second dan verifikasi layarnya. Hentikan jika hasil belum pasti."
        }
        val steps = text.split(sequences, 8).map { it.substringAfter(':').trim() }.filter { it.isNotBlank() }
        val lines = steps.mapNotNull { clause ->
            val intent = RequestIntentClassifier.classify(clause)
            if (!intent.requiresExecutablePlan) return@mapNotNull null
            val check = when (intent.requestedAction) {
                RequestedAction.SEND_MESSAGE -> "Periksa penerima dan isi. Pesan yang terkirim mungkin tidak bisa ditarik."
                RequestedAction.OPEN_APP -> "Pastikan aplikasi tujuan benar dan layar tidak terkunci."
                RequestedAction.SEARCH -> "Kueri dapat terlihat oleh penyedia pencarian."
                RequestedAction.CAPTURE_PHOTO -> "Periksa izin kamera dan privasi orang di sekitar."
                RequestedAction.PLAY_MEDIA -> "Periksa pemutar dan volume."
                else -> "Pastikan izin dan tentukan hasil yang harus terlihat."
            }
            clause.take(180) + "\n   " + check
        }
        return if (lines.isEmpty()) "Belum ada tindakan. Sebutkan tujuan yang ingin ditinjau agar aku bisa menjelaskan langkah dan risikonya."
        else "Pratinjau saja. Belum ada tindakan.\n" + lines.mapIndexed { i, line -> "" + (i+1) + ". " + line }.joinToString("\n")
    }

    private val directive = Regex("""(?i)^(?:tolong |mohon |harap )?(?:kirim\w*|berikan|lengkapi|tinjau|tanggapi|konfirmasi\w*|periksa|selesaikan|lampirkan|baca|cek|hubungi|jangan|pastikan|bayar|kembalikan)\b""")
    private val salutation = Regex("""(?i)^(?:hai|halo|hei)\s*[,!]\s*""")
    private val politeness = Regex("""(?i)^(?:tolong|mohon|harap)\s+""")
    private val protected = Regex("""(?i)\b(?:jika|kalau|apabila|mungkin|bisa jadi|belum tentu|sanggup|janji)\b""")
    fun edit(instruction: String, body: String): String {
        val polite = "sopan" in instruction || "formal" in instruction
        val firm = "tegas" in instruction
        val sentences = body.split(Regex("""(?<=[.!?])\s+"""))
        val edited = sentences.map { original ->
            val sentence = original.replace(salutation, "")
            when {
                protected.containsMatchIn(original) || original.contains('"') || original.endsWith("?") -> original
                directive.containsMatchIn(sentence) && (polite || firm) -> {
                    val prefix = if (polite || !firm || "perbaiki" in instruction) "Mohon " else "Harap "
                    val core = sentence.replace(politeness, "").trimEnd('!', '.')
                    prefix + core.replaceFirstChar { it.lowercase() } + "."
                }
                else -> original
            }
        }.joinToString(" ")
        val closing = if (polite && edited != body && !edited.contains("terima kasih", true)) " Terima kasih." else ""
        val note = if (edited == body) "Isi dipertahankan. Periksa kembali nada dan konteks sebelum mengirim."
            else "Usulan penyuntingan lokal. Periksa kembali penerima, angka dan tenggat."
        return note + "\n" + edited + closing + "\n"
    }

    /** Keep the selected task in the local draft, outside today's optimization budget. */
    fun defer(draft: Draft, text: String): Draft? {
        if (draft.day == "besok" || draft.tasks.isEmpty() || draft.tasks.any { it.minutes == null }) return null
        if (Regex("""\b(jangan|tidak|bukan|tanpa|atau|semua|kecuali|batal\w*|hapus|lusa)\b""").containsMatchIn(text)) return null
        val named = draft.tasks.filter {
            Regex("""\b""" + Regex.escape(it.label) + """(?:nya)?\b""").containsMatchIn(text)
        }
        val shortest = Regex("""\b(?:paling (?:ringan|singkat|pendek|cepat)|tersingkat|teringan)\b""").containsMatchIn(text)
        val chosen = when {
            shortest && named.isEmpty() -> {
                val min = draft.tasks.minOf { requireNotNull(it.minutes) }
                draft.tasks.singleOrNull { it.minutes == min }
            }
            !shortest -> named.singleOrNull()
            else -> null
        } ?: return null
        if (chosen.required || chosen.fixed != null) return null
        val preserve = Regex("""\b(?:pertahankan|tetap|seperti semula)\b""").containsMatchIn(text)
        val remaining = (draft.tasks - chosen).map { task ->
            if (preserve && task.label in draft.starts) task.copy(fixed = draft.starts[task.label]) else task
        }
        return draft.copy(tasks = remaining, tomorrow = draft.tomorrow + chosen, starts = emptyMap(), focus = null)
    }

    private fun clock(minutes: Int) = "%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
    data class Slot(val item: Task, val start: Int) {
        val end get() = start + requireNotNull(item.minutes)
    }
    /** Place fixed appointments first. Reject conflicts, never shorten a task silently. */
    fun timetable(draft: Draft): Turn {
        val budget = requireNotNull(draft.budget)
        val start = (draft.deadline ?: budget) - budget
        fun conflict(reason: String) = Turn(reason + " Periksa durasi atau ubah batas waktu.", outcome = Outcome.INVALID)
        if (start < 0) return conflict("Rentang waktu melewati tengah malam.")
        val placed = mutableListOf<Slot>()
        val waiting = mutableListOf<Task>()
        val order = draft.tasks.sortedWith(compareByDescending<Task> { it.fixed != null }
            .thenByDescending { it.required }.thenByDescending { it.weight })
        for (task in order) {
            val length = requireNotNull(task.minutes)
            var cursor = task.fixed ?: 0
            if (task.fixed == null) {
                for (prior in placed.sortedBy { it.start }) {
                    if (cursor + length <= prior.start) break
                    cursor = maxOf(cursor, prior.end)
                }
            }
            val slot = Slot(task, cursor)
            if (cursor < 0 || slot.end > budget || placed.any { slot.start < it.end && slot.end > it.start }) {
                if (task.required || task.fixed != null) return conflict("Waktu untuk " + task.label + " bertabrakan atau tidak cukup.")
                waiting += task
            } else placed += slot
        }
        fun stamp(n: Int) = if (draft.deadline == null) "menit " + n else clock(n + start)
        val slots = placed.sortedBy { it.start }
        val reply = buildString {
            appendLine("Draf " + draft.day + " • waktu tetap dahulu, lalu wajib dan prioritas.")
            if (draft.deadline != null) appendLine("Usulan mulai " + stamp(0) + " agar selesai paling lambat " + stamp(budget) + ".")
            slots.forEach { appendLine(stamp(it.start) + "–" + stamp(it.end) + "  " + it.item.label) }
            if (waiting.isNotEmpty()) appendLine("Ditunda: " + waiting.joinToString { it.label })
            append("Belum ada acara kalender yang dibuat.")
        }
        return Turn(reply, next = draft.copy(starts = slots.associate { it.item.label to it.start }))
    }
}
