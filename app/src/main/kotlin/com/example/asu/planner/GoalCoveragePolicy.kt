package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.PhotoIntentPolicy
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.policy.IntentContextMatcher
import com.example.asu.policy.Redactor
import java.util.Locale

/**
 * Planner acceptance gate for goals whose value is an OUTCOME, not preparation.
 *
 * Opening WhatsApp and observing the screen never sends a message; opening a
 * camera never stores a photo. A final plan that only contains preparation steps
 * cannot satisfy such a goal, so it must be revised or rejected before dispatch.
 * Step completion is not goal completion.
 *
 * The gate is deliberately narrow: it only turns on for explicit outcome verbs
 * (send/reply a message, capture a photo, delete/pay/buy/publish) and never for
 * simple commands such as "buka WhatsApp" or "cari berita". Developer/Termux
 * steps are not exempt by keyword: when a goal asks for an outcome, the plan must
 * contain a terminal action and execution must provide a concrete postcondition.
 */
internal object GoalCoveragePolicy {

    enum class RequiredOutcome(val description: String) {
        MESSAGE_SEND("mengirim pesan"),
        PHOTO_CAPTURE("mengambil foto"),
        COMMIT("tindakan final (hapus/bayar/beli/publikasi/ubah)")
    }

    private const val SEND_VERBS =
        """kirim|kirimkan|mengirim|mengirimkan|send|sending|balas|membalas|reply"""
    private const val MESSAGE_OBJECTS =
        """pesan|message|chat|whatsapp|wa|telegram|sms|email|gmail|kontak|contact"""
    private const val DESTRUCTIVE_VERBS = """hapus|menghapus|delete|remove|erase|rm|rmdir|unlink"""
    private const val DESTRUCTIVE_OBJECTS =
        """file|folder|data|akun|account|pesan|message|chat|repo|repository|kontak|contact"""
    private const val PAYMENT_VERBS =
        """bayar|membayar|bayarkan|transfer|checkout|beli|membeli|belikan|buy|purchase|order|memesan|pesan sekarang"""
    private const val PAYMENT_OBJECTS =
        """uang|dana|saldo|pesanan|order|barang|produk|tiket|pulsa|paket|tagihan|bill|invoice|sewa|langganan|subscription"""
    private const val PUBLISH_VERBS =
        """posting|post|publish|terbitkan|publikasikan|unggah|upload|push|commit|deploy"""
    private const val PUBLISH_OBJECTS =
        """foto|gambar|video|status|artikel|berita|konten|content|repo|repository|aplikasi|app|kode|code|perubahan|changes|change"""
    private const val CHANGE_VERBS =
        """ubah|mengubah|ganti|mengganti|edit|update|perbarui|memperbarui|set|simpan|menyimpan|save|tulis|write|append|rapikan|bereskan|organize|tidy|sort"""
    private const val CHANGE_OBJECTS =
        """nama|name|profil|profile|alamat|address|nomor|number|email|password|kata sandi|data|status|pengaturan|setting|perubahan|changes|change|file|berkas|catatan|notes|note|daftar|list"""

    private val SEND_COMMIT_LABELS = setOf(
        "kirim", "kirimkan", "kirim pesan", "kirim sekarang", "balas",
        "send", "send message", "send now", "reply", "submit"
    )
    private val CAPTURE_LABELS = setOf(
        "shutter", "shutter button", "capture", "take photo", "take picture",
        "ambil foto", "jepret", "tombol rana", "rana"
    )
    private val DESTRUCTIVE_COMMIT_LABELS = setOf(
        "hapus", "hapus permanen", "hapus data", "delete", "delete permanently",
        "remove", "erase", "factory reset"
    )
    private val PAYMENT_COMMIT_LABELS = setOf(
        "bayar", "bayar sekarang", "beli", "beli sekarang", "buat pesanan",
        "konfirmasi pesanan", "checkout", "pay", "pay now", "buy", "buy now",
        "purchase", "place order", "confirm order", "transfer", "transfer now"
    )
    private val PUBLISH_COMMIT_LABELS = setOf(
        "posting", "post", "publish", "terbitkan", "publikasikan", "unggah", "upload"
    )
    private val DATA_CHANGE_COMMIT_LABELS = setOf(
        "simpan", "save", "terapkan", "apply", "update", "perbarui", "ubah", "ganti",
        "konfirmasi", "confirm", "selesai", "done"
    )

