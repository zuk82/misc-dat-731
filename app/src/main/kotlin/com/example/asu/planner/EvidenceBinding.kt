package com.example.asu.planner

import android.content.Context
import com.example.asu.executor.AppResolver
import com.example.asu.executor.ToolRegistry
import com.example.asu.llm.SemanticMessageParser
import com.example.asu.llm.RequestIntentClassifier
import com.example.asu.llm.TargetNormalizer
import com.example.asu.policy.Redactor
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

/**
 * Identity of the mandate a piece of outcome evidence belongs to. Hashes are used
 * so no recipient, payload or goal text is added to persistence or logs.
 */
data class EvidenceBinding(
    val chainId: String,
    val mandateHash: String,
    val recipientHash: String,
    val payloadHash: String,
    val appIdentity: String,
    val sourceStage: Int = 0,
    val attachmentHash: String = ""
) {
    fun sameIdentity(other: EvidenceBinding?): Boolean =
        other != null &&
            chainId == other.chainId &&
            mandateHash == other.mandateHash &&
            recipientHash == other.recipientHash &&
            payloadHash == other.payloadHash &&
            appIdentity == other.appIdentity && attachmentHash == other.attachmentHash

    fun toJson(): JSONObject = JSONObject().apply {
        put("chainId", chainId)
        put("mandateHash", mandateHash)
        put("recipientHash", recipientHash)
        put("payloadHash", payloadHash)
        put("appIdentity", appIdentity)
        put("sourceStage", sourceStage)
        put("attachmentHash", attachmentHash)
    }

    companion object {
        /** Canonical hash representation produced by [MandateEvidence.sha256]. */
        private val sha256Hex = Regex("^[0-9a-f]{64}$")

        fun fromJson(json: JSONObject?): EvidenceBinding? {
            if (json == null) return null
            val chainId = json.optString("chainId")
            val mandateHash = json.optString("mandateHash")
            if (chainId.isBlank() || mandateHash.isBlank()) return null
            return EvidenceBinding(
                chainId = chainId,
                mandateHash = mandateHash,
                recipientHash = json.optString("recipientHash"),
                payloadHash = json.optString("payloadHash"),
                appIdentity = json.optString("appIdentity"),
                sourceStage = json.optInt("sourceStage", 0),
                attachmentHash = json.optString("attachmentHash")
            )
        }

        /**
         * Structural validation of a persisted binding.
         *
         * Every field [toJson] emits must be present with the canonical type, and hashes must
         * be the lowercase 64-character SHA-256 hex the writer produces. Returns null on any
         * violation so a permissive default can never manufacture a valid-looking binding.
         * `appIdentity` and `attachmentHash` may legitimately be empty (no application or
         * attachment applies); a non-empty `attachmentHash` must still be a canonical hash.
         */
        internal fun fromJsonStrict(json: JSONObject): EvidenceBinding? {
            val chainId = strictString(json, "chainId")?.takeIf { it.isNotBlank() } ?: return null
            val mandateHash = strictString(json, "mandateHash")?.takeIf { sha256Hex.matches(it) } ?: return null
            val recipientHash = strictString(json, "recipientHash")?.takeIf { sha256Hex.matches(it) } ?: return null
            val payloadHash = strictString(json, "payloadHash")?.takeIf { sha256Hex.matches(it) } ?: return null
            val appIdentity = strictString(json, "appIdentity") ?: return null
            val attachmentHash = strictString(json, "attachmentHash") ?: return null
            if (attachmentHash.isNotEmpty() && !sha256Hex.matches(attachmentHash)) return null
            val sourceStage = strictInt(json, "sourceStage")?.takeIf { it >= 1 } ?: return null
            return EvidenceBinding(
                chainId = chainId,
                mandateHash = mandateHash,
                recipientHash = recipientHash,
                payloadHash = payloadHash,
                appIdentity = appIdentity,
                sourceStage = sourceStage,
                attachmentHash = attachmentHash
            )
        }

        private fun strictString(json: JSONObject, name: String): String? =
            when (val value = json.opt(name)) {
                is String -> value
                else -> null
            }

        private fun strictInt(json: JSONObject, name: String): Int? {
            val asDouble = when (val value = json.opt(name)) {
                is Int -> value.toDouble()
                is Long -> value.toDouble()
                is Double -> value
                else -> return null
            }
            if (!asDouble.isFinite() || asDouble % 1.0 != 0.0 ||
                asDouble < Int.MIN_VALUE || asDouble > Int.MAX_VALUE
            ) return null
            return asDouble.toInt()
        }
    }
}

