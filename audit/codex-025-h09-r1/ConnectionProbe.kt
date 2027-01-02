package com.example.asu.termux

import com.example.asu.ExecutionControl
import com.example.asu.chat.ShellInspection
import com.example.asu.data.TermuxJobManager as Jobs
import com.example.asu.executor.*
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class ConnectionProbe {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun job(key: String) = TermuxJobEntity(key, "tok-$key", "pwd", "QUEUED", taskId="task", stepId="one")
    @Test fun atomicStepAcrossConnectionsAndReopen() = runBlocking { repeat(150) { pass ->
        val a = AppDatabase.create(app, "race-$pass.db", true)
        val b = AppDatabase.create(app, "race-$pass.db", true)
        val winner = try {
            val gate = CompletableDeferred<Unit>()
            val writers = (1..10).map { n -> async(Dispatchers.IO) {
                gate.await()
                job("writer-$n").takeIf { Jobs.claim(if (n%2==0) a else b, it) }
            } }
            gate.complete(Unit)
            writers.awaitAll().filterNotNull().also { if(it.size!=1) println("R1 winners="+it.size+" visible="+a.termuxJobDao().getRecentJobs().size+" second="+b.termuxJobDao().getRecentJobs().size) }.single()
        } finally { a.close(); b.close() }
        val reopened = AppDatabase.create(app, "race-$pass.db", true)
        try {
            val dao = reopened.termuxJobDao()
            check(dao.latestForStep("task", "one") == winner)
            check(dao.markJobUnknownIfPending(winner.jobId, "RESULT_UNKNOWN", "held", 5) == 1)
            check(dao.updateTerminalResult(winner.token, "SUCCEEDED", 0, "", "", "", 6) == 0)
            check(!Jobs.claim(reopened, job("duplicate")))
            check(Jobs.claim(reopened, job("new").copy(stepId="two")))
            check(dao.getRecentJobs().size == 2)
        } finally { reopened.close() }
    }
    }
}
