package com.example.asu.planner

import android.content.Context
import com.example.asu.core.FailureSignal
import com.example.asu.executor.ToolRegistry as Tool
import com.example.asu.llm.PayloadScope
import com.example.asu.policy.Redactor
import org.json.JSONArray
import org.json.JSONObject

enum class Delivery { NOT_SENT, SENT, UNKNOWN }
enum class Effect { NONE, OBSERVED, UNKNOWN }
enum class Proof { OPEN, UNPROVEN, RECORDED }

/** A reference to the original row and step, not its argument or output. */
data class Attempt(
    val method: String, val target: String, val origin: String, val cause: FailureSignal,
    val delivery: Delivery, val effect: Effect, val proof: Proof, val count: Int
) {
    internal fun encode() = JSONArray(listOf(method,target,origin,cause.name,delivery.name,effect.name,proof.name,count))
}

data class RecoveryLog(
    val entries: List<Attempt> = emptyList(),
    val reserved: Boolean = false,
    val legacy: Boolean = false
) {
    val pending get() = entries.any { it.proof == Proof.OPEN }

    internal fun encode() = JSONObject().apply {
        put("v",1)
        put("spent",reserved)
        put("events",JSONArray().also { a -> entries.forEach { a.put(it.encode()) } })
    }

    companion object {
        private val digest = Regex("[0-9a-f]{64}")
        private fun seal(row: JSONObject, data: JSONObject) = MandateEvidence.sha256(
            JSONArray(listOf("taskId","chainId","goal","stage","requestSequence","wantsContinue",
                "repairsLeft","checksLeft").map {
                when (it) {
                    "chainId" -> row.opt(it) ?: row.get("taskId")
                    "requestSequence" -> row.opt(it) ?: 0
                    else -> row.get(it)
                }
            }).put(data).toString()
        )

        internal fun write(row: JSONObject, log: RecoveryLog) {
            if (log.legacy) return
            val data = log.encode()
            require(log.entries.size <= 8 && data.toString().toByteArray().size <= 3900)
            row.put("recovery",data).put("recoveryVersion",1).put("recoverySeal",seal(row,data))
        }

        internal fun read(row: JSONObject): RecoveryLog {
            if (!row.has("recovery") && !row.has("recoveryVersion") && !row.has("recoverySeal"))
                return RecoveryLog(legacy=true)
            val data = row.getJSONObject("recovery")
            require(row.get("recoveryVersion")==1 && data.get("v")==1 && data.length()==3)
            require(data.toString().toByteArray().size <= 3900 && row.get("recoverySeal")==seal(row,data))
            val a = data.getJSONArray("events")
            require(a.length() <= 8)
            val events = (0 until a.length()).map { i ->
                val p = a.getJSONArray(i)
                require(p.length()==8 && Tool.find(p.getString(0))!=null &&
                    digest.matches(p.getString(1)) && digest.matches(p.getString(2)))
                Attempt(p.getString(0),p.getString(1),p.getString(2),FailureSignal.valueOf(p.getString(3)),
                    Delivery.valueOf(p.getString(4)),Effect.valueOf(p.getString(5)),Proof.valueOf(p.getString(6)),
                    (p.get(7) as Int).also { require(it > 0) })
            }
            return RecoveryLog(events,data.get("spent") as Boolean)
        }
    }
}

/** All changes of task identity reuse the same authority-free decision. */
internal object RecoveryPolicy {
    private val space = Regex("""\s+""")
    private val exclusive = Regex("""(?i)\b(?:hanya|khusus|wajib|harus|saja|cuma|jangan|tanpa|dilarang|kecuali|via|pakai|gunakan|lewat)\b""")
    private fun query(value: String) = Redactor.redact(value.trim()).take(200).lowercase().replace(space," ")
    internal fun queryKey(term:String) = MandateEvidence.sha256(query(term))
    internal fun supportedLongSequence(goal:String) = orderedSearches(goal).size in 5..8
    private fun key(step: PlanStep) = MandateEvidence.sha256(when (step.action) {
        Tool.WEB_SEARCH -> query(step.target)
        Tool.OPEN_APP, Tool.CLICK_TEXT -> step.target.trim().lowercase().replace(space," ")
        else -> step.target
    })
    private fun installed(ctx: Context, target: String) = runCatching {
        ctx.packageManager.getLaunchIntentForPackage(target)?.component?.packageName == target
    }.getOrDefault(false)

