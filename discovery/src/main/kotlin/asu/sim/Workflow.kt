package asu.sim

/** A target object denotes one immutable revision, including any draft payload. */
class Step(val key: String, val target: Target, after: Set<String> = emptySet(),
           val explicit: Component? = null, val preferred: Component? = null) {
    val requires: Set<String> = java.util.Collections.unmodifiableSet(after.toSet())
    init { require(key.isNotBlank()) }
    internal fun sameWork(old: Step) = target === old.target && requires == old.requires &&
        explicit == old.explicit
}
enum class Progress { BLOCKED, AVAILABLE, CHECK_RESULT, VERIFIED, PAUSED, CANCELLED }
class Work internal constructor(val step: Step, val route: Route) {
    val simulation get() = true
}
private class Slot(val step: Step) {
    var registry = Registry(step.target,step.explicit,step.preferred)
    var active: Receipt? = null
    var verified = false
    var ticket: Work? = null
    var attempts = 0
}

/** One in-memory coordinator, serial events, independent branches may make progress. */
class Workflow(steps: List<Step>) {
    private var slots = linkedMapOf<String,Slot>()
    // Revision contracts survive replanning, graph edits and temporary removal.
    private val requirements = mutableMapOf<java.util.UUID, Validation>()
    private fun rememberChecks() {
        for (slot in slots.values) {
            val checks = slot.registry.required
            if (checks != Validation.NONE) requirements[slot.step.target.revision] = checks
        }
    }
    private var paused = false
    private var cancelled = false
    init { require(revise(steps)) { "Invalid initial workflow" } }

    // Validate the entire graph before replacing any state. No implicit reorder of dependencies.
    fun revise(steps: List<Step>): Boolean {
        if (cancelled || steps.isEmpty()) return false
        val byKey = steps.associateBy { it.key }
        if (byKey.size != steps.size || steps.map { it.target }.distinct().size != steps.size) return false
        val sorted = mutableListOf<Step>()
        val seen = mutableSetOf<String>()
        while (sorted.size < steps.size) {
            val next = steps.firstOrNull { it.key !in seen && seen.containsAll(it.requires) } ?: return false
            sorted.add(next)
            seen.add(next.key)
        }
        val keep = mutableSetOf<String>()
        for (s in sorted) {
            val old = slots[s.key] ?: continue
            if (s.sameWork(old.step) && keep.containsAll(s.requires)) keep.add(s.key)
        }
        if (slots.any { (key,v) -> v.active != null && key !in keep }) return false
        rememberChecks()
        val updated = linkedMapOf<String,Slot>()
        for (s in sorted) {
            val old = slots[s.key]
            val slot = if (s.key in keep && old != null) {
                if (s.preferred == old.step.preferred || old.active != null || old.verified) old
                else Slot(s).also { it.attempts = old.attempts }
            } else Slot(s)
            requirements[s.target.revision]?.let(slot.registry::requireChecks)
            slot.ticket = null
            updated[s.key] = slot
        }
        slots = updated
        return true
    }

    fun progress(key: String): Progress {
        val v = slots.getValue(key)
        return when {
            v.verified -> Progress.VERIFIED
            cancelled -> Progress.CANCELLED
            v.active != null -> Progress.CHECK_RESULT
            paused -> Progress.PAUSED
            v.step.requires.any { !slots.getValue(it).verified } -> Progress.BLOCKED
            else -> Progress.AVAILABLE
        }
    }
    fun ready() = slots.keys.filter { progress(it) == Progress.AVAILABLE }
    fun complete() = !cancelled && slots.values.all { it.verified }
    internal fun targetRevision(key: String) = slots[key]?.step?.target?.revision
    fun attempts(key: String) = slots.getValue(key).attempts

