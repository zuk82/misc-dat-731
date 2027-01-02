package com.example.asu.llm

import org.junit.Test

class ProjectionR21Test {
    @Test fun privateCalculationAndPublicQuery() {
        for (prefix in listOf("berapa hasil 38412 + 6", "hitung 38412 + 6", "jumlahkan 38412 dan 6")) {
            val text = "$prefix dan cari di web peta bakau"
            val frame = requireNotNull(ConversationClauses.parse(GoalFrame.parse(text)))
            check(!frame.planOnly && frame.tasks.map { it.op } == listOf(GoalFrame.Op.CALC, GoalFrame.Op.WEB))
            val web = requireNotNull(com.example.asu.chat.ClauseSearch.project(frame,frame.graph.last()))
            val again = requireNotNull(com.example.asu.chat.ClauseSearch.project(frame,frame.graph.last()))
            check(web.turn === frame.turn && again.turn === frame.turn)
            frame.turn.attempts.begin("gemini")
            check(runCatching { again.turn.attempts.begin("gemini") }.exceptionOrNull() is LlmException)
            web.turn.attempts.partial()
            check(runCatching { again.turn.attempts.begin("groq") }.exceptionOrNull() is LlmException)
            check(GoalFrame.parse(text).turn !== frame.turn)
            check(web.objective == "Cari peta bakau" && !web.payload.history && !web.payload.memory)
            check(!OnlineProjection.publicTurn(text))
        }
    }
    @Test fun limits() {
        listOf("berapa hasil 75 + 12","jumlahkan dua puluh dan lima","hitung dua puluh tambah tiga",
            "Simpan lokal Sawo314","Buat draf lokal “Flora928”","Jelaskan ‘hitung 25 + 14’",
            "hitung 4 + ?","Ini privat, jangan kirim ke luar").forEach { check(!OnlineProjection.publicTurn(it)) { it } }
        listOf("Jelaskan ponsel Pixel 9 tahun 2024","cari di web kaktus 2025","Ceritakan tentang pelangi")
            .forEach { check(OnlineProjection.publicTurn(it)) { it } }
    }
    @Test fun literalAndWritten() {
        for ((q,result) in listOf("berapa hasil 75 + 12" to "75 + 12", "jumlahkan dua puluh dan lima" to "20 + 5",
            "Tolong hitungkan 832741 dikurangi 16 dong" to "832741 kurang 16")) {
            val frame = requireNotNull(ConversationClauses.parse(GoalFrame.parse(q)))
            check(frame.tasks.single().value == result && !frame.planOnly)
        }
    }
    @Test fun independentAndDependent() {
        val f = requireNotNull(ConversationClauses.parse(GoalFrame.parse("cari di web kaktus lalu hitung 51 kurang 6")))
        check(f.graph.last().orderOnly)
        val dependent = requireNotNull(ConversationClauses.parse(GoalFrame.parse("hitung 25 tambah 4 lalu cari hasilnya di web")))
        check(dependent.tasks.last().missing.isNotEmpty())
        val unit = requireNotNull(ConversationClauses.parse(
            GoalFrame.parse("hitung 42 kurang 5 rupiah dan cari di web panduan")))
        check(unit.tasks.first().value == "42 kurang 5" && unit.tasks.first().qualifier == "rupiah")
        check(com.example.asu.chat.ClauseSearch.project(unit,unit.graph.last())?.objective == "Cari panduan")
        for (topic in listOf("migrasi kupu-kupu","sandi 83951","panduan v1.2")) {
            val guarded = requireNotNull(ConversationClauses.parse(
                GoalFrame.parse("hitung 43 kurang 6 dan cari di web $topic")))
            check(!guarded.planOnly && guarded.tasks.first().value == "43 kurang 6")
            check(com.example.asu.chat.ClauseSearch.project(guarded,guarded.graph.last()) == null)
        }
        check(ConversationClauses.parse(GoalFrame.parse(
            "hitung 43 kurang 6 dan cari di web kaktus jika diizinkan"))?.planOnly == true)
    }
}
