package com.example.asu.specialist

import com.example.asu.core.LlmProvider
import kotlinx.coroutines.Job

enum class Location { LOCAL, REMOTE }
enum class Health { READY, OFFLINE, DEGRADED }

data class Agent(
    val id: String,
    val capability: String,
    val instruction: String,
    val model: String,
    val location: Location,
    val contextKey: String? = null,
    val complexity: Int = 1,
    val memoryMb: Int = 0,
    val latencyMs: Int = 0,
    val inputChars: Int = 4096,
    val version: Int = 1,
    val destination: String = model,
    val additionalSkills: String = "",
    val support: ModelSupport = ModelSupport()
) {
    val skills: Set<String> get() = (listOf(capability) + additionalSkills.split(',').filter { it.isNotEmpty() }).toSet()

    init {
        val key = Regex("[a-zA-Z0-9_.-]{1,80}")
        require(id.matches(key) && capability.matches(key) && (contextKey == null || contextKey.matches(key)))
        require(additionalSkills.length <= 2048 && skills.size <= 32 && skills.all { it.matches(key) })
        require(destination.isNotBlank())
        require(model.isNotBlank() && instruction.isNotBlank() && instruction.length <= 4096)
        require(version == 1 && complexity in 1..5 && memoryMb >= 0 && latencyMs >= 0)
        require(inputChars in 1..65536)
    }
}

data class Registration(val agent: Agent, val enabled: Boolean, val health: Health)

/**
 * Installation-time authorization class fixed by the trusted policy layer, never by model output.
 * ON_DEVICE is an explicit assertion that the agent runs entirely on this device and receives no
 * restricted context; it is the ONLY way a dispatch can proceed without a per-task Permit.
 * PERMITTED_ONLY makes every internal path (consult, batch, workflow) require a valid Permit.
 */
enum class Trust { PERMITTED_ONLY, ON_DEVICE }

internal class Epoch
internal data class Binding(
    val state: Registration, val provider: LlmProvider, val epoch: Epoch = Epoch(),
    // providerVersion is the adapter's release identity. It is never the Agent contract version.
    val providerVersion: Long = 1L,
    val trust: Trust = Trust.PERMITTED_ONLY,
    // Policy revision captured at install time. A session-wide policy invalidation revokes even
    // ON_DEVICE bindings until the trusted layer explicitly installs the agent again.
    val installRevision: Long = 0L
)

/** Opaque, short-lived, non-serializable authorization issued only by trusted policy code. */
class Permit internal constructor(
    internal val epoch: Epoch, internal val task: Consultation, internal val revision: Long,
    internal val until: Long, val source: String, internal val excerpt: String?,
    internal val providerVersion: Long
) {
    internal var revoked = false
}

/** One registry per user session. Closing a session is irreversible. */
class AgentRegistry(private val now: () -> Long = System::nanoTime) {
    private val entries = mutableMapOf<String, Binding>()
    private val active = mutableMapOf<Job, Pair<Epoch, Permit?>>()
    private var closed = false
    private var revision = 0L

    // Linearize mutation and selection of jobs. Cancellation callbacks run outside the registry lock.
    private fun change(update: () -> Epoch?) {
        val jobs = synchronized(this) {
            check(!closed)
            val obsolete = update()
            active.filterValues { it.first === obsolete }.keys.toList()
        }
        jobs.forEach { it.cancel() }
    }

    /** Legacy arity: installs with no implicit on-device trust. Every dispatch needs a Permit. */
    fun register(agent: Agent, provider: LlmProvider, replace: Boolean = false) =
        register(agent, provider, replace, 1L, Trust.PERMITTED_ONLY)

