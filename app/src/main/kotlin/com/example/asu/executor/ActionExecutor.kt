package com.example.asu.executor

import com.example.asu.core.FailureSignal
import android.content.Context
import com.example.asu.policy.OpenClaim
import com.example.asu.policy.ActionApprovalRequest
import com.example.asu.policy.TaskGrantStore
import android.content.Intent
import com.example.asu.core.DiagnosticLog as Log
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.accessibility.MediaSessionPlaybackProbe
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.monitor.InteractionSession
import com.example.asu.monitor.ModeGate
import com.example.asu.core.ModeGateDecision
import com.example.asu.discovery.Handler
import com.example.asu.discovery.isCurrentInstallation
import com.example.asu.discovery.sameInstallation
import com.example.asu.monitor.OneShotGrantStore
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.ActionApprovalNotifier
import com.example.asu.policy.ApprovalRequestStatus
import com.example.asu.policy.ApprovalStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import com.example.asu.observe.ScreenGuard
import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.CameraOpaqueUiPolicy
import com.example.asu.observe.MusicPlaybackEvidence
import com.example.asu.observe.MusicPlaybackTargetStore
import com.example.asu.metrics.LocalMetrics
import com.example.asu.verifier.VerifyTextResult
import com.example.asu.verifier.verifyTextVisible
import java.util.Locale

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * Compatibility aliases: the canonical execution contracts live in core.
 */
typealias ActionStatus = com.example.asu.core.ActionStatus
typealias ActionResult = com.example.asu.core.ActionResult

/**
 * Eksekutor aksi kontrol perangkat melalui AccessibilityService dan Termux:
 * - Dilindungi oleh Global Lock (ReentrantLock dengan tryLock timeout) untuk mencegah konkurensi.
 * - Memeriksa mode AsuMode.ON dan menegakkan Policy (HardBlock, NeedApproval, Fail-Closed) pada setiap aksi.
 * - Menangani eksekusi Termux dengan pelaporan status akurat (tidak mengklaim sukses jika hanya dispatch).
 * - Dibatasi maksimal 400 node dan 32 level kedalaman untuk penelusuran accessibility.
 */
