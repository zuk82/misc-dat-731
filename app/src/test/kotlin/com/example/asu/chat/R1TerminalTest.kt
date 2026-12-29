package com.example.asu.chat

import com.example.asu.executor.*
import com.example.asu.data.TermuxJobManager
import com.example.asu.core.TermuxJobDispatcherRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.AsuMode
import com.example.asu.planner.*
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class R1TerminalTest {
    private val ctx=RuntimeEnvironment.getApplication()
    private val prefs=UserPrefs(ctx)
    private val shadow=Shadows.shadowOf(ctx)
    private val permission="com.termux.permission.RUN_COMMAND"
    private fun start() {
        requireNotNull(prefs.currentChatHistoryScope())
        check(ModeStore(ctx).set(AsuMode.ON))
        shadow.grantPermissions(permission)
    }
    @Test fun appendTransport() = runBlocking {
        start()
        prefs.termuxSafeMode=false
        val path="~/projects/demo/fixture.txt"
        val script=requireNotNull(DeveloperWorkspaceScripts.appendFile(path,"x")).script
        check('\n' !in script && !TermuxBridge.validateCommand(ctx,script).first)
        val db=AppDatabase.create(ctx,"adapter.db",true)
        AppDatabase.setInstanceForTest(db)
        val old=TermuxJobDispatcherRegistry.dispatcher
        TermuxJobDispatcherRegistry.dispatcher=com.example.asu.data.TermuxJobManagerAdapter
        try {
            val result=ActionExecutor().executeDeveloperAppend(path,"x",ctx,"append","s")
            TermuxJobManager.awaitPendingCallbacksForTest()
            val jobs=db.termuxJobDao().getRecentJobs()
            println("R1 append rows=${jobs.size} state=${jobs.firstOrNull()?.status}")
            println("R1 append adapter=${result.status} bridge=false")
            check(shadow.nextStartedService==null && jobs.isEmpty())
            check(result.status==ActionStatus.REJECTED && result.message.contains("appendFile"))
        } finally {
            TermuxJobDispatcherRegistry.dispatcher=old
            AppDatabase.setInstanceForTest(null)
            db.close()
        }
    }

    @Test fun metadata() = runBlocking {
        val db=AppDatabase.create(ctx,"attempts.db",true)
        try {
            val row=TermuxJobEntity("same","tok_same","masked","RESULT_UNKNOWN",taskId="t",stepId="s")
            check(TermuxJobManager.claim(db,row))
            val first=requireNotNull(TermuxJobManager.binding(db,row))
            val second=AppDatabase.create(ctx,"attempts.db",true)
            try { check(TermuxJobManager.binding(second,row)==first) } finally { second.close() }
            val dao=db.termuxJobDao()
            check(dao.insertJob(row)==-1L)
            check(TermuxJobManager.binding(db,row)==first)
            dao.deleteJobById(row.jobId)
            check(dao.insertJob(row)>0)
            val stale=TermuxJobManager.binding(db,row)
            println("R1 reused legacy bound=${stale!=null}")
            check(stale==null)
            dao.deleteJobById(row.jobId)
            check(TermuxJobManager.claim(db,row))
            check(requireNotNull(TermuxJobManager.binding(db,row)).sequence>first.sequence)
            dao.insertOrUpdate(row.copy(token="replacement"))
            check(TermuxJobManager.binding(db,row.copy(token="replacement"))==null)
        } finally { db.close() }
    }

    @Test fun terminal() = runBlocking { terminalCase(false) }
    @Test fun checkpointDelivery() = runBlocking { terminalCase(true) }

    private suspend fun terminalCase(managed:Boolean) {
        start()
        val name="r1.db"
        val db=AppDatabase.create(ctx,name,true)
        val dao=db.plannerDao()
        val goal="Hapus file ~/fixture.bin"
        val base=PlannerEntity("t",goal,"READY",PlannerEntity.serializeSteps(listOf(
            PlanStep("s",goal,"runTermux","rm ~/fixture.bin"))))
        val task=if (!managed) base else base.copy(stageChainState=
            StageChainStore.toJson(ChainState("t",goal,false,1,0,0,"")).toString())
        val target=java.io.File(ctx.cacheDir,"fixture.bin").apply { writeText("fixture") }
        var probes=0
        var sends=0
        var effects=0
        val planner=MultiStepPlanner(dao,actionExecutor=ActionExecutor()).apply {
            termuxProbeOverride={ _,cmd,_,_ ->
                probes++
                val ok=when(cmd) {
                    "test -e ~/fixture.bin" -> target.exists()
                    "test -d ~","test -x ~" -> true
                    else -> error("unexpected probe")
                }
                ActionResult(if(ok) ActionStatus.SUCCEEDED else ActionStatus.FAILED,"",exitCode=if(ok) 0 else 1)
            }
            actionDispatchOverride={ action,path,_,_,_,_,_,_ ->
                sends++
                check(path=="rm ~/fixture.bin")
                if(target.delete()) effects++
                ActionResult(ActionStatus.SUCCEEDED,"exit 0",action=action,target=path,exitCode=0)
            }
        }
        try {
            if (managed) check(ManagedPlan.publish(db,ctx,task,prefs.currentChatHistoryScope()))
            else dao.insertOrUpdateTask(task)
            val result=planner.executeQueuedPlan(task,ctx)
            println("R1 planner=${result.status} sends=$sends effects=$effects probes=$probes")
            check(result.goalVerified)
            val chat=AsuChatOrchestrator(db,prefs)
            val msgs=mutableListOf<String>()
            val listener=object:ChatOrchestratorListener {
                override fun onUserMessageAdded(text:String) {}
                override fun onAiMessageAdded(text:String) { msgs+=text }
                override fun onAiMessageUpdated(text:String) {}
                override fun onSpeechRequested(text:String) { error("private") }
                override fun onProcessingStateChanged(isProcessing:Boolean) {}
            }
            if (managed) {
                val proven=requireNotNull(dao.getTask("t"))
                chat.withCurrentConversationScope {
                    chat.runStageFollowUp("t",1L,"t","SUCCEEDED",goal,false,1,0,0,"",ctx,listener)
                }
                println("R1 stored="+proven.status+" saved=0 supplied=1 publications="+msgs.size)
                check(msgs.isEmpty() && dao.getTask("t")==proven)
                val chain=ChainState("t",goal,false,1,0,0,"",requestSequence=37L)
                suspend fun deliver() = chat.withCurrentConversationScope {
                    chat.runStageFollowUp("t",37L,"t","SUCCEEDED",goal,false,1,0,0,"",ctx,listener)
                }
                suspend fun checkpoint(state:ChainState,closed:Boolean=false):PlannerEntity {
                    val json=StageChainStore.toJson(state)
                    if(closed) json.put("closed",true)
                    return proven.copy(stageChainState=json.toString()).also { dao.insertOrUpdateTask(it) }
                }
                for (bad in listOf(chain.copy(requestSequence=0),chain.copy(requestSequence=36),
                    chain.copy(chainId="other"),chain.copy(stage=2),chain.copy(taskId="wrong"),
                    chain.copy(savedAt=System.currentTimeMillis()-StageChainStore.MAX_AGE_MS-1000))) {
                    val original=checkpoint(bad)
                    deliver()
                    check(msgs.isEmpty() && dao.getTask("t")==original)
                }
                val retired=checkpoint(chain,closed=true)
                deliver()
                check(msgs.isEmpty() && dao.getTask("t")==retired) { "closed checkpoint published" }
                checkpoint(chain)
                coroutineScope { repeat(2) { launch { deliver() } } }
                println("R1 concurrent publications="+msgs.size)
                check(msgs.size==1)
                println("R1 rejected=7 deliveries=2 publications="+msgs.size)
            } else chat.withCurrentConversationScope {
                chat.runStageFollowUp("t",1,"t","SUCCEEDED",goal,false,1,0,0,"",ctx,listener)
            }
            val again=AppDatabase.create(ctx,name,true)
            val row=try { requireNotNull(again.plannerDao().getTask("t")) } finally { again.close() }
            val claims=msgs.count { "Tujuan selesai" in it }
            println("R1 reopened=${row.status} claims=$claims messages=${msgs.size}")
            check(row.status=="SUCCEEDED" && claims==1 && sends==1 && effects==1 && probes==4)
            if (managed) return
            val completed=row.parseSteps().single()
            suspend fun held(label:String,step:PlanStep=completed, candidate:PlannerEntity=row) {
                val input=candidate.copy(stepsJson=PlannerEntity.serializeSteps(listOf(step)))
                dao.insertOrUpdateTask(input)
                msgs.clear()
                chat.withCurrentConversationScope {
                    chat.runStageFollowUp("t",1,"t","SUCCEEDED",goal,false,1,0,0,"",ctx,listener)
                }
                val stored=requireNotNull(dao.getTask("t"))
                check(msgs.none { "Tujuan selesai" in it })
                check(stored.status!="SUCCEEDED") { label }
                check(probes==4 && effects==1 && sends==1)
                println("R1 negative $label status=${stored.status} claims=0")
            }
            held("target",completed.copy(target="rm ~/Fixture.bin"))
            held("process",completed.copy(outcomeEvidence=""))
            held("failed",completed.copy(status=PlannerStatus.FAILED))
            held("revision",candidate=row.copy(createdAt=row.createdAt-1))
            val old=System.currentTimeMillis()-3_600_000
            held("expired",completed.copy(outcomeEvidence=org.json.JSONObject(completed.outcomeEvidence)
                .put("actionAt",old-100).put("observedAt",old).toString()))
            shadow.denyPermissions(permission)
            held("revoked")
            shadow.grantPermissions(permission)
            check(prefs.rotateChatHistorySession())
            held("session")
            dao.insertOrUpdateTask(row.copy(status=PlannerStatus.RUNNING))
            check(chat.recoverInterruptedTasks(ctx).single().status==PlannerStatus.RESULT_UNKNOWN)
            check(chat.recoverInterruptedTasks(ctx).isEmpty())
            check(sends==1 && probes==4 && effects==1)
        } finally { db.close(); ctx.deleteDatabase(name); target.delete() }
    }
}
