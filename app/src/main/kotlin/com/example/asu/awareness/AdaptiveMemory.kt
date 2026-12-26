package com.example.asu.awareness

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import java.util.UUID

/** Stable opaque identifiers supplied by the account controller, never model output. */
data class Profile(val account: UUID, val profile: UUID)
enum class Purpose { PERSONALIZE, RESOLVE, PLAN }
enum class Outcome { VERIFIED_SUCCESS, VERIFIED_FAILURE, DISPATCHED, UNKNOWN }
data class Attempt(val id: UUID, val strategy: String, val target: String, val installation: UUID,
                   val goal: String, val observedGoal: String, val outcome: Outcome, val latencyMs: Long)
data class Recommendation(val strategy: String, val successes: Int, val failures: Int,
                          val score: Double, val meanLatencyMs: Long)
data class Preference(val key: String, val value: String, val changed: Long, val expires: Long,
                      val purpose: Purpose, val provenance: String = "USER_CONFIRMED")
data class Schema(val key: String, val choices: Set<String>, val terms: Set<String>, val purpose: Purpose)

interface AgentView : AutoCloseable {
    fun find(query: String, maxChars: Int = 256): List<Preference>
    fun rank(target: String, installation: UUID, goal: String): List<Recommendation>
}

private val identifier = Regex("[a-z][a-z0-9_.-]{0,47}")
private val sensitive = Regex("password|sandi|token|secret|credential|api.key|otp|payment|cardnumber|pin$")

