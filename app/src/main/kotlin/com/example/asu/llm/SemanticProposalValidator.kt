package com.example.asu.llm

import com.example.asu.executor.ToolRegistry
import com.example.asu.planner.PlanStep
import com.example.asu.planner.SearchObligations
import com.example.asu.planner.SearchScope
import org.json.JSONObject
import java.util.Locale

internal data class SemanticProposalValidation(
    val accepted: Boolean,
    val message: String,
    val actions: List<String> = emptyList()
)

/**
 * Validates provider-authored JSON before it can reach plan admission. A provider
 * can propose a structured interpretation, but it cannot create authorization,
 * expand the objective, or override a user restriction.
 */
internal object SemanticProposalValidator {
    fun validate(prompt: String, json: String) = validate(GoalFrame.parse(prompt),json)

    fun validate(frame: GoalFrame, json: String): SemanticProposalValidation {
        val prompt = frame.objective
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return SemanticProposalValidation(false, "⚠️ Usulan semantik bukan JSON yang valid. Tidak ada tindakan yang dijalankan.")
        }
        val steps = if (root.optString("type") == "plan") {
            val array = root.optJSONArray("steps") ?: return SemanticProposalValidation(false, "⚠️ Rencana semantik tidak memiliki langkah.")
            (0 until array.length()).map { array.getJSONObject(it) }
        } else if (root.has("action")) {
            listOf(root)
        } else {
            val message = root.optString("content", root.optString("message"))
            if (TurnPolicy.unsupported(message, prompt)) return SemanticProposalValidation(false, TurnPolicy.display(message, prompt))
            return SemanticProposalValidation(true, "bukan usulan aksi")
        }
        if (steps.isEmpty()) return SemanticProposalValidation(false, "⚠️ Rencana semantik kosong.")
        // Local steps have their own verifiers. External tools cannot stand in
        // for them or turn a draft, condition or correction into authority.
        if (frame.localPlan || frame.planOnly || TurnModality.localReply(prompt) != null) return SemanticProposalValidation(false,"Usulan eksternal ditolak untuk rencana lokal.")
        val intent = frame.intent
        if (intent.blocksConsequentialAction) {
            return SemanticProposalValidation(
                false,
                "⚠️ Usulan semantik ditolak: permintaan ini tidak mengizinkan tindakan eksternal. Tidak ada tindakan yang dijalankan."
            )
        }
        // Compare the complete proposal against the original ordered query
        // groups, before any step description or provider-written goal is used.
        val searchGoal = OnlineProjection.searchGoal(prompt)
        if (SearchObligations.scope(searchGoal) == SearchScope.MAPPED) {
            val searches = steps.mapIndexed { i, step ->
                PlanStep("query$i", "", step.optString("action"),step.optString("target"))
            }
            if (steps.any { it.optString("action") != ToolRegistry.WEB_SEARCH ||
                    it.optString("details").isNotBlank() } || !SearchObligations.accepts(searchGoal, searches))
                return SemanticProposalValidation(false, "Tindakan atau kueri berbeda dari permintaan awal.")
        }
        val parsedMessage = SemanticMessageParser.parse(intent.objective)
        val messageRecipient = intent.parameters["recipient"].orEmpty().ifBlank { parsedMessage.recipient }
        val payload = intent.parameters["payload"].orEmpty().ifBlank { parsedMessage.payload }
        val messageCommand = SemanticMessageParser.isMessageCommand(intent.objective)
        val attemptsSend = steps.any { step ->
            SemanticConstraintPolicy.planEffects(
                step.optString("action"), step.optString("target"), step.optString("details")
            ).contains(RequestedEffect.SEND)
        }
        if (messageCommand && messageRecipient.isBlank() && attemptsSend) {
            return SemanticProposalValidation(
                false,
                "⚠️ Usulan semantik ditolak: penerima pesan belum jelas. aSu tidak akan mengirim pesan tanpa target."
            )
        }
        if (messageCommand && payload.isBlank()) {
            // Preparation is safe, but a missing body must never be invented. Reject
            // only a proposal that already types or sends an unspecified message.
            val attemptsMessage = attemptsSend || steps.any { step ->
                step.optString("action") == ToolRegistry.TYPE_TEXT && isMessageTypingStep(step)
            }
            if (attemptsMessage) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak: isi pesan belum disebut pengguna. aSu tidak akan mengarang isi pesan."
                )
            }
        }
        if (messageCommand && payload.isNotBlank()) {
            val mismatched = steps.firstOrNull { step ->
                step.optString("action") == ToolRegistry.TYPE_TEXT &&
                    isMessageTypingStep(step) &&
                    step.optString("target", "").trim() != payload.trim()
            }
            if (mismatched != null) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak: isi pesan yang diketik berbeda dari mandat pengguna."
                )
            }
        }
        val actions = mutableListOf<String>()
        for (step in steps) {
            val action = step.optString("action").trim()
            val target = step.optString("target", "")
            val details = step.optString("details", "")
            if (action in setOf(ToolRegistry.WEB_OPEN, ToolRegistry.OPEN_URI) &&
                (target.isBlank() || target !in prompt || !target.startsWith("https://") && !target.startsWith("http://"))) {
                return SemanticProposalValidation(false, "Tujuan tautan tidak diberikan dalam permintaan awal.")
            }
            if (action == ToolRegistry.TYPE_TEXT && messageCommand &&
                target.trim() != payload.trim() && target.trim() != messageRecipient.trim()) {
                return SemanticProposalValidation(false, "Isi atau penerima tidak sesuai permintaan awal.")
            }
            if (!ToolRegistry.supports(action)) {
                return SemanticProposalValidation(false, "⚠️ Usulan semantik memuat alat yang tidak didukung: ${action.take(40)}.")
            }
            if (intent.readOnly && action == ToolRegistry.TYPE_TEXT &&
                RequestedEffect.PREPARE_DRAFT !in intent.permittedEffects &&
                !SemanticConstraintPolicy.isClearlySearchTyping(target, details, step.optString("description", ""))
            ) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak: tujuan hanya membaca, tetapi rencana mengetik pada konteks yang bukan pencarian."
                )
            }
            if (action == ToolRegistry.OPEN_APP && intent.targetApplication.isNotBlank() &&
                !appMatches(target, intent.targetApplication)
            ) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak: aplikasi yang dibuka berbeda dari mandat pengguna."
                )
            }
            val effects = if (isRecipientSelectionStep(messageRecipient, action, target)) {
                setOf(RequestedEffect.PREPARE_DRAFT)
            } else {
                SemanticConstraintPolicy.planEffects(action, target, details)
            }
            val prohibited = intent.negativeEffects.intersect(effects)
            if (prohibited.isNotEmpty()) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak karena meminta efek terlarang: ${prohibited.joinToString(", ") { it.name.lowercase() }}."
                )
            }
            val permitted = permittedEffects(intent)
            val disallowed = effects.filterNot { effect ->
                effect.isReadOnly || effect == RequestedEffect.OPEN_APP || effect in permitted
            }
            if (disallowed.isNotEmpty()) {
                return SemanticProposalValidation(
                    false,
                    "⚠️ Usulan semantik ditolak karena melampaui tujuan pengguna: ${disallowed.joinToString(", ") { it.name.lowercase() }}."
                )
            }
            actions += action
        }
        return SemanticProposalValidation(true, "usulan semantik valid", actions)
    }


    private fun isRecipientSelectionStep(recipient: String, action: String, target: String): Boolean {
        if (action != ToolRegistry.CLICK_TEXT || recipient.isBlank()) return false
        return TargetNormalizer.normalize(target).equals(TargetNormalizer.normalize(recipient), ignoreCase = true)
    }

    private fun isMessageTypingStep(step: JSONObject): Boolean {
        val context = "${step.optString("description", "")} ${step.optString("details", "")}".lowercase(Locale.ROOT)
        if (context.contains(Regex("""\b(?:cari|search|kontak|contact|penerima|recipient|nama)\b"""))) return false
        return context.isBlank() ||
            context.contains(Regex("""\b(?:pesan|message|isi|body|ketik|type|tulis|text)\b"""))
    }

    private fun appMatches(target: String, requested: String): Boolean {
        val planned = TargetNormalizer.normalize(target).lowercase(Locale.ROOT)
        val wanted = TargetNormalizer.normalize(requested).lowercase(Locale.ROOT)
        if (planned.isBlank() || wanted.isBlank()) return false
        return planned == wanted
    }

    private fun permittedEffects(intent: RequestIntent): Set<RequestedEffect> {
        if (intent.permittedEffects.isNotEmpty()) return intent.permittedEffects
        return emptySet()
    }
}
