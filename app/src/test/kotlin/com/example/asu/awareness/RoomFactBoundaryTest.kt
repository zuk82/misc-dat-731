package com.example.asu.awareness

import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class RoomFactBoundaryTest {
    @Test fun twoRoomHandlesPreserveFactAndMaximumConfidence() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val dbName = "stage-e-${System.nanoTime()}.db"
        val first = AppDatabase.create(app, dbName)
        val second = AppDatabase.create(app, dbName)
        try {
            // Same durable profile across handles: memory is profile-owned now.
            val scope = com.example.asu.prefs.ChatHistoryScope("profile-room-boundary", "session-1", 0L)
            val a = ActiveMemoryManager.fromDatabase(first, { true }, { scope })
            val b = ActiveMemoryManager.fromDatabase(second, { true }, { scope })
            a.saveStructuredFact("city", "Bogor", confidence = 0.2)
            b.savePreference("city", "Bandung")
            check(a.getFact("city") == "Bogor")
            List(8) { i ->
                async { (if (i % 2 == 0) a else b).saveStructuredFact("city", "Bogor", confidence = (i+1)/10.0) }
            }.awaitAll()
            check(a.getAllFacts().single().confidence == 0.8)
        } finally {
            first.close()
            second.close()
            app.deleteDatabase(dbName)
        }
    }
}