    fun describe(row: PlannerEntity, step: PlanStep, verification: Boolean): Attempt {
        val read = PlannerCompletionPolicy.isReadOnlyPlan(listOf(step))
        val success = step.status==PlannerStatus.SUCCEEDED
        val uncertain = step.status==PlannerStatus.RESULT_UNKNOWN
        val signal = if (uncertain || success) FailureSignal.UNSPECIFIED else step.failureSignal
        val delivery = when {
            success -> Delivery.SENT
            signal in setOf(FailureSignal.MISSING_HANDLER,FailureSignal.MISSING_LABEL,FailureSignal.BUSY,
                FailureSignal.EXPORT_DENIED,FailureSignal.INVALID_INPUT) -> Delivery.NOT_SENT
            signal==FailureSignal.EMPTY_SEARCH || signal==FailureSignal.EXPORT_REVOKED_AFTER_RESPONSE -> Delivery.SENT
            else -> Delivery.UNKNOWN
        }
        val effect = when {
            read || delivery==Delivery.NOT_SENT -> Effect.NONE
            success && !verification -> Effect.OBSERVED
            else -> Effect.UNKNOWN
        }
        val proof = when {
            uncertain || effect==Effect.UNKNOWN -> Proof.OPEN
            success -> Proof.RECORDED
            else -> Proof.UNPROVEN
        }
        val origin = MandateEvidence.sha256(JSONArray(listOf(row.taskId,row.createdAt,step.stepId,step.action,key(step))).toString())
        return Attempt(step.action,key(step),origin,signal,delivery,effect,proof,
            step.retryCount.coerceIn(0,SmartRetryPolicy.MAX_RETRIES)+1)
    }

    // Never evict a parent. On overflow the original Room snapshot stays authoritative.
    fun collect(base: RecoveryLog, row: PlannerEntity, steps: List<PlanStep>, verify: Boolean): RecoveryLog? {
        if (base.legacy || base.reserved) return null
        val history = base.entries.toMutableList()
        for (step in steps) {
            if (step.status !in setOf(PlannerStatus.RESULT_UNKNOWN,PlannerStatus.FAILED,PlannerStatus.SUCCEEDED)) continue
            // Screen refreshes and probes are deliberately repeatable outside
            // a parent fence. Don't reissue a completed search as "continue".
            if (!base.pending && step.status==PlannerStatus.SUCCEEDED && step.action!=Tool.WEB_SEARCH &&
                PlannerCompletionPolicy.isReadOnlyPlan(listOf(step))) continue
            if (Tool.find(step.action)==null) return null
            val entry = describe(row,step,verify && Tool.isTermuxBacked(step.action))
            if (history.none { it.origin==entry.origin }) history += entry
            if (history.size>8) return null
        }
        return RecoveryLog(history)
    }

    private fun alternatives(goal: String, prior: Attempt): Set<String> {
        if (exclusive.containsMatchIn(goal)) return emptySet()
        val terms = goal.trim().lowercase().removePrefix("tolong ").removePrefix("cari ")
            .removePrefix("carikan ").split(Regex("""\s+atau\s+""")).map(::query)
        if (terms.size !in 2..4 || terms.none { MandateEvidence.sha256(it)==prior.target }) return emptySet()
        return terms.filter { it.matches(Regex("""[\p{L}\p{N} ]{1,100}""")) }.toSet()
    }

    private val explicitPagePattern = Regex("""(?i)(?:tolong )?cari ([\p{L}\p{N} ]{1,100}) atau (?:baca|buka) (https://[a-z0-9.-]+(?:/[a-z0-9._/-]*)?)""")
    fun hasExplicitPage(goal:String) = explicitPagePattern.matches(goal.trim())

