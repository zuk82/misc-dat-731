package com.example.asu.planner

import android.content.Context
import com.example.asu.core.ActionResult
import com.example.asu.core.FailureSignal
import com.example.asu.executor.ToolRegistry as Tool
import com.example.asu.llm.PayloadScope
import com.example.asu.policy.Redactor
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs
import org.json.JSONArray
import org.json.JSONObject

/** No query text, provider output, authorization or personal identifier in the added envelope. */
data class SearchProgress internal constructor(
    internal val mandate: String,
    internal val owner: String,
    internal val items: List<SearchItem>
) {
    internal val complete get() = items.isNotEmpty() && items.all { it.state == SearchState.VERIFIED }
    internal fun report(): String {
        val done = items.indices.filter { items[it].state == SearchState.VERIFIED }
        val missing = items.indices.filterNot { it in done }
        fun labels(indices:List<Int>) = indices.joinToString { (it+1).toString() }.ifEmpty { "belum ada" }
        return "Hasil pencarian terverifikasi ${labels(done)}. Hasil yang masih diperlukan ${labels(missing)}. " +
            "Bukti belum lengkap. Periksa kueri atau berikan alternatif untuk bagian yang tersisa."
    }
}

internal enum class SearchState { PLANNED, OPEN, UNCERTAIN, VERIFIED }
internal data class SearchItem(
    val id: String, val state: SearchState, val requires: Int,
    val choice: Int = -1, val stage: Int = 0, val origin: String = "", val proof: String = ""
) {
    fun encode() = JSONArray(listOf(id,state.name,requires,choice,stage,origin,proof))
}

/** Parse only unambiguous literal search imperatives. Resolve the original goal, never a proposed plan. */
internal object SearchObligations {
    private val prefix = Regex("""(?i)^(?:tolong\s+)?cari(?:kan)?\s+""")
    private val join = Regex("""(?i)\s+(dan|serta|kemudian|lalu)\s+cari(?:kan)?\s+""")
    private val option = Regex("""(?i)\s+atau\s+(?:cari(?:kan)?\s+)?""")
    private val qualifier = Regex("""(?i)\b(?:hanya|khusus|wajib|harus|saja|cuma|jangan|tanpa|dilarang|kecuali|via|pakai|gunakan|lewat|jika|kalau|bila|sesudah|setelah|sebelum|berdasarkan|hasilnya|sebelumnya|tadi|tersebut|itu|dari|layar|lokal|offline|lalu|kemudian|cari|carikan|atau)\b""")
    private val literal = Regex("""[\p{L}\p{N} ]{1,100}""")
    private val digest = Regex("[a-f0-9]{64}")
    private fun hash(vararg values: Any) = MandateEvidence.sha256(JSONArray(values.toList()).toString())
    private fun session(scope: ChatHistoryScope) = hash(scope.profileId,scope.sessionId,scope.generation)
    private data class Group(val choices: List<String>, val requires: Int)

    private fun groups(goal: String): List<Group> {
        val text = goal.trim().removeSuffix(".")
        if (!prefix.containsMatchIn(text)) return emptyList()
        val body = text.replaceFirst(prefix,"")
        val parts = body.split(join)
        if (parts.size !in 1..4) return emptyList() // existing 5–8 literal route stays in RecoveryPolicy
        val links = join.findAll(body).map { it.groupValues[1].lowercase() }.toList()
        val seen = mutableSetOf<String>()
        var deps = 0
        return parts.mapIndexed { index, part ->
            if (index>0 && links[index-1] in setOf("lalu","kemudian")) deps=(1 shl index)-1
            val choices = part.split(option).map(String::trim)
            if (choices.size !in 1..4 || choices.any {
                    !literal.matches(it) || qualifier.containsMatchIn(it) || Redactor.redact(it)!=it ||
                        !seen.add(RecoveryPolicy.queryKey(it))
                }) return emptyList()
            Group(choices,deps)
        }
    }

