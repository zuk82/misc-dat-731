package com.example.asu

import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.executor.*
import com.example.asu.chat.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.*
import com.example.asu.planner.*
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.*
import kotlinx.coroutines.*
import org.junit.Test

/** Only run by check-provider.sh on its disposable AVD. No callback overrides. */
class ProviderDeviceTest {
    @Test fun provider() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(InstrumentationRegistry.getArguments().getString("fixture") == "h09")
        val phase = InstrumentationRegistry.getArguments().getString("phase").orEmpty()
        // Every independent reader starts from the same policy state. The previous
        // diagnostic left ON set, unlike the workflow and evidence phases.
        if (phase in setOf("workflow", "evidence", "withdrawn", "without-grant")) {
            check(ModeStore(ctx).set(AsuMode.OFF))
            check(ModeStore(ctx).get() == AsuMode.OFF)
        }
        check(ModeStore(ctx).set(AsuMode.ON))
        val prefs = UserPrefs(ctx)
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.termuxSafeMode = true

        val probe26 = phase in setOf("cold26","stopped26")
        val executor = ActionExecutor()
        suspend fun runCommand(command: String, step: String): ActionResult {
            val reply = CompletableDeferred<ActionResult>()
            fun send() = executor.executeRunTermux(ctx, command, "Pemeriksaan lokal", "h09", step) {
                check(reply.complete(it))
            }
            var first = send()
            if (first.status == ActionStatus.NEED_APPROVAL) {
                val request = ActionApprovalManager.getPendingRequests().single { it.stepId == step && it.taskId == "h09" }
                check(ActionApprovalManager.approve(request.requestId))
                first = send()
            }
            if (probe26 && !first.isDispatched && !reply.isCompleted) return first
            check(first.isDispatched || reply.isCompleted) { "$step initial ${first.status}" }
            return withTimeout(25000) { reply.await() }
        }
        if (probe26) {
            // Distinct one-shot observations. Never repeat a missing acknowledgement.
            val started = android.os.SystemClock.elapsedRealtime()
            val status = withTimeoutOrNull(22000) {
                runCommand("test -e ~/asu-copy.txt",phase).also {
                    check(!it.isDispatched && it.status!=ActionStatus.NEED_APPROVAL)
                    if (it.isSuccess) check(it.exitCode==0)
                }.status.name
            } ?: "UNOBSERVED"
            val ms = android.os.SystemClock.elapsedRealtime()-started
            java.io.File(ctx.filesDir,"$phase.txt").writeText("TERM26 $phase status=$status ms=$ms\n")
            return@runBlocking
        }
        if (phase == "lease") {
            val ready = CompletableDeferred<android.os.IBinder>()
            val connection = object : android.content.ServiceConnection {
                override fun onServiceConnected(name: android.content.ComponentName, binder: android.os.IBinder) {
                    ready.complete(binder)
                }
                override fun onServiceDisconnected(name: android.content.ComponentName) = Unit
            }
            val job = TermuxJobEntity("lease14", LeaseFixture.TOKEN, "[fixture]", "QUEUED")
            val dao = AppDatabase.getInstance(ctx).termuxJobDao()
            val manager = com.example.asu.data.TermuxJobManager
            check(ctx.bindService(android.content.Intent(ctx, LeaseFixture::class.java), connection,
                android.content.Context.BIND_AUTO_CREATE))
            try {
                val remote = withTimeout(15000) { ready.await() }
                val pid = requireNotNull(remote.interfaceDescriptor).removePrefix("lease.").toInt()
                check(pid > 0 && pid != android.os.Process.myPid())
                check(dao.insertJob(job) != -1L)
                coroutineScope { repeat(4) { launch { manager.reconcileDanglingJobs(ctx, true) } } }
                check(dao.getJobById(job.jobId) == job)
            } finally { ctx.unbindService(connection) }
            withTimeout(10000) {
                do {
                    delay(120)
                    manager.reconcileDanglingJobs(ctx, true)
                } while (dao.getJobById(job.jobId)?.status != "RESULT_UNKNOWN")
            }
            return@runBlocking
        }
        if (phase == "legacy") {
            // Same utilities, working directory, payload and flags as WO-013. Use a separate
            // disposable name. Return only a stage and a fixed class of error, never raw stderr.
            prefs.termuxSafeMode = false
            val script = """
                set -eu
                umask 077
                export LC_ALL=C
                stage=home
                tmp=
                finish() {
                  rc=@?
                  trap - EXIT
                  if [ -n "@tmp" ]; then rm -f "@tmp" || echo ASU_CLEANUP_FAILED >&3; fi
                  echo "ASU_FILE_@stage" >&3
                  exit "@rc"
                }
                exec 3>&2 2>/dev/null
                trap finish EXIT
                cd "@HOME"
                [ -d . ] && [ -x . ] && [ -r . ] || exit 41
                [ ! -e asu-legacy.txt ] && [ ! -L asu-legacy.txt ] || exit 42
                stage=temporary
                tmp=@(mktemp .asu.XXXXXXXX)
                stage=prepare
                printf '%s' Kenari > "@tmp"
                stage=digest
                [ "@(sha256sum "@tmp")" = "${FileGoal.digest("Kenari")}  @tmp" ] || exit 45
                stage=link
                if err=@(ln -T "@tmp" asu-legacy.txt 2>&1); then
                  stage=linked
                  unlink asu-legacy.txt
                else
                  rc=@?
                  case "@err" in
                    *"Permission denied"*) stage=link_denied ;;
                    *"Operation not permitted"*) stage=link_forbidden ;;
                    *"invalid option"*) stage=link_option ;;
                  esac
                  exit "@rc"
                fi
            """.trimIndent().replace('@', '$')
            val reply = CompletableDeferred<ActionResult>()
            try {
                val dispatch = executor.executeRunTermuxScript(ctx, script, "Diagnostik publikasi", "h09", phase) {
                    reply.complete(it)
                }
                check(dispatch.isDispatched) { dispatch.status }
                val result = withTimeout(25000) { reply.await() }
                val stage = result.stderr.trim().removePrefix("ASU_FILE_")
                check(stage in setOf("home","temporary","prepare","digest","link","link_denied",
                    "link_forbidden","link_option","linked"))
                val line = "WO013 stage=$stage exit=${result.exitCode}"
                java.io.File(ctx.filesDir, "provider-stage.txt").writeText(line + "\n")
                check(result.exitCode != null && (stage == "linked") == result.isSuccess) { line }
            } finally { prefs.termuxSafeMode = true; check(ModeStore(ctx).set(AsuMode.OFF)) }
            return@runBlocking
        }
        if (phase.startsWith("start-")) {
            // A test-owned named pipe blocks the real child until the host intervenes.
            // The runner is intentionally terminated externally while awaiting the result.
            if (phase == "start-late") {
                // The host releases this child only AFTER the caller has died.
                // Appending twice would change the independently checked digest.
                val absent = runCommand("test -e ~/asu-late.txt", "late-precondition")
                check(absent.status == ActionStatus.FAILED && absent.exitCode == 1)
                prefs.termuxSafeMode = false
                val wait = CompletableDeferred<ActionResult>()
                val first = executor.executeRunTermuxScript(ctx,
                    "set -eu\nsha256sum ~/asu-fifo > /dev/null\n[ ! -L ~/asu-late.txt ]\nprintf late >> ~/asu-late.txt",
                    "Uji berkas tertunda", "h09", phase) { wait.complete(it) }
                check(first.isDispatched)
                withTimeout(25000) { wait.await() }
            } else runCommand("sha256sum ~/asu-fifo", phase)
            error("FIFO unexpectedly completed")
        }
        if (phase.startsWith("recover-")) {
            val step = phase.removePrefix("recover-")
            val journal = AppDatabase.getInstance(ctx).termuxJobDao()
            val job = requireNotNull(journal.latestForStep("h09", step))
            check(job.status in listOf("QUEUED", "DISPATCHED", "RESULT_UNKNOWN")) { job.status }
            val manager = com.example.asu.data.TermuxJobManager
            manager.reconcileDanglingJobs(ctx)
            manager.reconcileDanglingJobs(ctx, force = true)
            val recovered = requireNotNull(journal.latestForStep("h09", step))
            check(recovered.jobId == job.jobId && recovered.status == "RESULT_UNKNOWN")
            check(recovered.exitCode == null && recovered.stdout.isEmpty())
            val binding = requireNotNull(manager.binding(AppDatabase.getInstance(ctx),recovered))
            check(binding.key.length == 64 && binding.attempt == 1L)
            // Try another transport identity at the Room admission boundary only.
            check(!manager.claim(AppDatabase.getInstance(ctx), recovered.copy(
                jobId="held-$step",token="changed-$step",command="[masked]",status="QUEUED",
                createdAt=1L)))
            check(journal.latestForStep("h09", step) == recovered)
            if (step == "start-late") {
                repeat(2) { i ->
                    val actual = runCommand("sha256sum ~/asu-late.txt", "late-read-$i")
                    check(actual.isSuccess && actual.exitCode == 0 && actual.stderr.isBlank())
                    check(actual.stdout.trimEnd() == FileGoal.digest("late") + "  " + ReadPathPolicy.TERMUX_HOME + "/asu-late.txt") {
                        "read=$i length=${actual.stdout.length} masked=${'[' in actual.stdout} prefixOK=${actual.stdout.startsWith(FileGoal.digest("late"))}"
                    }
                }
                // A separate work-file probe uses a relative name and the generated
                // shell wrapper. The live proof must match, the journal stays masked.
                prefs.termuxSafeMode = false
                try {
                    val done = CompletableDeferred<ActionResult>()
                    val name = "~/asu-late.txt"
                    val first = executor.executeRunTermuxScript(ctx, FileGoal.probe(name),
                        "Periksa hasil tertunda", "h09", "file-proof-late") { done.complete(it) }
                    check(first.isDispatched || done.isCompleted)
                    val proof = withTimeout(25000) { done.await() }
                    check(proof.isSuccess && proof.exitCode == 0 && proof.stderr.isBlank())
                    check(FileGoal.receipt(name, proof.stdout) == FileGoal.digest("late"))
                    val stored = requireNotNull(journal.latestForStep("h09", "file-proof-late"))
                    check(stored.status == "SUCCEEDED" && stored.stdout != proof.stdout)
                    check(FileGoal.digest("late") !in stored.stdout && stored.command == "[Termux · berkas kerja]")
                } finally { prefs.termuxSafeMode = true }
                check(journal.latestForStep("h09", step) == recovered)
            }
            check(journal.getRecentJobs(50).count { it.taskId == "h09" && it.stepId == step } == 1)
            check(TermuxBridge.getActiveCount() == 0)
            check(ModeStore(ctx).set(AsuMode.OFF))
            return@runBlocking
        }
        val path = "~/asu-proof.txt"
        val chat = AsuChatOrchestrator(AppDatabase.getInstance(ctx), prefs)
        val messages = mutableListOf<String>()
        val listener = object : ChatOrchestratorListener {
            override fun onUserMessageAdded(text: String) = Unit
            override fun onAiMessageAdded(text: String) { messages.add(text) }
            override fun onAiMessageUpdated(text: String) = Unit
            override fun onSpeechRequested(text: String) = Unit
            override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
        }
        suspend fun say(text: String): String {
            messages.clear()
            chat.handleMessage(text, ctx, listener)
            return messages.single()
        }
        val jobs = AppDatabase.getInstance(ctx).termuxJobDao()
        suspend fun writes() = jobs.getRecentJobs(100).filter { it.stepId == "file-effect" }
        suspend fun learned() = chat.memoryManager.listDVerifiedExperiences(action = ToolRegistry.RUN_TERMUX_SCRIPT)
        val identities = java.io.File(ctx.filesDir, "h09-verified-ids")
        suspend fun checkRetained(count: Int, initial: Boolean = false) {
            val entries = learned()
            val ids = entries.map { FileGoal.digest(it.toString()) }.sorted()
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            val rows = AppDatabase.getInstance(ctx).dVerifiedMemoryWriteDao().countProfileExperiences(
                com.example.asu.memory.DVerifiedMemoryWriteDao.profileDigestOf(scope.profileId))
            val generation = com.example.asu.policy.AuthorizationGeneration.snapshot()
            val diagnostic = "phase=$phase visible=${entries.size} stored=$rows generation=$generation"
            check(entries.size == count && ids.distinct().size == count) { diagnostic }
            if (initial) identities.writeText(ids.joinToString("\n"))
            else check(ids == identities.readLines()) { "Experience identity mismatch. $diagnostic" }
        }
        if (phase == "terminal-r1") {
            val db = AppDatabase.getInstance(ctx)
            val dao = db.plannerDao()
            val id = "r1-terminal"
            val file = "~/asu-r1-proof.txt"
            val goal = "Hapus file $file di Termux"
            val step = PlanStep("remove",goal,"runTermux","rm $file")
            prefs.termuxSafeMode = false
            try {
                // Disposable AVD only. Never overwrite a pre-existing object.
                val prepared = CompletableDeferred<ActionResult>()
                val setup = executor.executeRunTermuxScript(ctx,
                    "set -euC\n[ ! -e $file ] && [ ! -L $file ] || exit 42\nprintf R1 > $file",
                    "Fixture R1","h09","prepare-r1") { prepared.complete(it) }
                check(setup.isDispatched || prepared.isCompleted)
                check(withTimeout(25000) { prepared.await() }.isSuccess)
                val sequence = 37L
                val row = PlannerEntity(id,goal,PlannerStatus.READY,PlannerEntity.serializeSteps(listOf(step)),
                    stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"",requestSequence=sequence)).toString())
                check(ManagedPlan.publish(db,ctx,row,prefs.currentChatHistoryScope()))
                val planner = MultiStepPlanner(dao,actionExecutor=executor)
                val result = planner.executeQueuedPlan(row,ctx)
                check(result.status == PlannerStatus.WAITING_RESULT || result.goalVerified) { "R1 initial ${result.status}" }
                withTimeout(45000) {
                    chat.withCurrentConversationScope {
                        chat.runStageFollowUp(id,sequence,id,result.status,goal,false,1,0,0,"",ctx,listener)
                    }
                }
                val saved = requireNotNull(dao.getTask(id))
                val journal = jobs.getRecentJobs(30).filter { it.taskId == id }
                val effects = journal.filter { it.stepId == step.stepId }
                val checks = journal.filter { it.stepId.startsWith("remove:probe:") }
                check(saved.status == PlannerStatus.SUCCEEDED && messages.size == 1 &&
                    messages.single().contains("Tujuan selesai")) {
                    "R1 stored=${saved.status} probes=${checks.size} mutations=${effects.size} publications=${messages.size}"
                }
                check(effects.single().exitCode == 0 && checks.size == 4 && journal.size == 5)
                check(checks.single { it.stepId == "remove:probe:before" }.exitCode == 0)
                check(checks.single { it.stepId == "remove:probe:after" }.exitCode == 1)
                check(planner.validateTerminalSuccess(saved,ctx) == null)
                check(jobs.getRecentJobs(30).filter { it.taskId == id } == journal)
                val absent = runCommand("test -e $file","audit-r1")
                check(absent.status == ActionStatus.FAILED && absent.exitCode == 1)
            } finally {
                prefs.termuxSafeMode=true
                check(ModeStore(ctx).set(AsuMode.OFF))
            }
            return@runBlocking
        }
        if (phase == "resume-read") {
            val db = AppDatabase.getInstance(ctx)
            val dao = db.plannerDao()
            val owner = requireNotNull(prefs.currentChatHistoryScope())
            // Confirm an actual read after reboot, separately from the task under test.
            val prior = runCommand("test -e ~/asu-copy.txt", "resume-precondition")
            check(prior.isSuccess && prior.exitCode == 0)
            // Publish this new READY fixture only after the process-start scan of old work.
            // Otherwise that independent owner can claim it during the negative Chat check.
            withTimeout(30000) { PendingWorkResumer.awaitCurrentScan() }
            val id = "ch16-read"
            val yesterday = YesterdayWork.period().last
            val previous = PlanStep("already","cek awal","runTermux","test -e ~/asu-copy.txt",
                status=PlannerStatus.SUCCEEDED,dispatchStarted=true,result="selesai sebelumnya")
            val remaining = PlanStep("remaining","cek berkas","runTermux","test -e ~/asu-proof.txt",
                dependencies=listOf("already"),dispatchStarted=false)
            val goal = "Periksa keberadaan dua berkas di Termux"
            val row = PlannerEntity(id,goal,PlannerStatus.READY,PlannerEntity.serializeSteps(listOf(previous,remaining)),
                currentStepIndex=1,createdAt=yesterday,updatedAt=yesterday,
                stageChainState=StageChainStore.toJson(ChainState(id,goal,false,1,0,0,"")).toString())
            check(ManagedPlan.publish(db,ctx,row,owner))
            check("kemarin" in say("Tinjau tugas kemarin"))
            check(dao.getTask(id) == row && jobs.latestForStep(id,"remaining") == null)
            val held = say("Periksa daya dulu. Bila di atas 100%, teruskan tugas kemarin")
            check("Syarat di atas 100%" in held && "ditahan" in held)
            check(dao.getTask(id) == row && jobs.latestForStep(id, "remaining") == null)
            val reply = say("Lanjutkan tugas kemarin")
            check("Diperiksa 1 dari 1" in reply) { reply }
            // Wait for the provider callback without submitting a second command.
            val finished = withTimeoutOrNull(30000) {
                while (jobs.latestForStep(id,"remaining")?.isTerminal != true) delay(100)
                true
            }
            val after = requireNotNull(dao.getTask(id))
            check(after.parseSteps().first().result == previous.result)
            val observed = requireNotNull(jobs.latestForStep(id,"remaining")) {
                "checkpoint=${after.status} step=${after.parseSteps().last().status} dispatch=${after.parseSteps().last().dispatchStarted}"
            }
            check(finished == true && observed.command == remaining.target) { "pending or unexpected read: ${observed.status}" }
            val binding = requireNotNull(com.example.asu.data.TermuxJobManager.binding(db,observed))
            check(binding.attempt == 1L && binding.key.length == 64)
            check(observed.exitCode == 0 && observed.status == "SUCCEEDED") {
                val reason = when {
                    "izin berubah" in observed.summary -> "admission"
                    "receiver" in observed.summary -> "callback"
                    "Layanan" in observed.summary -> "service"
                    else -> "other"
                }
                "read status=${observed.status} plan=${after.status} reason=$reason"
            }
            say("Teruskan tugas kemarin")
            val guarded = say("Cek baterai dulu. Kalau di atas 0%, lanjutkan pekerjaan kemarin")
            check("Syarat di atas 0%" in guarded && "ditahan" !in guarded)
            check(jobs.getRecentJobs(60).filter { it.taskId == id } == listOf(observed))
            check(ModeStore(ctx).set(AsuMode.OFF))
            return@runBlocking
        }
        if (phase == "without-grant") {
            check(ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") ==
                android.content.pm.PackageManager.PERMISSION_DENIED)
            check(identities.readLines().size == 4 && writes().size == 4)
            check(learned().isEmpty())
            check(ModeStore(ctx).set(AsuMode.OFF))
            return@runBlocking
        }
        if (phase == "evidence" || phase == "withdrawn") {
            val before = writes()
            check(before.size == 4)
            val list = say("Daftar bukti berkas Termux").lines().filter { it.startsWith("#") }
            check(list.size == if (phase == "evidence") 4 else 3) { "history size " + list.size }
            val update = list.single { " · UPDATE · " in it }.substringBefore(" ")
            check("D terverifikasi" in say("Lihat bukti berkas Termux $update"))
            check("tepat satu efek" in say("Cek pemulihan jaringan lokal"))
            if (phase == "evidence") {
                check(say("Lihat bukti berkas Termux terakhir").contains("D terverifikasi"))
                prefs.termuxSafeMode = false
                try {
                    check("sekarang cocok" in say("Periksa ulang hasil Termux $update"))
                    val checkNow = say("Periksa ulang hasil Termux tadi")
                    check(checkNow.contains("sekarang cocok")) { checkNow }
                    val next = say("Cek lagi hasil Termux tadi, jika cocok pilih cadangan yang cocok untuk ~/asu-proof.txt antara ~/asu-missing.txt dan ~/asu-copy.txt di Termux")
                    check("pertama tidak terbaca" in next && "Salinan kedua cocok" in next) { next }
                    checkRetained(4)
                    check(learned().size == 4)
                    val retained = learned().filterNot { it.target.startsWith("file-DELETE-") }
                    check(retained.size == 3)
                    val revoke = say("Cabut bukti berkas Termux terakhir")
                    check(revoke.contains("dicabut")) { revoke }
                    check(learned().toSet() == retained.toSet())
                    identities.writeText(retained.map { FileGoal.digest(it.toString()) }.sorted().joinToString("\n"))
                } finally { prefs.termuxSafeMode = true }
            }
            checkRetained(3)
            check(learned().size == 3)
            check(say("Lihat bukti berkas Termux terakhir").contains("Tidak ada bukti"))
            check(writes() == before)
            check(ModeStore(ctx).set(AsuMode.OFF))
            return@runBlocking
        }
        if (InstrumentationRegistry.getArguments().getString("phase") == "revoked") {
            check(ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") ==
                android.content.pm.PackageManager.PERMISSION_DENIED)
            val journal = AppDatabase.getInstance(ctx).termuxJobDao()
            val before = journal.getRecentJobs(20)
            check(before.isNotEmpty())
            chat.handleMessage("Periksa berkas $path di Termux", ctx, listener)
            check(messages.single().contains("Izin RUN_COMMAND belum tersedia"))
            check(journal.getRecentJobs(20) == before)
            check(TermuxBridge.getActiveCount() == 0)
            check(ActionApprovalManager.getPendingRequests().isEmpty())
            check(ModeStore(ctx).set(AsuMode.OFF))
            return@runBlocking
        }
        check(TermuxReadiness.inspect(ctx).contains("Layanan dan izin")) { TermuxReadiness.inspect(ctx) }
        chat.handleMessage("Periksa berkas $path di Termux", ctx, listener)
        check(messages.single().contains("jalur tersedia")) { messages.single() }
        val exists = runCommand("test -e $path", "read")
        check(exists.isSuccess && exists.exitCode == 0 && exists.stdout.isBlank()) { "exists ${exists.status} ${exists.exitCode}" }
        val missing = runCommand("test -e ~/asu-missing.txt", "missing")
        check(missing.status == ActionStatus.FAILED && missing.exitCode == 1) { "missing ${missing.status} ${missing.exitCode}" }
        val plan = TermuxOutcomeObservationPolicy.Plan(TermuxOutcomeObservationPolicy.Kind.WRITE_FILE,
            path, "sha256sum $path")
        val observer = TermuxOutcomeObserver { _, cmd, _, step -> runCommand(cmd, step) }
        val evidence = requireNotNull(observer.capture(ctx, plan, "h09", "inspect", "after"))
        check(evidence.exists == true && evidence.value == "a8e0505835c5df2ce1ca2cb0ef7038b9018bba07a96201d7d117ad3e9df70e47")
        for ((digest, verdict) in listOf(evidence.value to "berkas cocok", "0".repeat(64) to "berbeda")) {
            messages.clear()
            chat.handleMessage("Verifikasi berkas $path di Termux sha256 $digest", ctx, listener)
            check(messages.single().contains(verdict)) { "Digest verdict: ${messages.single()}" }
        }
        messages.clear()
        chat.handleMessage("Bandingkan berkas ~/asu-proof.txt dan ~/asu-copy.txt di Termux", ctx, listener)
        check(messages.single().contains("cocok pada dua pemeriksaan")) { messages.single() }
        val steps = AppDatabase.getInstance(ctx).termuxJobDao().getRecentJobs(30)
            .filter { it.stepId.startsWith("digest-") }
        check(steps.map { it.taskId }.distinct().size == 1)
        check(steps.map { it.stepId }.sorted() == (1..4).map { "digest-$it" })
        check(steps.all { it.exitCode == 0 && it.status == "SUCCEEDED" })
        for ((first, second, choice, count) in listOf(
            listOf("copy", "other", "pertama", "4"), listOf("other", "copy", "kedua", "5"))) {
            messages.clear()
            chat.handleMessage("Pilih cadangan yang cocok untuk $path antara ~/asu-$first.txt dan ~/asu-$second.txt di Termux", ctx, listener)
            check(messages.single().contains("Salinan $choice cocok")) { messages.single() }
            val journal = AppDatabase.getInstance(ctx).termuxJobDao().getRecentJobs(50)
            val group = journal.filter { it.stepId.startsWith("copy-") }.groupBy { it.taskId }.values
                .single { it.size == count.toInt() }
            check(group.all { it.status == "SUCCEEDED" && it.exitCode == 0 })
            check(group.map { it.stepId }.sorted() == (1..count.toInt()).map { "copy-$it" })
            if (choice == "pertama") check(group.none { "asu-other" in it.command })
        }
        val gated = "Bandingkan berkas $path dan ~/asu-copy.txt di Termux. Jika cocok, periksa ~/asu-other.txt"
        check("ketiga berbeda" in say(gated))
        check("ketiga tidak dibaca" in say(gated.replace("asu-copy","asu-other").substringBefore("periksa") + "periksa ~/asu-copy.txt"))
        val groups = jobs.getRecentJobs(40).filter { it.stepId.startsWith("conditional-") }.groupBy { it.taskId }.values
        check(groups.map { it.size }.sorted() == listOf(4,8))
        check(groups.single { it.size == 4 }.none { "asu-copy" in it.command })
        check(!TermuxBridge.validateCommand(ctx, "touch ~/unexpected").first)
        check(com.example.asu.data.TermuxJobManager.latestStatus(ctx).contains("Kode keluar 0"))
        check("tepat satu efek" in say("Uji tanda terima jaringan lokal"))
        val create = "Buat berkas ~/asu-catatan.txt di Termux berisi Kenari"
        check(say(create).contains("Ditahan"))
        check(chat.memoryManager.setMemoryEnabled(true))
        prefs.termuxSafeMode = false
        try {
            suspend fun authorize(text: String, expected: String = "terverifikasi dua kali") {
                val before = writes()
                val preview = say(text)
                check("Ketik setujui berkas" in preview) { preview }
                check(writes() == before)
                val agree = preview.substringAfter("Ketik ")
                val outcome = say(agree)
                check(expected in outcome) {
                    "Effect: $outcome " + jobs.getRecentJobs(6).map { Triple(it.stepId, it.status to it.exitCode, it.stderr.takeIf { e -> e.trim().matches(Regex("ASU_FILE_[a-z]+")) }) }
                }
                check(say(agree).contains("tidak berlaku"))
            }
            authorize(create)
            authorize(create, "sudah sesuai")
            // Same objective without a provider name. Preview must precede the read, and
            // approval verifies that the postcondition already holds without writing.
            val previousEffects = writes()
            val previousJournal = jobs.getRecentJobs(10)
            val implicitPreview = say("Buat berkas ~/asu-catatan.txt berisi Kenari")
            check("home privat Termux" in implicitPreview && "Ketik setujui berkas" in implicitPreview)
            check(jobs.getRecentJobs(10) == previousJournal)
            val consent = implicitPreview.substringAfter("Ketik ")
            check("sudah sesuai" in say(consent))
            check("tidak berlaku" in say(consent))
            check(writes() == previousEffects)
            authorize("Hapus file ~/asu-catatan.txt di Termux jika isinya Merak", "berbeda")
            authorize("Perbarui berkas ~/asu-catatan.txt di Termux dari Kenari menjadi Merak")
            authorize("Salin berkas ~/asu-catatan.txt ke ~/asu-duplikat.txt di Termux")
            check(say("Bandingkan berkas ~/asu-catatan.txt dan ~/asu-duplikat.txt di Termux").contains("cocok pada dua"))
            val priorWrites = writes()
            val comparison = say("Periksa hasil pekerjaan Termux sebelumnya. Kalau berkasnya sudah benar, lanjutkan pemeriksaan cadangannya tanpa membuat ulang.")
            check("~/asu-catatan.txt · sesuai" in comparison && "~/asu-duplikat.txt · sesuai" in comparison) {
                "CH15 conditional comparison incomplete"
            }
            check(writes() == priorWrites)
            authorize("Hapus berkas ~/asu-duplikat.txt di Termux jika isinya Merak")
            val removed = runCommand("test -e ~/asu-duplikat.txt", "removed")
            check(removed.status == ActionStatus.FAILED && removed.exitCode == 1)
            val survivor = runCommand("sha256sum ~/asu-catatan.txt", "survivor")
            check(survivor.isSuccess && survivor.stdout.startsWith(FileGoal.digest("Merak") + "  "))
            val effects = writes()
            check(effects.size == 4 && effects.map { it.taskId }.distinct().size == 4)
            check(effects.all { it.status == "SUCCEEDED" && it.command == "[Termux · berkas kerja]" })
            checkRetained(4, initial = true)
            check(learned().size == 4) { "E1 entries: ${learned().size}" }
        } finally { prefs.termuxSafeMode = true }
        check(TermuxBridge.getActiveCount() == 0)
        check(ModeStore(ctx).set(AsuMode.OFF))
    }
}