    private fun explicitPage(goal: String, prior: Attempt): String? {
        if (exclusive.containsMatchIn(goal)) return null
        val parts = explicitPagePattern.matchEntire(goal.trim()) ?: return null
        return parts.groupValues[2].takeIf { MandateEvidence.sha256(query(parts.groupValues[1]))==prior.target }
    }

    fun restoredLaunch(goal: String, steps: List<PlanStep>): String? {
        val one = steps.singleOrNull() ?: return null
        if (one.action!=Tool.OPEN_APP || one.failureSignal!=FailureSignal.MISSING_HANDLER ||
            !goal.trim().matches(Regex("""(?i)(?:tolong )?(?:buka|open) (?:aplikasi )?${Regex.escape(one.target)}"""))) return null
        val next = PlanStep("recheck","Buka aplikasi tujuan",Tool.OPEN_APP,one.target,
            verifyPackage=one.verifyPackage, verifyText=one.verifyText,verifyExact=one.verifyExact,
            verifyTimeoutMs=one.verifyTimeoutMs,details=one.details)
        return JSONObject().put("type","plan").put("steps",JSONArray().put(next.toJson())).toString()
    }

    fun canPlan(ctx: Context, goal: String, log: RecoveryLog, steps: List<PlanStep>): Boolean {
        if (log.reserved || log.legacy) return false
        if (log.pending) {
            val parent = log.entries.singleOrNull { it.proof==Proof.OPEN } ?: return false
            // At present only one bound observation method exists per parent.
            // A child result, positive or negative, cannot attest the parent.
            return log.entries.last()==parent && parent.method in setOf(Tool.READ_FILE,Tool.WRITE_FILE,
                Tool.APPEND_FILE,Tool.LIST_DIR,Tool.OPEN_APP,Tool.OPEN_URI,Tool.CLICK_TEXT,Tool.TYPE_TEXT,
                Tool.SCROLL,Tool.OBSERVE_SCREEN,Tool.TAP_AT,Tool.SWIPE,Tool.GLOBAL_BACK)
        }
        val failed = log.entries.lastOrNull { it.proof==Proof.UNPROVEN } ?: return true
        return when (failed.cause) {
            FailureSignal.MISSING_HANDLER -> steps.any {
                it.action==Tool.OPEN_APP && key(it)==failed.target && installed(ctx,it.target)
            } && log.entries.count { it.method==Tool.OPEN_APP && it.target==failed.target }==1
            FailureSignal.EMPTY_SEARCH, FailureSignal.SEARCH_TRANSIENT, FailureSignal.SEARCH_EXCEPTION ->
                !PayloadScope.of(goal).local && (failed.cause==FailureSignal.SEARCH_TRANSIENT &&
                    log.entries.count { it.target==failed.target }==1 ||
                    explicitPage(goal,failed)!=null || alternatives(goal,failed).any { q -> log.entries.none { it.target==MandateEvidence.sha256(q) } })
            FailureSignal.INVALID_INPUT, FailureSignal.EXPORT_DENIED, FailureSignal.EXPORT_INTERRUPTED,
            FailureSignal.EXPORT_REVOKED_AFTER_RESPONSE, FailureSignal.BUSY -> false
            // No proven new method for generic exceptions or a spent local navigation retry.
            else -> false
        }
    }

    private fun observation(parent: Attempt, step: PlanStep) = when (parent.method) {
        Tool.WRITE_FILE, Tool.APPEND_FILE, Tool.READ_FILE -> step.action==Tool.READ_FILE && key(step)==parent.target
        Tool.LIST_DIR -> step.action==Tool.LIST_DIR && key(step)==parent.target
        Tool.OPEN_APP, Tool.OPEN_URI, Tool.CLICK_TEXT, Tool.TAP_AT, Tool.SWIPE, Tool.SCROLL,
        Tool.GLOBAL_BACK, Tool.TYPE_TEXT, Tool.OBSERVE_SCREEN -> step.action==Tool.OBSERVE_SCREEN
        else -> false // Shell reconciliation belongs to the bound journal/probe, never arbitrary AI shell.
    }

