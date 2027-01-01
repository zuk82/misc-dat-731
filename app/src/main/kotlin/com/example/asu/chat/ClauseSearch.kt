package com.example.asu.chat

import com.example.asu.llm.AiBrain
import com.example.asu.llm.BrainResponse
import com.example.asu.llm.BrainSource
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.ProviderMeter
import com.example.asu.planner.MandateEvidence
import com.example.asu.planner.SearchObligations
import com.example.asu.planner.SearchScope
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

/** Narrow a mixed request to a single managed search. The chain identity is already
 * bound to the mandate and the owner. Bind the consent revision there too, so a
 * resumed search cannot acquire new privileges or claim the entire turn. */
internal object ClauseSearch {
    private const val PREFIX = "clause-"
    private const val SYSTEM = "Kembalikan satu objek JSON dengan type action, action webSearch, target kueri persis setelah kata Cari dan details kosong. Jangan tambahkan langkah atau data lain."

    fun id(revision: String) = PREFIX + UUID.randomUUID() + "-" + MandateEvidence.sha256(revision)
    fun projected(id: String) = id.startsWith(PREFIX)
    fun matches(id: String, revision: String) = id.endsWith("-" + MandateEvidence.sha256(revision))

    fun project(frame: GoalFrame, node: GoalFrame.Node): GoalFrame? {
        if (frame.planOnly || node.task.op != GoalFrame.Op.WEB || node.task.denied ||
            node.constraints.isNotEmpty() || node.task.value.isBlank()) return null
        val query = node.task.value
        if (!frame.objective.substring(node.span).endsWith(query)) return null
        val prompt = "Cari $query"
        if (!com.example.asu.llm.OnlineProjection.publicTurn(prompt) ||
            SearchObligations.scope(prompt) != SearchScope.MAPPED) return null
        val narrowed = GoalFrame.parse(prompt).restrictedBy(frame)
        if (narrowed.localPlan || narrowed.intent.blocksConsequentialAction) return null
        return narrowed.copy(payload=narrowed.payload.copy(history=false,memory=false,documents=false))
    }

    /** No history expansion, memory lookup, action adapter, repair or summary here.
     * The orchestrator still checks the proposal and publishes through the WO-030 queue. */
    suspend fun propose(brain: AiBrain, frame: GoalFrame, current: () -> Boolean): BrainResponse? {
        val turn = brain.authorized(frame,current)
        if (turn.providers.isEmpty() || !turn.current()) return null
        val answer = try {
            brain.complete(turn,frame.objective,SYSTEM,true,ProviderMeter(),retryRateLimit=false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return null
        }
        val action = runCatching { JSONObject(answer) }.getOrNull()?.takeIf {
            it.optString("type","action") == "action" &&
                it.keys().asSequence().all { key -> key in setOf("type","action","target","details") && it.get(key) is String }
        }
        return BrainResponse(BrainSource.ONLINE,"","",singleActionJson=action?.toString())
    }
}