    internal enum class CommitKind { DELETE, PAYMENT, PUBLISH, DATA_CHANGE, UNKNOWN }

    /** Outcomes the user explicitly asked for. Empty means no coverage gate. */
    fun requiredOutcomes(goal: String): Set<RequiredOutcome> {
        if (goal.isBlank()) return emptySet()
        val outcomes = linkedSetOf<RequiredOutcome>()
        val parsedMessage = SemanticMessageParser.parse(goal)
        if (IntentContextMatcher.hasPositiveIntent(goal, SEND_VERBS, MESSAGE_OBJECTS) ||
            (IntentContextMatcher.hasPositiveKeyword(goal, SEND_VERBS) &&
                (IntentContextMatcher.hasPositiveKeyword(goal, MESSAGE_OBJECTS) ||
                    parsedMessage.payload.isNotBlank()))
        ) {
            outcomes += RequiredOutcome.MESSAGE_SEND
        }
        if (PhotoIntentPolicy.isPhotoCaptureRequest(goal)) {
            outcomes += RequiredOutcome.PHOTO_CAPTURE
        }
        if (IntentContextMatcher.hasPositiveIntent(goal, "buat|buatkan|create|salin|copy|pindah|pindahkan|move|timpa|overwrite", "file|berkas|folder|direktori") ||
            IntentContextMatcher.hasPositiveIntent(goal, DESTRUCTIVE_VERBS, DESTRUCTIVE_OBJECTS) ||
            IntentContextMatcher.hasPositiveIntent(goal, PAYMENT_VERBS, PAYMENT_OBJECTS) ||
            IntentContextMatcher.hasPositiveIntent(goal, PUBLISH_VERBS, PUBLISH_OBJECTS) ||
            IntentContextMatcher.hasPositiveIntent(goal, CHANGE_VERBS, CHANGE_OBJECTS)
        ) {
            outcomes += RequiredOutcome.COMMIT
        }
        return outcomes
    }

    /**
     * Outcomes the plan does not contain a step for. Termux steps are considered
     * only as terminal-action candidates; execution still has to verify a concrete
     * postcondition. [alreadyProven] lets a multi-stage chain ask only for the outcomes it has
     * not already proven, so a three-stage compound goal is not forced to repeat
     * the first outcome in its final stage.
     */
    fun missingOutcomes(
        goal: String,
        steps: List<PlanStep>,
        alreadyProven: Set<RequiredOutcome> = emptySet(),
        priorDraftAvailable: Boolean = false
    ): Set<RequiredOutcome> {
        val required = requiredOutcomes(goal) - alreadyProven
        if (required.isEmpty()) return emptySet()
        return required.filterNot { outcome ->
            steps.any { achieves(it, outcome, goal) } &&
                (outcome != RequiredOutcome.MESSAGE_SEND ||
                    priorDraftAvailable || hasMessageDraftStep(goal, steps))
        }.toSet()
    }

    /**
     * The authoritative message body is the user's mandate, never provider prose.
     * The parser preserves quoted content byte-for-byte; only outer whitespace is
     * trimmed for comparison.
     */
    fun requiredMessagePayload(goal: String): String =
        SemanticMessageParser.parse(goal).payload.trim()

    fun requiredMessageRecipient(goal: String): String =
        SemanticMessageParser.parse(goal).recipient.trim()

    fun messagePayloadMatches(goal: String, candidate: String): Boolean {
        val required = requiredMessagePayload(goal)
        if (required.isBlank()) return candidate.isNotBlank()
        return candidate.trim() == required
    }

    fun hasMessageDraftStep(goal: String, steps: List<PlanStep>): Boolean {
        val required = requiredMessagePayload(goal)
        if (required.isBlank()) return false
        val draftIndex = steps.indexOfFirst { step ->
            step.action == ToolRegistry.TYPE_TEXT && messagePayloadMatches(goal, step.target)
        }
        if (draftIndex < 0) return false
        val sendIndex = steps.indexOfFirst { achieves(it, RequiredOutcome.MESSAGE_SEND, goal) }
        return sendIndex < 0 || draftIndex < sendIndex
    }

