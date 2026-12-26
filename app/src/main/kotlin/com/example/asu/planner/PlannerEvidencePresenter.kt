package com.example.asu.planner

import com.example.asu.policy.Redactor
import org.json.JSONObject

/**
 * Read-only presentation of evidence already persisted by the planner's verifier.
 *
 * This formatter never creates evidence and never promotes a task. A stored record is
 * displayed as VERIFIED only when its verifier flag, task/step identity, timestamp
 * ordering, outcome identifiers and known provenance all remain internally consistent.
 */
internal data class PlannerEvidencePresentation(
    val statusLabel: String,
    val sourceLabel: String,
    val taskId: String,
    val stepId: String,
    val actionAt: Long? = null,
    val observedAt: Long? = null,
    val outcomes: List<String> = emptyList(),
    val target: String = "",
    val reason: String = "",
    val detail: String = "",
    val hasStoredRecord: Boolean = false
)

internal object PlannerEvidencePresenter {
    private val supportedSources = setOf(
        OutcomeEvidencePolicy.SOURCE_UI_STATUS,
        OutcomeEvidencePolicy.SOURCE_MEDIASTORE,
        OutcomeEvidencePolicy.SOURCE_TERMUX_INDEPENDENT,
        OutcomeEvidencePolicy.SOURCE_PERSISTENCE_PROVIDER
    )
    private val supportedOutcomes = GoalCoveragePolicy.RequiredOutcome.values().map { it.name }.toSet()

    fun present(
        task: PlannerEntity,
        step: PlanStep,
        now: Long = System.currentTimeMillis()
    ): PlannerEvidencePresentation {
        val raw = step.outcomeEvidence
        if (raw.isNotBlank()) {
            val record = OutcomeEvidence.fromJson(raw)
                ?: return PlannerEvidencePresentation(
                    statusLabel = "RECORD TIDAK DAPAT DIBACA",
                    sourceLabel = "Record evidence tersimpan",
                    taskId = task.taskId,
                    stepId = step.stepId,
                    reason = "Record evidence bukan JSON yang valid. Tidak ada bukti yang disimpulkan.",
                    hasStoredRecord = true
                )

            val identityMatches = record.taskId == task.taskId && record.stepId == step.stepId
            val timeMatches = record.actionAt > 0L && record.observedAt > 0L &&
                record.observedAt >= record.actionAt
            val sourceKnown = record.source in supportedSources
            val outcomesKnown = record.outcomes.isNotEmpty() &&
                record.outcomes.all { it in supportedOutcomes }
            // Reuse the planner's canonical verifier rather than defining a weaker UI-only
            // interpretation of the persisted valid flag.
            val canonicalVerified = OutcomeEvidencePolicy.hasVerifiedEvidence(
                goal = task.userGoal,
                step = step,
                taskId = task.taskId,
                now = now
            )
            val verified = canonicalVerified && record.valid && identityMatches &&
                timeMatches && sourceKnown && outcomesKnown

            val integrityReason = when {
                !identityMatches -> "Identitas task/step pada record tidak cocok dengan checkpoint yang sedang dibuka."
                !timeMatches -> "Waktu aksi/observasi tidak valid atau urutannya tidak konsisten."
                !sourceKnown -> "Sumber bukti kosong atau tidak dikenal; record tidak dapat dianggap terverifikasi."
                !outcomesKnown -> "Outcome kosong atau tidak dikenali; record tidak dapat dianggap terverifikasi."
                !record.valid -> record.reason.takeIf { it.isNotBlank() }?.let { safe(it, 600) }
                    ?: "Verifier menyimpan record sebagai tidak valid."
                step.status != PlannerStatus.SUCCEEDED -> "Langkah belum berstatus SUCCEEDED; bukti tidak mengesahkan penyelesaian."
                record.version != 2 -> "Versi record legacy tidak memenuhi validator bukti kanonik."
                record.goalFingerprint.isBlank() -> "Fingerprint tujuan tidak tersedia pada record evidence."
                record.actionFingerprint.isBlank() -> "Fingerprint aksi tidak tersedia pada record evidence."
                !canonicalVerified -> "Record tidak lulus validator kanonik planner (mandat, fingerprint, freshness, atau kebijakan sumber)."
                else -> ""
            }
            val reason = if (integrityReason.isNotBlank()) integrityReason else safe(record.reason, 600)
            val detail = safe(record.detail, 600)

            return PlannerEvidencePresentation(
                statusLabel = if (verified) "TERVERIFIKASI OLEH VERIFIER" else "TIDAK TERVERIFIKASI",
                sourceLabel = sourceLabel(record.source),
                taskId = task.taskId,
                stepId = step.stepId,
                actionAt = record.actionAt.takeIf { it > 0L },
                observedAt = record.observedAt.takeIf { it > 0L },
                outcomes = record.outcomes.filter { it in supportedOutcomes }.sorted(),
                target = safe(record.target, 240),
                reason = reason,
                detail = detail,
                hasStoredRecord = true
            )
        }

        if (step.evidenceBinding.isNotBlank()) {
            return playbackBinding(task, step)
        }

        val failureReason = if (
            step.status in setOf(
                PlannerStatus.RESULT_UNKNOWN, PlannerStatus.FAILED,
                PlannerStatus.BLOCKED, PlannerStatus.CANCELLED
            ) && step.result.isNotBlank()
        ) safe(step.result, 600) else "Belum ada record outcome evidence terstruktur untuk langkah ini."

        return PlannerEvidencePresentation(
            statusLabel = "BELUM ADA RECORD BUKTI",
            sourceLabel = "Tidak tersedia",
            taskId = task.taskId,
            stepId = step.stepId,
            reason = failureReason,
            hasStoredRecord = false
        )
    }

