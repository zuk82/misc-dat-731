package asu.sim

import java.util.UUID

enum class Cause { BUSY, OFFLINE, INCOMPATIBLE, DENIED, INVALID_TARGET, TRANSIENT }
enum class Action { START, RETRY, SWITCH, REQUEST_APPROVAL, CHOOSE, ASK_USER, WAIT, RECONCILE,
    STOP_STRATEGY, PAUSED, CANCELLED, COMPLETE, REPLAN }
data class Conditions(val now: Long, val online: Boolean = false, val budget: Int,
                      val baseDelay: Long = 5, val maxDelay: Long = 300) {
    init { require(now in 0..Long.MAX_VALUE/2 && budget>=0 && baseDelay in 1..maxDelay && maxDelay<=86400) }
}
internal data class Failure(val cause: Cause,val at: Long,val consecutive: Int)
internal class History(var spent: Long=0, val errors: MutableMap<Component,Failure> = linkedMapOf())
class DecisionStep internal constructor(val action: Action, val step: String?=null,
    val work: Work?=null, val waitUntil: Long?=null, val gate: Gate?=work?.route?.gate,
    val cost: Int=0, val reason: Cause?=null) {
    val simulation get() = true
}
class Tick internal constructor(val decision: DecisionStep,val issued: Pending? = null)
internal fun Offer.units(): Int = when(boundary) {
    Boundary.LOCAL -> 1
    Boundary.OTHER_APP -> 2
    Boundary.NETWORK -> 4
}
internal fun Failure.retryAt(c:Conditions): Long {
    val delay = (c.baseDelay * (1L shl (consecutive-1).coerceIn(0,20))).coerceAtMost(c.maxDelay)
    return at + delay
}

/** Computes one scheduling decision. Never polls in a loop. */
internal class Scheduler(private val flow: Workflow,private val history: Map<UUID,History>,
                         private val invalidTargets: Set<UUID>,
                         private val c: Conditions,private val current:(Target)->Inventory) {
    private fun candidate(s: SavedStep): DecisionStep {
        val key=s.step.key
        val t=s.step.target
        // An invalid target is not an app failure. Never even ask for a route.
        if(t.revision in invalidTargets)
            return DecisionStep(Action.ASK_USER,key,reason=Cause.INVALID_TARGET)
        val h=history[t.revision] ?: History()
        val raw=current(t)
        val pinned=s.routing.pinned
        val relevant=raw.entries.filter { it.matches(t) && (pinned==null || it.id==pinned) &&
            it.id.pkg!=s.routing.excluded && it.allowed && it.compatible(t,raw.api) }
        val blocked=mutableSetOf<Component>()
        var earliest: Long?=null
        var why: Cause?=null
        var network=false
        var over=false
        for(o in relevant) {
            val failure=h.errors[o.id]
            when {
                failure?.cause==Cause.INCOMPATIBLE || failure?.cause==Cause.DENIED -> {
                    blocked.add(o.id)
                    why=failure.cause
                }
                !c.online && o.boundary==Boundary.NETWORK -> {
                    blocked.add(o.id)
                    network=true
                }
                h.spent+o.units()>c.budget -> {
                    blocked.add(o.id)
                    over=true
                }
                failure!=null && failure.cause!=Cause.OFFLINE && failure.retryAt(c)>c.now -> {
                    blocked.add(o.id)
                    val time=failure.retryAt(c)
                    if(earliest==null || time<earliest) { earliest=time; why=failure.cause }
                }
            }
        }
        // Suppress all records for an ineligible component, never just a conflicting record.
        val filtered=raw.filtered { it.id !in blocked }
        val w=flow.plan(key) { if(it===t) filtered else current(it) }!!
        val gate=w.route.gate
        if(gate==Gate.PERMISSION || gate==Gate.STALE || gate==Gate.CONFLICT)
            return DecisionStep(Action.ASK_USER,key,w)
        if(relevant.isNotEmpty() && relevant.all { it.id in blocked }) {
            return when {
                earliest!=null -> DecisionStep(Action.WAIT,key,waitUntil=earliest,reason=why)
                network -> DecisionStep(Action.WAIT,key,reason=Cause.OFFLINE)
                over -> DecisionStep(Action.STOP_STRATEGY,key)
                else -> DecisionStep(Action.ASK_USER,key,reason=why)
            }
        }
        if(gate==Gate.CHOOSE) return DecisionStep(Action.CHOOSE,key,w)
        if(gate!=Gate.APPROVAL && gate!=Gate.READY) return DecisionStep(Action.ASK_USER,key,w)
        val o=w.route.options.single()
        val action=when {
            gate==Gate.APPROVAL -> Action.REQUEST_APPROVAL
            s.routing.failed!=null && s.routing.failed.id!=o.id -> Action.SWITCH
            s.attempts>0 -> Action.RETRY
            else -> Action.START
        }
        return DecisionStep(action,key,w,cost=o.units(),reason=h.errors[o.id]?.cause)
    }
    fun decide(): DecisionStep {
        val state=flow.snapshot()
        if(state.cancelled) return DecisionStep(Action.CANCELLED)
        if(flow.complete()) return DecisionStep(Action.COMPLETE)
        if(state.paused) return DecisionStep(Action.PAUSED)
        val available=flow.ready().toSet()
        val options=state.steps.filter { it.step.key in available }.map(::candidate)
        val runnable=options.filter { it.action in setOf(Action.START,Action.SWITCH,Action.RETRY) }
        runnable.minWithOrNull(compareBy<DecisionStep> { it.cost }
            .thenBy { flow.attempts(it.step!!) })?.let { return it }
        val pending=state.steps.firstOrNull { it.routing.pending!=null }
        options.firstOrNull { it.action==Action.REQUEST_APPROVAL || it.action==Action.CHOOSE }?.let { return it }
        if(pending!=null) return DecisionStep(Action.RECONCILE,pending.step.key)
        return options.firstOrNull { it.action==Action.ASK_USER }
            ?: options.filter { it.action==Action.WAIT }.minByOrNull { it.waitUntil ?: Long.MAX_VALUE }
            ?: options.firstOrNull() ?: DecisionStep(Action.ASK_USER)
    }
}
