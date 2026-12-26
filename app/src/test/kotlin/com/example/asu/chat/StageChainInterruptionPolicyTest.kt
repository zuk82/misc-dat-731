package com.example.asu.chat

import com.example.asu.policy.IntentContextMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageChainInterruptionPolicyTest {
    private val goal = "Bangun backend aplikasi di VPS menggunakan nginx dan PostgreSQL"

    @Test
    fun continuationAndVerificationDoNotInterruptTheChain() {
        assertFalse(StageChainInterruptionPolicy.supersedes("Lanjutkan dan cek hasil build", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Tolong periksa log dan pastikan deployment berhasil", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Jalankan test lagi setelah perbaikan", goal))
    }

    @Test
    fun additionalConstraintsDoNotInterruptTheChain() {
        assertFalse(StageChainInterruptionPolicy.supersedes("Gunakan Ubuntu 24.04 dan jangan root", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Pakai konfigurasi yang lebih aman", goal))
    }

    @Test
    fun clearlyDifferentRequestsInterruptTheChain() {
        val hotelRequest = "Tolong cari hotel murah di Bandung"
        val requestTokens = StageChainInterruptionPolicy.contentTokens(hotelRequest)
        val goalTokens = StageChainInterruptionPolicy.contentTokens(goal)
        assertEquals(setOf("cari", "hotel", "murah", "bandung"), requestTokens)
        assertFalse(requestTokens.any { it in goalTokens })
        assertTrue(StageChainInterruptionPolicy.hasPositiveNewRequestVerb(hotelRequest))
        assertFalse(IntentContextMatcher.hasPositiveKeyword(hotelRequest, "hentikan|berhenti|stop|cancel|batalkan|pause"))
        assertFalse(IntentContextMatcher.hasPositiveKeyword(hotelRequest, "ganti topik|topik lain|hal lain|tugas baru|permintaan baru|alih ke tugas|lupakan tugas tadi|abaikan tugas sebelumnya|switch topics?|new task|different task|forget the previous task"))
        assertFalse(IntentContextMatcher.hasPositiveKeyword(hotelRequest, "lanjut|lanjutkan|terus|teruskan|continue|proceed|next|cek|periksa|pastikan|verifikasi|hasil|output|log|status|progress|progres|checkpoint|tahap|stage|perbaiki|perbaikan|betulkan|fix|revisi|update|ubah|ganti|pakai|gunakan|tambahkan|kurangi|optimasi|cepatkan|jelaskan|uraikan|detail|ringkas|tunjukkan|lihat|buktikan|uji|tes|test|build|deploy"))
        assertTrue(StageChainInterruptionPolicy.supersedes(hotelRequest, goal))
        assertTrue(StageChainInterruptionPolicy.supersedes("Buatkan logo kucing bergaya minimalis", goal))
        assertTrue(StageChainInterruptionPolicy.supersedes("Jangan lupa carikan hotel murah di Bandung", goal))
        assertTrue(StageChainInterruptionPolicy.supersedes("Deploy website portfolio untuk klien baru", goal))
    }

    @Test
    fun negatedNewRequestVerbDoesNotInterruptTheChain() {
        assertFalse(StageChainInterruptionPolicy.supersedes("Jangan cari hotel murah di Bandung", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Do not create a second website", goal))
    }

    @Test
    fun explicitTopicSwitchAndStopAreRecognized() {
        assertTrue(StageChainInterruptionPolicy.supersedes("Ganti topik, jelaskan cuaca Jakarta", goal))
        assertTrue(StageChainInterruptionPolicy.supersedes("Hentikan rantai tugas yang berjalan", goal))
    }

    @Test
    fun negatedStopOrSwitchDoesNotInterrupt() {
        assertFalse(StageChainInterruptionPolicy.supersedes("Jangan hentikan proses build ini", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Jangan ganti topik dulu, lanjutkan", goal))
    }

    @Test
    fun ambiguousShortMessagesKeepTheChain() {
        assertFalse(StageChainInterruptionPolicy.supersedes("Oke brow", goal))
        assertFalse(StageChainInterruptionPolicy.supersedes("Coba yang lain", goal))
    }
}
