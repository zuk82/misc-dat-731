package asu.sim

import java.io.*
import java.security.MessageDigest
import java.util.UUID

internal data class Image(val flow: FlowState,val revisions: Map<Target,UUID>,val attempts: Map<String,UUID>,
                          val history: Map<UUID,History> = emptyMap(),
                          val invalidTargets: Set<UUID> = emptySet(),
                          val limits: Conditions? = null, val witnessed: Boolean = true,
                          val pollCeiling: Conditions? = null)

private fun DataOutputStream.uuid(id: UUID) { writeLong(id.mostSignificantBits); writeLong(id.leastSignificantBits) }
private fun DataInputStream.uuid() = UUID(readLong(),readLong())
private fun DataOutputStream.component(c: Component?) {
    writeBoolean(c!=null)
    if(c!=null) { writeUTF(c.pkg); writeUTF(c.activity) }
}
private fun DataInputStream.component() = if(readBoolean()) Component(readUTF(),readUTF()) else null
private fun DataOutputStream.offer(o: Offer?) {
    writeBoolean(o!=null)
    if(o==null) return
    component(o.id); writeUTF(o.task.name); writeUTF(o.format); writeUTF(o.boundary.name)
    writeUTF(o.proof.name); writeUTF(o.extra.name); writeBoolean(o.allowed)
    writeInt(o.minApi); writeInt(o.maxApi); writeBoolean(o.policyApproval)
}
private fun DataInputStream.offer(): Offer? = if(!readBoolean()) null else
    Offer(requireNotNull(component()),Task.valueOf(readUTF()),readUTF(),Boundary.valueOf(readUTF()),
        Outcome.valueOf(readUTF()),ExtraEffect.valueOf(readUTF()),readBoolean(),readInt(),readInt(),readBoolean())

