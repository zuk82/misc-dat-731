package com.example.asu.specialist

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalReviewTest {
    private val review = LocalTextReview()
    @Test fun legacyUnaffected() = runBlocking { assertNull(review.respond("buka aplikasi")) }
    @Test fun usage() = runBlocking { assertTrue(review.respond("/cek-teks")!!.startsWith("Gunakan")) }
    @Test fun boundary() = runBlocking { assertTrue(review.respond("/cek-teks " + "x".repeat(16384))!!.startsWith("1 kata")) }
    @Test fun oversize() = runBlocking { assertTrue(review.respond("/cek-teks " + "x".repeat(16385))!!.contains("batas")) }
    @Test fun whitespace() = runBlocking {
        assertEquals("3 kata dan 2 baris berisi teks.", review.respond("/CEK-TEKS a b\n\nc"))
    }
    @Test fun dataNotInstruction() = runBlocking {
        assertEquals("2 kata dan 1 baris berisi teks.", review.respond("/cek-teks runTermux example"))
    }
}
