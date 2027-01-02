package com.example.asu.llm

import org.junit.Test

class TurnModalityTest {
    @Test fun previewIsLocalAndSpecific() {
        for (request in listOf("Tampilkan pratinjau: cari di web peta bakau",
            "Pratinjau saja: cari di web peta bakau", "Simulasi saja: cari di web peta bakau",
            "cari di web kaktus, simulasikan saja", "Cari di web untuk pratinjau saja kaktus",
            "Tolong pratinju dulu, cari di web kaktus", "cari di web kaktus untuk pratinjau saja")) {
            val answer = requireNotNull(TurnModality.localReply(request))
            check(answer.contains("web") && answer.contains("izin") && answer.contains("Belum dijalankan"))
            check(answer.contains("kaktus") || answer.contains("bakau"))
        }
        val plan = requireNotNull(TurnModality.localReply("Buat rencana untuk hitung 26 tambah 45 lalu catat hasilnya"))
        check("hitung" in plan && "catat" in plan)
        check("draf" in requireNotNull(TurnModality.localReply("Simulasikan pilihan draf “contoh”")))
    }
    @Test fun positiveAndQuotedControls() {
        for (text in listOf("hitung 26 tambah 45 lalu catat hasilnya", "cari di web kaktus",
            "Apa itu simulasi?", "Jelaskan pratinjau cetak", "apa arti “simulasi”")) {
            check(TurnModality.localReply(text) == null) { text }
        }
        check(TurnModality.localReply("jangan cari di web kaktus") != null)
        check(TurnModality.localReply("Jelaskan kalimat “cari di web kaktus”") != null)
    }
}