    private fun playbackBinding(task: PlannerEntity, step: PlanStep): PlannerEvidencePresentation {
        val parsed = try { JSONObject(step.evidenceBinding) } catch (_: Exception) { null }
            ?: return PlannerEvidencePresentation(
                statusLabel = "BINDING TIDAK DAPAT DIBACA",
                sourceLabel = "MediaSession plan binding",
                taskId = task.taskId,
                stepId = step.stepId,
                reason = "Binding bukti MediaSession rusak. Viewer tidak menganggapnya sebagai keberhasilan.",
                hasStoredRecord = true
            )

        val version = parsed.optInt("v", 0)
        val generation = parsed.optString("generation")
        val anchorId = parsed.optString("anchorStepId")
        val anchor = task.parseStepsStrict()?.firstOrNull { it.stepId == anchorId }
        val anchorMatches = anchor != null &&
            parsed.optString("anchorAction") == anchor.action &&
            parsed.optString("anchorTarget") == anchor.target
        val bindingConsistent = version == 1 && generation.isNotBlank() &&
            generation != "no-unique-anchor" && anchorId.isNotBlank() && anchorMatches

        val anchorDescription = if (anchor != null) {
            "${anchor.action} → ${safe(anchor.target, 180)}"
        } else {
            "anchor tidak cocok dengan task yang tersimpan"
        }
        val packageName = safe(parsed.optString("package"), 180)
        val title = safe(parsed.optString("title"), 180)
        val detail = buildString {
            append("Anchor: ").append(anchorDescription)
            if (packageName.isNotBlank()) append("\nPackage target: ").append(packageName)
            if (title.isNotBlank()) append("\nJudul target: ").append(title)
        }

        return PlannerEvidencePresentation(
            statusLabel = if (bindingConsistent) {
                "BINDING TERSIMPAN — BUKAN ATTESTATION"
            } else {
                "BINDING TIDAK KONSISTEN"
            },
            sourceLabel = "MediaSession plan binding",
            taskId = task.taskId,
            stepId = step.stepId,
            reason = if (bindingConsistent) {
                "Binding hanya mengikat langkah verifikasi ke anchor rencana. Validasi terminal kanonik tetap menjadi kewenangan planner; viewer tidak menerbitkan bukti."
            } else {
                "Versi, generasi, atau identitas anchor tidak cocok. Binding tidak ditampilkan sebagai bukti terverifikasi."
            },
            detail = detail,
            hasStoredRecord = true
        )
    }

    private fun sourceLabel(source: String): String = when (source) {
        OutcomeEvidencePolicy.SOURCE_UI_STATUS -> "Teks status UI (post-condition)"
        OutcomeEvidencePolicy.SOURCE_MEDIASTORE -> "MediaStore (bukti item baru berkorelasi)"
        OutcomeEvidencePolicy.SOURCE_TERMUX_INDEPENDENT -> "Probe independen Termux"
        OutcomeEvidencePolicy.SOURCE_PERSISTENCE_PROVIDER -> "Persistence provider (read-back)"
        else -> "Sumber tidak dikenal"
    }

    private fun safe(value: String, limit: Int): String =
        Redactor.redactLarge(value, maxChars = limit).take(limit)
}
