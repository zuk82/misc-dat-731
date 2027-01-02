package com.example.asu.termux

import com.example.asu.data.TermuxJobManager
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class AdmissionProbe {
    @Test fun faults() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        requireNotNull(com.example.asu.prefs.UserPrefs(app).currentChatHistoryScope())
        org.robolectric.Shadows.shadowOf(app).denyPermissions("com.termux.permission.RUN_COMMAND")
        // Install only a resolver declaration in Robolectric. No service runs.
        // AndroidX checks the app's signature permission before API 33.
        org.robolectric.Shadows.shadowOf(app).grantPermissions(
            app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val provider = android.content.pm.ApplicationInfo().apply {
            packageName = "com.termux"
            enabled = true
        }
        val component = android.content.pm.ServiceInfo().apply {
            name = "com.termux.app.RunCommandService"
            applicationInfo = provider
            packageName = provider.packageName
            exported = true
            enabled = true
            permission = "com.termux.permission.RUN_COMMAND"
        }
        org.robolectric.Shadows.shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = provider.packageName
            applicationInfo = provider
            services = arrayOf(component)
        })
        check(TermuxReadiness.inspect(app).contains("Izin RUN_COMMAND"))
        org.robolectric.Shadows.shadowOf(app).grantPermissions("com.termux.permission.RUN_COMMAND")
        check(TermuxReadiness.inspect(app).contains("allow-external-apps"))

        val db=AppDatabase.create(app,"faults-h.db",true)
        AppDatabase.setInstanceForTest(db)
        val services = org.robolectric.Shadows.shadowOf(app)
        val dao = db.termuxJobDao()
        try {
            check(com.example.asu.monitor.ModeStore(app).set(com.example.asu.monitor.AsuMode.ON))
            val dbSql = db.openHelper.writableDatabase
            dbSql.execSQL("""CREATE TRIGGER fail_bind BEFORE INSERT ON shell_attempt_v1
                BEGIN SELECT RAISE(ABORT,'injected'); END""")
            fun send(id:String,cmd:String="pwd") = TermuxJobManager.createAndDispatchJob(app,cmd,id,"s")
            check(send("a").status=="RESULT_UNKNOWN")
            check(dao.getRecentJobs().isEmpty() && services.nextStartedService==null)
            dbSql.execSQL("DROP TRIGGER fail_bind")
            println("H09 storage before_submit rows=0 intents=0")
            val rejected = send("retry","")
            check(rejected.status=="REJECTED" && services.nextStartedService==null)
            TermuxJobManager.awaitPendingCallbacksForTest()
            requireNotNull(com.example.asu.data.JobLease.acquire(app,rejected.token)).close()
            check(TermuxReadiness.assess(app)==TermuxReadiness.Reason.VISIBLE)
            val accepted=send("retry")
            check(accepted.status=="DISPATCHED" && services.nextStartedService!=null)
            check(TermuxJobManager.binding(db,accepted)?.attempt==2L)
            check(TermuxJobManager.cancelJob(app,accepted.jobId))
            TermuxJobManager.awaitPendingCallbacksForTest()
            println("H09 rejected intents=0 checked_retry attempt=2 intents=1")
            repeat(8) { i ->
                val id="pair-$i"
                val barrier = java.util.concurrent.CyclicBarrier(2)
                val results = listOf("pwd","uptime").map { cmd -> async(Dispatchers.IO) {
                    barrier.await(5,java.util.concurrent.TimeUnit.SECONDS)
                    send(id,cmd)
                } }.awaitAll()
                val job=results.single { it.status=="DISPATCHED" }
                check(results.single { it.jobId!=job.jobId }.status=="RESULT_UNKNOWN")
                check(services.nextStartedService!=null && services.nextStartedService==null)
                TermuxJobManager.awaitPendingCallbacksForTest()
                TermuxJobManager.reconcileDanglingJobs(app,true)
                check(dao.getJobById(job.jobId)?.status=="DISPATCHED")
                check(TermuxJobManager.cancelJob(app,job.jobId))
                TermuxJobManager.awaitPendingCallbacksForTest()
                requireNotNull(com.example.asu.data.JobLease.acquire(app,job.token)).close()
                check(send(id).status=="RESULT_UNKNOWN" && services.nextStartedService==null)
            }
            println("H09 simultaneous pairs=8 intents=8 replay=0 leases_released=8")
            val done=CompletableDeferred<TermuxJobEntity>()
            val job=TermuxJobManager.createAndDispatchJob(app,"pwd","fault","s") { check(done.complete(it)) }
            check(job.status=="DISPATCHED" && services.nextStartedService!=null)
            TermuxJobManager.awaitPendingCallbacksForTest()
            dbSql.execSQL("""CREATE TRIGGER fail_save BEFORE UPDATE OF status ON termux_jobs
                WHEN NEW.status='SUCCEEDED' BEGIN SELECT RAISE(ABORT,'injected'); END""")
            val action=requireNotNull(TermuxBridge.actionForTest(job.token))
            val result=android.content.Intent(action).setPackage(app.packageName).putExtra("result",android.os.Bundle().apply {
                putInt("err",-1)
                putInt("exitCode",0)
            })
            app.sendBroadcast(result)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val response=withTimeout(5000) { done.await() }
            check(response.status=="RESULT_UNKNOWN" && "gagal disimpan" in response.summary)
            requireNotNull(com.example.asu.data.JobLease.acquire(app,job.token)).close()
            dbSql.execSQL("DROP TRIGGER fail_save")
            TermuxJobManager.reconcileDanglingJobs(app,true)
            check(dao.getJobById(job.jobId)?.status=="RESULT_UNKNOWN")
            check(send("fault","uptime").status=="RESULT_UNKNOWN" && services.nextStartedService==null)
            println("H09 storage after_result callback=RESULT_UNKNOWN reconciled=RESULT_UNKNOWN replay=0 lease_released=1")
        } finally {
            TermuxJobManager.awaitPendingCallbacksForTest()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