/** Only trusted application code registers schemas. No arbitrary text or tool output is persisted. */
class AdaptiveMemory(root: File, private val identity: Profile, schemas: List<Schema>,
                     private val now: () -> Long = System::currentTimeMillis) {
    private val file = File(root, "asu-v2-${identity.account}-${identity.profile}")
    private val pending = File(root, file.name + ".tmp")
    private val catalog = schemas.associate { s ->
        require(valid(s.key) && s.choices.size in 1..64 && s.choices.all(::valid))
        require(s.terms.size in 1..32 && s.terms.all(::valid))
        s.key to s.copy(terms = s.terms.toSet(), choices = s.choices.toSet())
    }.also { require(it.size == schemas.size && it.size <= 128) }

    private companion object {
        val lock = Any()
        const val DAY = 86_400_000L
        const val MAX_PENDING_OPERATIONS = 512
        fun valid(value: String) = identifier.matches(value) && !sensitive.containsMatchIn(value)
    }

    private fun <T> exclusive(block: () -> T): T = synchronized(lock) {
        // Stable sibling inode. Never lock the file that is replaced by rename.
        java.io.RandomAccessFile(File(file.parentFile, ".adaptive.lock"), "rw").use { handle ->
            handle.channel.lock().use { block() }
        }
    }

    private fun load(): Properties {
        Files.deleteIfExists(pending.toPath())
        val data = Properties()
        if (Files.notExists(file.toPath())) {
            data.setProperty("version", "3")
            return data
        }
        if (file.length() !in 9..512_000) throw IOException("Invalid state size")
        val bytes = file.readBytes()
        val length = bytes.size - 8
        val checksum = java.util.zip.CRC32().apply { update(bytes, 0, length) }
        if (checksum.value != java.nio.ByteBuffer.wrap(bytes, length, 8).long)
            throw IOException("Incomplete state")
        data.load(bytes.inputStream(0, length))
        if (data.getProperty("version") != "3") throw IOException("Unknown version")
        return data
    }

    private fun syncDirectory() {
        java.nio.channels.FileChannel.open(file.parentFile!!.toPath(),
            java.nio.file.StandardOpenOption.READ).use { it.force(true) }
    }

    private fun save(data: Properties) {
        val bytes = java.io.ByteArrayOutputStream().apply { data.store(this, null) }.toByteArray()
        if (bytes.size > 511_992) throw IOException("Oversized state")
        try {
            pending.outputStream().use {
                it.write(bytes)
                java.io.DataOutputStream(it).writeLong(java.util.zip.CRC32().apply { update(bytes) }.value)
                it.fd.sync()
            }
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            syncDirectory()
        } finally { Files.deleteIfExists(pending.toPath()) }
    }

    private fun <T> transaction(revoking: Boolean = false, block: (Properties, Long) -> T): T = exclusive {
        val data = try { load() } catch (_: IllegalArgumentException) { throw IOException("Invalid state") }
        val original = data.clone()
        val observed = now()
        val high = data.getProperty("high", "0").toLongOrNull() ?: throw IOException("Invalid clock")
        val time = if (revoking) maxOf(high, observed) else observed
        if (time < high) throw IOException("Clock rollback")
        for (k in data.stringPropertyNames()) {
            if (k in setOf("version","grant","high")) continue
            val fields = data.getProperty(k).split('|')
            val start = fields.first().toLongOrNull() ?: throw IOException("Invalid timestamp")
            val end = fields.getOrNull(1)?.toLongOrNull() ?: throw IOException("Invalid expiry")
            if (start < 0 || end <= start) throw IOException("Invalid retention")
            try {
                when {
                    k.startsWith("p.") -> { UUID.fromString(k.drop(2)); require(fields.size == 2) }
                    k.startsWith("import.") -> {
                        require(fields.size == 2 && Slot.valueOf(k.drop(7)).bank == Bank.USER)
                    }
                    k.startsWith("u.") -> {
                        require(fields.size == 4 && valid(k.drop(2)) && valid(fields[2]))
                        Purpose.valueOf(fields[3])
                    }
                    k.startsWith("e.") -> {
                        UUID.fromString(k.drop(2))
                        require(fields.size == 8 && valid(fields[2]) && valid(fields[3]) && valid(fields[5]))
                        UUID.fromString(fields[4])
                        require(fields[6] in listOf("true","false") && fields[7].toLong() in 0L..3_600_000L)
                    }
                    k.startsWith("r.") -> {
                        UUID.fromString(k.drop(2))
                        require(fields.size == 2)
                    }
                    else -> throw IOException("Unknown key")
                }
            } catch (_: IllegalArgumentException) { throw IOException("Invalid record") }
            if (time !in start until end) data.remove(k)
        }
        val result = block(data, time)
        if (data["grant"] != (original as Properties)["grant"]) {
            data.keys.removeAll { it.toString().startsWith("p.") }
        }
        // Persist the high-water mark even on read-only transactions. Otherwise a
        // clock rollback after a read could make an expired preference/tombstone live again.
        if (data != original || time > high) {
            data.setProperty("high", time.toString())
            save(data)
        }
        result
    }

    // Rotation invalidates outstanding views and delayed writes even after re-enabling.
    fun consent(enabled: Boolean) = transaction(revoking = !enabled) { data, _ ->
        if (enabled) data.setProperty("grant", UUID.randomUUID().toString()) else data.remove("grant")
        Unit
    }

    fun erase() = exclusive {
        val existing = load()
        val minimal = Properties().apply {
            setProperty("version", "3")
            existing.getProperty("high")?.let { setProperty("high", it) }
            // Keep only opaque replay tombstones until their D-attested expiry. No
            // preference, experience payload, grant, or pending permit survives erase.
            existing.stringPropertyNames().filter { it.startsWith("r.") }.forEach { key ->
                setProperty(key, existing.getProperty(key))
            }
        }
        save(minimal)
        syncDirectory()
        Unit
    }

    fun forget(key: String) = transaction(revoking = true) { data, _ ->
        val removed = data.remove("u.$key") != null
        if (data.containsKey("grant")) data.setProperty("grant", UUID.randomUUID().toString())
        removed
    }

    /** Read-only security metadata hook used by audit tests; never exposes experience payload. */
    internal fun hasReplayTombstone(operationId: UUID): Boolean = transaction { data, _ ->
        data.containsKey("r.$operationId")
    }

    fun attempts() = transaction { data, _ ->
        data.stringPropertyNames().filter { it.startsWith("e.") }.map { key ->
            val parts = data.getProperty(key).split('|')
            Attempt(UUID.fromString(key.drop(2)), parts[2], parts[3], UUID.fromString(parts[4]),
                parts[5], parts[5], if (parts[6] == "true") Outcome.VERIFIED_SUCCESS else Outcome.VERIFIED_FAILURE,
                parts[7].toLong())
        }
    }

    fun forgetAttempt(id: UUID) = transaction(revoking = true) { data, _ ->
        val removed = data.remove("e.$id") != null
        if (removed && data.containsKey("grant")) data.setProperty("grant", UUID.randomUUID().toString())
        removed
    }

    fun clearExperience() = transaction(revoking = true) { data, _ ->
        data.keys.removeAll { it.toString().startsWith("e.") }
        if (data.containsKey("grant")) data.setProperty("grant", UUID.randomUUID().toString())
        Unit
    }

    private fun preferences(data: Properties) = catalog.values.mapNotNull { schema ->
        val fields = data.getProperty("u." + schema.key)?.split('|') ?: return@mapNotNull null
        if (fields[2] !in schema.choices || fields[3] != schema.purpose.name) return@mapNotNull null
        Preference(schema.key, fields[2], fields[0].toLong(), fields[1].toLong(), schema.purpose)
    }

    fun inspect() = transaction { data, _ -> preferences(data) }
    fun session(temporary: Boolean = false): Session {
        val grant = if (temporary) null else transaction { data, _ -> data.getProperty("grant") }
        return Session(grant)
    }

    inner class Session internal constructor(private val grant: String?) : AutoCloseable {
        internal val profile get() = identity
        private val active = mutableSetOf<Operation>()
        private var closed = false
        val task = TaskState(now)
        override fun close() = synchronized(lock) {
            closed = true
            active.clear()
            task.close()
        }

        private fun <T> authorized(denied: T, action: (Properties, Long) -> T): T = synchronized(lock) {
            if (closed || grant == null) denied else transaction { data, time ->
                if (grant != data.getProperty("grant")) denied else action(data, time)
            }
        }

        fun confirm(key: String, choice: String, days: Int = 90) = authorized(false) { data, time ->
            val schema = catalog[key] ?: return@authorized false
            if (choice !in schema.choices || days !in 1..365) return@authorized false
            data.setProperty("u.$key", "$time|${Math.addExact(time, days * DAY)}|$choice|${schema.purpose}")
            true
        }

        // Explicit migration only. A marker blocks repeated import after per-key deletion.
        fun importReviewed(entry: Entry, key: String) = authorized(false) { data, time ->
            val schema = catalog[key] ?: return@authorized false
            val marker = "import." + entry.slot.name
            if (entry.slot.bank != Bank.USER || entry.value !in schema.choices ||
                time !in entry.at until entry.expires || data.containsKey(marker) ||
                data.containsKey("u.$key")) return@authorized false
            val expiry = minOf(entry.expires, Math.addExact(time, 90 * DAY))
            data.setProperty("u.$key", "$time|$expiry|${entry.value}|${schema.purpose}")
            data.setProperty(marker, "$time|${entry.expires}")
            true
        }

        fun observe(event: Attempt): Boolean = false

        internal fun deliver(preference: Preference? = null, sink: () -> Unit) = authorized(false) { data, _ ->
            if (preference != null && preference !in preferences(data)) return@authorized false
            sink()
            true
        }

        // Only pending challenges are retained. Absence always denies, including after
        // erase, expiry, crash, and record eviction. IDs cannot be supplied by callers.
        internal fun begin(gate: ScopeGate, pin: ScopeGate.Pin, binding: Binding): Operation? {
            val scope = pin.scope
            if (!scope.storageAllowed || scope.owner.profile != identity || binding.owner != scope.owner ||
                binding.source != scope.provider.install || binding.version != scope.provider.version ||
                binding.permission != scope.permission || binding.targetPackage != scope.provider.name ||
                binding.version <= 0 || !valid(binding.targetPackage)) return null
            var op: Operation? = null
            gate.use(pin, scope) {
                op = authorized<Operation?>(null) { data, time ->
                    active.removeAll { !data.containsKey("p." + it.id) || it.pin !== pin }
                    if (data.keys.count { it.toString().startsWith("p.") } >= MAX_PENDING_OPERATIONS) return@authorized null
                    val next = Operation(binding, pin, System.nanoTime())
                    data.setProperty("p." + next.id, "$time|${Math.addExact(time, 60_000L)}")
                    next
                }
                synchronized(lock) { if (!closed) op?.let { active.add(it) } else op = null }
            }
            return op
        }

        internal fun finish(gate: ScopeGate, result: ActionResult): Admission {
            val op = result.operation
            val scope = op.pin.scope
            var status = Admission.REJECTED
            gate.use(op.pin, scope) {
                // Burn the in-process capability before I/O. Never retry unknown commits.
                if (!synchronized(lock) { active.remove(op) }) return@use
                try {
                    status = authorized(Admission.REJECTED) { data, time ->
                        val consumed = data.remove("p." + op.id) != null
                        val replayKey = "r." + op.id
                        val replayTtlMs = result.replayTtlMillis(System.nanoTime())
                        if (!consumed || data.containsKey(replayKey) || replayTtlMs == null ||
                            result.elapsedMs !in 0L..60_000L ||
                            result.outcome !in setOf(Outcome.VERIFIED_SUCCESS, Outcome.VERIFIED_FAILURE))
                            return@authorized Admission.REJECTED
                        // Replay tombstone and experience payload commit together. The
                        // tombstone survives payload deletion/eviction and full memory erase.
                        data.setProperty(
                            replayKey,
                            time.toString() + "|" + Math.addExact(time, replayTtlMs).toString()
                        )
                        val events = data.stringPropertyNames().filter { it.startsWith("e.") }
                        if (events.size >= 512) {
                            val oldest = events.minWith(compareBy<String> {
                                data.getProperty(it).substringBefore('|').toLong()
                            }.thenBy { it })
                            data.remove(oldest)
                        }
                        val strategy = op.binding.route.name.lowercase()
                        data.setProperty("e." + op.id, listOf(time, Math.addExact(time, result.retentionMs),
                            strategy, scope.provider.name, scope.provider.scope(), scope.need.key,
                            result.outcome == Outcome.VERIFIED_SUCCESS, result.elapsedMs).joinToString("|"))
                        Admission.STORED
                    }
                } catch (_: IOException) {
                    status = Admission.UNKNOWN
                } catch (_: SecurityException) {
                    status = Admission.UNKNOWN
                }
            }
            return status
        }

        fun view(purpose: Purpose, keys: Set<String>, installation: UUID? = null): AgentView {
            val permitted = keys.toSet()
            return object : AgentView {
                private var revoked = false
                override fun close() = synchronized(lock) { revoked = true }

                override fun find(query: String, maxChars: Int): List<Preference> = authorized(emptyList()) { data, _ ->
                    if (revoked) return@authorized emptyList()
                    val bounded = if (query.length <= 2048) query else query.take(1024) + " " + query.takeLast(1024)
                    val tokens = bounded.lowercase().split(Regex("[^a-z0-9_.-]+")).toSet()
                    var remaining = maxChars.coerceIn(0, 1024)
                    preferences(data).filter { it.purpose == purpose && it.key in permitted }
                        .map { it to (catalog.getValue(it.key).terms + it.key).count(tokens::contains) }
                        .filter { it.second > 0 }
                        .sortedWith(compareByDescending<Pair<Preference,Int>> { it.second }
                            .thenByDescending { it.first.changed }.thenBy { it.first.key })
                        .map { it.first }.filter {
                            val cost = it.key.length + it.value.length + 2
                            if (cost > remaining) false else { remaining -= cost; true }
                        }.take(8)
                }

                private val bound = installation
                override fun rank(target: String, installation: UUID, goal: String): List<Recommendation> =
                    authorized(emptyList()) { data, time ->
                        if (revoked || purpose != Purpose.PLAN || bound != installation || goal !in permitted)
                            return@authorized emptyList()
                        data.stringPropertyNames().filter { it.startsWith("e.") }
                            .map { data.getProperty(it).split('|') }
                            .filter { it[3] == target && it[4] == installation.toString() && it[5] == goal }
                            .groupBy { it[2] }.mapNotNull { (strategy, events) ->
                                // Hide a contradicted suggestion only within this target/install/goal.
                                // Equal timestamps do not establish order. Do not infer a later failure.
                                val latestWin = events.filter { it[6] == "true" }
                                    .maxOfOrNull { it[0].toLong() } ?: Long.MIN_VALUE
                                if (events.count { it[6] == "false" && it[0].toLong() > latestWin } >= 2)
                                    return@mapNotNull null
                                fun weight(e: List<String>) = 1.0 / (1.0 + (time - e[0].toLong()) / (7.0 * DAY))
                                val wins = events.filter { it[6] == "true" }
                                val estimate = (1 + wins.sumOf(::weight)) / (2 + events.sumOf(::weight))
                                Recommendation(strategy, wins.size, events.size - wins.size, estimate,
                                    events.sumOf { it[7].toLong() } / events.size)
                            }.sortedWith(compareByDescending<Recommendation> { it.score }.thenBy { it.strategy }).take(5)
                    }
            }
        }
    }
}