    // The provider must return a fresh inventory for the exact target supplied.
    private fun environment(v: Slot, current: (Target) -> Inventory): Inventory {
        val env = current(v.step.target)
        val visited = mutableSetOf<String>()
        fun validInputs(step: Step): Boolean = step.requires.all { k ->
            if (!visited.add(k)) true else {
                val dep = slots.getValue(k)
                val live = current(dep.step.target)
                dep.verified && dep.registry.validInput(live) && validInputs(dep.step)
            }
        }
        if (env.target === v.step.target) v.registry.requireChecks(env.validation)
        return if (validInputs(v.step)) env else Inventory(v.step.target,env.api,false,emptyList())
    }
    private fun issue(v: Slot, route: Route): Work = Work(v.step,route).also { v.ticket = it }
    fun plan(key: String, current: (Target) -> Inventory): Work? {
        val v = slots[key] ?: return null
        if (progress(key) != Progress.AVAILABLE) return null
        return issue(v,v.registry.plan(environment(v,current)))
    }
    private fun live(w: Work): Slot? = slots[w.step.key]?.takeIf {
        it.ticket === w && progress(w.step.key) == Progress.AVAILABLE
    }
    fun choose(w: Work, id: Component, current: (Target) -> Inventory): Work? {
        val v = live(w) ?: return null
        val route = v.registry.choose(w.route,id,environment(v,current)) ?: return null
        return issue(v,route)
    }
    fun anotherApp(w: Work,current: (Target) -> Inventory): Work? {
        val v = live(w) ?: return null
        return issue(v,v.registry.anotherApp(environment(v,current)))
    }
    // Work identity is the generation token. Registry also invalidates a route
    // after a failed issuance, even when the outer Work still occupies the slot.
    internal fun canPrepare(w: Work, approving: Boolean = false) =
        live(w)?.registry?.canPrepare(w.route, approving) == true
    fun approve(w: Work) = live(w)?.registry?.approve(w.route) == true
    fun simulate(w: Work, current: (Target) -> Inventory): Receipt? {
        val v = live(w) ?: return null
        val r = v.registry.simulate(w.route,environment(v,current)) ?: return null
        v.ticket = null
        v.active = r
        v.attempts++
        return r
    }
    internal fun canEnter(key: String, receipt: Receipt, current: (Target)->Inventory,
                          observing: Boolean = false): Boolean {
        val v = slots[key] ?: return false
        if (cancelled || paused || v.active !== receipt) return false
        val env = environment(v, current)
        val o = receipt.offer
        val rows = env.entries.filter { it.id == o.id && it.matches(receipt.target) }
        // Installation stamps are live-only. A restored observation may verify the
        // original goal, but never authorizes replay against a new installation.
        return rows.isNotEmpty() && rows.all {
            it.allowed && it.compatible(receipt.target, env.api) &&
                (if (observing) it.proof == o.proof && it.boundary == o.boundary
                 else it.copy(format = o.format) == o)
        } && v.registry.validInput(env)
    }
    fun observe(e: Observation): Boolean {
        if (cancelled) return false
        val v = slots.values.singleOrNull { it.active === e.receipt } ?: return false
        if (!v.registry.observe(e)) return false
        v.verified = true
        v.active = null
        return true
    }
    fun confirmedNotSent(receipt: Receipt): Boolean {
        if (cancelled) return false
        val v = slots.values.singleOrNull { it.active === receipt } ?: return false
        if (!v.registry.confirmedNotSent(receipt)) return false
        v.active = null
        return true
    }
    internal fun snapshot(): FlowState {
        rememberChecks()
        return FlowState(paused,cancelled,slots.values.map {
            SavedStep(it.step,it.attempts,it.verified,
                it.registry.memory().copy(pending = it.active?.offer))
        }, requirements.toMap())
    }
    internal fun restore(state: FlowState): Map<String,Receipt> {
        paused = state.paused
        // Older images may have been cancelled after every proof was verified.
        cancelled = state.cancelled && !state.steps.all { it.verified }
        requirements.putAll(state.requirements)
        val pending = mutableMapOf<String,Receipt>()
        for (s in state.steps) {
            val v = slots.getValue(s.step.key)
            requirements[s.step.target.revision]?.let(v.registry::requireChecks)
            v.attempts = s.attempts
            v.verified = s.verified
            v.active = v.registry.restore(s.routing)
            v.active?.let { pending[s.step.key] = it }
        }
        return pending
    }
    fun pause() {
        if (cancelled || complete()) return
        paused = true
        slots.values.forEach { it.ticket = null }
    }
    fun resume() { if (!cancelled) paused = false }
    fun cancel() {
        // DurableSession serializes changes. The first terminal transition wins.
        if (cancelled || complete()) return
        cancelled = true
        slots.values.forEach { it.registry.cancel(); it.ticket = null }
    }
}
