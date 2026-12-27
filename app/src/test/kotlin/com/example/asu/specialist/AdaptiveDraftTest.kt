package com.example.asu.specialist

import com.example.asu.core.SpecialistAnswer
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.specialist.DraftConversation.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdaptiveDraftTest {
    private var clock = 0L
    private val chat = DraftConversation { clock }
    private val scope = ChatHistoryScope("p", "s", 1)
    private fun prepare(text: String) = requireNotNull(chat.interpret(text, scope)) { text }
    private fun accept(turn: DraftConversation.Turn) = runBlocking {
        chat.finish(scope, turn, chat.evaluate(turn) { Agenda.evaluate(it) { error("unexpected solver") } })
    }
    private fun say(text: String) = accept(prepare(text))
    private fun seed() = say("Susun agenda. Waktu satu jam, laporan wajib 30 menit, surel 5 menit, baca 15 menit.")

    @Test fun shortestIsStillVisibleAndRestorationDoesNotInvokeAnyTool() {
        val original = seed()
        val moved = say("Geser kegiatan tersingkat ke besok, sisanya pertahankan.")
        assertEquals(Outcome.UPDATED, moved.outcome)
        assertTrue(moved.text, moved.text.contains("Besok • belum dijadwalkan: surel (5 menit)"))
        assertTrue(moved.text, moved.text.contains("menit 35–menit 50  baca"))
        assertEquals(setOf("laporan", "baca"), prepare("lihat agenda").next?.tasks?.map { it.label }?.toSet())
        assertTrue(say("lihat agenda").text.contains("surel"))
        val undo = prepare("Aku berubah pikiran. Pakai lagi jadwal yang sebelumnya.")
        assertTrue(undo.commands.isEmpty())
        assertTrue(accept(undo).text.endsWith(original.text))
        assertTrue(prepare("lihat agenda").next!!.tomorrow.isEmpty())
    }

    @Test fun scopedStopCannotCancelEntireDraft() {
        seed()
        val result = say("Yang tadi jangan semuanya dibatalkan. Hentikan langkah kedua saja.")
        assertFalse(result.text, result.text.contains("surel"))
        assertTrue(result.text.contains("laporan") && result.text.contains("baca"))
        assertEquals(Outcome.CLARIFY, say("Jangan hentikan langkah pertama").outcome)
        assertEquals(Outcome.CLARIFY, say("Hapus tugas pertama dan tugas kedua").outcome)
        assertTrue(say("Gunakan rencana sebelumnya").text.contains("surel"))
    }

    @Test fun tieMandatoryNegationAndScopeNeverLeakOrSilentlyMoveTasks() {
        seed()
        say("Tambah minum 5 menit")
        for (text in listOf("Pindahkan yang paling ringan ke besok", "Tunda laporan ke besok",
            "Jangan geser baca ke besok", "Tunda baca atau surel hingga besok")) {
            assertEquals(text, Outcome.CLARIFY, say(text).outcome)
        }
        assertTrue(prepare("lihat agenda").next!!.tomorrow.isEmpty())
        val foreign = chat.interpret("Pulihkan draf sebelumnya", scope.copy(profileId = "x"))!!
        assertNull(foreign.next)
        assertFalse(foreign.reply.contains("surel"))
        say("Batalkan agenda")
        assertNull(prepare("Pulihkan draf sebelumnya").next)
    }

    @Test fun activeDraftAndUndoCannotExpireDuringEvaluationAndThenReappear() {
        seed()
        clock = 890_000
        say("Tambah minum 5 menit")
        val undo = prepare("Gunakan agenda sebelumnya")
        clock = 900_001
        assertEquals(Outcome.STALE, accept(undo).outcome)
        assertNull(prepare("Gunakan agenda sebelumnya").next)
        val edit = prepare("Hapus minum")
        clock = 1_790_001
        assertEquals(Outcome.STALE, accept(edit).outcome)
        assertNull(chat.interpret("lihat agenda", scope))
    }

    @Test fun invalidSecondComparisonCannotOverwritePreviousUndo() {
        seed()
        say("Hapus baca")
        val turn = prepare("Bandingkan alternatif")
        val partial = runBlocking {
            chat.evaluate(turn) { SpecialistAnswer("jawaban", "jumlah" !in it) }
        }
        assertEquals(Outcome.INVALID, chat.finish(scope, turn, partial).outcome)
        assertFalse(say("lihat agenda").text.contains("baca"))
        assertTrue(say("Kembali ke agenda sebelumnya").text.contains("baca"))
    }

    @Test fun exceptionUsesPriorOrderAndIsReversible() {
        seed()
        say("Hapus tugas pertama")
        val restored = prepare("Gunakan rencana sebelumnya, kecuali tugas kedua.")
        assertEquals(listOf("laporan", "baca"), restored.next!!.tasks.map { it.label })
        accept(restored)
        assertEquals(listOf("surel", "baca"), prepare("Pulihkan agenda sebelumnya").next!!.tasks.map { it.label })
    }

    @Test fun conditionalDeferralUsesSolverAndDoesNotRepeat() {
        say("Susun agenda. Waktu 35 menit, laporan wajib 30 menit, surel 5 menit, baca 15 menit.")
        val input = "Kalau waktunya kurang, pindahkan pekerjaan yang bisa ditunda ke besok."
        val turn = prepare(input)
        assertEquals(listOf("baca"), turn.next!!.tomorrow.map { it.label })
        assertEquals(Outcome.UPDATED, accept(turn).outcome)
        assertEquals(Outcome.READ_ONLY, say(input).outcome)
        assertEquals(Outcome.CLARIFY, chat.interpret(input, ChatHistoryScope("p", "other", 2))!!.outcome)
    }

    @Test fun restoreExceptionAndDeferralCommitTogether() {
        seed()
        say("Tambah minum 5 menit")
        val result = say("Kembalikan rencana sebelumnya, kecuali pekerjaan kedua, lalu pindahkan yang bisa ditunda ke besok.")
        assertEquals(result.text, Outcome.UPDATED, result.outcome)
        val state = prepare("lihat agenda").next!!
        assertEquals(listOf("laporan"), state.tasks.map { it.label })
        assertEquals(listOf("baca"), state.tomorrow.map { it.label })
        assertTrue("minum" in say("Gunakan agenda sebelumnya").text)
    }

    @Test fun previewCannotRefreshOrCrossScope() {
        seed()
        val first = chat.preview(scope, 30)
        assertTrue(first.commands.single().startsWith("/agenda 30;"))
        assertTrue(chat.preview(scope.copy(sessionId = "another"), 30).commands.isEmpty())
        assertTrue(prepare("lihat agenda").next!!.budget == 60)
        clock = 900001
        assertFalse(chat.fresh(first))
        assertTrue(chat.preview(scope, 30).commands.isEmpty())
    }

    @Test fun shrinkingBudgetPreservesMandatoryAndLeavesDateUnspecified() {
        seed()
        val result = say("Kalau waktunya tinggal empat puluh lima menit, pertahankan yang wajib, pindahkan sisanya dan jangan ubah tugas yang sudah selesai.")
        assertEquals(Outcome.UPDATED, result.outcome)
        val draft = requireNotNull(prepare("lihat agenda").next)
        assertEquals(45, draft.budget)
        assertEquals(listOf("laporan"), draft.tasks.map { it.label })
        assertEquals(listOf("surel", "baca"), draft.deferred.map { it.label })
        assertTrue(draft.tomorrow.isEmpty())
        assertEquals(3, prepare("Gunakan agenda sebelumnya").next!!.tasks.size)
    }

    @Test fun impossibleBudgetOrExclusionNeverReplacesTheDraft() {
        seed()
        assertEquals(Outcome.CLARIFY, say("Sisa waktu 10 menit, sisakan yang wajib dan tunda yang lain").outcome)
        assertEquals(Outcome.CLARIFY, say("Tinggal 50 menit, jaga yang wajib, jangan tunda sisanya").outcome)
        assertEquals(3, prepare("lihat agenda").next!!.tasks.size)
    }
}
