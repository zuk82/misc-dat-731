package asu.sim

import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.StandardOpenOption.*
import java.util.UUID
import java.security.MessageDigest

/** Only the trusted simulator supplies evidence. IDs are references, not permissions. */
data class Pending(val session: UUID,val step: String,val revision: UUID,val attempt: UUID,
                   val component: Component,val task: Task)
private class LockedFile(val directory: Path,val id: UUID, private val authority: Authority): Closeable {
    private val file = directory.resolve("$id.state")
    private val ownerPath = directory.resolve("$id.lock")
    private fun fileKey() = Files.readAttributes(ownerPath, BasicFileAttributes::class.java,
        LinkOption.NOFOLLOW_LINKS).fileKey()
    private val owner = FileChannel.open(ownerPath, CREATE, READ, WRITE, LinkOption.NOFOLLOW_LINKS)
    private val ownerKey: Any?
    init {
        try {
            checkNotNull(owner.tryLock()) { "Session already in use" }
            ownerKey = fileKey()
        }
        catch(e: Throwable) { owner.close(); throw e }
    }
    private val epoch = directory.resolve("$id.epoch")
    val generation get() = authority.generation
    private fun readEpoch(): Long {
        check(Files.isRegularFile(epoch, LinkOption.NOFOLLOW_LINKS) && Files.size(epoch) == 8L) {
            "Missing session generation"
        }
        return ByteBuffer.wrap(Files.readAllBytes(epoch)).long
    }
    private val head = directory.resolve("$id.head")
    private var committed: ByteArray? = null
    var witnessed = true
        private set
    private fun checkOwner() {
        // An open descriptor may outlive a deleted or replaced lock path.
        check(fileKey() == ownerKey) { "Session owner replaced" }
    }
    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    fun requireNew() {
        check(Files.notExists(file) && Files.notExists(head) && owner.size() == 0L &&
            Files.notExists(epoch) && authority.absent()) { "Session exists" }
    }
    private fun verify(data: ByteArray) {
        checkOwner()
        val expected = digest(data)
        check(Files.size(head) == 32L && Files.readAllBytes(head).contentEquals(expected)) {
            "Checkpoint does not match committed session"
        }
        // A backup may restore both .state and .head. The locked owner must agree too.
        check(owner.size() == 32L) { "Missing session witness" }
        val witness = ByteBuffer.allocate(32)
        owner.position(0)
        while (witness.hasRemaining()) check(owner.read(witness) > 0)
        check(witness.array().contentEquals(expected)) { "Stale session backup" }
    }
    fun load(bindings: Map<UUID,Target>,missing: MutableSet<UUID>?, legacy: ByteArray?): Image {
        require(Files.size(file) in 33L..Checkpoint.MAX.toLong())
        val bytes = Files.readAllBytes(file)
        val unmarked = owner.size() == 0L && Files.notExists(head)
        if (!unmarked) verify(bytes)
        val image = Checkpoint.decode(id, bytes, bindings, missing)
        if (unmarked) check(!image.witnessed) { "Missing session witnesses" }
        if (Files.notExists(epoch, LinkOption.NOFOLLOW_LINKS) && authority.absent()) {
            // Preserve the historical unmarked v1-v3 first import contract in a trusted store.
            // Witnessed INT-003C requires an independent, trusted current-image pin.
            check((unmarked && !image.witnessed) || legacy?.contentEquals(digest(bytes)) == true) {
                "Legacy checkpoint needs trusted current digest"
            }
            Workflow(image.flow.steps.map { it.step }).restore(image.flow)
            authority.commit(bytes)
            if (unmarked) commitHead(bytes)
            writeEpoch()
        } else {
            check(!unmarked) { "Missing session witnesses" }
            authority.attach(readEpoch(), bytes)
        }
        witnessed = image.witnessed
        committed = digest(bytes)
        return image
    }
    private fun commitHead(bytes: ByteArray) {
        val expected = digest(bytes)
        replaceSync(head, expected)
        val witness = ByteBuffer.wrap(expected)
        owner.position(0)
        while (witness.hasRemaining()) check(owner.write(witness) > 0)
        owner.force(true)
        checkOwner()
    }
    private fun writeEpoch() {
        replaceSync(epoch, ByteBuffer.allocate(8).putLong(generation).array())
        checkOwner()
    }
    fun fence(): ByteArray? {
        checkOwner()
        authority.fence()
        return committed?.let { expected ->
            check(readEpoch() == generation) { "Stale session generation" }
            check(Files.size(file) in 33L..Checkpoint.MAX.toLong())
            val current = Files.readAllBytes(file)
            check(expected.contentEquals(digest(current))) { "Session changed during use" }
            verify(current)
            current
        }
    }
    fun store(image: Image) {
        val bytes = Checkpoint.encode(id,image)
        if (bytes.contentEquals(fence())) return
        // Authority first. A torn projection never releases an attempt.
        authority.commit(bytes)
        replaceSync(file, bytes)
        commitHead(bytes)
        writeEpoch()
        witnessed = image.witnessed || image.limits != null || image.flow.requirements.isNotEmpty()
        committed = digest(bytes)
    }
    override fun close() {
        try { owner.close() } finally { authority.close() }
    }

}

