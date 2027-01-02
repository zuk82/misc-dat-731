package com.example.asu.chat

import com.example.asu.planner.SearchObligations
import com.example.asu.planner.SearchProgress
import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import com.example.asu.policy.Redactor
import com.example.asu.planner.EvidenceBinding
import com.example.asu.planner.RecoveryLog
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Status satu rantai tahap otonom agar dapat dilanjutkan setelah proses aSu mati. */
data class ChainState(
    val taskId: String,
    val goal: String,
    val wantsContinue: Boolean,
    val stage: Int,
    val repairsLeft: Int,
    val checksLeft: Int,
    val notes: String,
    val savedAt: Long = System.currentTimeMillis(),
    /** Stable identity across all task IDs created by one autonomous stage chain. */
    val chainId: String = taskId,
    /** Monotonic request order; legacy persisted chains default to 0 and predate live requests. */
    val requestSequence: Long = 0L,
    /**
     * Outcome ledger accumulated across every stage of this logical chain. Persisted
     * so a three-or-more-stage goal is not forced to re-prove earlier outcomes in the
     * final stage, and so a stage-limit stop cannot masquerade as completion.
     */
    val provenOutcomes: Set<String> = emptySet(),
    /** A verified message draft already exists for this mandate and chain. */
    val draftProven: Boolean = false,
    /** The intended recipient was selected/confirmed earlier in this chain. */
    val recipientSelected: Boolean = false,
    /** Hash-bound identity of the mandate that produced the evidence above. */
    val evidenceBinding: EvidenceBinding? = null,
    val application: String = "",
    val attachmentHash: String = "",
    /** All D operation IDs allocated by this logical stage chain, retained for revocation after recovery. */
    val dAttestationOperationIds: Set<String> = setOf(taskId.ifBlank { chainId }),
    val recovery: RecoveryLog = RecoveryLog(),
    val obligations: SearchProgress? = SearchObligations.start(goal,chainId,requestSequence)
) {
    /**
     * D's attempt operation identity follows the active planner task. Before the first
     * planner task exists (CHAT/ONE_SHOT reasoning), the reserved logical chain id is
     * the operation id. chainId is a scheduler identity, not always a D operation id.
     */
    internal val dAttestationOperationId: String
        get() = taskId.ifBlank { chainId }
}

object StageChainStore {
    private const val PREFS = "asu_stage_chains"
    private const val KEY = "chains"
    internal const val MAX_AGE_MS = 24 * 60 * 60 * 1000L

    private val chains = ConcurrentHashMap<String, ChainState>()
    // Stage increases monotonically within a chain; it breaks same-millisecond save-time ties.
    private val snapshotOrder = compareBy<ChainState> { it.savedAt }.thenBy { it.stage }.thenBy { it.taskId }
    private val lock = Any()
    @Volatile private var loaded = false

    fun save(context: Context?, state: ChainState) {
        if (state.taskId.isBlank()) return
        synchronized(lock) {
            // Gabungkan checkpoint lama sebelum menulis agar save pertama setelah proses baru
            // tidak menimpa rantai lain yang masih tersimpan di SharedPreferences.
            loadOnce(context)
            chains[state.taskId] = state.copy(
                goal = Redactor.redactLarge(state.goal),
                notes = Redactor.redactLarge(state.notes)
            )
            persist(context)
        }
    }

    fun remove(context: Context?, taskId: String) {
        synchronized(lock) {
            // Hapus juga checkpoint yang belum pernah dimuat ke memori proses ini.
            loadOnce(context)
            if (chains.remove(taskId) != null) persist(context)
        }
    }

    /** Remove every persisted stage snapshot belonging to the same logical chain. */
    fun removeChain(context: Context?, chainId: String) {
        if (chainId.isBlank()) return
        synchronized(lock) {
            loadOnce(context)
            val taskIds = chains.values.filter { it.chainId == chainId }.map { it.taskId }
            if (taskIds.isNotEmpty()) {
                taskIds.forEach(chains::remove)
                persist(context)
            }
        }
    }

    fun all(context: Context?, now: Long = System.currentTimeMillis()): List<ChainState> =
        synchronized(lock) {
            loadOnce(context)
            val expiredIds = chains.values
                .filter { now - it.savedAt > MAX_AGE_MS }
                .map { it.taskId }
            if (expiredIds.isNotEmpty()) {
                expiredIds.forEach(chains::remove)
                persist(context)
            }
            chains.values.sortedWith(snapshotOrder)
        }

