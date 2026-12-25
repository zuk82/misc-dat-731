package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.RequestIntent
import com.example.asu.llm.RequestedAction
import com.example.asu.llm.RequestedEffect
import com.example.asu.llm.SemanticConstraintPolicy
import com.example.asu.llm.TargetNormalizer
import com.example.asu.policy.Redactor
import java.util.Locale

/**
 * Prevents a provider-authored plan from turning an explicit negative constraint
 * into authorization. The gate is intentionally based on the structured intent,
 * not on success words or provider prose.
 */
internal object IntentConstraintPolicy {
    private val sendControl = Regex("""(?i)^(?:kirim|kirimkan|send|send message|send now|balas|reply|submit)$""")
    private val shutterControl = Regex("""(?i)^(?:shutter|shutter button|capture|take photo|take picture|ambil foto|jepret|rana|tombol rana|camerashutter)$""")
    private val searchControl = Regex("""(?i)^(?:cari|search|find)$""")

    fun violations(
        intent: RequestIntent,
        steps: List<PlanStep>,
        finalPlan: Boolean = true,
        priorDraftAvailable: Boolean = false,
        priorRecipientAvailable: Boolean = false
    ): List<String> {
        val mandate = mandateViolation(intent, steps, finalPlan, priorDraftAvailable, priorRecipientAvailable)
        if (mandate != null) return listOf(mandate)
        return steps.mapNotNull { violation(intent, it.action, it.target, it.details, it.description) }.distinct()
    }

    private fun mandateViolation(
        intent: RequestIntent,
        steps: List<PlanStep>,
        finalPlan: Boolean,
        priorDraftAvailable: Boolean,
        priorRecipientAvailable: Boolean
    ): String? {
        if (intent.requestedAction == RequestedAction.SEND_MESSAGE) {
            val payload = intent.parameters["payload"].orEmpty()
            if (payload.isNotBlank()) {
                val mismatched = steps.firstOrNull { step ->
                    step.action == ToolRegistry.TYPE_TEXT &&
                        isMessageTypingStep(step) &&
                        !messagePayloadMatches(payload, step.target)
                }
                if (mismatched != null) {
                    return "isi pesan yang diketik berbeda dari mandat pengguna (${Redactor.redact(mismatched.target).take(80)})"
                }
                if (finalPlan && !priorDraftAvailable &&
                    steps.none { it.action == ToolRegistry.TYPE_TEXT && messagePayloadMatches(payload, it.target) }
                ) {
                    return "rencana belum menulis isi pesan yang diminta pengguna"
                }
            }
            val recipient = intent.parameters["recipient"].orEmpty()
            if (finalPlan && recipient.isNotBlank() && !priorRecipientAvailable && steps.none { step ->
                    step.action in setOf(ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT, ToolRegistry.OPEN_URI) &&
                        targetMatches(step.target, recipient)
                }
            ) {
                return "rencana belum memilih kontak/penerima yang diminta pengguna"
            }
        }
        if (intent.targetApplication.isNotBlank()) {
            val mismatchedApp = steps.firstOrNull { step ->
                step.action == ToolRegistry.OPEN_APP && !appMatches(step.target, intent.targetApplication)
            }
            if (mismatchedApp != null) {
                return "aplikasi yang dibuka berbeda dari mandat pengguna (${Redactor.redact(mismatchedApp.target).take(80)})"
            }
        }
        return null
    }

    private fun isMessageTypingStep(step: PlanStep): Boolean {
        val context = "${step.description} ${step.details}".lowercase(Locale.ROOT)
        if (context.contains(Regex("""\b(?:cari|search|kontak|contact|penerima|recipient|nama)\b"""))) return false
        return context.isBlank() ||
            context.contains(Regex("""\b(?:pesan|message|isi|body|ketik|type|tulis|text)\b"""))
    }

    private fun messagePayloadMatches(expected: String, actual: String): Boolean =
        expected.trim() == actual.trim()

    private fun targetMatches(target: String, expected: String): Boolean {
        val normalizedTarget = TargetNormalizer.normalize(target).lowercase(Locale.ROOT)
        val normalizedExpected = TargetNormalizer.normalize(expected).lowercase(Locale.ROOT)
        // Contact identity is exact: "Budi" must not authorize "Budi Santoso".
        return normalizedTarget.isNotBlank() && normalizedTarget == normalizedExpected
    }

