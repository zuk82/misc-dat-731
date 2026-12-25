package com.example.asu.chat

import com.example.asu.core.StructuredErrorLogger
import android.content.Context
import com.example.asu.policy.Redactor
import com.example.asu.planner.EvidenceBinding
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
    val dAttestationOperationIds: Set<String> = setOf(taskId.ifBlank { chainId })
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
    }

    internal fun fromJson(o: JSONObject): ChainState = ChainState(
        taskId = o.getString("taskId"), goal = o.optString("goal"), wantsContinue = o.optBoolean("wantsContinue"),
        stage = o.optInt("stage", 1), repairsLeft = o.optInt("repairsLeft"), checksLeft = o.optInt("checksLeft"),
        notes = o.optString("notes"), savedAt = o.optLong("savedAt", System.currentTimeMillis()),
        chainId = o.optString("chainId").ifBlank { o.optString("taskId") },
        requestSequence = o.optLong("requestSequence", 0L),
        provenOutcomes = o.optJSONArray("provenOutcomes")?.let { array ->
            buildSet {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        } ?: emptySet(),
        draftProven = o.optBoolean("draftProven", false),
        recipientSelected = o.optBoolean("recipientSelected", false),
        application = o.optString("application"),
        attachmentHash = o.optString("attachmentHash"),
        dAttestationOperationIds = o.optJSONArray("dAttestationOperationIds")?.let { array ->
            buildSet {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        } ?: setOf(o.optString("taskId").ifBlank { o.optString("chainId") }),
        evidenceBinding = EvidenceBinding.fromJson(o.optJSONObject("evidenceBinding"))?.takeIf {
            it.chainId == o.optString("chainId") && it.sourceStage in 1..o.optInt("stage")
        }
    )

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