    /**
     * Crash-safe recovery view: a process may die after saving the next stage but
     * before removing the previous snapshot. Only the newest snapshot per logical
     * chain may be resumed, otherwise the previous stage could execute twice.
     */
    fun latestByChain(
        context: Context?,
        additional: Collection<ChainState> = emptyList(),
        now: Long = System.currentTimeMillis()
    ): List<ChainState> =
        (all(context, now) + additional.filter { now - it.savedAt <= MAX_AGE_MS })
            .groupBy { it.chainId }
            .values
            .mapNotNull { snapshots -> snapshots.maxWithOrNull(compareBy<ChainState> { it.stage }.then(snapshotOrder)) }
            .sortedWith(snapshotOrder)

    internal fun toJson(state: ChainState): JSONObject = JSONObject().apply {
        put("taskId", state.taskId); put("goal", state.goal); put("wantsContinue", state.wantsContinue)
        put("stage", state.stage); put("repairsLeft", state.repairsLeft); put("checksLeft", state.checksLeft)
        put("notes", state.notes); put("savedAt", state.savedAt); put("chainId", state.chainId)
        put("requestSequence", state.requestSequence)
        put("application", state.application)
        put("attachmentHash", state.attachmentHash)
        put("dAttestationOperationIds", JSONArray(state.dAttestationOperationIds.sorted()))
        put("provenOutcomes", JSONArray(state.provenOutcomes.toList()))
        put("draftProven", state.draftProven)
        put("recipientSelected", state.recipientSelected)
        put("evidenceBinding", state.evidenceBinding?.toJson() ?: JSONObject.NULL)
        RecoveryLog.write(this,state.recovery)
        SearchObligations.write(this,state.obligations)
    }

    /**
     * Strict decoder for a persisted checkpoint.
     *
     * Missing required data, wrong types and impossible values throw instead of becoming
     * permissive defaults, so a syntactically valid but incomplete object can never pass as a
     * complete checkpoint. A default is kept only where an older persisted format is
     * explicitly supported in code: `chainId` (falls back to `taskId`), `requestSequence`
     * (0), `dAttestationOperationIds` (the task identity) and the additive outcome/evidence
     * fields (`provenOutcomes`, `draftProven`, `recipientSelected`, `application`,
     * `attachmentHash`, `evidenceBinding`).
     */
    internal fun fromJson(o: JSONObject): ChainState = ChainState(
        recovery = RecoveryLog.read(o),
        obligations = SearchObligations.read(o),
        taskId = o.strictString("taskId")?.takeIf { it.isNotBlank() } ?: invalid("taskId"),
        goal = o.strictString("goal") ?: invalid("goal"),
        wantsContinue = o.strictBoolean("wantsContinue") ?: invalid("wantsContinue"),
        stage = o.strictInt("stage")?.takeIf { it >= 1 } ?: invalid("stage"),
        repairsLeft = o.strictInt("repairsLeft")?.takeIf { it >= 0 } ?: invalid("repairsLeft"),
        checksLeft = o.strictInt("checksLeft")?.takeIf { it >= 0 } ?: invalid("checksLeft"),
        notes = o.strictString("notes") ?: invalid("notes"),
        // Never default a missing timestamp to "now": that would make a stale checkpoint
        // look fresh and eligible for recovery.
        savedAt = o.strictLong("savedAt")?.takeIf { it > 0 } ?: invalid("savedAt"),
        chainId = if (o.fieldAbsent("chainId")) {
            o.strictString("taskId")!!
        } else {
            o.strictString("chainId")?.takeIf { it.isNotBlank() } ?: invalid("chainId")
        },
        // Monotonic order: absent keeps the documented legacy 0, a present value must be
        // a valid non-negative integer. Negative order is impossible, not a default.
        requestSequence = if (!o.fieldAbsent("requestSequence")) {
            o.strictLong("requestSequence")?.takeIf { it >= 0 } ?: invalid("requestSequence")
        } else 0L,
        provenOutcomes = if (!o.fieldAbsent("provenOutcomes")) {
            (o.strictStringArray("provenOutcomes") ?: invalid("provenOutcomes")).toSet()
        } else emptySet(),
        draftProven = if (!o.fieldAbsent("draftProven")) {
            o.strictBoolean("draftProven") ?: invalid("draftProven")
        } else false,
        recipientSelected = if (!o.fieldAbsent("recipientSelected")) {
            o.strictBoolean("recipientSelected") ?: invalid("recipientSelected")
        } else false,
        application = if (!o.fieldAbsent("application")) {
            o.strictString("application") ?: invalid("application")
        } else "",
        attachmentHash = if (!o.fieldAbsent("attachmentHash")) {
            o.strictString("attachmentHash") ?: invalid("attachmentHash")
        } else "",
        // A present-but-malformed collection must never degrade to just the task identity:
        // that would understate the D revocation set.
        dAttestationOperationIds = if (!o.fieldAbsent("dAttestationOperationIds")) {
            (o.strictStringArray("dAttestationOperationIds")?.takeIf { it.isNotEmpty() }
                ?: invalid("dAttestationOperationIds")).toSet()
        } else setOf(o.strictString("taskId")!!),
        evidenceBinding = when {
            o.fieldAbsent("evidenceBinding") -> null
            // The canonical writer emits JSON null for "no binding"; that is absence, not corruption.
            o.isNull("evidenceBinding") -> null
            else -> {
                val raw = o.opt("evidenceBinding")
                if (raw !is JSONObject) invalid("evidenceBinding")
                (EvidenceBinding.fromJsonStrict(raw) ?: invalid("evidenceBinding")).takeIf {
                    it.chainId == o.optString("chainId") && it.sourceStage in 1..o.optInt("stage")
                }
            }
        }
    )

