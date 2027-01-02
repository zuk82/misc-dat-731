package com.example.asu.specialist

import com.example.asu.prefs.ChatHistoryScope
import org.junit.Assert.*
import org.junit.Test

class DraftConversationTest {
    private var clock = 0L
    private val chat = DraftConversation { clock }
    private val scope = ChatHistoryScope("p", "session", 1)
    private fun say(message: String) = requireNotNull(chat.interpret(message, scope)) { message }
        .also { chat.finish(scope, it, DraftConversation.Result(it.outcome, it.reply)) }

    @Test fun reviseAndCompare() {
        val first = say("Waktuku satu jam. Ada rapat wajib 20 menit, laporan penting 40 menit, sama email 20 menit. Bantu susun prioritas.")
        assertEquals("/agenda 60; !rapat|20|3; laporan|40|5; email|20|3", first.commands.single())
        assertTrue(say("Kalau waktuku tinggal 45 menit gimana?").commands.single().startsWith("/agenda 45;"))
        assertTrue(say("Emailnya wajib juga, laporan bisa nanti.").commands.single().endsWith("laporan|40|1; !email|20|3"))
        assertTrue(say("Tambah jogging 15 menit").commands.single().contains("jogging"))
        assertFalse(say("Hapus jogging").commands.single().contains("jogging"))
        assertTrue(say("Ubah rapat jadi 10 menit").commands.single().contains("!rapat|10"))
        assertEquals(2, say("Bandingkan alternatif").commands.size)
        val rank = say("Jangan buat jadwal, aku cuma mau tahu mana yang paling penting.")
        assertTrue(rank.commands.isEmpty())
        assertTrue(rank.reply.indexOf("email") < rank.reply.indexOf("laporan"))
        assertTrue(say("Batalkan yang tadi").reply.contains("dibatalkan"))
        assertNull(chat.interpret("waktuku tinggal 15 menit", scope))
    }

    @Test fun clarificationPrivacyAndExpiry() {
        assertTrue(say("Bantu susun waktunya").reply.contains("tugas"))
        assertTrue(say("Tambah membaca 25 menit").reply.contains("tersedia"))
        assertTrue(say("setengah jam").commands.single().startsWith("/agenda 30"))
        assertNull(chat.interpret("Apa ibu kota Peru?", scope))
        assertNull(chat.interpret("lihat agenda", scope.copy(sessionId = "other")))
        assertNull(chat.interpret("lihat agenda", scope.copy(profileId = "another")))
        assertTrue(say("Membaca wajib tapi bisa nanti").reply.contains("Apakah"))
        assertTrue(say("kembali ke agenda").commands.single().contains("membaca"))
        clock += 900001
        assertNull(chat.interpret("lihat agenda", scope))
    }

    @Test fun missingDurationAndUnrelatedTurn() {
        say("Tolong atur jadwal. Waktu 60 menit, menulis wajib.")
        assertTrue(say("15 menit").commands.single().contains("!menulis|15|3"))
        assertNull(chat.interpret("Kenapa langit biru?", scope))
        assertNull(chat.interpret("Hapus foto terbaru", scope))
        assertTrue(say("Kenapa dipilih?").reply.contains("kombinasi"))
        assertTrue(say("Tolong jangan tambah renang 5 menit").commands.isEmpty())
        assertFalse(say("lihat agenda").commands.single().contains("renang"))
    }

    @Test fun textAndPreviewAreAdvisory() {
        assertTrue(say("Cek tulisan ini supaya lebih sopan").commands.isEmpty())
        val review = say("Perbaiki kalimat ini supaya tegas: Kirim laporan hari ini!")
        assertTrue(review.reply.contains("Mohon kirim laporan hari ini."))
        assertEquals("/cek-teks Kirim laporan hari ini!", review.commands.single())
        assertTrue(say("Jangan jalankan apa pun dulu").commands.isEmpty())
        assertNull(chat.interpret("Buka kalender", scope))
    }
}
