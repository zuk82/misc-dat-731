package com.example.asu.specialist

import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.specialist.DraftConversation.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SemanticDraftTest {
    private val chat = DraftConversation { 123L }
    private val owner = ChatHistoryScope("a", "b", 1)
    private fun say(text: String) = runBlocking {
        val turn = requireNotNull(chat.interpret(text, owner)) { text }
        chat.finish(owner, turn, chat.evaluate(turn) { command ->
            Agenda.evaluate(command) { error("Unexpected consultation") }
        })
    }

    @Test fun deadlineClarificationAndShift() {
        val question = say("Besok aku cuma punya waktu dua jam sebelum jam 12. Ada rapat 30 menit, laporan satu jam, dan beberapa email. Laporan harus selesai dulu.")
        assertEquals(Outcome.CLARIFY, question.outcome)
        assertTrue(question.text, question.text.contains("email"))
        val draft = say("15 menit")
        assertTrue(draft.text, draft.text.contains("10:00–11:00  laporan"))
        val shift = say("Rapatnya mundur setengah jam. Sesuaikan lagi.")
        assertTrue(shift.text, shift.text.contains("11:30–12:00  rapat"))
        assertTrue(shift.text.contains("11:00–11:15  beberapa email"))
        val ambiguity = say("Yang tadi jangan dihapus, cukup pindahkan setelah makan.")
        assertEquals(Outcome.CLARIFY, ambiguity.outcome)
        assertTrue(ambiguity.text.contains("rapat"))
        assertEquals(Outcome.INVALID, say("Rapat mundur 40 menit").outcome)
        assertTrue(say("lihat agenda").text.contains("11:30–12:00  rapat"))
    }

    @Test fun ordinalRemovesExactlyOneTask() {
        say("Atur jadwal. Waktu satu jam, membaca 10 menit, lari 20 menit dan menyapu 15 menit.")
        val edited = say("Batalkan tugas kedua saja, yang lain tetap lanjut.")
        assertTrue(edited.text, edited.text.contains("membaca") && edited.text.contains("menyapu"))
        assertFalse(edited.text.contains("lari"))
        assertEquals(Outcome.CLARIFY, say("hapus tugas ke-7").outcome)
        assertTrue(say("lihat agenda").text.contains("menyapu"))
    }

    @Test fun noActionFromRiskPreview() {
        val query = "Jelaskan langkah dan risiko: Buka Chrome lalu cari kereta ke Solo"
        val turn = requireNotNull(chat.interpret(query, owner))
        assertTrue(turn.reply, turn.reply.contains("1.") && turn.reply.contains("2."))
        assertTrue(turn.commands.isEmpty())
        assertNull(turn.next)
        assertTrue(say("Aku belum mau menjalankannya, jelaskan dulu risikonya.").text.contains("tindakan"))
    }

    @Test fun conservativeEditingPreservesConditionsAndAmounts() {
        val body = "Jika disetujui, saya akan bayar Rp 25.000 besok. Tolong kirim kuitansi sebelum 17:30!"
        val edited = DraftReasoning.edit("sopan dan tegas", body)
        assertTrue(edited, edited.contains("Jika disetujui, saya akan bayar Rp 25.000 besok."))
        assertTrue(edited.contains("Mohon kirim kuitansi sebelum 17:30."))
        assertFalse(edited.contains("Mohon jika"))
        val sentence = "Saya belum bisa menjanjikan hari Jumat."
        assertTrue(DraftReasoning.edit("sopan", sentence).endsWith(sentence + "\n"))
    }

    @Test fun unrelatedQuestionAndNegatedEditLeaveDraftIntact() {
        say("Tolong bagi waktu. Waktu 1 jam, rekaman 10 menit, revisi 15 menit.")
        assertNull(chat.interpret("Mengapa pohon berubah warna?", owner))
        assertTrue(say("Jangan hapus tugas kedua").text.contains("tetap ada"))
        assertTrue(say("lihat agenda").text.contains("revisi"))
        val comparison = say("Bandingkan dua pilihan tadi dan jelaskan mana yang masuk akal.")
        assertTrue(comparison.text.contains("total bobot"))
        assertTrue(comparison.text.contains("Jumlah tugas"))
    }
}
