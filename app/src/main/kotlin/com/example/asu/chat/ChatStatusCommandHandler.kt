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
    private val recentTermuxJobSummaries: suspend (Context, Int) -> List<String> = { context, limit ->
        TermuxJobManager.getRecentJobs(context, limit).map { TermuxJobManager.formatJobSummary(it) }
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

    suspend fun handlePlannerStatusCommand(listener: ChatOrchestratorListener) {
        postToMain {
            listener.onUserMessageAdded("status planner")
        }
        val tasks = plannerDao.getRecentTasks(5)
        val message = PlannerTaskStatusFormatter.format(tasks)
        postToMain {
            listener.onAiMessageAdded(message)
            listener.onSpeechRequested("Menampilkan status rencana planner")
        }
    }
}
