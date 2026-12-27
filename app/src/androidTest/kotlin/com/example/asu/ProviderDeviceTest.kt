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
        check(ModeStore(ctx).set(AsuMode.ON))
        val prefs = UserPrefs(ctx)
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.termuxSafeMode = true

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
            check(first.isDispatched || reply.isCompleted) { "$step initial ${first.status}" }
            return withTimeout(25000) { reply.await() }
        }
        val phase = InstrumentationRegistry.getArguments().getString("phase").orEmpty()
        if (phase.startsWith("start-")) {
            // A test-owned named pipe blocks the real child until the host intervenes.
            // The runner is intentionally terminated externally while awaiting the result.
            runCommand("sha256sum ~/asu-fifo", phase)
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
        check(!TermuxBridge.validateCommand(ctx, "touch ~/unexpected").first)
        check(com.example.asu.data.TermuxJobManager.latestStatus(ctx).contains("Kode keluar 0"))
        check(TermuxBridge.getActiveCount() == 0)
        check(ModeStore(ctx).set(AsuMode.OFF))
    }
}