    // Keep groups() unchanged. A historical v1 receipt must remain decodable
    // even if a new request with the same wording would require clarification.
    private val restriction = Regex("""(?i)\b(?:jangan|dilarang|jika|bila|kalau|kecuali|asalkan|apabila|kemudian|lalu|atau|berdasarkan|tergantung|hasilnya|tanpa)\b""")
    private val imperative = Regex("""(?i)\bcari(?:kan)?\b""")
    fun scope(goal:String):SearchScope {
        val text=goal.trim()
        val visible=com.example.asu.policy.QuotedContent.mask(text)
        if (imperative.matches(text)) return SearchScope.UNRESOLVED
        if (!prefix.containsMatchIn(text)) {
            return if (imperative.containsMatchIn(visible) && restriction.containsMatchIn(visible) &&
                Regex("""(?i)^(?:tolong\s+)?(?:jangan|dilarang|jika|bila|kalau|apabila)\b""").containsMatchIn(text))
                SearchScope.UNRESOLVED else SearchScope.OUTSIDE
        }
        if (RecoveryPolicy.supportedLongSequence(text) || RecoveryPolicy.hasExplicitPage(text)) return SearchScope.OUTSIDE
        if (groups(text).isNotEmpty() &&
            !Regex("""(?i)\b(?:asalkan|apabila|tergantung)\b""").containsMatchIn(text)) return SearchScope.MAPPED
        // An unparsed compound cannot silently fall back to an untracked single search.
        if (visible==text && imperative.findAll(visible).count()==1 && !restriction.containsMatchIn(visible) &&
            Regex("""(?i)^(?:hanya|khusus|wajib)\s+(?:dengan\s+)?kueri\s+[\p{L}\p{N} ]{1,100}$""")
                .matches(text.replaceFirst(prefix,""))) return SearchScope.OUTSIDE
        return SearchScope.UNRESOLVED
    }

    fun ambiguous(goal:String) = scope(goal)==SearchScope.UNRESOLVED

    fun accepts(goal:String,steps:List<PlanStep>):Boolean {
        if (ambiguous(goal)) return false
        val spec=groups(goal)
        if (spec.isEmpty()) return true
        val selected=mutableSetOf<Int>()
        for (step in steps) {
            if (step.action==Tool.OBSERVE_SCREEN) continue
            val index=spec.indexOfFirst { step.target in it.choices }
            if (step.action!=Tool.WEB_SEARCH || index<0 || !selected.add(index)) return false
            if (spec.indices.any { spec[index].requires and (1 shl it)!=0 && it !in selected }) return false
        }
        return selected.isNotEmpty()
    }

    fun start(goal: String, chain: String, sequence: Long, scope: ChatHistoryScope? = null): SearchProgress? {
        val spec = groups(goal)
        if (spec.isEmpty()) return null
        val mandate = hash(1,chain,sequence,goal)
        return SearchProgress(mandate,scope?.let(::session).orEmpty(),spec.mapIndexed { i,g ->
            SearchItem(hash(mandate,i), SearchState.PLANNED,g.requires)
        })
    }

    private fun seal(row: JSONObject, data: JSONObject) =
        hash(row.getString("recoverySeal"),row.getLong("savedAt"),data)
    fun write(row: JSONObject, progress: SearchProgress?) {
        if (progress==null) return
        val data = JSONObject().put("v",1).put("mandate",progress.mandate).put("owner",progress.owner)
            .put("items",JSONArray().also { a -> progress.items.forEach { a.put(it.encode()) } })
        val before=row.toString().toByteArray().size
        row.put("obligations",data).put("obligationVersion",1).put("obligationSeal",seal(row,data))
        require(row.toString().toByteArray().size-before<=2048)
    }

    /** Old checkpoints are readable for inspection. Never infer fresh authority or evidence from absence. */
    fun read(row: JSONObject): SearchProgress? {
        if (!row.has("obligations") && !row.has("obligationVersion") && !row.has("obligationSeal")) return null
        val data = row.getJSONObject("obligations")
        require(row.get("obligationVersion")==1 && data.get("v")==1 && data.length()==4 &&
            data.toString().toByteArray().size<=1900 && row.get("obligationSeal")==seal(row,data))
        val goal = row.getString("goal")
        val expected = requireNotNull(start(goal,row.getString("chainId"),row.getLong("requestSequence")))
        val spec = groups(goal)
        val owner = data.get("owner") as String
        val items = data.getJSONArray("items")
        val stage = row.getInt("stage")
        require(data.get("mandate")==expected.mandate && items.length()==expected.items.size &&
            (digest.matches(owner) || owner.isEmpty() && stage==1))
        val parsed = expected.items.mapIndexed { i, slot ->
            val item=items.getJSONArray(i)
            require(item.length()==7 && item.get(0)==slot.id && item.get(2)==slot.requires)
            val x=slot.copy(state=SearchState.valueOf(item.get(1) as String),choice=item.get(3) as Int,
                stage=item.get(4) as Int,origin=item.get(5) as String,proof=item.get(6) as String)
            if (x.state==SearchState.PLANNED) require(x==slot)
            else require(owner.isNotEmpty() && x.choice in spec[i].choices.indices && x.stage in 1..stage &&
                digest.matches(x.origin) && if (x.state==SearchState.VERIFIED) digest.matches(x.proof) else x.proof.isEmpty())
            x
        }
        val result=expected.copy(owner=owner,items=parsed)
        require(parsed.all { it.state==SearchState.PLANNED || ready(result,it) })
        return result
    }