    private fun appMatches(target: String, requested: String): Boolean {
        val planned = TargetNormalizer.normalize(target).lowercase(Locale.ROOT)
        val wanted = TargetNormalizer.normalize(requested).lowercase(Locale.ROOT)
        if (planned.isBlank() || wanted.isBlank()) return false
        return planned == wanted || planned.contains(wanted) || wanted.contains(planned) ||
            target.contains(wanted, ignoreCase = true)
    }

    fun violation(
        intent: RequestIntent,
        action: String,
        target: String,
        details: String = "",
        description: String = ""
    ): String? {
        val safeTarget = Redactor.redact(target).take(120)
        if (intent.readOnly && action == ToolRegistry.TYPE_TEXT &&
            RequestedEffect.PREPARE_DRAFT !in intent.permittedEffects &&
            !SemanticConstraintPolicy.isClearlySearchTyping(target, details, description)
        ) {
            return "mengetik teks pada konteks yang tidak dapat dipastikan sebagai pencarian ($safeTarget)"
        }
        val actionViolation = intent.negativeConstraints.firstNotNullOfOrNull { constraint ->
            when (constraint) {
                RequestedAction.SEND_MESSAGE ->
                    if (isControl(action, target, sendControl)) "mengirim pesan ($safeTarget)" else null
                RequestedAction.CAPTURE_PHOTO ->
                    if (isControl(action, target, shutterControl) ||
                        (action == ToolRegistry.TAP_AT && target.contains("camerashutter", ignoreCase = true))
                    ) "mengambil foto ($safeTarget)" else null
                RequestedAction.SEARCH ->
                    if (isControl(action, target, searchControl)) "mencari ($safeTarget)" else null
                RequestedAction.OPEN_APP ->
                    if (action == ToolRegistry.OPEN_APP && isRequestedApp(target, intent.targetApplication))
                        "membuka aplikasi ($safeTarget)" else null
                RequestedAction.PLAY_MEDIA ->
                    if (isControl(action, target, Regex("""(?i)^(?:putar|play|mainkan|setel)$"""))) "memutar media ($safeTarget)" else null
                RequestedAction.SHOW_DRAFT,
                RequestedAction.OBSERVE,
                RequestedAction.OTHER,
                RequestedAction.NONE -> null
            }
        }
        if (actionViolation != null) return actionViolation

        val planEffects = SemanticConstraintPolicy.planEffects(action, target, details)
        // OPEN_APP is target-specific; the action-level check above already
        // distinguishes the forbidden application from unrelated applications.
        val prohibited = intent.negativeEffects.intersect(planEffects) - RequestedEffect.OPEN_APP
        if (prohibited.isNotEmpty()) {
            return "efek terlarang ${prohibited.joinToString(", ") { it.name.lowercase(Locale.ROOT) }} ($safeTarget)"
        }
        if (intent.readOnly) {
            val unsafe = planEffects.filterNot { it.isReadOnly }
            if (unsafe.isNotEmpty()) {
                return "tujuan hanya membaca/mengamati, tetapi rencana meminta ${unsafe.joinToString(", ") { it.name.lowercase(Locale.ROOT) }} ($safeTarget)"
            }
        }
        return null
    }

    fun rejectionMessage(violations: List<String>): String = buildString {
        append("⚠️ Rencana ditolak sebelum dieksekusi karena melanggar batasan eksplisit pengguna: ")
        append(violations.joinToString(", "))
        append(". Tidak ada tindakan yang dijalankan. Susun ulang rencana tanpa tindakan yang dilarang.")
    }

    private fun isRequestedApp(target: String, requestedApp: String): Boolean {
        if (requestedApp.isBlank()) return true
        val requested = TargetNormalizer.normalize(requestedApp)
        val planned = TargetNormalizer.normalize(target)
        return planned.equals(requested, ignoreCase = true) ||
            target.contains(requestedApp, ignoreCase = true) ||
            planned.contains(requested, ignoreCase = true) ||
            (requested == "Camera" && target.contains("camera", ignoreCase = true))
    }

    private fun isControl(action: String, target: String, labels: Regex): Boolean {
        if (action != ToolRegistry.CLICK_TEXT && action != ToolRegistry.TAP_AT) return false
        val normalized = target.trim().lowercase(Locale.ROOT)
        return labels.matches(normalized) || normalized in setOf("camerashutter")
    }
}