    /** Repository-level flags must be real booleans when present; "true" text is corruption. */
    internal fun flagsAreWellFormed(o: JSONObject): Boolean =
        (!o.has("closed") || o.opt("closed") is Boolean) &&
            (!o.has("revocationPending") || o.opt("revocationPending") is Boolean)

    private const val INVALID_PREFIX = "STAGE_CHAIN_CHECKPOINT_INVALID:"

    /** 2^53: the largest magnitude up to which every integer is exactly a double. */
    private const val MAX_EXACT_DOUBLE = 9007199254740992.0

    private fun invalid(field: String): Nothing = throw IllegalArgumentException(INVALID_PREFIX + field)

    /** True only when the key is entirely absent; an explicit JSON null counts as present. */
    private fun JSONObject.fieldAbsent(name: String): Boolean = !has(name)

    private fun JSONObject.strictString(name: String): String? = when (val value = opt(name)) {
        is String -> value
        else -> null
    }

    private fun JSONObject.strictBoolean(name: String): Boolean? = when (val value = opt(name)) {
        is Boolean -> value
        else -> null
    }

    private fun JSONObject.strictInt(name: String): Int? {
        val value = opt(name)
        val asDouble = when (value) {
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

    /**
     * Lossless long parsing. Int and Long are returned directly so a production request
     * sequence near 10^18 never passes through Double, which quantises above 2^53 and
     * would silently change the stored value. A JSON double is accepted only when it is
     * finite, integral and exactly representable; beyond 2^53 the digits are ambiguous.
     */
    private fun JSONObject.strictLong(name: String): Long? = when (val value = opt(name)) {
        is Int -> value.toLong()
        is Long -> value
        is Double ->
            if (value.isFinite() && value % 1.0 == 0.0 &&
                value >= -MAX_EXACT_DOUBLE && value <= MAX_EXACT_DOUBLE
            ) value.toLong() else null
        else -> null
    }

    /** Every entry must be a non-blank string; anything else is a malformed collection. */
    private fun JSONObject.strictStringArray(name: String): List<String>? {
        val array = opt(name) as? JSONArray ?: return null
        val out = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            if (item !is String || item.isBlank()) return null
            out += item
        }
        return out
    }

    internal fun clearAllForTest() {
        synchronized(lock) {
            chains.clear()
            loaded = false
        }
    }

    private fun prefsOf(context: Context?) =
        (context?.applicationContext ?: context)?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadOnce(context: Context?) {
        if (loaded || context == null) return
        try {
            val prefs = prefsOf(context) ?: return
            val raw = prefs.getString(KEY, null)
            if (!raw.isNullOrBlank()) {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val state = fromJson(array.getJSONObject(i))
                    if (state.taskId.isNotBlank()) chains.putIfAbsent(state.taskId, state)
                }
            }
            loaded = true
        } catch (_: Exception) {
            // Tandai percobaan baca selesai agar data rusak tidak menyebabkan loop baca.
            // Checkpoint baru tetap dapat disimpan dan dipulihkan dari proses berikutnya.
            loaded = true
        }
    }

    private fun persist(context: Context?) {
        try {
            val prefs = prefsOf(context) ?: return
            val array = JSONArray()
            chains.values.sortedBy { it.savedAt }.forEach { array.put(toJson(it)) }
            prefs.edit().putString(KEY, array.toString()).apply()
        } catch (error: Exception) {
            StructuredErrorLogger.warn("aSuStageChain", "STAGE_CHAIN_STORE_PERSIST_FAILED", error)
        }
    }
}
