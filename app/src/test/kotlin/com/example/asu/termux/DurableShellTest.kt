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
class DurableShellTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun job(key: String) = TermuxJobEntity(key, "tok-$key", "pwd", "QUEUED", taskId="task", stepId="one")
    @Test fun foreignProcessOwnerSurvivesReconciliation() = runBlocking {
        val db = AppDatabase.create(app, "foreign.db", true)
        AppDatabase.setInstanceForTest(db)
        val row = job("foreign")
        val file = java.io.File(app.noBackupFilesDir, "termux-leases")
        val child = ProcessBuilder("python3", "-c", """
            import fcntl,sys
            f=open(sys.argv[1],"a+")
            fcntl.lockf(f,fcntl.LOCK_EX)
            print("held",flush=True)
            input()
        """.trimIndent(), file.absolutePath).start()
        try {
            check(child.inputStream.bufferedReader().readLine() == "held")
            check(Jobs.claim(db, row))
            Jobs.reconcileDanglingJobs(app, true)
            check(Jobs.getJobById(app, row.jobId) == row)
            child.outputStream.use { it.write(10) }
            check(child.waitFor() == 0)
            Jobs.reconcileDanglingJobs(app, true)
            check(Jobs.getJobById(app, row.jobId)?.status == "RESULT_UNKNOWN")
        } finally {
            child.destroy()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }


    @Test fun journalIsSessionBoundAndExitIsNotObjective() = runBlocking {
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        val row = Jobs.createJob(app,"pwd")
        Jobs.reconcileDanglingJobs(app, force=true)
        check(Jobs.getJobById(app,row.jobId) == row)
        check(Jobs.visibleToSession(app,row))
        check(prefs.rotateChatHistorySession())
        check(!Jobs.visibleToSession(app,row))
        check(!Jobs.cancelJob(app,row.jobId))
        for (code in listOf(0,null)) {
            val result = ActionResult(ActionStatus.SUCCEEDED, "PRIVATE",action="runTermux",exitCode=code,
                stderr="ASU_CLEANUP_FAILED")
            val response = com.example.asu.chat.ChatExecutionFeedback.asyncResult(result,true)
            check("PRIVATE" !in response && "Sukses" !in response)
            check(if (code == 0) "Pembersihan gagal" in response else "belum dapat dipastikan" in response)
        }
    }

    @Test fun atomicStepAcrossConnectionsAndReopen() = runBlocking {
        val a = AppDatabase.create(app, "jobs.db", true)
        val b = AppDatabase.create(app, "jobs.db", true)
        val winner = try {
            val gate = CompletableDeferred<Unit>()
            val writers = (1..10).map { n -> async(Dispatchers.IO) {
                gate.await()
                job("writer-$n").takeIf { Jobs.claim(if (n%2==0) a else b, it) }
            } }
            gate.complete(Unit)
            writers.awaitAll().filterNotNull().single()
        } finally { a.close(); b.close() }
        val reopened = AppDatabase.create(app, "jobs.db", true)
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

    @Test fun conflictingSignalsCannotClaimAnEffect() = runBlocking {
        val db = AppDatabase.create(app, "callback.db", true)
        val dao = db.termuxJobDao()
        AppDatabase.setInstanceForTest(db)
        try {
            val prefs = UserPrefs(app)
            requireNotNull(prefs.currentChatHistoryScope())
            val ticket = ExecutionControl.ticket(app)
            check(prefs.rotateChatHistorySession())
            for (key in listOf("old","contradiction","partial","cancel")) {
                val row = job(key)
                check(dao.insertJob(row) >= 0)
                if (key == "cancel") check(Jobs.cancelJob(app, key))
                val result = TermuxResult(TermuxStatus.SUCCEEDED,
                    if (key == "contradiction") 7 else if (key == "partial") null else 0,
                    stdout="PRIVATE", token=row.token)
                check(Jobs.handleExecutionCallback(app,row.token,result,expected=row.copy(stepId="other")) == null)
                check(Jobs.getJobById(app,key)?.token == row.token)
                val saved = requireNotNull(Jobs.handleExecutionCallback(app,row.token,result,
                    if (key == "old") ticket else null, row)) { key }
                check(saved.status == if (key == "cancel") "CANCELLED" else "RESULT_UNKNOWN")
                check(saved.exitCode == null && saved.stdout.isEmpty())
                check(Jobs.handleExecutionCallback(app,row.token,result.copy(exitCode=0)) == saved)
            }
        } finally { AppDatabase.setInstanceForTest(null); db.close() }
    }

    @Test fun ambiguousDigestCannotBecomeFileEvidence() = runBlocking {
        val path = "~/file"
        val plan = TermuxOutcomeObservationPolicy.Plan(TermuxOutcomeObservationPolicy.Kind.WRITE_FILE,path,"sha256sum $path")
        val line = "a".repeat(64) + "  " + ReadPathPolicy.TERMUX_HOME + "/file"
        for (text in listOf(line, line+"2", line+"\n"+line, line.take(64))) {
            val observer = TermuxOutcomeObserver { _,_,_,_ ->
                ActionResult(ActionStatus.SUCCEEDED, "", exitCode=0, stdout=text)
            }
            check((observer.capture(app,plan,"task","one","after") != null) == (text == line))
        }
    }

    @Test fun copySelectionIsBoundedAndStopsOnChange() = runBlocking {
        val input = "Cari salinan cocok untuk ~/a dari ~/b atau ~/c di Termux"
        check(ShellInspection.parse(input)?.fallback == "~/c")
        for (bad in listOf("~/a","~/id_rsa","~/c;pwd","~/a/b"))
            check(ShellInspection.parse(input.replace("~/c",bad)) == null)
        for ((values, expected) in mapOf("aaaa" to "pertama","abaab" to "belum pasti","abaaa" to "kedua",
            "abcabc" to "Tidak ada", "a?" to "belum pasti", "aab" to "belum pasti")) {
            var i = 0
            val reply = ShellInspection.chooseCopy("~/a","~/b","~/c") { cmd, step ->
                val value = values[i++]
                check(step == "copy-$i")
                if (value == '?') null else ActionResult(ActionStatus.SUCCEEDED,"",exitCode=0,
                    stdout=value.toString().repeat(64)+"  "+ReadPathPolicy.TERMUX_HOME+"/"+cmd.last())
            }
            check(expected in reply && i == values.length && "~/" !in reply)
        }
    }
}
