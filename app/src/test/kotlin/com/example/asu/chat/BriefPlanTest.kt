package com.example.asu.chat

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class BriefPlanTest {
    @Test fun localRoutingCorpus() {
        val cases = javaClass.getResourceAsStream("/brief-id.tsv")!!.bufferedReader().readLines()
            .map { it.split('\t') }
        fun route(text: String, enhanced: Boolean): Pair<String, String> {
            if (enhanced) BriefPlan.parse(text)?.let {
                return it.topics.joinToString("+") to (it.minutes?.toString() ?: "-")
            }
            return when (LocalAdvice.parse(text)) {
                is LocalAdvice.Battery -> "BATTERY"
                LocalAdvice.TermuxStatus -> "SHELL"
                else -> "NONE"
            } to "-"
        }
        for ((want, span, input) in cases) {
            val before = route(input, false)
            val after = route(input, true)
            println("CASE\t$input\t$want\t$span\t${before.first}\t${after.first}\t${after.second}")
            assertEquals(input, want to span, after)
        }
        var sink = 0
        for (round in 0..6) for (enhanced in listOf(round % 2 == 0, round % 2 != 0)) {
            val start = System.nanoTime()
            repeat(40) { cases.forEach { sink += route(it.last(), enhanced).first.length } }
            println("NANOS\t$round\t$enhanced\t" + (System.nanoTime() - start) / (40 * cases.size))
        }
        assertTrue(sink > 0)
    }
    @Test fun partialAndCancellation() = runBlocking {
        val plan = requireNotNull(BriefPlan.parse("cek baterai dan tugas aktif"))
        val barrier = CompletableDeferred<Unit>()
        val result = plan.compose(500) {
            if (it == BriefPlan.Topic.WORK) { barrier.complete(Unit); error("offline") }
            barrier.await()
            "70%"
        }
        assertTrue(result.contains("70%") && result.contains("belum dapat"))
        assertTrue(plan.compose(80) { delay(5000); "late" }.contains("batas waktu"))
        val job = launch { plan.compose { awaitCancellation() } }
        yield()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
    @Test fun destinationMustBeExplicitAndSingle() {
        assertEquals("dev.local.app", LaunchPlan.parse("Coba bukakan aplikasi dev.local.app")?.pkg)
        assertEquals("https://local.invalid/ABC", LaunchPlan.parse("Buka https://local.invalid/ABC via dev.local.app")?.target)
        for (bad in listOf("Jangan buka aplikasi dev.local.app", "Buka aplikasi dev.local.app lalu bayar",
            "Buka https://local.invalid/ via dev.local.app dan kirim", "Buka file:///tmp/x via dev.local.app"))
            assertNull(LaunchPlan.parse(bad))
    }
}
