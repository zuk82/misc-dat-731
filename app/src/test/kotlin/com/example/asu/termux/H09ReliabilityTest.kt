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
class H09ReliabilityTest {
    @Test fun rollbackRace() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"h09.db",true)
        try {
            val row = TermuxJobEntity("old","old","masked","REJECTED",createdAt=500,taskId="task",stepId="step")
            check(TermuxJobManager.claim(db,row))
            val accepted = (1..2).map { n -> async(Dispatchers.IO) {
                TermuxJobManager.claim(db,row.copy(jobId="id$n",token="token$n",createdAt=100,status="QUEUED"))
            } }.awaitAll().count { it }
            println("H09 admission=$accepted")
            check(accepted==1)
            val latest = requireNotNull(db.termuxJobDao().latestForStep("task","step"))
            check(latest.status=="QUEUED" && TermuxJobManager.binding(db,latest)?.attempt==2L)
            db.termuxJobDao().markJobUnknownIfPending(latest.jobId,"RESULT_UNKNOWN","",101)
            check(!TermuxJobManager.claim(db,row.copy(jobId="third",token="third",createdAt=600)))
        } finally { db.close() }
    }
    @Test fun unrelatedRead() {
        fun done(action:String,target:String) = PlanStep(target,"",action,target,status=PlannerStatus.SUCCEEDED)
        val checkOther = done("readFile","~/projects/b/y")
        val write = done("writeFile","~/projects/a/x")
        check(PlannerCompletionPolicy.needsVerification(listOf(write,checkOther)))
        check(PlannerCompletionPolicy.needsVerification(listOf(done("runTermuxScript","false\necho ok"),checkOther)))
    }

    @Test fun maskedRecovery() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app,"recoverh.db",true)
        try {
            val step = PlanStep("s","check","runTermux","pwd",status=PlannerStatus.RUNNING,dispatchStarted=true)
            val task = PlannerEntity("t","Periksa proses",PlannerStatus.RUNNING,PlannerEntity.serializeSteps(listOf(step)))
            db.plannerDao().insertOrUpdateTask(task)
            fun key(owner:String="owner",goal:String=task.userGoal,revision:String="r") =
                TermuxJobManager.operationKey(com.example.asu.ExecutionControl.Ticket(revision,owner),
                    "t","s",goal,task.createdAt,step.action,step.target,step.details)
            check(setOf(key(),key("other"),key(goal="other"),key(revision="next")).size==4)
            val receipt = TermuxJobEntity("id","tok_id","[masked]","SUCCEEDED",exitCode=0,
                taskId="t",stepId="s")
            val recovery = PlannerTaskRecoveryCoordinator(db.plannerDao()) { 0 }
            suspend fun recover(row:TermuxJobEntity) = recovery.recoverInterruptedTasks({ _,_ -> row })
            check(recover(receipt.copy(status="DISPATCHED",exitCode=null)).isEmpty())
            val resumed = recover(receipt).single()
            check(resumed.status==PlannerStatus.READY && resumed.currentStepIndex==1)
            check(recover(receipt).isEmpty())
        } finally { db.close() }
    }

    @Test fun evidenceTarget() {
        val step = PlanStep("s","hapus file","runTermux","rm ~/a.txt")
        check(TermuxOutcomeObservationPolicy.planFor("hapus file ~/b.txt",step)==null)
        check(TermuxOutcomeObservationPolicy.planFor("hapus file ~/a.txt",step)?.targetIdentity=="~/a.txt")
        val success = step.copy(status=PlannerStatus.SUCCEEDED)
        check(PlannerCompletionPolicy.needsVerification(listOf(success),"hapus file ~/a.txt","task"))
    }

    @Test fun monitorStop() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val events = java.util.concurrent.atomic.AtomicInteger()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(app,AppDatabase::class.java)
            .setQueryCallback({ sql,_ -> if (sql.startsWith("SELECT * FROM planner_tasks WHERE taskId")) events.incrementAndGet() },
                java.util.concurrent.Executor { it.run() }).build()
        try {
            val dao=db.plannerDao()
            dao.insertOrUpdateTask(PlannerEntity("watch","status",PlannerStatus.WAITING_RESULT,"[]"))
            for (watch in listOf(false,true)) {
                events.set(0)
                val start=System.nanoTime()
                fun elapsed() = (System.nanoTime()-start)/1000000
                fun stop() = elapsed() >= 4250
                if (watch) check(com.example.asu.chat.TaskWatch.await(dao.observeTask("watch"),::stop)==null)
                else {
                    var next=0L
                    while (!stop()) {
                        val now=elapsed()
                        if (now>=next) { check(dao.getTask("watch")!=null); next=now+2000 }
                        delay(200)
                    }
                }
                println("H09 watch=$watch reads=${events.get()} elapsedMs=${elapsed()}")
                check(if(watch) events.get()==1 else events.get()>=2)
            }
        } finally { db.close() }
    }

    @Test fun cancelAndFence() = runBlocking {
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

        val db=AppDatabase.create(app,"cancel-h.db",true)
        AppDatabase.setInstanceForTest(db)
        try {
            val callback=CompletableDeferred<TermuxJobEntity>()
            val job=TermuxJobManager.createAndDispatchJob(app,"uptime","task","s") { check(callback.complete(it)) }
            check(job.status=="DISPATCHED")
            val services=org.robolectric.Shadows.shadowOf(app)
            check(services.nextStartedService!=null)
            check(TermuxJobManager.cancelJob(app,job.jobId))
            check(withTimeout(3000) { callback.await() }.status=="CANCELLED")
            check(!TermuxJobManager.cancelJob(app,job.jobId))
            check(!TermuxBridge.isCommandMonitored(job.token))
            requireNotNull(com.example.asu.data.JobLease.acquire(app,job.token)).close()
            check(TermuxJobManager.createAndDispatchJob(app,"pwd","task","s").status=="RESULT_UNKNOWN")
            check(services.nextStartedService==null)
            check(db.termuxJobDao().getRecentJobs().size==1)
        } finally {
            TermuxJobManager.awaitPendingCallbacksForTest()
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }
}
