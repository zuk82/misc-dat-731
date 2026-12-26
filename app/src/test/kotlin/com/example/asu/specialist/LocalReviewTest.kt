package com.example.asu.specialist

import android.content.Context
import com.example.asu.executor.ActionExecutor
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocalReviewTest {
    private lateinit var context: Context
    private lateinit var review: LocalTextReview

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        review = LocalTextReview(context, ActionExecutor.default, "local-review-test") { null }
    }

    @After fun tearDown() {
        review.close()
    }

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
