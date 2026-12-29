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
class StopRaceProbe {
    @Test fun race() = runBlocking {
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

        val db=AppDatabase.create(app,"stop-r1.db",true)
        AppDatabase.setInstanceForTest(db)
        val services = org.robolectric.Shadows.shadowOf(app)
        val dao = db.termuxJobDao()
        try {
            check(com.example.asu.monitor.ModeStore(app).set(com.example.asu.monitor.AsuMode.ON))
            for (order in listOf("stop","result","race")) {
                val finished = CompletableDeferred<TermuxJobEntity>()
                val callbacks = java.util.concurrent.atomic.AtomicInteger()
                val job=TermuxJobManager.createAndDispatchJob(app,"pwd",order,"one") {
                    callbacks.incrementAndGet()
                    finished.complete(it)
                }
                check(job.status=="DISPATCHED" && services.nextStartedService!=null)
                TermuxJobManager.awaitPendingCallbacksForTest()
                val action=requireNotNull(TermuxBridge.actionForTest(job.token))
                val result=android.content.Intent(action).setPackage(app.packageName).putExtra("result",android.os.Bundle().apply {
                    putInt("err",-1)
                    putInt("exitCode",0)
                })
                fun broadcast() {
                    app.sendBroadcast(result)
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                }
                val stopped=when(order) {
                    "stop" -> TermuxJobManager.cancelJob(app,job.jobId).also { broadcast() }
                    "result" -> {
                        broadcast()
                        withTimeout(5000) { finished.await() }
                        TermuxJobManager.cancelJob(app,job.jobId)
                    }
                    else -> {
                        val barrier=java.util.concurrent.CyclicBarrier(2)
                        val cancel=async(Dispatchers.IO) {
                            barrier.await(5,java.util.concurrent.TimeUnit.SECONDS)
                            TermuxJobManager.cancelJob(app,job.jobId)
                        }
                        barrier.await(5,java.util.concurrent.TimeUnit.SECONDS)
                        broadcast()
                        cancel.await()
                    }
                }
                val expected=if(stopped) "CANCELLED" else "SUCCEEDED"
                check(withTimeout(5000) { finished.await() }.status==expected)
                broadcast()
                TermuxJobManager.awaitPendingCallbacksForTest()
                check(dao.getJobById(job.jobId)?.status==expected && callbacks.get()==1)
                check(!TermuxBridge.isCommandMonitored(job.token))
                requireNotNull(com.example.asu.data.JobLease.acquire(app,job.token)).close()
                check(TermuxJobManager.createAndDispatchJob(app,"uptime",order,"one").status=="RESULT_UNKNOWN")
                check(services.nextStartedService==null)
                println("R1 order=$order status=$expected callbacks=1 replay=0 lease_free=true")
            }
        } finally {
            TermuxJobManager.awaitPendingCallbacksForTest()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