internal object Checkpoint {
    const val MAX = 4*1024*1024
    private const val VERSION = 7
    private fun checksum(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    fun encode(session: UUID,image: Image): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            with(out) {
                // v5 requires witnesses and carries authorization constraints, never approvals.
                val version = when {
                    image.pollCeiling != null -> VERSION
                    // v6 persists custom retry limits so restart cannot shorten them at a tie.
                    image.limits?.let { it.baseDelay != 5L || it.maxDelay != 300L } == true -> 6
                    image.witnessed || image.limits != null || image.flow.requirements.isNotEmpty() -> 5
                    image.flow.cancelled && image.flow.steps.any { it.routing.pending != null } -> 4
                    else -> 3
                }
                writeUTF("asu-workflow"); writeInt(version); uuid(session)
                writeBoolean(image.flow.paused); writeBoolean(image.flow.cancelled)
                require(image.flow.steps.size in 1..4096)
                writeInt(image.flow.steps.size)
                for (s in image.flow.steps) {
                    val step = s.step
                    require(step.key.matches(Regex("[A-Za-z0-9_-]{1,80}")))
                    writeUTF(step.key); uuid(image.revisions.getValue(step.target))
                    writeUTF(step.target.task.name); writeUTF(step.target.format)
                    writeInt(step.requires.size); step.requires.sorted().forEach { writeUTF(it) }
                    component(step.explicit); component(step.preferred)
                    writeInt(s.attempts); writeBoolean(s.verified)
                    component(s.routing.pinned); writeUTF(s.routing.excluded.orEmpty())
                    offer(s.routing.failed); offer(s.routing.pending)
                    if(s.routing.pending!=null) uuid(image.attempts.getValue(step.key))
                    val h=image.history[step.target.revision] ?: History()
                    writeLong(h.spent)
                    require(h.errors.size<=4096)
                    writeInt(h.errors.size)
                    for((app,error) in h.errors) {
                        require(error.cause!=Cause.INVALID_TARGET)
                        component(app); writeUTF(error.cause.name); writeLong(error.at); writeInt(error.consecutive)
                    }
                }
                // Outside the graph so removing a step cannot erase a known invalid ID.
                writeInt(image.invalidTargets.size)
                image.invalidTargets.sorted().forEach { uuid(it) }
                if (version >= 5) {
                    writeBoolean(image.limits != null)
                    image.limits?.let {
                        writeLong(it.now); writeInt(it.budget)
                        if (version >= 6) { writeLong(it.baseDelay); writeLong(it.maxDelay) }
                    }
                    image.pollCeiling?.let {
                        require(image.limits != null && it.now >= image.limits.now)
                        writeLong(it.now); writeInt(it.budget)
                        writeLong(it.baseDelay); writeLong(it.maxDelay)
                    }
                    writeInt(image.flow.requirements.size)
                    for ((revision, checks) in image.flow.requirements.toSortedMap()) {
                        uuid(revision)
                        writeUTF(checks.name)
                    }
                }
            }
        }
        val body = bytes.toByteArray()
        require(body.size+32 <= MAX)
        return body + checksum(body)
    }
    fun decode(session: UUID,bytes: ByteArray,bindings: Map<UUID,Target>,missing: MutableSet<UUID>?): Image {
        require(bytes.size in 33..MAX)
        val body = bytes.copyOf(bytes.size-32)
        require(checksum(body).contentEquals(bytes.copyOfRange(body.size,bytes.size))) { "Corrupt checkpoint" }
        val input = DataInputStream(ByteArrayInputStream(body))
        with(input) {
            require(readUTF()=="asu-workflow")
            val version=readInt()
            require(version in 1..VERSION && uuid()==session)
            val history=mutableMapOf<UUID,History>()
            val paused=readBoolean()
            val cancelled=readBoolean()
            val n=readInt().also { require(it in 1..4096) }
            val refs=mutableMapOf<Target,UUID>()
            val attempts=mutableMapOf<String,UUID>()
            val steps=mutableListOf<SavedStep>()
            val verified=mutableSetOf<String>()
            repeat(n) {
                val key=readUTF()
                val revision=uuid()
                val task=Task.valueOf(readUTF())
                val format=readUTF()
                val target=bindings[revision] ?: run {
                    requireNotNull(missing) { "Missing target revision" }.add(revision)
                    Target(task,format,if(task==Task.VIEW_PDF) DocId() else null,revision)
                }
                require(target.revision==revision && target.task==task && target.format==format)
                require(revision !in refs.values && refs.put(target,revision)==null)
                val after=List(readInt().also { require(it in 0 until n) }) { readUTF() }.toSet()
                val step=Step(key,target,after,component(),component())
                val count=readInt()
                val done=readBoolean()
                val state=RoutingState(component(),readUTF().ifEmpty { null },offer(),offer())
                require(count>=0 && !(done && state.pending!=null))
                if(done || state.pending!=null) require(count>0 && verified.containsAll(after))
                if(done) verified.add(key)
                for(o in listOfNotNull(state.failed,state.pending)) {
                    require(o.allowed && o.compatible(target,o.minApi))
                }
                if(state.pending!=null) {
                    require(!cancelled || version >= 4)
                    val id=uuid()
                    require(id !in attempts.values)
                    attempts[key]=id
                }
                if(version>=2) {
                    val h=History(readLong().also { require(it in 0..Long.MAX_VALUE/2) })
                    repeat(readInt().also { require(it in 0..4096) }) {
                        val id=requireNotNull(component())
                        val e=Failure(Cause.valueOf(readUTF()),readLong(),readInt())
                        require(e.at in 0..Long.MAX_VALUE/2 && e.consecutive>0 && h.errors.put(id,e)==null)
                    }
                    if(h.spent>0 || h.errors.isNotEmpty()) history[revision]=h
                }
                steps.add(SavedStep(step,count,done,state))
            }
            val invalid=mutableSetOf<UUID>()
            if(version>=3) {
                val count=readInt()
                require(count in 0..(available()/16))
                repeat(count) { require(invalid.add(uuid())) }
            }
            for((revision,h) in history) {
                // v2 encoded target errors as component failures. Promote before any event.
                if(h.errors.entries.removeAll { it.value.cause==Cause.INVALID_TARGET }) {
                    require(version==2)
                    invalid.add(revision)
                }
            }
            require(steps.none { it.verified && it.step.target.revision in invalid })
            // Restoring a ceiling cannot grant network access.
            val limits = if (version >= 5 && readBoolean()) {
                val now = readLong()
                val budget = readInt()
                if (version >= 6) Conditions(now, false, budget, readLong(), readLong())
                else Conditions(now, false, budget)
            } else null
            // Neither field may restore a network grant.
            val ceiling = if (version >= 7) {
                val bound = Conditions(readLong(), false, readInt(), readLong(), readLong())
                require(limits != null && bound.now >= limits.now &&
                    limits.budget <= bound.budget && limits.baseDelay >= bound.baseDelay &&
                    limits.maxDelay >= bound.maxDelay)
                bound
            } else null
            val requirements = mutableMapOf<UUID, Validation>()
            if (version >= 5) {
                repeat(readInt().also { require(it in 0..(available()/16)) }) {
                    val revision = uuid()
                    val checks = Validation.valueOf(readUTF())
                    require(checks != Validation.NONE && requirements.put(revision, checks) == null)
                }
            }
            require(available()==0)
            return Image(FlowState(paused,cancelled,steps,requirements),refs,attempts,history,invalid,
                limits, version >= 4, ceiling)
        }
    }
}