    // Only an explicit ordered list of distinct literal searches can be resumed
    // locally. Never treat an alternative, a condition or arbitrary prose as a tail.
    private val separator = Regex("""(?i)\s+(?:dan|lalu|kemudian|serta)\s+(?=cari(?:kan)?\s)""")
    private val searchClause = Regex("""(?i)cari(?:kan)?\s+([\p{L}\p{N} ]{1,100})""")
    private val qualified = Regex("""(?i)\b(?:atau|jika|bila|kalau|kecuali|sesudah|sebelum|setelah|hasilnya|itu|tadi|tersebut|berdasarkan)\b""")

    private fun orderedSearches(goal: String): List<String> {
        val parts = goal.trim().removeSuffix(".").replaceFirst(Regex("(?i)^tolong +"),"").split(separator)
        if (parts.size !in 2..8 || qualified.containsMatchIn(goal) || exclusive.containsMatchIn(goal)) return emptyList()
        return parts.map { part ->
            val term = searchClause.matchEntire(part)?.groupValues?.get(1)?.trim() ?: return emptyList()
            if (term.isEmpty() || Redactor.redact(term)!=term) return emptyList()
            term
        }
    }

    private fun recorded(log: RecoveryLog, term: String) = log.entries.any {
        it.method == Tool.WEB_SEARCH && it.target == MandateEvidence.sha256(query(term)) && it.proof == Proof.RECORDED
    }

    // Also revalidate previously shortened successors before accepting a terminal row.
    fun incompleteSearch(goal: String, log: RecoveryLog, steps: List<PlanStep>): Boolean {
        if (steps.none { it.action==Tool.WEB_SEARCH } && log.entries.none { it.method==Tool.WEB_SEARCH }) return false
        return orderedSearches(goal).any { term ->
            !recorded(log,term) && steps.none { it.action==Tool.WEB_SEARCH && it.status==PlannerStatus.SUCCEEDED &&
                it.target==term && it.result.isNotBlank() }
        }
    }

    private fun matchesSearchSuffix(goal: String, log: RecoveryLog, steps: List<PlanStep>): Boolean {
        val terms = orderedSearches(goal)
        if (steps.size !in 2..terms.size || terms.map(::query).distinct().size!=terms.size) return false
        val offset = terms.size-steps.size
        return terms.take(offset).all { recorded(log,it) } && steps.withIndex().all { (i,s) ->
            s.action==Tool.WEB_SEARCH && s.target==terms[offset+i] && s.details.isEmpty() &&
                s.verifyPackage.isEmpty() && s.verifyText.isEmpty() && !s.stopAfterResult &&
                s.dependencies.all { dep -> steps.take(i).any { it.stepId==dep } }
        }
    }

    /** Keep the original unattempted work in the same queued repair as the retry.
     * No query is synthesized from the prompt and no prior success is reissued. */
    fun retainedRetry(goal: String, log: RecoveryLog, steps: List<PlanStep>): List<PlanStep>? {
        if (!matchesSearchSuffix(goal,log,steps) || log.pending || log.legacy || log.reserved) return null
        val i = steps.indexOfFirst { it.status!=PlannerStatus.SUCCEEDED }
        if (i !in 0 until steps.lastIndex) return null
        val failed = steps[i]
        if (failed.status!=PlannerStatus.FAILED || failed.failureSignal!=FailureSignal.SEARCH_TRANSIENT ||
            log.entries.lastOrNull()?.target!=key(failed) || log.entries.count { it.target==key(failed) }!=1) return null
        if (steps.drop(i+1).any { tail -> tail.status!=PlannerStatus.PLANNED || tail.dispatchStarted==true ||
                tail.retryCount!=0 || log.entries.any { it.target==key(tail) } }) return null
        return steps.drop(i).map { PlanStep(it.stepId,"Pencarian",Tool.WEB_SEARCH,it.target) }
    }

