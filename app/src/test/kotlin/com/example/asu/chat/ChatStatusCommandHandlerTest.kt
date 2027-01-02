package com.example.asu.chat

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class ChatStatusCommandHandlerTest {
    private class RecordingListener : ChatOrchestratorListener {
        val userMessages = mutableListOf<String>()
        val aiMessages = mutableListOf<String>()
        val spokenMessages = mutableListOf<String>()

        override fun onUserMessageAdded(text: String) { userMessages += text }
        override fun onAiMessageAdded(text: String) { aiMessages += text }
        override fun onAiMessageUpdated(text: String) {}
        override fun onSpeechRequested(text: String) { spokenMessages += text }
        override fun onProcessingStateChanged(isProcessing: Boolean) {}
    }

    private fun plannerDao(onLimit: (Int) -> Unit = {}): PlannerDao =
        Proxy.newProxyInstance(
            PlannerDao::class.java.classLoader,
            arrayOf(PlannerDao::class.java)
        ) { _, method, args ->
            if (method.name == "getRecentTasks") {
                onLimit(args?.get(0) as Int)
                emptyList<PlannerEntity>()
            } else {
                null
            }
        } as PlannerDao

    private val context: Context
        get() = ContextWrapper(null)

    private val inlinePostToMain: suspend (suspend () -> Unit) -> Unit = { block -> block() }

    @Test
    fun termuxStatusReportsEmptyHistoryWithoutChangingCommandLabel() = runBlocking {
        val listener = RecordingListener()
        val handler = ChatStatusCommandHandler(
            plannerDao = plannerDao(),
            recentTermuxJobSummaries = { _, limit ->
                assertEquals(5, limit)
                emptyList()
            },
            postToMain = inlinePostToMain
        )

        handler.handleTermuxStatusCommand(context, listener)

        assertEquals(listOf("status termux"), listener.userMessages)
        assertEquals(listOf("Belum ada riwayat pekerjaan Termux."), listener.aiMessages)
        assertEquals(listOf("Menampilkan riwayat pekerjaan Termux"), listener.spokenMessages)
    }

    @Test
    fun termuxStatusPreservesRecentJobOrderAndSeparators() = runBlocking {
        val listener = RecordingListener()
        val handler = ChatStatusCommandHandler(
            plannerDao = plannerDao(),
            recentTermuxJobSummaries = { _, _ -> listOf("job terbaru", "job sebelumnya") },
            postToMain = inlinePostToMain
        )

        handler.handleTermuxStatusCommand(context, listener)

        assertEquals(
            listOf("Riwayat Pekerjaan Termux:\njob terbaru\n---\njob sebelumnya"),
            listener.aiMessages
        )
    }

    @Test
    fun plannerStatusReadsFiveRecentTasksAndUsesSharedFormatter() = runBlocking {
        val listener = RecordingListener()
        var requestedLimit = 0
        val handler = ChatStatusCommandHandler(
            plannerDao = plannerDao { requestedLimit = it },
            postToMain = inlinePostToMain
        )

        handler.handlePlannerStatusCommand(listener)

        assertEquals(5, requestedLimit)
        assertEquals(listOf("status planner"), listener.userMessages)
        assertEquals(listOf(PlannerTaskStatusFormatter.format(emptyList())), listener.aiMessages)
        assertEquals(listOf("Menampilkan status rencana planner"), listener.spokenMessages)
    }
}