internal object MandateEvidence {
    /**
     * Builds the identity of the CURRENT mandate. A mandate that required redaction
     * cannot be compared safely across a process boundary, so no cross-stage evidence
     * is carried for it.
     */
    fun binding(
        goal: String,
        chainId: String,
        stage: Int,
        steps: List<PlanStep>,
        context: Context? = null,
        inheritedApp: String = "",
        inheritedAttachment: String = ""
    ): EvidenceBinding? {
        if (stage < 1 || goal.isBlank() || chainId.isBlank()) return null
        val canonical = Redactor.redactLarge(goal)
        if (canonical != goal) return null
        val parsed = SemanticMessageParser.parse(canonical)
        val opened = steps.filter { it.action == ToolRegistry.OPEN_APP }
            .map { application(it.target, context) }.filter(String::isNotBlank).distinct()
        val declared = application(RequestIntentClassifier.classify(goal).targetApplication, context)
        val apps = opened.joinToString("|").ifEmpty { declared.ifEmpty { inheritedApp } }
        val attachment = attachmentHash(steps).ifEmpty { inheritedAttachment }
        return EvidenceBinding(
            chainId = chainId,
            mandateHash = sha256(canonical),
            recipientHash = sha256(parsed.identity),
            payloadHash = sha256(parsed.payload.trim()),
            appIdentity = apps,
            sourceStage = stage,
            attachmentHash = attachment
        )
    }

    fun application(name: String, context: Context?): String {
        val normalized = TargetNormalizer.normalize(name)
        val resolved = context?.let { AppResolver.resolveAppPackage(normalized, it) }
        return (resolved ?: normalized).lowercase(Locale.ROOT)
    }

    // Only explicit media references can identify an attachment. Do not derive
    // one from a display name, screen coordinate or a message's quoted text.
    private val media = Regex("""(?:content|file)://[^\s"']+""")
    private fun attachmentHash(steps: List<PlanStep>): String {
        val refs = steps.filter { it.action != ToolRegistry.TYPE_TEXT }.flatMap {
            media.findAll(it.target + " " + it.details).map { m -> m.value }
        }.distinct().sorted()
        return if (refs.isEmpty()) "" else sha256(refs.joinToString("\n"))
    }

    /** The outer task and the Room row establish identity independently of the proof. */
    data class Ledger(
        val wantsContinue: Boolean = false,
        val provenOutcomes: Set<GoalCoveragePolicy.RequiredOutcome> = emptySet(),
        val draftProven: Boolean = false,
        val recipientSelected: Boolean = false,
        val current: EvidenceBinding? = null,
        val source: EvidenceBinding? = null
    )

    fun ledger(task: PlannerEntity, context: Context): Ledger {
        val outer = try { JSONObject(task.stageChainState) } catch (_: Exception) { return Ledger() }
        val empty = Ledger(wantsContinue = outer.optBoolean("wantsContinue"))
        val chain = outer.optString("chainId")
        val stage = outer.optInt("stage")
        if (chain.isBlank() || outer.optString("taskId") != task.taskId ||
            outer.optString("goal") != task.userGoal || stage < 1) return empty
        val steps = task.parseStepsStrict() ?: return empty
        val current = binding(task.userGoal, chain, stage, steps, context,
            outer.optString("application"), outer.optString("attachmentHash")) ?: return empty
        val unproven = empty.copy(current = current)
        val source = EvidenceBinding.fromJson(outer.optJSONObject("evidenceBinding")) ?: return unproven
        if (source.sourceStage !in 1 until stage || !source.sameIdentity(current) ||
            current.appIdentity.isBlank()) return unproven
        val namedApp = application(RequestIntentClassifier.classify(task.userGoal).targetApplication, context)
        if (namedApp.isNotEmpty() && namedApp != current.appIdentity) return unproven
        val names = outer.optJSONArray("provenOutcomes")
        val outcomes = (0 until (names?.length() ?: 0)).map { names!!.optString(it) }.toSet()
        val message = SemanticMessageParser.parse(task.userGoal)
        return unproven.copy(
            provenOutcomes = GoalCoveragePolicy.outcomesFromNames(outcomes)
                .intersect(GoalCoveragePolicy.requiredOutcomes(task.userGoal)),
            draftProven = message.payload.isNotBlank() && outer.opt("draftProven") == true,
            recipientSelected = message.recipient.isNotBlank() && outer.opt("recipientSelected") == true,
            source = source
        )
    }

    fun matches(prior: EvidenceBinding?, current: EvidenceBinding?): Boolean =
        prior != null && current != null && prior.sameIdentity(current)

    @OptIn(ExperimentalStdlibApi::class)
    internal fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .toHexString()
}