    private fun ready(progress:SearchProgress, item:SearchItem) = progress.items.indices.all {
        item.requires and (1 shl it)==0 || progress.items[it].state==SearchState.VERIFIED
    }
    private fun origin(row:PlannerEntity, step:PlanStep) = RecoveryPolicy.describe(row,step,false).origin
    private fun proof(progress: SearchProgress, slot: SearchItem, step: PlanStep, id: String) =
        hash(progress.mandate,progress.owner,slot.id,id,step.target,step.result)

    fun current(row:PlannerEntity): SearchProgress? = if (row.stageChainState.startsWith("{"))
        runCatching { read(JSONObject(row.stageChainState)) }.getOrNull() else null

    fun pin(row:PlannerEntity, scope:ChatHistoryScope?): PlannerEntity {
        val p=current(row) ?: return row
        if (p.owner.isNotEmpty()) return row
        val json=JSONObject(row.stageChainState)
        write(json,p.copy(owner=session(requireNotNull(scope))))
        return row.copy(stageChainState=json.toString())
    }

    fun admitted(row:PlannerEntity, p:SearchProgress?, log:RecoveryLog, stage:Int, scope:ChatHistoryScope?):Boolean {
        val spec=groups(row.userGoal)
        if (spec.isEmpty()) return p==null
        if (p==null || scope==null || log.legacy || p.owner.isNotEmpty() && p.owner!=session(scope)) return false
        val steps=row.parseStepsStrict() ?: return false
        if (p.owner.isEmpty() && (stage!=1 || steps.any { it.status!=PlannerStatus.PLANNED })) return false
        for ((i,item) in p.items.withIndex()) {
            if (item.state==SearchState.PLANNED) continue
            val target=spec[i].choices[item.choice]
            if (item.stage<stage) {
                if (log.entries.none { it.origin==item.origin && it.method==Tool.WEB_SEARCH &&
                        it.target==RecoveryPolicy.queryKey(target) &&
                        (item.state!=SearchState.VERIFIED || it.proof==Proof.RECORDED) }) return false
            } else {
                val step=steps.singleOrNull { it.action==Tool.WEB_SEARCH && it.target==target &&
                    origin(row,it)==item.origin } ?: return false
                if (item.state==SearchState.VERIFIED && (step.status!=PlannerStatus.SUCCEEDED ||
                        step.result.isBlank() || item.proof!=proof(p,item,step,item.origin))) return false
                if (item.state!=SearchState.VERIFIED && step.status==PlannerStatus.SUCCEEDED) return false
            }
        }
        return steps.filter { it.action==Tool.WEB_SEARCH && it.status==PlannerStatus.SUCCEEDED }.all { step ->
            p.items.any { it.stage==stage && it.state==SearchState.VERIFIED && it.origin==origin(row,step) }
        }
    }

    fun managed(row: PlannerEntity) = row.stageChainState.isNotBlank() &&
        (groups(row.userGoal).isNotEmpty() || ambiguous(row.userGoal) || current(row)!=null)

    fun incomplete(context:Context, row:PlannerEntity):Boolean {
        if (row.stageChainState.isBlank()) return false
        if (ambiguous(row.userGoal)) return true
        if (groups(row.userGoal).isEmpty()) return false
        val p=current(row) ?: return true
        val log = RecoveryPolicy.history(row)
        return log.reserved || !p.complete || !admitted(row,p,log,JSONObject(row.stageChainState).getInt("stage"),
            UserPrefs(context).recoveryScope())
    }

