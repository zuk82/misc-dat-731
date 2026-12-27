package com.example.asu.chat

import android.content.Context
import com.example.asu.planner.PlannerDao
import com.example.asu.data.TermuxJobManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles read-only status commands separately from conversational intent and action dispatch.
 *
 * The handler only reads current task/job state and reports it; it never resumes, approves,
 * cancels, dispatches work, changes checkpoints, or alters planner queue state.
 */
internal class ChatStatusCommandHandler(
    private val plannerDao: PlannerDao,
    private val recentTermuxJobSummaries: suspend (Context, Int) -> List<String> = { context, _ ->
        listOf(TermuxJobManager.latestStatus(context))
    },
    private val postToMain: suspend (suspend () -> Unit) -> Unit = { block ->
        withContext(Dispatchers.Main) { block() }
    }
) {
    suspend fun handleTermuxStatusCommand(
        context: Context,
        listener: ChatOrchestratorListener
    ) {
        postToMain {
            listener.onUserMessageAdded("status termux")
        }
        val jobs = recentTermuxJobSummaries(context, 5)
        val message = if (jobs.isEmpty()) {
            "Belum ada riwayat pekerjaan Termux."
        } else {
            "Riwayat Pekerjaan Termux:\n" + jobs.joinToString("\n---\n")
        }
        postToMain {
            listener.onAiMessageAdded(message)
            listener.onSpeechRequested("Menampilkan riwayat pekerjaan Termux")
        }
    }

    suspend fun handlePlannerStatusCommand(listener: ChatOrchestratorListener, context: Context? = null) {
        val ticket = context?.let { com.example.asu.ExecutionControl.ticket(it) }
        postToMain {
            listener.onUserMessageAdded("status planner")
        }
        val tasks = plannerDao.getRecentTasks(5)
        // Legacy task bindings prove profile ownership but do not carry a chat
        // session. Never copy a prior session's free-text goal/checkpoint here.
        val visible = if (context == null) tasks else tasks.filter {
            it.stageChainState.isNotEmpty() && ManagedPlan.admitted(context, it, terminalRead = true)
        }.map { it.copy(userGoal = "Detail di Aktivitas", checkpoint = "Tersimpan di perangkat") }
        val message = PlannerTaskStatusFormatter.format(visible)
        postToMain {
            if (context != null && (ticket?.owner == null || !com.example.asu.ExecutionControl.valid(context, ticket)))
                return@postToMain
            listener.onAiMessageAdded(message)
            listener.onSpeechRequested("Menampilkan status rencana planner")
        }
    }
}
