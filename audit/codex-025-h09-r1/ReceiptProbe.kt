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
class ReceiptProbe {
    @Test fun reopen() = runBlocking {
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

        val db=AppDatabase.create(app,"reopen-h.db",true)
        AppDatabase.setInstanceForTest(db)
        val marker="syntheticH09"
        val prefs=com.example.asu.prefs.UserPrefs(app)
        check(com.example.asu.monitor.ModeStore(app).set(com.example.asu.monitor.AsuMode.ON))
        val cmd = "echo $marker"
        val step = PlanStep("s","status","runTermux",cmd,status="RUNNING",dispatchStarted=true)
        val chat = com.example.asu.chat.AsuChatOrchestrator(db,prefs)
        check(com.example.asu.policy.Redactor.registerSecret(marker))
        try {
            for (id in listOf("running","waiting","changed","stale","rotated")) {
                val state=if(id=="running") "RUNNING" else "WAITING_RESULT"
                val task = PlannerEntity(id,"Periksa proses",state,PlannerEntity.serializeSteps(listOf(step.copy(status=state))))
                db.plannerDao().insertOrUpdateTask(task)
                val callback=CompletableDeferred<TermuxJobEntity>()
                val job=TermuxJobManager.createAndDispatchJob(app,cmd,id,"s") { check(callback.complete(it)) }
                check(job.status=="DISPATCHED") { job.status }
                check(marker !in job.command)
                val services=org.robolectric.Shadows.shadowOf(app)
                check(services.nextStartedService!=null)
                check(TermuxJobManager.monitoringTask(id))
                check(!TermuxJobManager.monitoringTask("independent"))
                check(chat.recoverInterruptedTasks(app).isEmpty())
                val action=requireNotNull(TermuxBridge.actionForTest(job.token))
                val result=android.content.Intent(action).setPackage(app.packageName).putExtra("result",android.os.Bundle().apply {
                    putInt("err",-1)
                    putInt("exitCode",0)
                })
                repeat(2) {
                    app.sendBroadcast(result)
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                }
                val saved=withTimeout(3000) { callback.await() }
                check(!TermuxJobManager.monitoringTask(id))
                check(saved.status=="SUCCEEDED")
                if(id=="changed") db.plannerDao().insertOrUpdateTask(task.copy(userGoal="different"))
                if(id=="stale") db.termuxJobDao().insertOrUpdate(saved.copy(updatedAt=1L))
                if(id=="rotated") check(prefs.rotateChatHistorySession())
                val reopened=AppDatabase.create(app,"reopen-h.db",true)
                AppDatabase.setInstanceForTest(reopened)
                try {
                    val restored=com.example.asu.chat.AsuChatOrchestrator(reopened,prefs)
                    val recovered=restored.recoverInterruptedTasks(app).single()
                    println("H09 receipt $id ${recovered.status}")
                    check(recovered.status == if (id in setOf("running","waiting")) "READY" else "RESULT_UNKNOWN")
                    check(restored.recoverInterruptedTasks(app).isEmpty())
                    check(services.nextStartedService==null)
                } finally {
                    AppDatabase.setInstanceForTest(db)
                    reopened.close()
                }
            }
        } finally {
            com.example.asu.policy.Redactor.unregisterSecret(marker)
            TermuxJobManager.awaitPendingCallbacksForTest()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
