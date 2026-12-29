package com.example.asu.planner

import com.example.asu.core.ActionEvidence
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.policy.LiveAttempt
import com.example.asu.policy.ProofKind
import com.example.asu.policy.SingleActionProof
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Structured evidence for goals whose value is an outcome, not an action.
 *
 * The record keeps the task/step correlation, the claimed outcome, the target,
 * the evidence source, the action and observation timestamps, and the validation
 * result. A valid record is the only thing that can turn a SUCCEEDED step into a
 * proven outcome; the action result message alone is never enough.
 */
internal data class OutcomeEvidence(
    val version: Int = 1,
    val taskId: String,
    val stepId: String,
    val outcomes: Set<String>,
    val target: String,
    val source: String,
    val observedAt: Long,
    val actionAt: Long,
    val actionFingerprint: String,
    val valid: Boolean,
    val reason: String = "",
    val detail: String = "",
    /** v2 binds the evidence to the authoritative user mandate, not only the step. */
    val goalFingerprint: String = "",
    val operationBinding: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("version", version)
        put("taskId", taskId)
        put("stepId", stepId)
        put("outcomes", JSONArray(outcomes.toList()))
        put("target", target)
        put("source", source)
        put("observedAt", observedAt)
        put("actionAt", actionAt)
        put("actionFingerprint", actionFingerprint)
        put("valid", valid)
        put("reason", reason)
        put("detail", detail)
        put("goalFingerprint", goalFingerprint)
        if (operationBinding.isNotEmpty()) put("operationBinding", operationBinding)
    }

    companion object {
        fun fromJson(raw: String?): OutcomeEvidence? {
            if (raw.isNullOrBlank()) return null
            return try {
                val json = JSONObject(raw)
                val outcomesJson = json.optJSONArray("outcomes")
                val outcomes = buildSet {
                    if (outcomesJson != null) {
                        for (i in 0 until outcomesJson.length()) {
                            outcomesJson.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                }
                OutcomeEvidence(
                    version = json.optInt("version", 1),
                    taskId = json.optString("taskId", ""),
                    stepId = json.optString("stepId", ""),
                    outcomes = outcomes,
                    target = json.optString("target", ""),
                    source = json.optString("source", ""),
                    observedAt = json.optLong("observedAt", 0L),
                    actionAt = json.optLong("actionAt", 0L),
                    actionFingerprint = json.optString("actionFingerprint", ""),
                    valid = json.optBoolean("valid", false),
                    reason = json.optString("reason", ""),
                    detail = json.optString("detail", ""),
                    goalFingerprint = json.optString("goalFingerprint", ""),
                    operationBinding = json.optString("operationBinding", "")
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Separates action evidence from outcome evidence.
 *
 * Android accepting a click proves only that the control was pressed. A message is
 * not sent because a "Kirim" button was tapped, a photo is not stored because a
 * "Galeri" label appeared, and a deletion is not proven by generic new text. For
 * goals with an explicit outcome, the plan must carry evidence that is new,
 * relevant, task-correlated, and specific to the outcome being claimed.
 */
internal object OutcomeEvidencePolicy {
    const val VERIFIED_MARKER = "post-condition UI terverifikasi"

    const val SOURCE_UI_STATUS = "UI_STATUS_TEXT"
    const val SOURCE_MEDIASTORE = "MEDIASTORE_CORRELATED"
    const val SOURCE_TERMUX_INDEPENDENT = "TERMUX_INDEPENDENT"
    const val SOURCE_PERSISTENCE_PROVIDER = "PERSISTENCE_PROVIDER"
    const val SOURCE_NONE = "NONE"

    const val MAX_EVIDENCE_AGE_MS = 30 * 60_000L
    const val MAX_ACTION_TO_OBSERVATION_MS = 120_000L

    private enum class DeliveryState { SENT, DELIVERED, READ }

    private data class DeliveryMatch(val state: DeliveryState, val text: String)

    private val SENT_STATUS = Regex(
        """\b(terkirim|sent|dikirim|berhasil dikirim|message sent)\b""",
        RegexOption.IGNORE_CASE
    )
    private val DELIVERED_STATUS = Regex(
        """\b(delivered|sampai|diterima|received)\b""",
        RegexOption.IGNORE_CASE
    )
    private val READ_STATUS = Regex(
        """\b(dibaca|read)\b""",
        RegexOption.IGNORE_CASE
    )
    private val NEGATED_STATUS_PREFIX = Regex(
        """\b(?:belum|tidak|gagal|batal|dibatalkan|failed|not|never|unsent|undelivered|unread|tanpa|sedang|sending|pending|queued|waiting|menunggu|tertunda|processing|in\s+progress|dalam\s+proses)\b(?:\s+[\p{L}\p{N}]+){0,4}\s*$""",
        RegexOption.IGNORE_CASE
    )
    private val CLAUSE_BOUNDARY = Regex("""[.!?;,]|\b(?:but|tapi|tetapi|namun|and|dan|lalu|kemudian)\b""")
    private val DELETE_CONFIRM = Regex(
        """\b(dihapus|terhapus|deleted|removed|penghapusan berhasil|delete successful|berhasil dihapus)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PAYMENT_CONFIRM = Regex(
        """\b(pembayaran berhasil|transaksi berhasil|pembelian berhasil|pesanan berhasil|pesanan dibuat|pesanan dikonfirmasi|order confirmed|order placed|order successful|payment successful|payment confirmed|payment completed|checkout berhasil|berhasil dibayar|paid)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PUBLISH_CONFIRM = Regex(
        """\b(dipublikasikan|terbit|published|posting berhasil|berhasil diunggah|uploaded|shared|dibagikan|berhasil diposting)\b""",
        RegexOption.IGNORE_CASE
    )
    private val GENERIC_COMMIT_CONFIRM = Regex(
        """\b(berhasil|sukses|success|completed|confirmed|dikonfirmasi|selesai)\b""",
        RegexOption.IGNORE_CASE
    )
    private val TRANSACTION_ID = Regex(
        """\b(?:id|no|nomor|order|transaksi|invoice|ref)\s*[:#-]?\s*[A-Z0-9][A-Z0-9-]{3,}\b""",
        RegexOption.IGNORE_CASE
    )
    private val AMOUNT = Regex("""\b(?:rp|idr|usd|\$)\s?[\d.,]+\b""", RegexOption.IGNORE_CASE)
    private val NEW_VALUE = Regex(
        """\b(?:menjadi|jadi|to|ke|=|:)\s+([\p{L}\p{N}][\p{L}\p{N}._-]{1,40})""",
        RegexOption.IGNORE_CASE
    )
    private val GOAL_MESSAGE = Regex(
        """\b(?:pesan|message|chat)\s+(.+?)\s+\b(?:ke|kepada|to|for)\b\s+(.+?)(?:\s+\b(?:dari|from)\b.*)?$""",
        RegexOption.IGNORE_CASE
    )
    private val GOAL_RECIPIENT = Regex(
        """\b(?:ke|kepada|to|for)\s+([\p{L}\p{N}][\p{L}\p{N}._-]{0,40})(?:\s+\b(?:dari|from)\b|$)""",
        RegexOption.IGNORE_CASE
    )

    private val ACTION_WORDS = setOf(
        "kirim", "kirimkan", "mengirim", "mengirimkan", "send", "sending", "balas", "membalas", "reply",
        "hapus", "menghapus", "delete", "remove", "erase",
        "bayar", "membayar", "bayarkan", "transfer", "checkout", "beli", "membeli", "belikan", "buy",
        "purchase", "order", "memesan", "pesan",
        "posting", "post", "publish", "terbitkan", "publikasikan", "unggah", "upload",
        "ubah", "mengubah", "ganti", "mengganti", "edit", "update", "perbarui", "memperbarui",
        "set", "simpan", "menyimpan", "save",
        "ambil", "mengambil", "jepret", "menjepret", "take", "capture", "shoot", "fotokan"
    )
    private val FILLER_WORDS = setOf(
        "yang", "untuk", "dari", "dengan", "pada", "dalam", "atau", "dan", "lalu", "kemudian",
        "tolong", "mohon", "ke", "di", "ini", "itu", "baru", "saya", "aku", "gue", "gua",
        "the", "a", "an", "to", "from", "with", "and", "then", "please", "sekarang",
        "menjadi", "jadi"
    )
    private val MESSAGE_GENERIC_WORDS = setOf(
        "pesan", "message", "chat", "whatsapp", "wa", "telegram", "sms", "email", "gmail",
        "kontak", "contact"
    )
    private val IGNORED_WORDS = ACTION_WORDS + FILLER_WORDS + MESSAGE_GENERIC_WORDS

    /**
     * Validates [step] against the post-action evidence available to the planner.
     * Returns null when the goal has no explicit outcome gate. Termux steps require
     * an independent target-state probe, and data changes require an authoritative
     * provider/record read. Action output, UI rows, and toasts are never sufficient.
     * A non-null result is persisted even when invalid, so the rejection reason is
     * auditable and cannot be reinterpreted later as success.
     */
    @Suppress("UNUSED_PARAMETER") // actionMessage is retained for callers/logging; it is never authoritative evidence.
    fun assess(
        taskId: String,
        goal: String,
        step: PlanStep,
        priorSteps: List<PlanStep> = emptyList(),
        preActionLines: List<String>? = null,
        postActionLines: List<String>? = null,
        actionMessage: String = step.result,
        actionEvidence: ActionEvidence? = null,
        actionStartedAt: Long = 0L,
        observedAt: Long = System.currentTimeMillis(),
        actionPackage: String? = null
    ): OutcomeEvidence? {
        val outcomes = GoalCoveragePolicy.outcomesAchievedBy(goal, step)
        if (outcomes.isEmpty()) return null

        val outcomeNames = outcomes.map { it.name }.toSet()
        val base = OutcomeEvidence(
            version = 2,
            taskId = taskId,
            stepId = step.stepId,
            outcomes = outcomeNames,
            target = step.target,
            source = SOURCE_NONE,
            observedAt = observedAt,
            actionAt = actionStartedAt,
            actionFingerprint = actionFingerprint(step),
            valid = false,
            goalFingerprint = goalFingerprint(goal)
        )

        if (taskId.isBlank()) {
            return base.copy(reason = "task ID kosong; evidence tidak dapat dikorelasikan dengan tugas")
        }
        if (step.stepId.isBlank()) {
            return base.copy(reason = "step ID kosong; evidence tidak dapat dikorelasikan dengan aksi")
        }
        if (observedAt <= 0L) {
            return base.copy(reason = "waktu observasi tidak valid")
        }
        if (actionStartedAt <= 0L || observedAt < actionStartedAt) {
            return base.copy(reason = "waktu evidence tidak dapat dikorelasikan dengan waktu aksi")
        }
        if (observedAt - actionStartedAt > MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "evidence berada di luar jendela korelasi aksi")
        }
        val before = linesFromPackage(preActionLines, actionPackage)
        if (outcomes == setOf(GoalCoveragePolicy.RequiredOutcome.PHOTO_CAPTURE)) {
            return assessPhotoCapture(base, step, actionEvidence)
        }
        if (ToolRegistry.isTermuxBacked(step.action)) {
            if (outcomes.size > 1) {
                return base.copy(
                    reason = "satu langkah Termux hanya dapat membuktikan satu outcome konkret; " +
                        "pisahkan langkah agar setiap postcondition diverifikasi"
                )
            }
            return assessTermuxIndependent(base, goal, step, actionEvidence)
        }
        if (GoalCoveragePolicy.RequiredOutcome.COMMIT in outcomes &&
            GoalCoveragePolicy.commitKind(goal, step) == GoalCoveragePolicy.CommitKind.DATA_CHANGE
        ) {
            return assessDataChange(base, goal, step, actionEvidence)
        }
        if (before.isNullOrEmpty()) {
            return base.copy(reason = "snapshot layar sebelum aksi tidak tersedia atau tidak terbaca, sehingga bukti baru tidak dapat dibuktikan")
        }

        val verify = step.verifyText.trim()
        if (verify.isBlank()) {
            return base.copy(reason = "tidak ada post-condition hasil (verifyText kosong); klik/ketuk saja bukan bukti hasil")
        }
        val verifyNorm = normalize(verify)
        if (verifyNorm.isEmpty()) {
            return base.copy(reason = "teks verifikasi tidak mengandung status pengiriman yang dapat dibaca; simbol saja bukan bukti hasil")
        }
        if (GoalCoveragePolicy.isControlLabel(verify)) {
            return base.copy(reason = "teks verifikasi '$verify' hanyalah label kontrol, bukan bukti hasil")
        }
        if (verifyNorm == normalize(step.target)) {
            return base.copy(reason = "teks verifikasi sama dengan target aksi, bukan bukti hasil")
        }
        if (before.any { line -> normalizeLine(line).contains(verifyNorm) }) {
            return base.copy(reason = "teks verifikasi '$verify' sudah terlihat sebelum aksi, bukan bukti hasil baru")
        }

        val observedText = normalize(
            buildString {
                append(verify)
                postActionLines.orEmpty().filter { it.isNotBlank() }.forEach { append(' ').append(it) }
            }
        )
        val priorTargets = priorSteps
            .filter {
                it.stepId != step.stepId &&
                    it.action in setOf(ToolRegistry.TYPE_TEXT, ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT)
            }
            .mapNotNull { it.target.takeIf { value -> value.isNotBlank() } }
            .joinToString(" ")
        val correlationText = normalize("$observedText $priorTargets")
        val targetCandidates = meaningfulTokens(goal, step.description, step.details, step.target)

        if (GoalCoveragePolicy.RequiredOutcome.MESSAGE_SEND in outcomes) {
            return assessMessageSend(
                base, goal, step, priorSteps, before,
                linesFromPackage(postActionLines, actionPackage), verify
            )
        }

        if (GoalCoveragePolicy.RequiredOutcome.COMMIT in outcomes) {
            return assessCommit(
                base = base,
                goal = goal,
                step = step,
                verify = verify,
                correlationText = correlationText,
                targetCandidates = targetCandidates,
                actionEvidence = actionEvidence
            )
        }

        return base.copy(reason = "jenis outcome tidak memiliki validator evidence")
    }

    /**
     * Ledger check used after execution. Only a valid, task-correlated, fresh
     * [OutcomeEvidence] can prove the outcome. A legacy result marker alone is
     * intentionally not accepted for outcome goals.
     */
    fun hasVerifiedEvidence(
        goal: String,
        step: PlanStep,
        taskId: String = "",
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (step.status != PlannerStatus.SUCCEEDED) return false
        val outcomes = GoalCoveragePolicy.outcomesAchievedBy(goal, step)
        if (outcomes.isEmpty()) return false
        val evidence = OutcomeEvidence.fromJson(step.outcomeEvidence) ?: return false
        if (evidence.version != 2) return false
        if (evidence.goalFingerprint != goalFingerprint(goal)) return false
        if (!evidence.valid || evidence.reason.isNotBlank()) return false
        if (evidence.source != SOURCE_UI_STATUS &&
            evidence.source != SOURCE_MEDIASTORE &&
            evidence.source != SOURCE_TERMUX_INDEPENDENT &&
            evidence.source != SOURCE_PERSISTENCE_PROVIDER
        ) return false
        // Source binding is part of the contract: a Termux step can only be proven
        // by an independent target probe, and a data change only by provider read.
        // This also rejects legacy records created before this hardening.
        if (ToolRegistry.isTermuxBacked(step.action) &&
            (evidence.source != SOURCE_TERMUX_INDEPENDENT || evidence.target != step.target)) return false
        if (outcomes.contains(GoalCoveragePolicy.RequiredOutcome.COMMIT) &&
            GoalCoveragePolicy.commitKind(goal, step) == GoalCoveragePolicy.CommitKind.DATA_CHANGE &&
            evidence.source != SOURCE_PERSISTENCE_PROVIDER
        ) return false
        if (evidence.outcomes.isEmpty() || !evidence.outcomes.containsAll(outcomes.map { it.name })) return false
        if (taskId.isBlank() || evidence.taskId.isBlank() || evidence.taskId != taskId) return false
        if (evidence.stepId != step.stepId) return false
        if (evidence.actionFingerprint != actionFingerprint(step)) return false
        if (evidence.observedAt <= 0L || evidence.actionAt <= 0L) return false
        if (evidence.observedAt < evidence.actionAt) return false
        if (evidence.observedAt - evidence.actionAt > MAX_ACTION_TO_OBSERVATION_MS) return false
        if (evidence.observedAt > now + 5_000L) return false
        if (now - evidence.observedAt > MAX_EVIDENCE_AGE_MS) return false
        return true
    }

    internal fun plannerGoalProof(
        goal: String,
        taskId: String,
        step: PlanStep,
        attempt: LiveAttempt,
        now: Long = System.currentTimeMillis()
    ): SingleActionProof? {
        if (!hasVerifiedEvidence(goal, step, taskId, now) || attempt.taskId != taskId ||
            attempt.stepId != step.stepId || attempt.action != step.action || attempt.target != step.target
        ) return null
        val evidence = OutcomeEvidence.fromJson(step.outcomeEvidence) ?: return null
        if (evidence.observedAt < attempt.dispatchedAt) return null
        return SingleActionProof(
            kind = ProofKind.PLAN_OUTCOME, attemptId = attempt.attemptId, operationId = attempt.operationId,
            action = step.action, target = step.target, targetPackage = attempt.targetPackage,
            detail = evidence.actionFingerprint, verifiedAt = evidence.observedAt
        )
    }

    fun hasCameraEvidence(step: PlanStep, evidence: ActionEvidence?): Boolean {
        if (step.action != ToolRegistry.TAP_AT) return false
        if (!step.target.trim().equals("cameraShutter", ignoreCase = true)) return false
        val camera = evidence as? ActionEvidence.CameraCapture ?: return false
        if (camera.correlation != ActionEvidence.CameraCapture.CORRELATION_CORRELATED) return false
        if (camera.mediaStoreRowId <= 0L) return false
        if (camera.actionAt <= 0L || camera.observedAt <= 0L) return false
        if (camera.observedAt < camera.actionAt) return false
        return camera.observedAt - camera.actionAt <= MAX_ACTION_TO_OBSERVATION_MS
    }

    /**
     * Mints the camera proof for a single-action channel. Returns null unless the same
     * rule as [hasCameraEvidence] passes, so a shutter acknowledgement, a preview frame
     * or a MediaStore row from another attempt can never become proof.
     */
    fun cameraProof(
        goal: String,
        action: String,
        target: String,
        result: com.example.asu.core.ActionResult,
        attemptId: String,
        operationId: String,
        observedAt: Long = System.currentTimeMillis()
    ): com.example.asu.policy.SingleActionProof? {
        val step = PlanStep(
            stepId = GoalOutcomeGate.SINGLE_ACTION_STEP_ID,
            description = goal,
            action = action,
            target = target
        )
        if (!hasCameraEvidence(step, result.evidence)) return null
        val camera = result.evidence as? ActionEvidence.CameraCapture ?: return null
        return com.example.asu.policy.SingleActionProof(
            kind = com.example.asu.policy.ProofKind.CAMERA,
            attemptId = attemptId,
            operationId = operationId,
            action = action,
            target = target,
            targetPackage = camera.ownerPackage,
            detail = camera.mediaStoreRowId.toString(),
            verifiedAt = camera.observedAt.takeIf { it > 0L } ?: observedAt
        )
    }

    private fun assessPhotoCapture(
        base: OutcomeEvidence,
        step: PlanStep,
        actionEvidence: ActionEvidence?
    ): OutcomeEvidence {
        if (step.action != ToolRegistry.TAP_AT || !step.target.trim().equals("cameraShutter", ignoreCase = true)) {
            return base.copy(reason = "aksi foto bukan tap rana yang dapat diverifikasi")
        }
        val camera = actionEvidence as? ActionEvidence.CameraCapture
            ?: return base.copy(
                reason = "tidak ada objek evidence kamera bertipe hasil CaptureCorrelation.Correlated; teks MediaStore bukan provenance"
            )
        if (camera.correlation != ActionEvidence.CameraCapture.CORRELATION_CORRELATED) {
            return base.copy(reason = "hasil korelasi kamera bukan CORRELATED")
        }
        if (camera.taskId.isBlank() || camera.taskId != base.taskId) {
            return base.copy(reason = "evidence kamera berasal dari task lain atau tidak memiliki task ID")
        }
        if (camera.stepId.isBlank() || camera.stepId != base.stepId) {
            return base.copy(reason = "evidence kamera berasal dari step lain atau tidak memiliki step ID")
        }
        if (camera.mediaStoreRowId <= 0L) {
            return base.copy(reason = "evidence kamera tidak memiliki MediaStore row ID yang sah")
        }
        if (camera.actionAt <= 0L || camera.observedAt <= 0L || camera.observedAt < camera.actionAt) {
            return base.copy(reason = "waktu aksi/observasi evidence kamera tidak sah")
        }
        if (camera.observedAt - camera.actionAt > MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "evidence kamera berada di luar jendela korelasi aksi")
        }
        if (base.actionAt > 0L && camera.actionAt < base.actionAt - 5_000L) {
            return base.copy(reason = "waktu aksi evidence kamera mendahului aksi langkah ini")
        }
        if (base.actionAt > 0L && camera.actionAt > base.actionAt + MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "waktu aksi evidence kamera terlalu jauh dari aksi langkah ini")
        }
        if (kotlin.math.abs(camera.observedAt - base.observedAt) > 10_000L) {
            return base.copy(reason = "waktu observasi evidence kamera tidak terkorelasi dengan hasil aksi ini")
        }
        return base.copy(
            source = SOURCE_MEDIASTORE,
            actionAt = camera.actionAt,
            observedAt = camera.observedAt,
            valid = true,
            detail = "mediaId=${camera.mediaStoreRowId};rowId=${camera.mediaStoreRowId};correlation=CORRELATED;source=CameraMediaStoreEvidence"
        )
    }

    private fun assessTermuxIndependent(
        base: OutcomeEvidence,
        goal: String,
        step: PlanStep,
        actionEvidence: ActionEvidence?
    ): OutcomeEvidence {
        val plan = TermuxOutcomeObservationPolicy.planFor(goal, step)
            ?: return base.copy(
                reason = "tidak ada independent observer yang sesuai untuk aksi Termux ini; " +
                    "output perintah bukan bukti hasil"
            )
        val state = actionEvidence as? ActionEvidence.TermuxTargetState
            ?: return base.copy(
                reason = "observasi target Termux independen tidak tersedia; stdout/stderr perintah bukan bukti"
            )
        if (state.taskId.isBlank() || state.taskId != base.taskId) {
            return base.copy(reason = "observasi target Termux berasal dari task lain atau tanpa task ID")
        }
        if (state.stepId.isBlank() || state.stepId != base.stepId) {
            return base.copy(reason = "observasi target Termux berasal dari step lain atau tanpa step ID")
        }
        if (state.targetIdentity != plan.targetIdentity) {
            return base.copy(reason = "identitas target observasi tidak cocok dengan target aksi")
        }
        if (state.probeKind != plan.kind.name) {
            return base.copy(reason = "jenis observasi target tidak cocok dengan jenis outcome")
        }
        if (kotlin.math.abs(state.actionAt - base.actionAt) > 5_000L) {
            return base.copy(reason = "waktu aksi observasi tidak terkorelasi dengan langkah ini")
        }
        val before = state.before
            ?: return base.copy(reason = "state target sebelum aksi tidak tersedia; no-op tidak dapat dibedakan dari keberhasilan")
        val after = state.after
            ?: return base.copy(reason = "state target setelah aksi tidak tersedia; output perintah bukan bukti")
        if (before.observedAt <= 0L || after.observedAt <= 0L || after.observedAt < before.observedAt) {
            return base.copy(reason = "waktu observasi target tidak sah")
        }
        if (base.actionAt - before.observedAt > MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "observasi awal Termux kedaluwarsa")
        }
        if (before.observedAt > base.actionAt + 5_000L) {
            return base.copy(reason = "observasi target sebelum aksi dilakukan setelah aksi dimulai")
        }
        if (after.observedAt < base.actionAt || after.observedAt > base.observedAt + 5_000L) {
            return base.copy(reason = "observasi target setelah aksi mendahului aksi langkah ini")
        }
        if (after.observedAt - base.actionAt > MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "observasi target berada di luar jendela korelasi aksi")
        }
        val valid = when (plan.kind) {
            TermuxOutcomeObservationPolicy.Kind.DELETE_FILE ->
                before.exists == true && before.exitCode == 0 &&
                    after.exists == false && after.exitCode == 1
            TermuxOutcomeObservationPolicy.Kind.WRITE_FILE ->
                after.exists == true && after.exitCode == 0 &&
                    after.value.isNotBlank() && after.value == plan.expectedHash &&
                    ((before.exists == false && before.exitCode == 1) ||
                        (before.exists == true && before.exitCode == 0 && before.value.isNotBlank() &&
                            !before.value.equals(after.value, ignoreCase = true)))
            TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT ->
                before.exists == true && after.exists == true &&
                    before.exitCode == 0 && after.exitCode == 0 &&
                    before.value.isNotBlank() && after.value.isNotBlank() &&
                    before.value != after.value
        }
        if (!valid) {
            return base.copy(
                reason = when (plan.kind) {
                    TermuxOutcomeObservationPolicy.Kind.DELETE_FILE ->
                        "target masih ada atau keberadaan sebelum aksi tidak terbukti; perintah tidak membuktikan penghapusan"
                    TermuxOutcomeObservationPolicy.Kind.WRITE_FILE ->
                        "isi/hash file setelah aksi tidak cocok dengan data yang diminta"
                    TermuxOutcomeObservationPolicy.Kind.GIT_COMMIT ->
                        "HEAD repository tidak berubah secara independen; commit belum terbukti"
                }
            )
        }
        return base.copy(
            source = SOURCE_TERMUX_INDEPENDENT,
            observedAt = after.observedAt,
            valid = true,
            detail = "kind=${plan.kind};target=${plan.targetIdentity};" +
                "before=${before.value};after=${after.value};beforeExists=${before.exists};afterExists=${after.exists}"
        )
    }

    private fun assessDataChange(
        base: OutcomeEvidence,
        goal: String,
        step: PlanStep,
        actionEvidence: ActionEvidence?
    ): OutcomeEvidence {
        val newValue = extractNewValue(goal)
            ?: return base.copy(reason = "nilai target baru tidak dapat ditentukan dari tujuan; perubahan data belum dapat dibuktikan")
        val read = actionEvidence as? ActionEvidence.PersistenceRead
            ?: return base.copy(
                reason = "tidak ada pembacaan record otoritatif setelah simpan; UI/form/toast saja bukan bukti persistensi"
            )
        if (!read.authoritative) {
            return base.copy(reason = "sumber persistence bukan otoritatif; UI optimistis tidak membuktikan data tersimpan")
        }
        if (read.taskId.isBlank() || read.taskId != base.taskId) {
            return base.copy(reason = "bukti persistence berasal dari task lain atau tanpa task ID")
        }
        if (read.stepId.isBlank() || read.stepId != base.stepId) {
            return base.copy(reason = "bukti persistence berasal dari step lain atau tanpa step ID")
        }
        val newValueNorm = normalize(newValue)
        if (normalize(read.value) != newValueNorm) {
            return base.copy(reason = "record otoritatif tidak memuat nilai '$newValue' yang diminta")
        }
        if (read.recordId.isBlank() || read.version.isBlank()) {
            return base.copy(reason = "record otoritatif tidak memiliki identitas/versi yang dapat diverifikasi")
        }
        if (normalize(read.previousValue) == newValueNorm) {
            return base.copy(reason = "nilai '$newValue' sudah ada sebelum aksi; perubahan tidak terbukti")
        }
        val created = read.previousValue.isBlank() && read.previousVersion.isBlank()
        if (!created && (read.previousVersion.isBlank() || read.previousVersion == read.version)) {
            return base.copy(reason = "versi record tidak berubah; data lama/optimistis tidak membuktikan persistensi")
        }
        if (read.observedAt <= 0L || read.observedAt < base.actionAt - 5_000L) {
            return base.copy(reason = "waktu pembacaan record tidak terkorelasi dengan aksi")
        }
        if (read.observedAt - base.actionAt > MAX_ACTION_TO_OBSERVATION_MS) {
            return base.copy(reason = "pembacaan record berada di luar jendela korelasi aksi")
        }
        val bindingTokens = meaningfulTokens(goal, step.description, step.details, step.target)
            .filter { it != newValueNorm }
        val identity = normalize("${read.targetIdentity} ${read.recordId}")
        if (bindingTokens.isEmpty() || !bindingTokens.all { containsNormalizedToken(identity, it) }) {
            return base.copy(reason = "record otoritatif tidak terikat pada field/target yang diubah")
        }
        return base.copy(
            source = SOURCE_PERSISTENCE_PROVIDER,
            observedAt = read.observedAt,
            valid = true,
            detail = "kind=DATA_CHANGE;recordId=${read.recordId};version=${read.version};" +
                "previousVersion=${read.previousVersion};newValue=$newValue;fresh=true"
        )
    }

    private fun assessMessageSend(
        base: OutcomeEvidence,
        goal: String,
        step: PlanStep,
        priorSteps: List<PlanStep>,
        beforeLines: List<String>?,
        postActionLines: List<String>?,
        verify: String
    ): OutcomeEvidence {
        val planned = deliveryStateIn(verify)
            ?: return base.copy(reason = "teks verifikasi '$verify' tidak menyebut status pengiriman yang dapat dibandingkan")
        val post = postActionLines.orEmpty().filter { it.isNotBlank() }
        if (post.isEmpty()) {
            return base.copy(reason = "status pengiriman tidak terlihat pada observasi pascaaksi; teks verifyText yang direncanakan bukan bukti")
        }
        if (post.none { deliveryStateIn(normalizeLine(it)) != null }) {
            return base.copy(reason = "status pengiriman tidak muncul pada observasi pascaaksi; teks verifyText yang direncanakan bukan bukti")
        }

        val authoritativePayload = GoalCoveragePolicy.requiredMessagePayload(goal)
        val typedRaw = priorSteps
            .lastOrNull {
                it.stepId != step.stepId &&
                    it.action == ToolRegistry.TYPE_TEXT &&
                    it.target.isNotBlank()
            }
            ?.target
        if (authoritativePayload.isNotBlank() && typedRaw != null &&
            !GoalCoveragePolicy.messagePayloadMatches(goal, typedRaw)
        ) {
            return base.copy(
                reason = "teks yang diketik berbeda dari mandat pengguna; bukti untuk teks lain tidak menutup tujuan"
            )
        }
        val typedMessage = typedRaw?.let(::normalize)?.takeIf { it.isNotBlank() }
        val goalMessage = (authoritativePayload.ifBlank { extractGoalMessage(goal).orEmpty() })
            .let(::normalize)
            .takeIf { it.isNotBlank() }
        val recipients = recipientCandidates(goal, priorSteps, step)
        val messageCandidates = buildList {
            // A mandate payload is authoritative. Typed text is only a fallback when
            // the user did not provide an explicit message body.
            goalMessage?.let(::add)
            if (isEmpty()) typedMessage?.let(::add)
            if (isEmpty()) {
                meaningfulTokens(goal, step.description, step.details)
                    .filterNot { token -> recipients.any { containsNormalizedToken(token, it) } }
                    .forEach(::add)
            }
        }.distinct()
        if (messageCandidates.isEmpty()) {
            return base.copy(reason = "identitas pesan target tidak dapat ditentukan; status pengiriman tidak dapat dikorelasikan")
        }
        if (recipients.isEmpty()) {
            return base.copy(reason = "penerima target tidak dapat ditentukan; status pengiriman tidak dapat dikorelasikan")
        }

        val address = SemanticMessageParser.parse(goal).address
        fun statusAddress(line: String): Boolean {
            val expected = address ?: return false
            val content = if (line.startsWith("[")) line.substringAfter("] ", line) else line
            // An address quoted in the body is not evidence of the recipient.
            if (com.example.asu.identity.RecipientAddress.Evidence().apply {
                    read(authoritativePayload)
                }.mentions(expected)) return false
            return com.example.asu.identity.RecipientAddress.Evidence().apply {
                read(content)
            }.proves(expected)
        }
        val statusLine = post.firstOrNull { line ->
            val normalizedLine = normalizeLine(line)
            deliveryStateIn(normalizedLine) != null &&
                messageCandidates.any { containsNormalizedToken(normalizedLine, it) } &&
                (if (address != null) statusAddress(line)
                 else recipients.any { containsNormalizedToken(normalizedLine, it) })
        } ?: return base.copy(
            reason = "observasi pascaaksi tidak mengikat status pengiriman dengan pesan dan penerima target"
        )
        val observed = deliveryStateIn(normalizeLine(statusLine))
            ?: return base.copy(reason = "status pengiriman pada observasi pascaaksi tidak dapat dibaca")
        if (observed.state != planned.state) {
            return base.copy(
                reason = "status pengiriman yang terlihat (${observed.state}) berbeda dari status yang direncanakan (${planned.state}); status tidak boleh disamakan"
            )
        }
        val alreadyVisible = beforeLines.orEmpty().any { line ->
            normalizeLine(line) == normalizeLine(statusLine) ||
                (address != null && deliveryStateIn(normalizeLine(line))?.state == observed.state &&
                    messageCandidates.any { containsNormalizedToken(normalizeLine(line), it) } && statusAddress(line))
        }
        if (alreadyVisible) {
            return base.copy(reason = "status pengiriman untuk pesan dan penerima ini sudah terlihat sebelum aksi")
        }
        val matchedMessage = messageCandidates.first { containsNormalizedToken(normalizeLine(statusLine), it) }
        val matchedRecipient = address ?: recipients.first { containsNormalizedToken(normalizeLine(statusLine), it) }
        return base.copy(
            source = SOURCE_UI_STATUS,
            valid = true,
            detail = if (address != null) "status=${observed.state};addressMatched=true"
                else "status=${observed.state};message=$matchedMessage;recipient=$matchedRecipient;observed=${normalizeLine(statusLine)}"
        )
    }

    private fun deliveryStateIn(text: String): DeliveryMatch? {
        fun firstPositive(regex: Regex, state: DeliveryState): DeliveryMatch? =
            regex.findAll(text)
                .firstOrNull { !isNegatedStatus(text, it.range.first) }
                ?.let { DeliveryMatch(state, it.value) }

        val candidates = listOfNotNull(
            firstPositive(SENT_STATUS, DeliveryState.SENT),
            firstPositive(DELIVERED_STATUS, DeliveryState.DELIVERED),
            firstPositive(READ_STATUS, DeliveryState.READ)
        )
        return candidates.minByOrNull { text.indexOf(it.text) }
    }

    private fun isNegatedStatus(text: String, statusStart: Int): Boolean {
        val prefix = text.substring(0, statusStart)
        val boundary = CLAUSE_BOUNDARY.findAll(prefix).lastOrNull()?.range?.last ?: -1
        val localPrefix = prefix.substring(boundary + 1).trim()
        return NEGATED_STATUS_PREFIX.containsMatchIn(localPrefix)
    }

    private fun recipientCandidates(
        goal: String,
        priorSteps: List<PlanStep>,
        step: PlanStep
    ): List<String> {
        val fromParser = GoalCoveragePolicy.requiredMessageRecipient(goal)
            .let(::normalize)
            .takeIf { it.isNotBlank() }
        if (fromParser != null) return listOf(fromParser)
        val fromGoal = extractGoalRecipient(goal)?.let(::normalize)?.takeIf { it.isNotBlank() }
        if (fromGoal != null) return listOf(fromGoal)
        return priorSteps
            .filter {
                it.stepId != step.stepId &&
                    it.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT) &&
                    it.target.isNotBlank() &&
                    !GoalCoveragePolicy.isControlLabel(it.target)
            }
            .mapNotNull { normalize(it.target).takeIf(String::isNotBlank) }
            .distinct()
    }

    private fun extractGoalMessage(goal: String): String? =
        GOAL_MESSAGE.find(goal)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trim('.', ',', ';', '!', '?', '"', '\'')
            ?.takeIf { it.isNotBlank() }

    private fun extractGoalRecipient(goal: String): String? =
        GOAL_RECIPIENT.find(goal)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trim('.', ',', ';', '!', '?', '"', '\'')
            ?.takeIf { it.isNotBlank() }

    private fun containsNormalizedToken(normalizedText: String, token: String): Boolean {
        if (normalizedText.isBlank() || token.isBlank()) return false
        val pattern = Regex(
            """(^|[^\p{L}\p{N}])${Regex.escape(token)}([^\p{L}\p{N}]|$)"""
        )
        return pattern.containsMatchIn(normalizedText)
    }

    private fun assessCommit(
        base: OutcomeEvidence,
        goal: String,
        step: PlanStep,
        verify: String,
        correlationText: String,
        targetCandidates: List<String>,
        actionEvidence: ActionEvidence?
    ): OutcomeEvidence {
        val kind = GoalCoveragePolicy.commitKind(goal, step)
        val target = targetCandidates.firstOrNull { correlationText.contains(it) }
        return when (kind) {
            GoalCoveragePolicy.CommitKind.DELETE -> {
                val confirmation = DELETE_CONFIRM.find(verify)
                    ?: return base.copy(reason = "teks verifikasi '$verify' bukan konfirmasi penghapusan yang sah")
                if (target == null) {
                    return base.copy(reason = "konfirmasi penghapusan '${confirmation.value}' tidak menyebut target yang dihapus")
                }
                base.copy(
                    source = SOURCE_UI_STATUS,
                    valid = true,
                    detail = "kind=DELETE;confirmation=${confirmation.value};correlation=$target"
                )
            }
            GoalCoveragePolicy.CommitKind.PAYMENT -> {
                val confirmation = PAYMENT_CONFIRM.find(verify)
                    ?: return base.copy(reason = "teks verifikasi '$verify' bukan konfirmasi transaksi yang sah")
                val correlation = target
                    ?: TRANSACTION_ID.find(correlationText)?.value
                    ?: AMOUNT.find(correlationText)?.value
                    ?: return base.copy(
                        reason = "konfirmasi transaksi '${confirmation.value}' tidak terkait target, nomor transaksi, atau nominal"
                    )
                base.copy(
                    source = SOURCE_UI_STATUS,
                    valid = true,
                    detail = "kind=PAYMENT;confirmation=${confirmation.value};correlation=$correlation"
                )
            }
            GoalCoveragePolicy.CommitKind.PUBLISH -> {
                val confirmation = PUBLISH_CONFIRM.find(verify)
                    ?: return base.copy(reason = "teks verifikasi '$verify' bukan konfirmasi publikasi yang sah")
                if (target == null) {
                    return base.copy(reason = "konfirmasi publikasi '${confirmation.value}' tidak menyebut target yang dipublikasikan")
                }
                base.copy(
                    source = SOURCE_UI_STATUS,
                    valid = true,
                    detail = "kind=PUBLISH;confirmation=${confirmation.value};correlation=$target"
                )
            }
            GoalCoveragePolicy.CommitKind.DATA_CHANGE -> assessDataChange(base, goal, step, actionEvidence)
            GoalCoveragePolicy.CommitKind.UNKNOWN -> {
                val confirmation = GENERIC_COMMIT_CONFIRM.find(verify)
                    ?: return base.copy(reason = "teks verifikasi '$verify' bukan konfirmasi hasil yang sah")
                if (target == null) {
                    return base.copy(reason = "konfirmasi '${confirmation.value}' tidak terkait target tugas")
                }
                base.copy(
                    source = SOURCE_UI_STATUS,
                    valid = true,
                    detail = "kind=UNKNOWN;confirmation=${confirmation.value};correlation=$target"
                )
            }
        }
    }

    private fun extractNewValue(goal: String): String? =
        NEW_VALUE.find(goal)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.trim('.', ',', ';', '!', '?', '"', '\'')
            ?.takeIf { it.isNotBlank() }

    private fun meaningfulTokens(vararg texts: String): List<String> =
        texts.filter { it.isNotBlank() }
            .joinToString(" ")
            .let { normalize(it) }
            .split(' ')
            .filter { it.length >= 3 && it !in IGNORED_WORDS }
            .distinct()

    private fun actionFingerprint(step: PlanStep): String =
        if (ToolRegistry.isTermuxBacked(step.action)) MandateEvidence.sha256(
            JSONArray(listOf(step.stepId,step.action,step.target,step.details,step.verifyText)).toString()
        ) else
        normalize("${step.stepId}|${step.action}|${step.target}|${step.verifyText}")

    private fun goalFingerprint(goal: String): String {
        val message = SemanticMessageParser.parse(goal)
        val intent = RequestIntentClassifier.classify(goal)
        val outcomes = GoalCoveragePolicy.requiredOutcomes(goal).map { it.name }.sorted()
        val fingerprint = listOf(
            message.payload.trim(),
            message.identity.lowercase(Locale.ROOT),
            intent.targetApplication.trim().lowercase(Locale.ROOT),
            outcomes.joinToString(",")
        ).joinToString("|")
        return if (message.address?.startsWith("+") == true) MandateEvidence.sha256(fingerprint)
            else fingerprint
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun normalizeLine(line: String): String =
        normalize(line.replace(Regex("""^\[[^]]+]\s*"""), ""))

    /** When the action package is known, evidence must come from that same foreground package. */
    private fun linesFromPackage(lines: List<String>?, packageName: String?): List<String>? {
        if (lines == null || packageName.isNullOrBlank()) return lines
        val expected = packageName.trim().lowercase(Locale.ROOT)
        return lines.filter { line ->
            val prefix = Regex("""^\s*\[([^]]+)]""").find(line)?.groupValues?.get(1)
            prefix != null && prefix.trim().lowercase(Locale.ROOT) == expected
        }
    }
}