    /** Read the actual result behind each receipt, including retired stages. A log entry
     * alone cannot substitute for a missing or modified source row. Non-pilot returns []. */
    suspend fun verifiedFindings(row: PlannerEntity, dao: PlannerDao, partial:Boolean=false): List<String>? {
        if (row.stageChainState.isNotBlank() && ambiguous(row.userGoal)) return null
        val progress = current(row) ?: return if (managed(row)) null else emptyList()
        if (!partial && !progress.complete) return null
        val json = JSONObject(row.stageChainState)
        val stage = json.getInt("stage")
        val sources = mutableListOf(row)
        if (progress.items.any { it.state==SearchState.VERIFIED && it.stage < stage }) {
            val ids = json.optJSONArray("dAttestationOperationIds") ?: return null
            if (ids.length() !in 1..(stage + 1)) return null
            val seen = mutableSetOf(row.taskId)
            for (i in 0 until ids.length()) {
                val id = ids.optString(i)
                if (id.isBlank() || !seen.add(id)) continue
                val prior = dao.getTask(id) ?: continue
                if (prior.stageChainState == RETIRED_CHAIN && prior.userGoal == row.userGoal) sources += prior
            }
        }
        val spec = groups(row.userGoal)
        val expected=start(row.userGoal,json.getString("chainId"),json.getLong("requestSequence")) ?: return null
        val required=expected.items.mapIndexed { i,item -> SearchRequirement(item.id,spec[i].choices,item.requires) }
        val results=sources.flatMap { source ->
            source.parseStepsStrict().orEmpty().mapIndexedNotNull { pos,step ->
                if (step.action!=Tool.WEB_SEARCH || step.status!=PlannerStatus.SUCCEEDED || step.result.isBlank())
                    null else Triple(source.taskId,origin(source,step),pos to step)
            }
        }
        val receipts=progress.items.mapIndexedNotNull { index,item ->
            if (item.state!=SearchState.VERIFIED) return@mapIndexedNotNull null
            val target=spec.getOrNull(index)?.choices?.getOrNull(item.choice) ?: return null
            val (position,step)=results.singleOrNull { (id,key,value) ->
                (item.stage==stage)==(id==row.taskId) && key==item.origin && value.second.target==target
            }?.third ?: return null
            if (proof(progress,item,step,item.origin)!=item.proof) return null
            SearchReceipt(item.id,item.origin,progress.owner,target,item.stage,position,step.result)
        }
        val matched=SearchEvaluation.evaluate(required,progress.owner,receipts) ?: return null
        if (!partial && matched.size!=required.size) return null
        return matched.map { it.text }
    }

    fun labels(goal:String,progress:SearchProgress):List<String> = groups(goal).mapIndexed { index,group ->
        group.choices.getOrNull(progress.items[index].choice) ?: group.choices.joinToString(" atau ")
    }

    fun record(row:PlannerEntity, step:PlanStep, state:SearchState):PlannerEntity {
        if (step.action!=Tool.WEB_SEARCH) return row
        val p=current(row) ?: return row
        val spec=groups(row.userGoal)
        val i=spec.indexOfFirst { step.target in it.choices }
        require(i>=0)
        val slot=p.items[i]
        require(ready(p,slot) && slot.state in setOf(SearchState.PLANNED,SearchState.OPEN))
        val json=JSONObject(row.stageChainState)
        val id=origin(row,step)
        val updated=slot.copy(state=state,choice=spec[i].choices.indexOf(step.target),
            stage=json.getInt("stage"),origin=id,proof=if(state==SearchState.VERIFIED) proof(p,slot,step,id) else "")
        val items=p.items.toMutableList().apply { set(i,updated) }
        write(json,p.copy(items=items))
        return row.copy(stageChainState=json.toString())
    }

    fun matches(result:ActionResult, step:PlanStep, started:Long):Boolean {
        val observed=result.searchObservation ?: return false
        return result.action==Tool.WEB_SEARCH && step.target==result.target && observed.query==step.target &&
            observed.started>=started && observed.hits>0 && result.stdout.isNotBlank() &&
            result.stdout==observed.text && result.stdout==result.message
    }

    private fun safeHistory(log:RecoveryLog) = !log.legacy && !log.pending && !log.reserved &&
        log.entries.all { it.proof==Proof.RECORDED || it.method==Tool.WEB_SEARCH && it.cause in
            setOf(FailureSignal.EMPTY_SEARCH,FailureSignal.SEARCH_TRANSIENT,FailureSignal.SEARCH_EXCEPTION) }

    private fun mayTry(log:RecoveryLog, term:String):Boolean {
        val target=RecoveryPolicy.queryKey(term)
        val prior=log.entries.filter { it.method==Tool.WEB_SEARCH && it.target==target }
        if (prior.isEmpty()) return true
        return prior.size==1 && prior.single()==log.entries.last() && prior.single().count==1 &&
            prior.single().cause==FailureSignal.SEARCH_TRANSIENT
    }