    private fun followsRetry(goal: String, log: RecoveryLog, step: PlanStep, sequence: List<PlanStep>): Boolean {
        val prior = log.entries.lastOrNull() ?: return false
        if (prior.method!=Tool.WEB_SEARCH || prior.cause!=FailureSignal.SEARCH_TRANSIENT || prior.count!=1 ||
            step.action!=Tool.WEB_SEARCH || !matchesSearchSuffix(goal,log,sequence)) return false
        val i = sequence.indexOfFirst { it===step }
        return i>0 && key(sequence.first())==prior.target &&
            sequence.take(i).all { it.status==PlannerStatus.SUCCEEDED && it.result.isNotBlank() }
    }

    fun permits(ctx: Context, goal: String, log: RecoveryLog, step: PlanStep,
                sequence: List<PlanStep> = emptyList()): Boolean {
        if (log.legacy || log.reserved) return false
        if (step.action in setOf(Tool.WEB_SEARCH,Tool.WEB_OPEN) && PayloadScope.of(goal).local) return false
        if (log.pending) {
            val parent = log.entries.singleOrNull { it.proof==Proof.OPEN } ?: return false
            return log.entries.last()==parent && observation(parent,step) && step.details.isEmpty()
        }
        val same = log.entries.filter { it.method==step.action && it.target==key(step) }
        if (same.isNotEmpty()) return same.size==1 && log.entries.last()==same.single() && when (same.single().cause) {
            FailureSignal.SEARCH_TRANSIENT -> step.action==Tool.WEB_SEARCH && same.single().count==1
            FailureSignal.MISSING_HANDLER -> step.action==Tool.OPEN_APP && installed(ctx,step.target)
            else -> false
        }
        val failure = log.entries.lastOrNull { it.proof==Proof.UNPROVEN } ?: return true
        if (followsRetry(goal,log,step,sequence)) return true
        if (failure.method==Tool.WEB_SEARCH && failure.cause in setOf(FailureSignal.EMPTY_SEARCH,
                FailureSignal.SEARCH_TRANSIENT,FailureSignal.SEARCH_EXCEPTION))
            return step.action==Tool.WEB_SEARCH && query(step.target) in alternatives(goal,failure) ||
                step.action==Tool.WEB_OPEN && step.target==explicitPage(goal,failure)
        return false
    }

    /** Prepare a new value for the planner's existing full-row CAS. Preserve
     * every envelope field owned by the chat lifecycle, including stop flags. */
    fun debitNavigation(row: PlannerEntity, step: PlanStep): PlannerEntity? {
        val log = history(row)
        if (log.legacy || log.reserved || log.pending || log.entries.size>=8 || row.stageChainState.isBlank() ||
            step.action!=Tool.CLICK_TEXT || step.failureSignal!=FailureSignal.MISSING_LABEL) return null
        val envelope = JSONObject(row.stageChainState)
        val left = envelope.get("repairsLeft") as? Int ?: return null
        if (left !in 1..2 || envelope.get("taskId")!=row.taskId || envelope.get("goal")!=row.userGoal) return null
        val entry = describe(row,step.copy(status=PlannerStatus.FAILED),false)
        if (log.entries.any { it.method==entry.method && it.target==entry.target }) return null
        envelope.put("repairsLeft",left-1)
        RecoveryLog.write(envelope,log.copy(entries=log.entries+entry))
        return row.copy(stageChainState=envelope.toString())
    }

    fun history(row: PlannerEntity): RecoveryLog = if (row.stageChainState.isBlank()) RecoveryLog()
        else runCatching { RecoveryLog.read(JSONObject(row.stageChainState)) }
            .getOrElse { RecoveryLog(legacy=true) }

    fun prompt(log: RecoveryLog) = when {
        log.pending -> "\nRESULT_UNKNOWN induk belum terbukti. Hanya observasi sasaran asal. Jangan ulangi efek melalui cara apa pun."
        log.entries.isNotEmpty() -> "\nRiwayat metode: " + log.entries.joinToString { "${it.method}=${it.cause}/${it.proof}" } +
            ". Hindari pengulangan tanpa perubahan. Gunakan hanya alternatif yang diizinkan."
        else -> ""
    }
}