class ActionExecutor(
    private val serviceProvider: () -> ASuAccessibilityService? = { ASuAccessibilityService.instance },
    private val modeProvider: (Context) -> AsuMode = { ctx -> ModeStore(ctx).get() },
    private val policyChecker: (String?, Context) -> Policy.Decision = { pkg, ctx ->
        Policy.decide(pkg, ApprovalStore(ctx), PackageRulesStore(ctx))
    },
) {
    private val oneShotExecution = ThreadLocal<Boolean>()
    private val termuxActionExecutor by lazy {
        TermuxActionExecutor(
            modeProvider = modeProvider,
            oneShotExecutionProvider = { oneShotExecution.get() == true },
            modeGateResult = { context, action, target ->
                modeGateResult(context, action, target)
            },
            verifyPolicy = { action, target, packageName, context, details, taskId, stepId ->
                verifyPolicy(action, target, packageName, context, details, taskId, stepId)
            },
            executionLock = executionLock
        )
    }
    private val readPathActionExecutor by lazy {
        ReadPathActionExecutor(
            modeGateResult = { context, action, target ->
                modeGateResult(context, action, target)
            }
        ) { context, command, details, taskId, stepId, callback ->
            executeRunTermux(context, command, details, taskId, stepId, callback)
        }
    }
    private val accessibilityNodeActionExecutor by lazy {
        AccessibilityNodeActionExecutor(
            runGuarded = { action, block -> runGuardedActionResult(action, block) },
            policyCheck = { action, target, packageName, context, details, taskId, stepId, riskContext ->
                verifyPolicy(action, target, packageName, context, details, taskId, stepId, riskContext)
            }
        )
    }

    private val intentGestureActionExecutor by lazy {
        IntentGestureActionExecutor(
            runGuarded = { action, block -> runGuardedActionResult(action, block) },
            policyCheck = { action, target, packageName, context, details, taskId, stepId, riskContext ->
                verifyPolicy(action, target, packageName, context, details, taskId, stepId, riskContext)
            }
        )
    }


    private val developerWorkspaceExecutor by lazy {
        DeveloperWorkspaceActionExecutor(
            modeProvider,
            { InteractionSession(it) },
            { oneShotExecution.get() == true && ModeGate.isScreenInteractive(it) }
        ) { context, script, details, taskId, stepId, callback ->
            executeRunTermuxScript(context, script, details, taskId, stepId, callback)
        }
    }

    private val webActionExecutor by lazy {
        WebActionExecutor(
            modeGateResult = { context, action, target, consumeMonitorWebPage ->
                modeGateResult(context, action, target, consumeMonitorWebPage)
            }
        )
    }

    private fun modeGateResult(
        context: Context,
        action: String,
        target: String,
        consumeMonitorWebPage: Boolean = false
    ): ActionResult? {
        if (!com.example.asu.ExecutionControl.allowed(context))
            return ActionResult(ActionStatus.REJECTED, "Pengiriman ditahan. Periksa Aktivitas.", action, target)
        if (oneShotExecution.get() == true) {
            return if (ModeGate.isScreenInteractive(context)) null else ActionResult(
                ActionStatus.REJECTED,
                "Izin satu-kali dibatalkan karena layar terkunci atau padam.",
                action = action,
                target = target,
                modeGateDecision = ModeGateDecision.SCREEN_REQUIRED
            )
        }
        val mode = try { modeProvider(context) } catch (_: Exception) { AsuMode.OFF }
        val session = try { InteractionSession(context) } catch (_: Exception) { null }
        val decision = try {
            ModeGate.authorize(mode, ModeGate.forTool(action), session, ModeGate.isScreenInteractive(context))
        } catch (_: Exception) {
            if (mode == AsuMode.MONITOR) ModeGateDecision.SESSION_REQUIRED else ModeGateDecision.MODE_OFF
        }
        if (decision != ModeGateDecision.ALLOW) {
            val status = if (decision == ModeGateDecision.SESSION_REQUIRED ||
                decision == ModeGateDecision.SCREEN_REQUIRED) ActionStatus.NEED_APPROVAL
                else ActionStatus.REJECTED
            val message = if (decision == ModeGateDecision.UNSUPPORTED_ACTION) {
                "Aksi tidak dikenal: $action"
            } else ModeGate.message(decision)
            return ActionResult(status, message, action = action, target = target, modeGateDecision = decision)
        }
        if (consumeMonitorWebPage && mode == AsuMode.MONITOR) {
            val consumed = try { session?.consumeMonitorWebPage() == true } catch (_: Exception) { false }
            if (!consumed) return ActionResult(
                ActionStatus.REJECTED,
                "Batas MONITOR: 1 halaman.",
                action = action,
                target = target
            )
        }
        return null
    }



    /**
     * Memverifikasi post-condition UI setelah aksi.
     * Tidak mengubah kebijakan/Package dan tidak menjalankan ulang aksi.
     * Jika service atau package aktif tidak dapat dipastikan, hasilnya UNKNOWN.
     */
    suspend fun verifyVisibleText(
        expectedText: String,
        expectedPackage: String = "",
        timeoutMs: Long = 3_000L,
        exact: Boolean = false
    ): VerifyTextResult {
        if (expectedText.isBlank()) return VerifyTextResult.UNKNOWN
        // Hook uji: menggantikan verifikasi teks UI nyata (pola sama dengan
        // [screenObserverOverride]). Dipakai untuk menguji jalur pemulihan langkah
        // RESULT_UNKNOWN tanpa AccessibilityService.
        verifyTextOverride?.let { return it(expectedText, expectedPackage, timeoutMs, exact) }
        val service = serviceProvider() ?: return VerifyTextResult.UNKNOWN
        val packageName = expectedPackage.ifBlank {
            try {
                service.rootInActiveWindow?.packageName?.toString().orEmpty()
            } catch (_: Exception) {
                ""
            }
        }
        if (packageName.isBlank()) return VerifyTextResult.UNKNOWN

        return try {
            verifyTextVisible(
                service = service,
                expected = expectedText,
                expectedPackage = packageName,
                timeoutMs = timeoutMs.coerceIn(1_000L, 30_000L),
                exact = exact
            )
        } catch (e: Exception) {
            Log.w(TAG, "Verifikasi UI tidak dapat diselesaikan", e)
            VerifyTextResult.UNKNOWN
        }
    }

    private val screenObservationExecutor by lazy { ScreenObservationExecutor(serviceProvider) }

    /** Hook uji kompatibilitas: menggantikan pembacaan layar nyata. */
    var screenObserverOverride: (() -> com.example.asu.observe.ScreenDigest?)?
        get() = screenObservationExecutor.observationOverride
        set(value) { screenObservationExecutor.observationOverride = value }

    /**
     * Hook uji: menggantikan [verifyVisibleText]. Mengembalikan hasil verifikasi teks
     * tanpa AccessibilityService nyata. Tidak pernah diaktifkan di produksi.
     */
    internal var verifyTextOverride: ((String, String, Long, Boolean) -> VerifyTextResult)? = null

    /** Snapshot layar terkini (paket di depan + teks terlihat); null bila Accessibility tidak aktif atau layar tak terbaca. */
    fun observeScreen(): com.example.asu.observe.ScreenDigest? = screenObservationExecutor.observeScreen()

    /** Alat observeScreen untuk AI: hanya membaca dan mengikuti ModeGate. */
    fun executeObserveScreen(context: Context, expectedPackage: String? = null): ActionResult {
        val admission = com.example.asu.ExecutionControl.ticket(context)
        modeGateResult(context, ToolRegistry.OBSERVE_SCREEN, "")?.let { return it }
        val digest = observeScreen()
            ?: return ActionResult(ActionStatus.FAILED, "Layar tidak dapat dibaca (layanan aksesibilitas tidak aktif atau layar kosong).", action = ToolRegistry.OBSERVE_SCREEN, target = "")

        // System-level playback evidence from MediaSession, not AudioManager.
        // isMusicActive() is true for ANY audio stream (including other apps) and
        // says nothing about the song, so it can never prove music playback.
        // Pemilihan sesi bersifat target-aware: [expectedPackage] yang sama dengan
        // baseline dipakai agar observasi tidak pernah menggantikan pemutar target
        // dengan aplikasi lain yang kebetulan sedang memutar.
        val playbackState = try {
            MediaSessionPlaybackProbe.current(context.applicationContext ?: context, expectedPackage)
        } catch (error: Exception) {
            Log.w(TAG, "MUSIC_SESSION_CHECK_FAILED", error)
            MusicPlaybackEvidence.PlaybackState.Unavailable
        }
        if (!com.example.asu.ExecutionControl.valid(context, admission))
            return ActionResult(ActionStatus.REJECTED, "Sesi observasi berubah.", ToolRegistry.OBSERVE_SCREEN)
        val observation = digest.render() +
            "\n" + MusicPlaybackEvidence.renderEvidence(playbackState)
        return ActionResult(
            ActionStatus.SUCCEEDED,
            observation,
            action = ToolRegistry.OBSERVE_SCREEN,
            target = "",
            packageName = digest.packageName
        )
    }

    /**
     * Package pemutar target untuk observasi verifikasi musik (`musicPlayback`), diambil
     * dari target yang benar-benar di-resolve planner. Hanya berlaku untuk langkah
     * observasi verifikasi musik; observasi lain tetap tanpa target agar tidak mengubah
     * perilaku. Mengembalikan null bila target tak pasti (probe lalu gagal-tertutup).
     */
    private fun resolveMusicExpectedPackage(taskId: String, target: String): String? {
        if (taskId.isBlank() || !target.equals("musicPlayback", ignoreCase = true)) return null
        return MusicPlaybackTargetStore.get(taskId)
    }

    private val notificationObservationExecutor by lazy { NotificationObservationExecutor() }

    /** Reads recent notifications only after the user granted Android Notification Access. */
    fun executeObserveNotifications(context: Context, target: String = ""): ActionResult {
        modeGateResult(context, ToolRegistry.OBSERVE_NOTIFICATIONS, target)?.let { return it }
        return notificationObservationExecutor.execute(
            target = target,
            accessEnabled = com.example.asu.accessibility.NotificationAccessStatus.isEnabled(context),
            listenerConnected = com.example.asu.accessibility.NotificationObservationStore.isListenerConnected()
        ) { limit -> com.example.asu.accessibility.NotificationObservationStore.render(limit) }
    }

    fun getCurrentScreenTexts(): List<String> = screenObservationExecutor.getCurrentScreenTexts()

    private val executionLock: ReentrantLock get() = globalExecutionLock


    internal fun verifyPolicy(
        action: String,
        target: String,
        packageName: String?,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        installation: com.example.asu.discovery.Handler? = null,
        deferOpen: Boolean = false,
        onDecision: (Policy.Decision) -> Unit = {}
    ): ActionResult? {
        if (!com.example.asu.ExecutionControl.allowed(context))
            return ActionResult(ActionStatus.REJECTED, "Pengiriman ditahan. Periksa Aktivitas.", action, target)
        if (packageName == null || !Policy.isValidPackageName(packageName)) {
            val safePkg = Redactor.redact(packageName ?: "(kosong)")
            return ActionResult(
                status = ActionStatus.REJECTED,
                message = "Ditolak: Package $safePkg tidak valid atau tidak diketahui (fail-closed)",
                action = action,
                target = target,
                packageName = packageName
            )
        }

        if (Policy.isCoreHardBlocked(packageName)) {
            val safePkg = Redactor.redact(packageName)
            return ActionResult(
                status = ActionStatus.REJECTED,
                message = "Ditolak: Package $safePkg diblokir permanen oleh sistem keamanan (HardBlock).",
                action = action,
                target = target,
                packageName = packageName
            )
        }

        val decision = try {
            policyChecker(packageName, context)
        } catch (e: Exception) {
            val safeErr = Redactor.redact("Pemeriksaan kebijakan gagal: ${e.message}")
            Log.e(TAG, safeErr, e)
            return ActionResult(
                status = ActionStatus.REJECTED,
                message = "Ditolak: Pemeriksaan kebijakan gagal untuk package $packageName (fail-closed)",
                action = action,
                target = target,
                packageName = packageName
            )
        }

        onDecision(decision)
        // MONITOR membedakan aksi berisiko dari aktivitas biasa pada aplikasi yang sama.
        // Jika aplikasi juga memerlukan approval paket, satu persetujuan spesifik aksi
        // memenuhi kedua syarat sekaligus—tanpa prompt ganda dan tanpa bypass TaskGrant.
        val currentMode = try { modeProvider(context) } catch (_: Exception) { AsuMode.OFF }
        val riskReason = when (currentMode) {
            AsuMode.MONITOR ->
                com.example.asu.policy.HighImpactActionClassifier.reason(action, target, riskContext)
            AsuMode.ON ->
                com.example.asu.policy.HighImpactActionClassifier.purchaseReason(action, target)
            AsuMode.OFF -> null
        }

        when (decision) {
            is Policy.Decision.HardBlock -> {
                val safeReason = Redactor.redact(decision.reason)
                val safePkg = Redactor.redact(packageName)
                Log.w(TAG, "Aksi dibatalkan: Package $safePkg masuk daftar HardBlock ($safeReason)")
                return ActionResult(
                    status = ActionStatus.REJECTED,
                    message = "Ditolak: Package $safePkg diblokir permanen ($safeReason)",
                    action = action,
                    target = target,
                    packageName = packageName
                )
            }
            is Policy.Decision.NeedApproval -> {
                return checkAndConsumeOrRequestApproval(
                    action, target, packageName, riskReason ?: decision.reason, details, context, taskId, stepId,
                    installation = installation, deferOpen = deferOpen, forceActionApproval = riskReason != null
                )
            }
            is Policy.Decision.Allowed, is Policy.Decision.AllowedByApproval -> {
                if (riskReason != null) {
                    return checkAndConsumeOrRequestApproval(
                        action, target, packageName, riskReason, details, context, taskId, stepId,
                        installation = installation, deferOpen = deferOpen, forceActionApproval = true
                    )
                }
            }
        }
        return null
    }

    private fun checkAndConsumeOrRequestApproval(
        action: String,
        target: String,
        packageName: String,
        reason: String,
        details: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        installation: com.example.asu.discovery.Handler? = null,
        deferOpen: Boolean = false,
        forceActionApproval: Boolean = false
    ): ActionResult? {
        val safeReason = Redactor.redact(reason)
        val safeTarget = Redactor.redact(target)
        val safeDetails = Redactor.redact(details)

        // Aplikasi yang disebut pengguna dalam perintahnya = izin untuk tugas ini (HardBlock tidak pernah lolos di sini).
        if (!forceActionApproval && com.example.asu.policy.TaskGrantStore.isGranted(context, taskId, packageName)) {
            Log.i(TAG, "Aksi diizinkan oleh izin tugas (perintah pengguna): $action pada $packageName")
            return null
        }

        if (if (deferOpen) ActionApprovalManager.approvedOpen(target, packageName, details, taskId, stepId) != null
            else ActionApprovalManager.consumeApproval(action, target, packageName, details, taskId, stepId)) {
            Log.i(TAG, "Aksi disetujui via ActionApprovalManager (single-use): $action pada $safeTarget ($packageName)")
            // Approval tindakan bersifat single-use; jangan mengubahnya menjadi izin paket persisten.
            return null
        } else {
            Log.w(TAG, "Aksi ditahan: Tindakan $action pada $packageName butuh persetujuan ($safeReason)")
            val activePending = ActionApprovalManager.findActivePendingRequest(action, target, packageName, details, taskId, stepId)
            val req = if (activePending != null) {
                activePending
            } else {
                val newReq = ActionApprovalManager.createRequest(
                    action = action,
                    target = target,
                    packageName = packageName,
                    reason = safeReason,
                    installation = installation,
                    openMode = if (installation != null) modeProvider(context) else null,
                    details = details,
                    taskId = taskId,
                    stepId = stepId
                )
                LocalMetrics.recordApprovalRequest(context)
                ActionApprovalNotifier.notifyApprovalNeeded(context, newReq)
                newReq
            }
            val detailMsg = if (safeDetails.isNotBlank()) " [Detail: $safeDetails]" else ""
            return ActionResult(
                status = ActionStatus.NEED_APPROVAL,
                message = "Persetujuan diperlukan (ID: ${req.requestId.takeLast(6)}): Tindakan $action pada $safeTarget ($packageName)$detailMsg butuh izin ($safeReason)",
                action = action,
                target = target,
                packageName = packageName
            )
        }
    }



    fun executeClickText(
        text: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String = ""
    ): ActionResult = accessibilityNodeActionExecutor.executeClickText(text, details, taskId, stepId, riskContext)

    fun executeTypeText(
        text: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): ActionResult = accessibilityNodeActionExecutor.executeTypeText(text, details, taskId, stepId)

    fun executeScroll(
        direction: String,
        details: String = "",
        taskId: String = "",
        stepId: String = ""
    ): ActionResult = accessibilityNodeActionExecutor.executeScroll(direction, details, taskId, stepId)

    fun executeGlobalBack(taskId: String = "", stepId: String = ""): ActionResult =
        accessibilityNodeActionExecutor.executeGlobalBack(taskId, stepId)


    fun executeOpenApp(
        appName: String,
        details: String = "",
        context: Context? = null,
        taskId: String = "",
        stepId: String = "",
        policyPrechecked: Boolean = false,
        preResolvedPackage: String? = null
    ): ActionResult {
        val ctx = context ?: serviceProvider()?.applicationContext
            ?: return ActionResult(ActionStatus.FAILED, "Konteks aplikasi tidak tersedia.")
        return openBound(ctx, "Buka $appName", appName, details, taskId, stepId, preResolvedPackage, true) { true }
    }

    fun executeOpenUri(
        rawUri: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String = ""
    ): ActionResult = intentGestureActionExecutor.executeOpenUri(rawUri, context, details, taskId, stepId, riskContext)

    fun executeTapAt(
        target: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = intentGestureActionExecutor.executeTapAt(target, context, taskId, stepId, riskContext, onAsyncResult)

    fun executeSwipe(
        target: String,
        details: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = intentGestureActionExecutor.executeSwipe(
        target, details, context, taskId, stepId, riskContext, onAsyncResult
    )


    fun executeRunTermux(
        context: Context,
        command: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = termuxActionExecutor.executeRunTermux(
        context, command, details, taskId, stepId, onAsyncResult
    )

    fun executeRunTermuxScript(
        context: Context,
        script: String,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = termuxActionExecutor.executeRunTermuxScript(
        context, script, details, taskId, stepId, onAsyncResult
    )

    /**
     * Satu grant hanya membuka satu call chain sinkron. Mode global tetap OFF.
     * Policy, HardBlock, ScreenGuard, dan approval tambahan tetap berlaku.
     */
    fun executeActionWithOneShot(
        action: String,
        target: String,
        context: Context,
        details: String,
        grantId: String,
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        if (oneShotExecution.get() == true) {
            return ActionResult(ActionStatus.REJECTED, "Grant satu-kali tidak boleh bertingkat.", action = action, target = target)
        }
        if (!ModeGate.isScreenInteractive(context)) {
            return ActionResult(
                ActionStatus.REJECTED,
                "Izin satu-kali dibatalkan karena layar terkunci atau padam.",
                action = action,
                target = target,
                modeGateDecision = ModeGateDecision.SCREEN_REQUIRED
            )
        }
        val ticket = com.example.asu.ExecutionControl.ticket(context)
        val consumed = try { OneShotGrantStore(context).consume(grantId, action, target, details) }
            catch (_: Exception) { false }
        if (!consumed) {
            return ActionResult(
                ActionStatus.REJECTED,
                "Izin satu-kali tidak valid, kedaluwarsa, sudah digunakan, atau mode telah berubah.",
                action = action,
                target = target,
                modeGateDecision = ModeGateDecision.MODE_OFF
            )
        }
        oneShotExecution.set(true)
        return try {
            com.example.asu.ExecutionControl.bound(ticket) {
                executeAction(action, target, context, details, onAsyncResult = onAsyncResult)
            }
        } finally {
            oneShotExecution.remove()
        }
    }

    /**
     * Titik masuk tunggal untuk mengeksekusi aksi terurai.
     */
    fun executeAction(
        action: String,
        target: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = executeActionInternal(
        action, target, context, details, taskId, stepId, "", onAsyncResult
    )

    /**
     * Single-action entry point that preserves the user's original intent for
     * MONITOR high-impact classification. Existing callers keep the compatible
     * executeAction overload when no semantic context is available.
     */
    internal val launchChoices = com.example.asu.discovery.Choices()

    internal fun resumeOpen(context: Context, request: ActionApprovalRequest): ActionResult =
        openBound(context, "Buka ${request.target}", request.target, request.details,
            request.taskId, request.stepId, request.packageName, true, request) { request.isValid || request.status == ApprovalRequestStatus.CONSUMED }

    internal fun openLocal(
        context: Context, text: String, target: String, details: String, active: () -> Boolean
    ): ActionResult = openBound(context, text, target, details, "", "", null, false, active = active)

    private fun openBound(
        context: Context, text: String, target: String, details: String, task: String, step: String,
        pinned: String?, legacy: Boolean, resume: ActionApprovalRequest? = null,
        risk: String = text, active: () -> Boolean
    ): ActionResult {
        val action = ToolRegistry.OPEN_APP
        val admission = com.example.asu.ExecutionControl.ticket(context)
        fun refused() = ActionResult(ActionStatus.REJECTED, "Ditolak. Izin atau tujuan berubah.", action, target)
        if (target.isBlank()) return ActionResult(ActionStatus.FAILED, "Nama aplikasi tidak boleh kosong.", action, target)
        modeGateResult(context, action, target)?.let { return it }
        if (com.example.asu.discovery.LocalRequests.clarification(risk) != null ||
            com.example.asu.discovery.LocalRequests.clarification(text) != null) return refused()
        if (executionLock.isHeldByCurrentThread || !executionLock.tryLock()) return refused()
        try {
            val revision = OpenClaim.snapshot()
            val service = serviceProvider()
            val mode = modeProvider(context)
            val live = {
                com.example.asu.ExecutionControl.valid(context, admission) && active() && !Thread.currentThread().isInterrupted && serviceProvider() === service &&
                    modeProvider(context) == mode && modeGateResult(context, action, target) == null
            }
            val direct = pinned ?: target.takeIf { legacy && Policy.isValidPackageName(it) }
            if (direct != null && (Policy.isCoreHardBlocked(direct) ||
                Policy.isValidPackageName(target) && target != direct)) return refused()
            var approved: ActionApprovalRequest? = null
            var soft = false
            val finalCheck: (String) -> Boolean = { id ->
                when (val current = policyChecker(id, context)) {
                    is Policy.Decision.HardBlock -> false
                    is Policy.Decision.NeedApproval -> soft && current.packageName == id &&
                        (approved != null || TaskGrantStore.isGranted(context, task, id))
                    is Policy.Decision.AllowedByApproval -> current.packageName == id
                    is Policy.Decision.Allowed -> true
                }
            }
            // Recheck mandate, mode, policy and the reserved approval at the last
            // pre-dispatch boundary. Service identity is deliberately excluded: a
            // local OPEN remains valid when accessibility is unavailable. The policy
            // probe is skipped when no OpenClaim revision changed after admission.
            var claimRevision = revision
            val finalAuthorization: (String, Handler?) -> Boolean = { id, handler ->
                active() && !Thread.currentThread().isInterrupted &&
                    modeProvider(context) == mode && modeGateResult(context, action, target) == null &&
                    (OpenClaim.snapshot() == claimRevision || finalCheck(id)) &&
                    (approved?.let { ActionApprovalManager.claimStillValid(it, handler) } ?: true) &&
                    com.example.asu.ExecutionControl.valid(context, admission)
            }
            var claimGranted = false
            val claim: (Handler) -> Boolean = { handler ->
                LaunchBoundary.reached("acquire")
                val granted = OpenClaim.acquire(revision, { handler.isCurrentInstallation(context) }) {
                    approved?.let { ActionApprovalManager.claimOpen(it, handler) } ?: true
                }
                if (granted) {
                    claimGranted = true
                    LaunchBoundary.reached("afterClaim")
                    // acquire() advances the revision exactly once on success.
                    // Any later OpenClaim.change() must force a fresh policy read.
                    claimRevision = revision + 1
                }
                granted
            }
            val launch = LocalLaunch(context, service, launchChoices, finalCheck, claim, finalAuthorization)
            val request = direct?.let { "Buka $it" } ?: text
            val result = launch.run(request, target, live) { pkg ->
                if (direct != null && direct != pkg) return@run refused()
                val key = if (legacy) target else pkg
                val handler = launch.boundHandler ?: return@run refused()
                approved = ActionApprovalManager.approvedOpen(key, pkg, details, task, step)
                val approval = approved
                if (resume != null && (approval !== resume || resume.installation?.sameInstallation(handler) != true)) return@run refused()
                if (approval?.openMode?.let { it != mode } == true) return@run refused()
                if (approval != null && !ActionApprovalManager.bindOpenInstallation(approval, handler)) return@run refused()
                val denial = verifyPolicy(action, key, pkg, context, details, task, step, risk,
                    installation = handler, deferOpen = true, onDecision = { soft = it is Policy.Decision.NeedApproval })
                if (denial != null) return@run denial
                if (service == null && mode == AsuMode.ON && oneShotExecution.get() != true &&
                    task.isBlank() && (!legacy || resume?.installation == handler) && com.example.asu.discovery.LocalRequests.parse(text)?.purpose ==
                        com.example.asu.discovery.Purpose.OPEN) null
                else guardDirectUiAction(action, target, risk)?.copy(
                    message = "Aku belum bisa memastikan layar aman untuk membuka aplikasi.")
            }
            val claimedApproval = approved
            if (claimGranted && claimedApproval != null) {
                if (launch.dispatchState == com.example.asu.discovery.Dispatch.DISPATCHED)
                    ActionApprovalManager.markConsumed(claimedApproval.requestId)
                else
                    ActionApprovalManager.markRejected(claimedApproval.requestId)
            }
            // An inaccessible catalog cannot authorize a launch. Still return the policy
            // decision and retire any one-shot grant for this failed legacy attempt.
            if (legacy && direct != null && launch.boundHandler == null && resume == null && active()) {
                verifyPolicy(action, target, direct, context, details, task, step, risk)?.let { return it }
                if (service == null && task.isNotBlank()) return ActionResult(ActionStatus.FAILED,
                    "Service aksesibilitas tidak aktif dan aplikasi tujuan belum terlihat.", action, target, direct,
                    missingBeforeLaunch = result.missingBeforeLaunch)
            }
            return result
        } catch (_: Exception) {
            return refused()
        } finally {
            executionLock.unlock()
        }
    }

    fun executeActionWithRiskContext(
        action: String,
        target: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String,
        preResolvedPackage: String? = null,
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = executeActionInternal(
        action, target, context, details, taskId, stepId, riskContext, onAsyncResult, preResolvedPackage
    )

    private fun executeActionInternal(
        action: String,
        target: String,
        context: Context,
        details: String,
        taskId: String,
        stepId: String,
        riskContext: String,
        onAsyncResult: ((ActionResult) -> Unit)?,
        preResolvedPackage: String? = null
    ): ActionResult {
        // Validasi argumen lokal dilakukan sebelum observasi layar agar kesalahan input
        // tetap mendapat status yang tepat dan tidak disamarkan sebagai layar tidak pasti.
        if (action == ToolRegistry.OPEN_APP && target.isBlank()) {
            return ActionResult(ActionStatus.FAILED, "Nama aplikasi tidak boleh kosong.", action = action, target = target)
        }
        if (action == ToolRegistry.CLICK_TEXT && target.isBlank()) {
            return ActionResult(ActionStatus.FAILED, "Teks klik tidak boleh kosong.", action = action, target = target)
        }
        if (action in setOf(ToolRegistry.OPEN_URI, ToolRegistry.TAP_AT, ToolRegistry.SWIPE) && target.isBlank()) {
            return ActionResult(ActionStatus.REJECTED, "Target URI/gesture tidak boleh kosong.", action = action, target = target)
        }

        // Semua aksi eksternal melewati ModeGate sebelum Policy dapat membuat approval
        // atau ScreenGuard membaca keadaan aplikasi lain.
        modeGateResult(context, action, target)?.let { return it }

        if (action == ToolRegistry.OPEN_APP)
            return openBound(context, "Buka $target", target, details, taskId, stepId, preResolvedPackage, true, risk = riskContext.ifBlank { "Buka $target" }) { true }
        guardDirectUiAction(action, target, riskContext)?.let { return it }
        return dispatchAction(action, target, context, details, taskId, stepId, onAsyncResult, riskContext, preResolvedPackage)
    }

    /**
     * Jalur planner setelah pemeriksaan ScreenGuard eksplisit. Dipisahkan agar aksi UI
     * tunggal dari AI tetap melewati guard, tanpa melakukan snapshot ganda pada planner.
     */
    fun executeActionAfterScreenGuard(
        action: String,
        target: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        riskContext: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult {
        modeGateResult(context, action, target)?.let {
            return if (action==ToolRegistry.WEB_SEARCH) it.copy(failureSignal=FailureSignal.EXPORT_DENIED) else it
        }
        return dispatchAction(action, target, context, details, taskId, stepId, onAsyncResult, riskContext)
    }

    private fun dispatchAction(
        action: String,
        target: String,
        context: Context,
        details: String,
        taskId: String,
        stepId: String,
        onAsyncResult: ((ActionResult) -> Unit)?,
        riskContext: String = "",
        preResolvedPackage: String? = null
    ): ActionResult {
        return when (action) {
            ToolRegistry.CLICK_TEXT -> executeClickText(target, details, taskId, stepId, riskContext)
            ToolRegistry.TYPE_TEXT -> executeTypeText(target, details, taskId, stepId)
            ToolRegistry.SCROLL -> executeScroll(target, details, taskId, stepId)
            ToolRegistry.GLOBAL_BACK -> executeGlobalBack(taskId, stepId)
            ToolRegistry.OPEN_APP -> openBound(context, "Buka $target", target, details, taskId, stepId, preResolvedPackage, true, risk = riskContext.ifBlank { "Buka $target" }) { true }
            ToolRegistry.OPEN_URI -> executeOpenUri(target, context, details, taskId, stepId, riskContext)
            ToolRegistry.TAP_AT -> executeTapAt(target, context, taskId, stepId, riskContext, onAsyncResult)
            ToolRegistry.SWIPE -> executeSwipe(target, details, context, taskId, stepId, riskContext, onAsyncResult)
            ToolRegistry.RUN_TERMUX -> executeRunTermux(context, target, details, taskId, stepId, onAsyncResult)
            ToolRegistry.RUN_TERMUX_SCRIPT -> executeRunTermuxScript(context, target, details, taskId, stepId, onAsyncResult)
            ToolRegistry.WEB_SEARCH -> executeWebSearch(target, context)
            ToolRegistry.WEB_OPEN -> executeWebOpen(target, context)
            ToolRegistry.OBSERVE_SCREEN -> executeObserveScreen(context, resolveMusicExpectedPackage(taskId, target))
            ToolRegistry.OBSERVE_NOTIFICATIONS -> executeObserveNotifications(context, target)
            ToolRegistry.READ_FILE, ToolRegistry.LIST_DIR -> executeReadPath(action, target, context, details, taskId, stepId, onAsyncResult)
            ToolRegistry.WRITE_FILE -> executeDeveloperWrite(target, details, context, taskId, stepId, onAsyncResult)
            ToolRegistry.APPEND_FILE -> executeDeveloperAppend(target, details, context, taskId, stepId, onAsyncResult)
            ToolRegistry.GIT -> executeDeveloperGit(target, details, context, taskId, stepId, onAsyncResult)
            ToolRegistry.RUN_TESTS -> executeDeveloperTests(target, details, context, taskId, stepId, onAsyncResult)
            else -> ActionResult(
                status = ActionStatus.REJECTED,
                message = "Aksi tidak dikenal: $action",
                action = action,
                target = target
            )
        }
    }

    private fun guardDirectUiAction(action: String, target: String, riskContext: String): ActionResult? {
        if (action !in DIRECT_UI_GUARDED_ACTIONS) return null
        val digest = try { observeScreen() } catch (_: Exception) { null }
            ?: return ActionResult(ActionStatus.RESULT_UNKNOWN,
                "Snapshot layar tidak tersedia; aSu tidak menjalankan '$action'. Perlu observeScreen dan layanan Aksesibilitas aktif.",
                action = action, target = target)
        if (digest.packageName.isBlank()) {
            return ActionResult(ActionStatus.RESULT_UNKNOWN,
                "Identitas aplikasi aktif tidak dapat dipastikan; aksi '$action' dibatalkan.",
                action = action, target = target, packageName = digest.packageName)
        }
        val verdict = ScreenGuard.assess(digest)
        if (verdict.blocked) {
            return ActionResult(ActionStatus.RESULT_UNKNOWN,
                "Layar terhalang sebelum '$action': ${verdict.reason}. Aksi tidak dijalankan; perlu INSPECT.\n${digest.render()}",
                action = action, target = target, packageName = digest.packageName)
        }
        if (digest.lines.isEmpty()) {
            if (allowsOpaqueCameraTap(action, target, riskContext, digest)) return null
            return ActionResult(ActionStatus.RESULT_UNKNOWN,
                "Snapshot layar tidak lengkap; aksi '$action' dibatalkan untuk mencegah salah sasaran.",
                action = action, target = target, packageName = digest.packageName)
        }
        if (action == ToolRegistry.CLICK_TEXT && !ScreenGuard.containsVisibleTarget(digest, target)) {
            return ActionResult(ActionStatus.FAILED,
                "Teks \"$target\" tidak ditemukan pada layar aktif setelah observasi. Gunakan hanya label yang benar-benar terlihat.",
                action = action, target = target, packageName = digest.packageName, failureSignal = FailureSignal.MISSING_LABEL)
        }
        return null
    }

    /** The only textless-screen exception: a bounded shutter target on a known or declared camera UI. */
    fun allowsOpaqueCameraTap(action: String, target: String, userGoal: String, digest: ScreenDigest): Boolean {
        if (action != ToolRegistry.TAP_AT) return false
        val service = serviceProvider() ?: return false
        val metrics = try { service.resources.displayMetrics } catch (_: Exception) { return false }
        return CameraOpaqueUiPolicy.resolveTapForContext(
            service, digest, target, userGoal, metrics.widthPixels, metrics.heightPixels
        ) != null
    }

    fun executeDeveloperWrite(
        path: String,
        content: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = developerWorkspaceExecutor.executeWrite(path, content, context, taskId, stepId, onAsyncResult)

    fun executeDeveloperAppend(
        path: String,
        content: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = ActionResult(
        ActionStatus.REJECTED,
        "appendFile belum didukung oleh jalur Termux ini. Tidak ada perintah dikirim. " +
            "Jika hasil sebelumnya belum pasti, periksa berkas dengan izin baca sebelum melanjutkan.",
        action = ToolRegistry.APPEND_FILE, target = path
    )

    fun executeDeveloperGit(
        workspace: String,
        rawCommand: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = developerWorkspaceExecutor.executeGit(workspace, rawCommand, context, taskId, stepId, onAsyncResult)

    fun executeDeveloperTests(
        workspace: String,
        rawCommand: String,
        context: Context,
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = developerWorkspaceExecutor.executeTests(workspace, rawCommand, context, taskId, stepId, onAsyncResult)

    /** readFile/listDir: dijalankan lewat Termux (read-only) setelah jalur divalidasi. */
    fun executeReadPath(
        action: String,
        path: String,
        context: Context,
        details: String = "",
        taskId: String = "",
        stepId: String = "",
        onAsyncResult: ((ActionResult) -> Unit)? = null
    ): ActionResult = readPathActionExecutor.executeReadPath(
        action, path, context, details, taskId, stepId, onAsyncResult
    )

    /** Membaca halaman HTTPS publik melalui komponen web read-only. */
    fun executeWebOpen(url: String, context: Context): ActionResult =
        webActionExecutor.executeWebOpen(url, context)

    /** Pencarian web read-only melalui komponen web. */
    fun executeWebSearch(query: String, context: Context): ActionResult =
        webActionExecutor.executeWebSearch(query, context)

    // Kompatibilitas mundur dengan metode boolean lama
    fun clickText(text: String): Boolean = executeClickText(text).isSuccess
    fun typeText(text: String): Boolean = executeTypeText(text).isSuccess
    fun scroll(direction: String): Boolean = executeScroll(direction).isSuccess
    fun globalBack(): Boolean = executeGlobalBack().isSuccess
    fun openApp(appName: String): Boolean = executeOpenApp(appName).isSuccess

    private inline fun runGuardedActionResult(
        action: String,
        block: (ASuAccessibilityService) -> ActionResult
    ): ActionResult? {
        val acquired = try {
            executionLock.tryLock(5, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }

        if (!acquired) {
            Log.w(TAG, "Aksi dibatalkan: Traversal lock sedang digunakan aksi lain (timeout).")
            return ActionResult(ActionStatus.FAILED, "Aksi dibatalkan: Antrean eksekusi sibuk (timeout lock).", failureSignal = FailureSignal.BUSY)
        }

        try {
            val service = serviceProvider() ?: run {
                Log.w(TAG, "Aksi dibatalkan: ASuAccessibilityService belum aktif atau instance null")
                return null
            }
            val context = service.applicationContext ?: service
            modeGateResult(context, action, "")?.let { return it }

            try {
                service.setTaskRunning(true)
            } catch (e: Exception) {
                Log.w(TAG, "Gagal menyetel task running flag", e)
            }

            return try {
                block(service)
            } finally {
                try {
                    service.setTaskRunning(false)
                } catch (e: Exception) {
                    Log.e(TAG, "Gagal mematikan task running flag", e)
                }
            }
        } finally {
            executionLock.unlock()
        }
    }

    companion object {
        private val DIRECT_UI_GUARDED_ACTIONS = setOf(
            ToolRegistry.OPEN_APP,
            ToolRegistry.OPEN_URI,
            ToolRegistry.TAP_AT,
            ToolRegistry.SWIPE,
            ToolRegistry.CLICK_TEXT,
            ToolRegistry.TYPE_TEXT,
            ToolRegistry.SCROLL,
            ToolRegistry.GLOBAL_BACK
        )
        private const val TAG = "ActionExecutor"
        const val MAX_TRAVERSAL_NODES = ScreenObservationExecutor.MAX_TRAVERSAL_NODES
        const val MAX_TRAVERSAL_DEPTH = 32
        private const val CLICK_MAX_ATTEMPTS = 10
        private const val CLICK_RETRY_DELAY_MS = 700L

        private val globalExecutionLock = ReentrantLock()

        val default = ActionExecutor()

        fun clickText(text: String): Boolean = default.clickText(text)
        fun typeText(text: String): Boolean = default.typeText(text)
        fun scroll(direction: String): Boolean = default.scroll(direction)
        fun globalBack(): Boolean = default.globalBack()
        fun openApp(appName: String): Boolean = default.openApp(appName)
        fun executeAction(
            action: String,
            target: String,
            context: Context,
            details: String = "",
            taskId: String = "",
            stepId: String = "",
            onAsyncResult: ((ActionResult) -> Unit)? = null
        ): ActionResult = default.executeAction(
            action = action,
            target = target,
            context = context,
            details = details,
            taskId = taskId,
            stepId = stepId,
            onAsyncResult = onAsyncResult
        )

        fun executeAction(
            action: String,
            target: String,
            context: Context,
            onAsyncResult: ((ActionResult) -> Unit)?
        ): ActionResult = default.executeAction(
            action = action,
            target = target,
            context = context,
            details = "",
            taskId = "",
            stepId = "",
            onAsyncResult = onAsyncResult
        )
    }
}