    /**
     * A draft carried to the next stage is usable only when it was actually typed
     * successfully for the same mandate and no send step preceded it.
     */
    fun hasSuccessfulMessageDraft(goal: String, steps: List<PlanStep>): Boolean {
        val required = requiredMessagePayload(goal)
        if (required.isBlank()) return false
        val draftIndex = steps.indexOfFirst { step ->
            step.action == ToolRegistry.TYPE_TEXT &&
                step.status == PlannerStatus.SUCCEEDED &&
                messagePayloadMatches(goal, step.target)
        }
        if (draftIndex < 0) return false
        val sendIndex = steps.indexOfFirst { achieves(it, RequiredOutcome.MESSAGE_SEND, goal) }
        return sendIndex < 0 || draftIndex < sendIndex
    }

    fun hasRecipientSelection(goal: String, steps: List<PlanStep>): Boolean {
        val recipient = normalizeLabel(requiredMessageRecipient(goal))
        if (recipient.isBlank()) return false
        return steps.any { step ->
            step.status == PlannerStatus.SUCCEEDED &&
                step.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT, ToolRegistry.OPEN_URI) &&
                normalizeLabel(step.target) == recipient
        }
    }

    /** Outcomes whose terminal action is present in [step] (plan presence, not proof). */
    fun outcomesAchievedBy(goal: String, step: PlanStep): Set<RequiredOutcome> =
        requiredOutcomes(goal).filter { achieves(step, it, goal) }.toSet()

    /**
     * Outcomes backed by real post-action evidence, not merely by a clicked control.
     * The planner only marks a step SUCCEEDED with [OutcomeEvidencePolicy.VERIFIED_MARKER]
     * after validating that the evidence is new, relevant and not a control label.
     * Termux steps are proven only by their own structured postcondition evidence.
     */
    fun provenOutcomes(
        goal: String,
        steps: List<PlanStep>,
        taskId: String = "",
        priorDraftAvailable: Boolean = false
    ): Set<RequiredOutcome> {
        val required = requiredOutcomes(goal)
        if (required.isEmpty()) return emptySet()
        val messageDraftAvailable = priorDraftAvailable || hasSuccessfulMessageDraft(goal, steps)
        return required.filter { outcome ->
            steps.any { step ->
                step.status == PlannerStatus.SUCCEEDED &&
                    achieves(step, outcome, goal) &&
                    (outcome != RequiredOutcome.MESSAGE_SEND || messageDraftAvailable) &&
                    OutcomeEvidencePolicy.hasVerifiedEvidence(goal, step, taskId)
            }
        }.toSet()
    }

    fun missingProvenOutcomes(goal: String, proven: Set<RequiredOutcome>): Set<RequiredOutcome> =
        requiredOutcomes(goal) - proven

    internal fun isSendControl(label: String) = matchesCommitLabel(label, SEND_COMMIT_LABELS)

    fun approvalDetailsFor(goal: String, step: PlanStep, application: String = ""): String =
        approvalDetailsFor(goal, step.action, step.target, step.details, application)

    fun approvalDetailsFor(goal: String, action: String, target: String, details: String,
                           application: String = ""): String {
        val open = action == ToolRegistry.OPEN_APP
        val send = (action == ToolRegistry.CLICK_TEXT && matchesCommitLabel(target, SEND_COMMIT_LABELS)) ||
            (action == ToolRegistry.TAP_AT && RequiredOutcome.MESSAGE_SEND in requiredOutcomes(goal))
        if (!open && !send) return details
        val app = if (open) target else application.ifBlank {
            com.example.asu.llm.RequestIntentClassifier.classify(goal).targetApplication
        }
        val recipient = if (send) SemanticMessageParser.parse(goal).identity else ""
        return listOfNotNull(
            if (open) "Tindakan: Buka aplikasi" else "Tindakan: Kirim pesan",
            app.takeIf { it.isNotBlank() }?.let { "Aplikasi: $it" },
            recipient.takeIf { it.isNotBlank() }?.let { "Penerima: $it" },
            details.takeIf { it.isNotBlank() && !it.contains(Regex("""(?i)(penerima|aplikasi|tindakan)\s*:""")) }
        ).joinToString(" • ")
    }

    /** Persisted chain ledgers store enum names; unknown names are ignored. */
    fun outcomesFromNames(names: Set<String>): Set<RequiredOutcome> =
        names.mapNotNull { name -> RequiredOutcome.values().firstOrNull { it.name == name } }.toSet()


    /**
     * A final (non-continuing) plan must already contain the terminal action.
     * A staged plan may observe first; the final stage is checked when it arrives.
     */
    fun isFinalPlanIncomplete(goal: String, steps: List<PlanStep>, wantsContinue: Boolean): Boolean =
        !wantsContinue && missingOutcomes(goal, steps).isNotEmpty()

    /** A single action can only stand in for the whole goal in a few narrow cases. */
    fun isSingleActionSufficient(goal: String, action: String, target: String): Boolean {
        val required = requiredOutcomes(goal)
        if (required.isEmpty()) return true
        val step = PlanStep(stepId = "single", description = "", action = action, target = target)
        return required.all { outcome ->
            when (outcome) {
                // A message needs a chat, typed text and a commit control; one action cannot do it.
                RequiredOutcome.MESSAGE_SEND -> false
                RequiredOutcome.PHOTO_CAPTURE ->
                    action == ToolRegistry.TAP_AT && isShutterTarget(target)
                RequiredOutcome.COMMIT -> achieves(step, outcome)
            }
        }
    }

    fun buildRefinementPrompt(
        planJson: String,
        goal: String,
        missing: Set<RequiredOutcome>
    ): String = buildString {
        append("Rencana di bawah untuk tujuan \"")
        append(Redactor.redact(goal).take(300))
        append("\" tidak memuat langkah yang benar-benar mencapai hasil yang diminta: ")
        append(missing.joinToString(", ") { it.description })
        append(".\n")
        append("Membuka aplikasi dan mengamati layar hanyalah persiapan; itu bukan hasil.\n")
        append("Susun ulang menjadi rencana LENGKAP yang memuat tindakan akhir yang benar-benar terlihat:\n")
        if (RequiredOutcome.MESSAGE_SEND in missing) {
            append("- Pilih percakapan/kontak yang tepat dari label aktual, ketik isi pesan, lalu klik kontrol kirim yang benar-benar ada di layar (mis. Kirim/Send).\n")
        }
        if (RequiredOutcome.PHOTO_CAPTURE in missing) {
            append("- Gunakan tapAt dengan target cameraShutter untuk menekan rana pada paket kamera perangkat; hasil foto tetap harus dibuktikan.\n")
        }
        if (RequiredOutcome.COMMIT in missing) {
            append("- Klik kontrol final yang benar-benar terlihat (mis. Hapus/Delete, Bayar/Pay, Beli/Buy, Terbitkan/Publish).\n")
        }
        append("Isi \"verifyText\" pada langkah akhir dengan bukti BARU yang terlihat SETELAH aksi dan tidak sudah terlihat sebelum aksi. ")
        append("Jangan memakai label tombol (mis. Kirim/Send, Rana/Shutter) atau teks yang sudah ada di kolom input sebagai bukti. ")
        append("Untuk pesan, gunakan indikator terkirim (mis. 'Pesan terkirim'/'Sent'); untuk foto, gunakan bukti MediaStore atau teks 'foto tersimpan'. ")
        append("Jika label belum diketahui, buat tahap observasi dengan \"continue\": true agar tahap berikutnya memakai label aktual; ")
        append("jangan mengarang label atau koordinat. Balas HANYA JSON plan.\n\nRENCANA:\n")
        append(planJson.take(6000))
    }

    fun rejectionMessage(goal: String, missing: Set<RequiredOutcome>): String = buildString {
        append("⚠️ Rencana ditolak sebelum dieksekusi: tujuan meminta ")
        append(missing.joinToString(", ") { it.description })
        append(", tetapi rencana hanya berisi langkah persiapan dan tidak memuat tindakan akhir yang diperlukan. ")
        append("Membuka aplikasi atau mengamati layar tidak mencapai hasil tersebut. Tidak ada tindakan yang dijalankan. ")
        append("Coba ulangi permintaan agar rencana lengkap dapat disusun.")
    }

    fun singleActionRejectionMessage(goal: String, missing: Set<RequiredOutcome>): String = buildString {
        append("⚠️ Perintah tidak dijalankan sebagai aksi tunggal: tujuan meminta ")
        append(missing.joinToString(", ") { it.description })
        append(", dan satu aksi persiapan tidak dapat mencapai hasil itu. ")
        append("Tidak ada tindakan yang dijalankan. Coba ulangi permintaan agar rencana lengkap dapat disusun.")
    }

    /**
     * A plain-text follow-up conclusion is a summary, not evidence. When the stage
     * that just ran contains only preparation, the chain must stay open instead of
     * being closed as if the goal were reached.
     */
    fun conclusionNotProvenMessage(goal: String, missing: Set<RequiredOutcome>): String = buildString {
        append("⚠️ Tujuan belum terbukti tercapai")
        if (goal.isNotBlank()) {
            append(" untuk \"").append(Redactor.redact(goal).take(200)).append('"')
        }
        append(": tujuan meminta ")
        append(missing.joinToString(", ") { it.description })
        append(", tetapi tahap yang baru selesai hanya berisi persiapan. ")
        append("Ringkasan teks bukan bukti hasil, jadi tugas tidak diklaim selesai. ")
        append("Checkpoint dipertahankan agar tugas dapat dilanjutkan.")
    }

    /**
     * Outcomes a conclusion cannot honestly claim. A plain-text summary, a read-only
     * verification stage, or a recovery message never creates outcome evidence, so the
     * ledger carried by the chain is the only source of truth.
     */
    fun unprovenConclusionOutcomes(goal: String, proven: Set<RequiredOutcome>): Set<RequiredOutcome> =
        missingProvenOutcomes(goal, proven)

    /** A control label can never be accepted as proof that its own action had an outcome. */
    fun isControlLabel(raw: String): Boolean {
        val label = normalizeLabel(raw)
        if (label.isEmpty()) return false
        val labels = SEND_COMMIT_LABELS + CAPTURE_LABELS + DESTRUCTIVE_COMMIT_LABELS +
            PAYMENT_COMMIT_LABELS + PUBLISH_COMMIT_LABELS + DATA_CHANGE_COMMIT_LABELS + GENERIC_CONTROL_LABELS
        return label in labels
    }

    fun incompleteOutcomeMessage(
        goal: String,
        missing: Set<RequiredOutcome>,
        atStageLimit: Boolean
    ): String = buildString {
        append("⚠️ Tujuan belum tercapai")
        if (goal.isNotBlank()) {
            append(" untuk \"").append(Redactor.redact(goal).take(200)).append('"')
        }
        append(": hasil berikut belum terbukti: ")
        append(missing.joinToString(", ") { it.description })
        append(". ")
        if (atStageLimit) append("Batas tahap otomatis tercapai sebelum tujuan selesai. ")
        append("Checkpoint dipertahankan; aSu tidak mengklaim tugas selesai.")
    }

    private val GENERIC_CONTROL_LABELS = setOf(
        "ok", "oke", "ya", "yes", "batal", "cancel", "tutup", "close",
        "kembali", "back", "menu", "pengaturan", "settings", "beranda", "home",
        "chat", "chats", "kontak", "contacts"
    )

    private fun achieves(step: PlanStep, outcome: RequiredOutcome, goal: String = ""): Boolean = when (outcome) {
        RequiredOutcome.MESSAGE_SEND -> when (step.action) {
            ToolRegistry.CLICK_TEXT -> matchesCommitLabel(step.target, SEND_COMMIT_LABELS)
            ToolRegistry.TAP_AT -> contextualIntent(step, SEND_VERBS, MESSAGE_OBJECTS)
            ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT ->
                termuxIntent(step, goal, SEND_VERBS, MESSAGE_OBJECTS)
            else -> false
        }
        RequiredOutcome.PHOTO_CAPTURE -> when (step.action) {
            ToolRegistry.TAP_AT -> isShutterTarget(step.target)
            ToolRegistry.CLICK_TEXT -> matchesCommitLabel(step.target, CAPTURE_LABELS)
            else -> false
        }
        RequiredOutcome.COMMIT -> when (step.action) {
            ToolRegistry.CLICK_TEXT ->
                matchesCommitLabel(step.target, DESTRUCTIVE_COMMIT_LABELS) ||
                    matchesCommitLabel(step.target, PAYMENT_COMMIT_LABELS) ||
                    matchesCommitLabel(step.target, PUBLISH_COMMIT_LABELS) ||
                    matchesCommitLabel(step.target, DATA_CHANGE_COMMIT_LABELS)
            ToolRegistry.TAP_AT ->
                contextualIntent(step, DESTRUCTIVE_VERBS, DESTRUCTIVE_OBJECTS) ||
                    contextualIntent(step, PAYMENT_VERBS, PAYMENT_OBJECTS) ||
                    contextualIntent(step, PUBLISH_VERBS, PUBLISH_OBJECTS) ||
                    contextualIntent(step, CHANGE_VERBS, CHANGE_OBJECTS)
            ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT, ToolRegistry.GIT,
            ToolRegistry.WRITE_FILE, ToolRegistry.APPEND_FILE ->
                termuxIntent(step, goal, DESTRUCTIVE_VERBS, DESTRUCTIVE_OBJECTS) ||
                    termuxIntent(step, goal, PAYMENT_VERBS, PAYMENT_OBJECTS) ||
                    termuxIntent(step, goal, PUBLISH_VERBS, PUBLISH_OBJECTS) ||
                    termuxIntent(step, goal, CHANGE_VERBS, CHANGE_OBJECTS)
            else -> false
        }
    }

    /**
     * Classifies a COMMIT by the evidence it must produce. The kind is derived from
     * the user goal and the step, not from a single hardcoded success keyword.
     */
    internal fun commitKind(goal: String, step: PlanStep): CommitKind {
        val context = listOf(goal, step.description, step.details, step.target)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return when {
            IntentContextMatcher.hasPositiveIntent(context, DESTRUCTIVE_VERBS, DESTRUCTIVE_OBJECTS) ||
                matchesCommitLabel(step.target, DESTRUCTIVE_COMMIT_LABELS) -> CommitKind.DELETE
            IntentContextMatcher.hasPositiveIntent(context, PAYMENT_VERBS, PAYMENT_OBJECTS) ||
                matchesCommitLabel(step.target, PAYMENT_COMMIT_LABELS) -> CommitKind.PAYMENT
            IntentContextMatcher.hasPositiveIntent(context, PUBLISH_VERBS, PUBLISH_OBJECTS) ||
                matchesCommitLabel(step.target, PUBLISH_COMMIT_LABELS) -> CommitKind.PUBLISH
            IntentContextMatcher.hasPositiveIntent(context, CHANGE_VERBS, CHANGE_OBJECTS) ||
                matchesCommitLabel(step.target, DATA_CHANGE_COMMIT_LABELS) -> CommitKind.DATA_CHANGE
            else -> CommitKind.UNKNOWN
        }
    }

    /** True only when the goal requires a committed data change with provider-read proof. */
    internal fun requiresDataChangeEvidence(goal: String, step: PlanStep): Boolean =
        RequiredOutcome.COMMIT in requiredOutcomes(goal) &&
            commitKind(goal, step) == CommitKind.DATA_CHANGE

    private fun isShutterTarget(target: String): Boolean =
        target.trim().equals("cameraShutter", ignoreCase = true)

    private fun contextualIntent(step: PlanStep, verbs: String, objects: String): Boolean {
        val context = listOf(step.description, step.details)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return IntentContextMatcher.hasPositiveIntent(context, verbs, objects)
    }

    private fun termuxIntent(step: PlanStep, goal: String, verbs: String, objects: String): Boolean {
        val stepContext = listOf(step.description, step.details, step.target)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        // A Termux command is a terminal candidate only when its own text carries
        // the verb; the goal supplies the object. "pwd"/"echo deleted" must not
        // become a terminal action merely because the goal mentions sending/deleting.
        if (!IntentContextMatcher.hasPositiveKeyword(stepContext, verbs)) return false
        val context = listOf(goal, stepContext)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return IntentContextMatcher.hasPositiveIntent(context, verbs, objects)
    }

    private fun matchesCommitLabel(rawLabel: String, labels: Set<String>): Boolean {
        val label = normalizeLabel(rawLabel)
        if (label.isEmpty()) return false
        return labels.any { term -> label == term || label.startsWith("$term ") }
    }

    private fun normalizeLabel(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
}
