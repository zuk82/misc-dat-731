package com.example.asu.awareness

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextReaderRevocationTest {
    @Test
    fun lateMemoryResultIsDiscardedWhenPermissionSetChangesDuringRead() {
        var allowed = setOf("provider")
        var epoch = 4L
        val engine = SituationEngine(emptyList())
        val reader = ContextReader(
            engine,
            MemoryReader { _, _ ->
                allowed = emptySet()
                epoch++
                listOf(Entry(Slot.STYLE, "ringkas", 10_000L, 20_000L))
            },
            allowed = { allowed },
            authorizationEpoch = { epoch }
        )

        val result = reader.forRequest("battery", setOf(Topic.BATTERY))
        assertTrue("No memory from the revoked permission may escape", result.memories.isEmpty())
        assertFalse("Revoked storage must not be reported as available", result.storageAvailable)
        assertTrue("All observations are invalidated with the authorization epoch",
            result.situation.known.isEmpty())
    }

    @Test
    fun revokeThenRegrantSameProviderStillInvalidatesLateMemoryResult() {
        val allowed = setOf("provider")
        var epoch = 10L
        val reader = ContextReader(
            SituationEngine(emptyList()),
            MemoryReader { _, _ ->
                epoch++ // revoke
                epoch++ // regrant the same provider: generation remains monotonic
                listOf(Entry(Slot.STYLE, "ringkas", 10_000L, 20_000L))
            },
            allowed = { allowed },
            authorizationEpoch = { epoch }
        )

        val result = reader.forRequest("battery", setOf(Topic.BATTERY))
        assertTrue(result.memories.isEmpty())
        assertFalse(result.storageAvailable)
    }
}