/** One writer. All externally visible simulated attempts cross a durable boundary first. */
class DurableSession private constructor(private val file: LockedFile,private val flow: Workflow,
        private val missing: Set<UUID> = emptySet()): Closeable {
    private val openAttempts=mutableMapOf<String,Pair<UUID,Receipt>>()
    private val history=mutableMapOf<UUID,History>()
    // Session-scoped. Never forget an invalid revision when the graph changes.
    private val invalidTargets=mutableSetOf<UUID>()
    private var closed=false
    private var busy=false
    // Only the issuing process can enter the simulated executor, once.
    private val tickets = mutableSetOf<UUID>()
    // Retain the time floor and budget across restart. Network always opens offline.
    private var conditions: Conditions? = null
    // A status poll constrains authorization, but is not a retry clock sample.
    private var pollCeiling: Conditions? = null
    companion object {
        private fun locked(dir: Path,id: UUID,block: (LockedFile)->DurableSession): DurableSession {
            Files.createDirectories(dir)
            val root = dir.toRealPath()
            val authority = Authority.acquire(root,id)
            val f = try { LockedFile(root,id,authority) } catch(t: Throwable) { authority.close(); throw t }
            try { return block(f) } catch(e: Throwable) { f.close(); throw e }
        }
        fun create(dir: Path,id: UUID,steps: List<Step>) = locked(dir,id) { f ->
            f.requireNew()
            DurableSession(f,Workflow(steps)).also { it.save() }
        }
        fun open(dir: Path,id: UUID,bindings: Map<UUID,Target>,allowPartial: Boolean=false) =
            restore(dir,id,bindings,allowPartial,null)

        /** Trusted updater only. The pin MUST originate outside the restored directory. */
        fun migrate(dir: Path,id: UUID,bindings: Map<UUID,Target>,currentDigest: ByteArray) =
            restore(dir,id,bindings,false,currentDigest.copyOf())

        private fun restore(dir: Path,id: UUID,bindings: Map<UUID,Target>,allowPartial: Boolean,
                            pin: ByteArray?) = locked(dir,id) { f ->
            val missing=mutableSetOf<UUID>()
            val image=f.load(bindings,if(allowPartial) missing else null,pin)
            val flow=Workflow(image.flow.steps.map { it.step })
            val receipts=flow.restore(image.flow)
            DurableSession(f,flow,missing).also { session ->
                session.conditions = image.limits
                session.pollCeiling = image.pollCeiling
                session.history.putAll(image.history)
                session.invalidTargets.addAll(image.invalidTargets)
                receipts.forEach { (key,r) -> session.openAttempts[key]=image.attempts.getValue(key) to r }
            }
        }
    }
    private fun save() {
        val state=flow.snapshot()
        val refs=state.steps.associate { it.step.target to it.step.target.revision }
        require(refs.values.distinct().size==state.steps.size)
        // Pre-v5 sessions with no outstanding work to authorize can still migrate
        // to the v3/v4 format. Once upgraded, never drop the witness requirement.
        val limits = conditions?.takeIf { file.witnessed || ready().isNotEmpty() || state.paused }
        file.store(Image(state,refs,openAttempts.mapValues { it.value.first },history,invalidTargets,
            limits, file.witnessed, pollCeiling?.takeIf { limits != null }))
    }
    @Synchronized private fun <T> change(action: ()->T): T {
        check(!closed && !busy)
        busy=true
        try {
            val result=action()
            save()
            return result
        } catch(e: Throwable) {
            closed=true
            file.close()
            throw e
        } finally { busy=false }
    }
    @Synchronized override fun close() {
        check(!busy)
        if(!closed) { closed=true; file.close() }
    }
    private fun held(key: String) = flow.targetRevision(key) in invalidTargets
    private fun held(w: Work) = w.step.target.revision in invalidTargets
    @Synchronized fun ready(): List<String> { check(!closed); return flow.ready().filterNot(::held) }
    @Synchronized fun progress(key: String): Progress {
        check(!closed)
        val p=flow.progress(key)
        return if(p==Progress.AVAILABLE && held(key)) Progress.BLOCKED else p
    }
    @Synchronized fun complete(): Boolean { check(!closed); return flow.complete() }
    @Synchronized fun attempts(key: String): Int { check(!closed); return flow.attempts(key) }
    @Synchronized fun pending(key: String): Pending? {
        check(!closed)
        val (id,r)=openAttempts[key] ?: return null
        return Pending(file.id,key,r.target.revision,id,r.offer.id,r.target.task)
    }
    // Unresolved handles cannot be dispatched or passed to the inventory provider.
    fun neededBindings() = missing.toSet()
    private fun checked(current: (Target)->Inventory): (Target)->Inventory = { t ->
        if(t.revision in missing || t.revision in invalidTargets) Inventory(t,1,false,emptyList()) else current(t)
    }
    fun plan(key: String,current: (Target)->Inventory) = change {
        if(held(key)) null else flow.plan(key,checked(current))
    }
    fun choose(w: Work,id: Component,current: (Target)->Inventory) = change {
        if(held(w)) null else flow.choose(w,id,checked(current))
    }
    fun anotherApp(w: Work,current: (Target)->Inventory) = change {
        if(held(w)) null else flow.anotherApp(w,checked(current))
    }
    // Approvals and plan tickets are deliberately process-local.
    fun approve(w: Work) = change { !held(w) && flow.approve(w) }
    fun pause() = change { tickets.clear(); flow.pause() }
    fun resume() = change { flow.resume() }
    fun cancel() = change { tickets.clear(); flow.cancel() }
    fun revise(steps: List<Step>) = change {
        val old=flow.snapshot().steps.associate { it.step.target.revision to it.step.target }
        if(flow.complete() || missing.isNotEmpty() || steps.map { it.target.revision }.distinct().size!=steps.size ||
            // A correction needs a fresh UUID. Never reintroduce a retired invalid ID.
            steps.any { it.target.revision in invalidTargets && it.target.revision !in old } ||
            steps.any { old[it.target.revision]?.let { prior -> prior !== it.target } == true }) false
        else flow.revise(steps).also { ok ->
            if(ok) history.keys.retainAll(steps.map { it.target.revision }.toSet())
        }
    }
    // No real side effect in flow.simulate. The caller only receives the attempt after fsync.
    fun prepare(w: Work,current: (Target)->Inventory): Pending? = change { issue(w,current) }
    // Use this overload whenever live conditions are available at a manual approval.
    fun prepare(w: Work, c: Conditions, current: (Target)->Inventory): Pending? = change {
        if (held(w) || !flow.canPrepare(w) || !refresh(c)) return@change null
        issue(w, current)
    }

    private fun Conditions.intersect(other: Conditions) = copy(
        online = online && other.online,
        budget = minOf(budget, other.budget),
        baseDelay = maxOf(baseDelay, other.baseDelay),
        maxDelay = maxOf(maxDelay, other.maxDelay)
    )

    private fun refresh(c: Conditions, poll: Boolean = false): Boolean {
        val old = conditions
        if (old != null && c.now < old.now) return false
        val ceiling = pollCeiling
        if (poll) {
            if (ceiling != null && c.now < ceiling.now) return false
            val restricted = old?.intersect(c) ?: c.copy(online = false)
            conditions = restricted
            // Even an unchanged denial at a later time is new evidence.
            // Keep its own bound so a status check cannot move retry deadlines.
            pollCeiling = restricted.copy(now = c.now)
        } else {
            val active = if (old != null && c.now == old.now) old.intersect(c) else c
            if (ceiling != null && c.now <= ceiling.now) {
                conditions = active.intersect(ceiling)
            } else {
                conditions = active
                pollCeiling = null
            }
        }
        return true
    }

    private fun allowedNow(w: Work): Boolean {
        val offer = w.route.options.singleOrNull() ?: return false
        val h = history[w.step.target.revision]
        val failure = h?.errors?.get(offer.id)
        val c = conditions
        // Explicit route approval does not waive component backoff.
        if (failure != null) {
            when (failure.cause) {
                Cause.DENIED, Cause.INCOMPATIBLE, Cause.INVALID_TARGET -> return false
                Cause.OFFLINE -> Unit
                else -> if (c == null || c.now < failure.retryAt(c)) return false
            }
        }
        if (c == null) return offer.boundary != Boundary.NETWORK
        return (c.online || offer.boundary != Boundary.NETWORK) &&
            (h?.spent ?: 0L) + offer.units() <= c.budget
    }

    private fun issue(w: Work,current: (Target)->Inventory): Pending? {
        // Common issuance boundary for manual, approved and adaptive paths.
        if(held(w) || !flow.canPrepare(w) || !allowedNow(w)) return null
        val r=flow.simulate(w,checked(current)) ?: return null
        openAttempts[w.step.key]=UUID.randomUUID() to r
        return pending(w.step.key)?.also { tickets.add(it.attempt) }
    }
    @Synchronized fun generation(): Long { check(!closed); return file.generation }

    /** The adapter must call this on the serialized worker. The callback is the dispatch
     * boundary, never a queue for unguarded later work. An exception leaves outcome unknown.
     * Never hold this monitor while waiting for a different worker or external result. */
    @Synchronized fun dispatchOnce(e: Pending, c: Conditions, current: (Target)->Inventory,
                                   enter: (Pending)->Unit): Boolean {
        val authorized = change {
            if (pending(e.step) != e || !tickets.remove(e.attempt) ||
                progress(e.step) != Progress.CHECK_RESULT || !refresh(c)) return@change false
            val r = openAttempts.getValue(e.step).second
            val live = checkNotNull(conditions)
            (live.online || r.offer.boundary != Boundary.NETWORK) &&
                (history[e.revision]?.spent ?: 0L) + r.offer.units() <= live.budget &&
                flow.canEnter(e.step, r, checked(current))
        }
        if (!authorized) return false
        busy = true
        try {
            file.fence()
            enter(e)
            return true
        } catch (t: Throwable) {
            closed = true
            file.close()
            throw t
        } finally { busy = false }
    }

    /** Reconciliation may read evidence repeatedly. It receives no dispatch capability. */
    fun reconcile(e: Pending, current: (Target)->Inventory, read: (Pending)->Outcome?): Boolean = change {
        if (pending(e.step) != e || progress(e.step) != Progress.CHECK_RESULT) return@change false
        val r = openAttempts.getValue(e.step).second
        if (!flow.canEnter(e.step, r, checked(current), observing = true)) return@change false
        file.fence()
        accept(e, read(e) ?: return@change false)
    }

    @Synchronized fun status(key: String): Continuity {
        check(!closed && !busy)
        file.fence()
        return when (progress(key)) {
            Progress.CANCELLED -> Continuity.CANCELLED
            Progress.CHECK_RESULT -> Continuity.RESULT_UNKNOWN
            Progress.VERIFIED -> if (complete()) Continuity.VERIFIED else Continuity.PARTIAL
            Progress.AVAILABLE -> Continuity.RESUMABLE
            Progress.PAUSED -> Continuity.PAUSED
            Progress.BLOCKED -> Continuity.BLOCKED
        }
    }
    fun observe(e: Pending,result: Outcome): Boolean = change { accept(e,result) }

    private fun accept(e: Pending,result: Outcome): Boolean {
        if(e.revision in missing || e.revision in invalidTargets || pending(e.step)!=e) return false
        val r=openAttempts.getValue(e.step).second
        if(!flow.observe(Observation(r,r.target,e.component,result))) return false
        tickets.remove(e.attempt)
        history.remove(e.revision)
        openAttempts.remove(e.step)
        return true
    }
    // Legacy reports carry no clock, but still consume the failure budget.
    fun confirmedNotSent(e: Pending) = failed(e,Cause.TRANSIENT,0)
    // Call only after explicit approval of this particular route.
    fun approveAndPrepare(d: DecisionStep,c: Conditions,current: (Target)->Inventory): Pending? = change {
        if(d.action!=Action.REQUEST_APPROVAL) return@change null
        val w=d.work ?: return@change null
        if(d.step != w.step.key || held(w) || !flow.canPrepare(w, approving=true)) return@change null
        if(!refresh(c) || !allowedNow(w)) return@change null
        if(!flow.approve(w)) return@change null
        issue(w,current)
    }

    // Only a trusted adapter may report a positively confirmed non-dispatch.
    fun failed(e: Pending,cause: Cause,now: Long): Boolean = change {
        if(now !in 0..Long.MAX_VALUE/2 || pending(e.step)!=e) return@change false
        val r=openAttempts.getValue(e.step).second
        if(!flow.confirmedNotSent(r)) return@change false
        tickets.remove(e.attempt)
        openAttempts.remove(e.step)
        val h=history.getOrPut(e.revision) { History() }
        val prior=h.errors[e.component]
        h.spent+=r.offer.units()
        if(cause==Cause.INVALID_TARGET) {
            invalidTargets.add(e.revision)
            return@change true
        }
        h.errors[e.component]=Failure(cause, maxOf(now,prior?.at ?: 0),
            if(prior?.cause==cause) prior.consecutive+1 else 1)
        true
    }
    // A component event can clear a route error only. It never validates a target or refunds costs.
    fun changed(revision: UUID,component: Component): Boolean = change {
        history[revision]?.errors?.remove(component)!=null
    }
    fun spent(revision: UUID): Long = synchronized(this) { history[revision]?.spent ?: 0L }
    fun tick(c: Conditions,current: (Target)->Inventory): Tick = change {
        val poll = ready().isEmpty()
        if (!refresh(c, poll) && !poll) return@change Tick(DecisionStep(Action.REPLAN))
        val effective = checkNotNull(conditions)
        val captured=mutableMapOf<Target,Inventory>()
        val decision=Scheduler(flow,history,invalidTargets,effective,checked { t ->
            captured.getOrPut(t) { current(t) }
        }).decide()
        if(decision.action !in setOf(Action.START,Action.RETRY,Action.SWITCH)) return@change Tick(decision)
        val w=decision.work!!
        val selected=w.route.options.single()
        // Never allow a fresh inventory to silently substitute a held or costlier route.
        val issued=issue(w) { t ->
            val env=current(t)
            val before=captured[t]
            if(t!==w.step.target) env
            else if(before==null || before.api!=env.api ||
                before.entries.filter { it.matches(t) }.toSet()!=env.entries.filter { it.matches(t) }.toSet())
                Inventory(t,env.api,false,emptyList())
            else env.filtered { it.id==selected.id }
        }
        if(issued==null) Tick(DecisionStep(Action.REPLAN,decision.step)) else Tick(decision,issued)
    }
}
