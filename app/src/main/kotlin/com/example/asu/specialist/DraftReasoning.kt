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