    /** Recheck the slot and dependency mask against this precise Room snapshot at dispatch. */
    fun permits(row:PlannerEntity, progress:SearchProgress, log:RecoveryLog, step:PlanStep):Boolean {
        if (ambiguous(row.userGoal) || step.action!=Tool.WEB_SEARCH || step.details.isNotBlank() || step.verifyText.isNotBlank() ||
            step.verifyPackage.isNotBlank() || step.stopAfterResult || !safeHistory(log) ||
            progress.items.any { it.state==SearchState.UNCERTAIN } || PayloadScope.of(row.userGoal).local) return false
        val i=groups(row.userGoal).indexOfFirst { step.target in it.choices }
        if (i<0) return false
        val slot=progress.items[i]
        if (slot.state==SearchState.VERIFIED || !ready(progress,slot)) return false
        // Same-stage failures have not yet been debited into the attempt log.
        if (slot.state==SearchState.OPEN && log.entries.none { it.origin==slot.origin }) return false
        return mayTry(log,step.target)
    }

    /** No data is read from the observation. Only a disconnected first-stage
     * probe can be dropped, after checking the entire original graph. */
    private fun independentSearches(row:PlannerEntity, progress:SearchProgress, graph:List<PlanStep>):List<PlanStep>? {
        if (graph.all { it.action==Tool.WEB_SEARCH }) return graph
        val probe=graph.firstOrNull() ?: return null
        if (probe.action!=Tool.OBSERVE_SCREEN || probe.status!=PlannerStatus.SUCCEEDED ||
            probe.target.isNotBlank() || probe.dependencies.isNotEmpty() ||
            row.parseStepsStrict()!=graph || current(row)!=progress ||
            JSONObject(row.stageChainState).optInt("stage")!=1 || ambiguous(row.userGoal)) return null
        if (graph.any { step ->
                step.details.isNotBlank() || step.stopAfterResult || step.verifyExact ||
                step.verifyText.isNotBlank() || step.verifyPackage.isNotBlank() ||
                step.dependencies.contains(probe.stepId) || step.pendingSendScope.isNotBlank() ||
                step.evidenceBinding.isNotBlank() || step.outcomeEvidence.isNotBlank() ||
                step.preOutcomeObservation.isNotBlank() || step.verifyTimeoutMs!=3000L ||
                step.retryCount!=0 || step.maxRetries!=0 || "{{" in step.description
            }) return null
        val searches=graph.drop(1)
        if (searches.any { it.action!=Tool.WEB_SEARCH } || searches.none { step ->
                step.status==PlannerStatus.SUCCEEDED && progress.items.any {
                    it.state==SearchState.VERIFIED && it.stage==1 && it.origin==origin(row,step)
                }
            }) return null
        return searches
    }

    /** Choose only literal options explicitly present in the mandate. No widening of the global fence. */
    fun remaining(row:PlannerEntity, p:SearchProgress, log:RecoveryLog, graph:List<PlanStep>):List<PlanStep>? {
        val steps=independentSearches(row,p,graph) ?: return null
        if (p.items.size<2 || p.complete || !safeHistory(log) || PayloadScope.of(row.userGoal).local ||
            p.items.any { it.state==SearchState.UNCERTAIN } || steps.none { it.action==Tool.WEB_SEARCH } ||
            steps.any { it.action!=Tool.WEB_SEARCH || it.details.isNotBlank() || it.stopAfterResult ||
                it.verifyText.isNotBlank() || it.verifyPackage.isNotBlank() ||
                it.status !in setOf(PlannerStatus.SUCCEEDED,PlannerStatus.PLANNED,PlannerStatus.FAILED) } ||
            steps.none { it.status==PlannerStatus.SUCCEEDED || it.status==PlannerStatus.FAILED }) return null
        val spec=groups(row.userGoal)
        // A plan edge may be omitted on reconstruction only if the mandate already
        // enforces it. Never reinterpret an extra data dependency as independence.
        for ((index, step) in steps.withIndex()) {
            val slot = spec.indexOfFirst { step.target in it.choices }
            if (slot < 0) return null
            for (dep in step.dependencies) {
                val prior = steps.take(index).singleOrNull { it.stepId == dep } ?: return null
                val before = spec.indexOfFirst { prior.target in it.choices }
                if (before < 0 || spec[slot].requires and (1 shl before) == 0) return null
            }
        }
        val result=mutableListOf<PlanStep>()
        var blocked=0
        for ((i,item) in p.items.withIndex()) {
            if (item.state==SearchState.VERIFIED) continue
            val terms=spec[i].choices
            val term=terms.firstOrNull { mayTry(log,it) }
            if (term==null || item.requires and blocked!=0) {
                blocked=blocked or (1 shl i)
                continue
            }
            result+=PlanStep("search${i+1}","Pencarian ${i+1}",Tool.WEB_SEARCH,term)
        }
        return result.takeIf { it.isNotEmpty() && log.entries.size+it.size<=8 }
    }
}
