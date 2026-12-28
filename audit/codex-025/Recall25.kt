package com.example.asu.memory

import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Paired JVM read-path probe with synthetic rows. Never print row values or user data. */
class Recall25 {
    @Test fun selection() = runBlocking {
        var owner = ChatHistoryScope("fixture","one",1L)
        val manager = ActiveMemoryManager(FakeFactDao(), currentHistoryScope={owner})
        manager.saveStructuredFact("kota","Surabaya")
        manager.saveStructuredFact("kota_lain","Jakarta")
        manager.savePreference("editor","Vim")
        suspend fun probe(id: String, query: String, expected: String) {
            val result = manager.retrieveRelevantContext(query)
            val mask = listOf("Surabaya","Jakarta","Vim").joinToString("") { if (it in result) "1" else "0" }
            println("RECALL25|$id|$expected|$mask")
        }
        probe("unrelated","jelaskan awan","000")
        probe("specific_key","kota","100")
        probe("specific_value","Surabaya","100")
        probe("preference","editor","001")
        check(manager.listMemorySummaries().size == 3)
        manager.duringContextRetrieval = { owner=owner.copy(sessionId="two") }
        probe("rotation","kota","000")
        manager.duringContextRetrieval = {}
        owner = owner.copy(profileId="other")
        probe("profile","kota","000")
    }
}