    /**
     * Trusted installation entry point. The policy layer states the provider release identity,
     * the agent contract version stays in Agent.version, and the trust class is decided here once.
     */
    fun register(agent: Agent, provider: LlmProvider, replace: Boolean, providerVersion: Long, trust: Trust) = change {
        require(entries.containsKey(agent.id) == replace)
        require(providerVersion >= 1L)
        require(trust != Trust.ON_DEVICE || (agent.location == Location.LOCAL && agent.contextKey == null)) {
            "ON_DEVICE trust requires a local context-free agent"
        }
        entries.put(agent.id, Binding(Registration(agent, false, Health.OFFLINE), provider,
            providerVersion = providerVersion, trust = trust, installRevision = revision))?.epoch
    }

    /** Explicit re-assertion of trust after a policy invalidation, without re-registering the provider. */
    fun reattachTrust(id: String, providerVersion: Long, trust: Trust = Trust.ON_DEVICE) = change {
        val old = entries.getValue(id)
        val agent = old.state.agent
        require(trust != Trust.ON_DEVICE || (agent.location == Location.LOCAL && agent.contextKey == null))
        require(providerVersion >= 1L)
        entries[id] = old.copy(epoch = Epoch(), providerVersion = providerVersion, trust = trust,
            installRevision = revision)
        old.epoch
    }

    fun configure(id: String, enabled: Boolean, health: Health) = change {
        val old = entries.getValue(id)
        entries[id] = old.copy(state = old.state.copy(enabled = enabled, health = health),
            epoch = if (enabled) old.epoch else Epoch())
        if (enabled) null else old.epoch
    }

    fun remove(id: String): Boolean {
        var removed: Binding? = null
        change { entries.remove(id).also { removed = it }?.epoch }
        return removed != null
    }

    /** Capability discovery for routing and extension listings. Disabled agents are never offered. */
    @Synchronized
    fun discover(capability: String? = null): List<Registration> =
        entries.values.map { it.state }.filter { it.enabled && (capability == null || capability in it.agent.skills) }

    @Synchronized
    internal fun authorize(expected: Agent, task: Consultation, source: String,
                           excerpt: String? = null, ttlMs: Long = 60000): Permit {
        val binding = entries.getValue(expected.id)
        require(binding.state.enabled && binding.state.agent === expected)
        require(source.isNotBlank() && ttlMs in 1..3600000 && (excerpt?.length ?: 0) <= 65536)
        require((expected.contextKey == null) == (excerpt == null))
        return Permit(binding.epoch, task.copy(permits = emptyMap()), revision,
            now() + ttlMs * 1000000, source, excerpt, binding.providerVersion)
    }

    fun revoke(permit: Permit) {
        val jobs = synchronized(this) {
            permit.revoked = true
            active.filterValues { it.second === permit }.keys.toList()
        }
        jobs.forEach { it.cancel() }
    }

    fun invalidatePolicy(endSession: Boolean = false) {
        val jobs = synchronized(this) {
            revision++
            if (endSession) {
                closed = true
                entries.clear()
            } else entries.replaceAll { _, b -> b.copy(epoch = Epoch()) }
            active.keys.toList()
        }
        jobs.forEach { it.cancel() }
    }

    @Synchronized
    internal fun valid(binding: Binding, t: Consultation): Boolean {
        val a = binding.state.agent
        if (entries[a.id]?.epoch !== binding.epoch || !binding.state.enabled) return false
        if (a.location == Location.REMOTE && !t.online) return false
        val p = t.permits[a.id] ?: return binding.trust == Trust.ON_DEVICE && binding.installRevision == revision &&
            a.location == Location.LOCAL && a.contextKey == null
        return p.epoch === binding.epoch && !p.revoked && revision == p.revision && p.providerVersion == binding.providerVersion &&
            now() - p.until < 0 && t.copy(permits = emptyMap()) == p.task
    }

    @Synchronized
    internal fun start(binding: Binding, task: Consultation, job: Job): Boolean {
        if (!valid(binding, task) || entries[binding.state.agent.id]?.state?.health != Health.READY) return false
        active[job] = binding.epoch to task.permits[binding.state.agent.id]
        return true
    }

    @Synchronized
    internal fun finish(job: Job) { active.remove(job) }

    @Synchronized
    internal fun snapshot(): List<Binding> = entries.values.toList()
}
