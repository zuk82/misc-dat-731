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
    // Minimal replay metadata is stored independently from erasable experience payload.
    private val replayFile = File(root, ".asu-replay-registry")
    private val replayPending = File(root, ".asu-replay-registry.tmp")
    // If replay-ledger integrity becomes unknown, this durable latch blocks new learning.
    private val replayQuarantineFile = File(root, ".asu-replay-quarantine")
    private val replayQuarantinePending = File(root, ".asu-replay-quarantine.tmp")
    // Installation identity is intentionally outside erasable preference/experience state.
    private val installationIdFile = File(root, ".asu-installation-id")
    private val installationIdPending = File(root, ".asu-installation-id.tmp")
    private val catalog = schemas.associate { s ->
        require(valid(s.key) && s.choices.size in 1..64 && s.choices.all(::valid))
        require(s.terms.size in 1..32 && s.terms.all(::valid))
        s.key to s.copy(terms = s.terms.toSet(), choices = s.choices.toSet())
    }.also { require(it.size == schemas.size && it.size <= 128) }

    private companion object {
        val lock = Any()
        const val DAY = 86_400_000L
        const val MAX_PENDING_OPERATIONS = 512
        const val MAX_REPLAY_TOMBSTONES = 4096
        fun valid(value: String) = identifier.matches(value) && !sensitive.containsMatchIn(value)
    }

    private fun <T> exclusive(block: () -> T): T = synchronized(lock) {
        // Stable sibling inode. Never lock the file that is replaced by rename.
        java.io.RandomAccessFile(File(file.parentFile, ".adaptive.lock"), "rw").use { handle ->
            handle.channel.lock().use { block() }
        }
    }

    /**
     * Stable install-wide identity. Called only while holding the stable process/file lock.
     * It is not a user identifier and is not exposed outside this persistence boundary.
     */
    /** Must be called while holding the stable process/file lock. */
    private fun installationIdLocked(
        payload: Properties,
        replay: Properties,
        registryExists: Boolean
    ): UUID {
        fun quarantine(message: String, cause: Exception? = null): Nothing {
            try {
                quarantineReplayRegistryLocked()
            } catch (quarantineError: Exception) {
                cause?.addSuppressed(quarantineError)
                    ?: throw IOException(message, quarantineError)
            }
            throw IOException(message, cause)
        }

        if (installationIdFile.exists()) {
            val id = try {
                val raw = installationIdFile.readText(Charsets.UTF_8).trim()
                require(raw.length in 32..36)
                UUID.fromString(raw)
            } catch (error: Exception) {
                quarantine("Invalid installation identity", error)
            }
            val recorded = replay.getProperty("iid")
            if (registryExists && recorded == null) {
                quarantine("Replay registry is missing its installation binding")
            }
            if (recorded != null && recorded != id.toString()) {
                quarantine("Installation identity does not match replay registry")
            }
            val payloadIdentity = payload.getProperty("iid")
            if (payloadIdentity != null && payloadIdentity != id.toString()) {
                quarantine("Installation identity does not match legacy payload")
            }
            return id
        }

        if (installationIdPending.exists()) {
            quarantine("Installation identity commit is incomplete")
        }
        val hasDigestMarkers = (payload.stringPropertyNames() + replay.stringPropertyNames()).any { key ->
            key.startsWith("r.") && key.drop(2).matches(Regex("[0-9a-f]{64}"))
        }
        if (registryExists || replay.getProperty("iid") != null ||
            payload.getProperty("iid") != null || hasDigestMarkers
        ) {
            quarantine("Installation identity missing for an existing replay registry")
        }

        // Legacy raw-UUID markers do not depend on the installation salt; they are
        // migrated below before any new operation can be committed.
        val created = UUID.randomUUID()
        try {
            installationIdPending.outputStream().use { stream ->
                stream.write(created.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(
                installationIdPending.toPath(),
                installationIdFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE
            )
            syncDirectory()
        } catch (error: Exception) {
            try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                error.addSuppressed(quarantineError)
            }
            throw IOException("Cannot persist installation identity", error)
        }
        return created
    }

    /** Load the independent replay ledger and migrate any legacy r.* keys out of payload. */
    private fun loadReplay(payload: Properties): Properties {
        if (replayIsQuarantined()) throw IOException("Replay registry quarantined")
        if (replayPending.exists()) {
            try { quarantineReplayRegistryLocked() } catch (_: Exception) { }
            throw IOException("Replay registry has an unfinished atomic write")
        }

        val registryExists = replayFile.exists()
        val replay = Properties()
        if (registryExists) {
            try {
                if (replayFile.length() !in 9..512_000) throw IOException("Invalid replay registry size")
                val bytes = replayFile.readBytes()
                val length = bytes.size - 8
                val checksum = java.util.zip.CRC32().apply { update(bytes, 0, length) }
                if (checksum.value != java.nio.ByteBuffer.wrap(bytes, length, 8).long) {
                    throw IOException("Incomplete replay registry")
                }
                replay.load(bytes.inputStream(0, length))
                if (replay.getProperty("registry.version") != "1") throw IOException("Unknown replay registry version")
            } catch (error: Exception) {
                try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                    error.addSuppressed(quarantineError)
                }
                throw IOException("Replay registry integrity unknown", error)
            }
        } else {
            replay.setProperty("registry.version", "1")
            replay.setProperty("high", payload.getProperty("high", "0"))
        }

        val installationId = installationIdLocked(payload, replay, registryExists)
        replay.setProperty("iid", installationId.toString())

        val payloadHigh = payload.getProperty("high")?.toLongOrNull()
        val replayHigh = replay.getProperty("high", "0").toLongOrNull()
            ?: run {
                try { quarantineReplayRegistryLocked() } catch (_: Exception) { }
                throw IOException("Invalid replay high-water mark")
            }
        if (payloadHigh != null && payloadHigh > replayHigh) replay.setProperty("high", payloadHigh.toString())

        // Preserve the longest active interval if a partially completed migration left
        // a duplicate marker in the old payload and the new registry.
        payload.stringPropertyNames().filter { it.startsWith("r.") }.forEach { key ->
            val incoming = payload.getProperty(key)
            val previous = replay.getProperty(key)
            if (previous == null) {
                replay.setProperty(key, incoming)
            } else {
                try {
                    val oldFields = previous.split('|')
                    val newFields = incoming.split('|')
                    require(oldFields.size == 2 && newFields.size == 2)
                    val oldStart = oldFields[0].toLong()
                    val oldEnd = oldFields[1].toLong()
                    val newStart = newFields[0].toLong()
                    val newEnd = newFields[1].toLong()
                    require(oldStart >= 0 && oldEnd > oldStart && newStart >= 0 && newEnd > newStart)
                    replay.setProperty(key, "${minOf(oldStart, newStart)}|${maxOf(oldEnd, newEnd)}")
                } catch (error: Exception) {
                    try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                        error.addSuppressed(quarantineError)
                    }
                    throw IOException("Invalid legacy replay marker", error)
                }
            }
        }
        return replay
    }

    /** Replay metadata is fsynced and renamed before any experience payload is committed. */
    private fun validateReplayLedger(replay: Properties) {
        if (replay.getProperty("registry.version") != "1") throw IOException("Unknown replay registry version")
        UUID.fromString(replay.getProperty("iid") ?: throw IOException("Missing replay installation binding"))
        val high = replay.getProperty("high", "0").toLongOrNull()
            ?: throw IOException("Invalid replay high-water mark")
        if (high < 0) throw IOException("Invalid replay high-water mark")
        for (key in replay.stringPropertyNames().filter { it.startsWith("r.") }) {
            val suffix = key.drop(2)
            val isDigest = suffix.matches(Regex("[0-9a-f]{64}"))
            val isLegacyUuid = if (isDigest) false else try {
                UUID.fromString(suffix).toString().equals(suffix, ignoreCase = true)
            } catch (_: IllegalArgumentException) { false }
            val fields = replay.getProperty(key).split('|')
            if (!isDigest && !isLegacyUuid) throw IOException("Invalid replay key")
            if (fields.size != 2) throw IOException("Invalid replay marker")
            val start = fields[0].toLongOrNull() ?: throw IOException("Invalid replay marker")
            val end = fields[1].toLongOrNull() ?: throw IOException("Invalid replay marker")
            if (start < 0 || end <= start) throw IOException("Invalid replay marker")
        }
    }

    private fun saveReplay(data: Properties) {
        val bytes = java.io.ByteArrayOutputStream().apply { data.store(this, null) }.toByteArray()
        if (bytes.size > 511_992) throw IOException("Oversized replay registry")
        try {
            replayPending.outputStream().use { stream ->
                stream.write(bytes)
                java.io.DataOutputStream(stream)
                    .writeLong(java.util.zip.CRC32().apply { update(bytes) }.value)
                stream.fd.sync()
            }
            Files.move(
                replayPending.toPath(),
                replayFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            syncDirectory()
        } catch (error: Exception) {
            try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                error.addSuppressed(quarantineError)
            }
            throw IOException("Unknown replay registry commit; replay quarantined", error)
        }
    }

    private fun replayKey(operationId: UUID, installationId: UUID): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$installationId:$operationId".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { byte -> "%02x".format(byte) }
        return "r.$hex"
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

    private fun replayIsQuarantined(): Boolean =
        replayQuarantineFile.exists() || replayQuarantinePending.exists()

    /** Must be called while holding the stable JVM and file lock. A pending sentinel
     * is itself a deny-all marker if the final atomic rename cannot be completed. */
    private fun quarantineReplayRegistryLocked() {
        if (replayIsQuarantined()) return
        try {
            if (!replayQuarantinePending.createNewFile() && !replayQuarantinePending.exists()) {
                throw IOException("Cannot create replay quarantine sentinel")
            }
            replayQuarantinePending.outputStream().use { stream ->
                stream.write("replay-registry-untrusted".toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(replayQuarantinePending.toPath(), replayQuarantineFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE)
            syncDirectory()
        } catch (error: Exception) {
            // Never remove a partially written pending sentinel: its presence blocks
            // every future transaction after process restart.
            throw IOException("Cannot finalize replay quarantine sentinel", error)
        }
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
        if (replayIsQuarantined()) throw IOException("Replay registry quarantined")

        val payload = try {
            load()
        } catch (error: Exception) {
            // If no independent ledger exists, a corrupt legacy payload may contain
            // the only copy of old replay barriers. Quarantine rather than guess.
            if (!replayFile.exists()) {
                try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                    error.addSuppressed(quarantineError)
                }
            }
            throw IOException("Memory payload unreadable; explicit erase required", error)
        }
        val originalPayload = payload.clone() as Properties
        val hasLegacyPayloadReplayMarkers =
            payload.stringPropertyNames().any { it.startsWith("r.") }
        val replay = loadReplay(payload)
        val originalReplay = replay.clone() as Properties

        // Present a merged in-memory view to existing policy code while persisting
        // payload and replay metadata into separate atomic files.
        val data = payload.clone() as Properties
        data.setProperty("high", replay.getProperty("high", "0"))
        data.setProperty("iid", replay.getProperty("iid"))
        replay.stringPropertyNames().filter { it.startsWith("r.") }.forEach { key ->
            data.setProperty(key, replay.getProperty(key))
        }

        val observed = now()
        val high = data.getProperty("high", "0").toLongOrNull() ?: run {
            try { quarantineReplayRegistryLocked() } catch (_: Exception) { }
            throw IOException("Invalid replay high-water mark")
        }
        val time = if (revoking) maxOf(high, observed) else observed
        if (time < high) throw IOException("Clock rollback")

        for (key in data.stringPropertyNames()) {
            if (key in setOf("version", "grant", "high", "iid")) continue
            val fields = data.getProperty(key).split('|')
            try {
                val start = fields.first().toLong()
                val end = fields.getOrNull(1)?.toLong() ?: throw IllegalArgumentException("missing expiry")
                require(start >= 0 && end > start)
                when {
                    key.startsWith("p.") -> {
                        UUID.fromString(key.drop(2))
                        require(fields.size == 2)
                    }
                    key.startsWith("import.") -> {
                        require(fields.size == 2 && Slot.valueOf(key.drop(7)).bank == Bank.USER)
                    }
                    key.startsWith("u.") -> {
                        require(fields.size == 4 && valid(key.drop(2)) && valid(fields[2]))
                        Purpose.valueOf(fields[3])
                    }
                    key.startsWith("e.") -> {
                        UUID.fromString(key.drop(2))
                        require(fields.size == 8 && valid(fields[2]) && valid(fields[3]) && valid(fields[5]))
                        UUID.fromString(fields[4])
                        require(fields[6] in listOf("true", "false") && fields[7].toLong() in 0L..3_600_000L)
                    }
                    key.startsWith("r.") -> {
                        val suffix = key.drop(2)
                        val isDigest = suffix.matches(Regex("[0-9a-f]{64}"))
                        val isLegacyUuid = if (isDigest) false else try {
                            UUID.fromString(suffix).toString().equals(suffix, ignoreCase = true)
                        } catch (_: IllegalArgumentException) { false }
                        require(fields.size == 2 && (isDigest || isLegacyUuid))
                    }
                    else -> throw IOException("Unknown payload key")
                }
            } catch (error: Exception) {
                if (key.startsWith("r.")) {
                    try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                        error.addSuppressed(quarantineError)
                    }
                    throw IOException("Invalid replay tombstone; replay registry quarantined", error)
                }
                throw IOException(
                    "Invalid memory payload record (${key.substringBefore('.')}; fieldCount=${fields.size}; emptyFirst=${fields.firstOrNull().isNullOrEmpty()})",
                    error
                )
            }
            if (time !in fields[0].toLong() until fields[1].toLong()) data.remove(key)
        }

        val result = block(data, time)
        if (data["grant"] != originalPayload["grant"]) {
            data.keys.removeAll { it.toString().startsWith("p.") }
        }

        // Replay commit is deliberately first. If the payload write is then lost,
        // the operation remains consumed and cannot be replayed after process restart.
        val payloadAfter = Properties()
        data.stringPropertyNames()
            .filterNot { it == "high" || it == "iid" || it.startsWith("r.") }
            .forEach { key -> payloadAfter.setProperty(key, data.getProperty(key)) }

        val replayAfter = Properties().apply {
            setProperty("registry.version", "1")
            setProperty("iid", data.getProperty("iid") ?: throw IOException("Missing replay installation binding"))
            setProperty("high", maxOf(high, time).toString())
            data.stringPropertyNames().filter { it.startsWith("r.") }.forEach { key ->
                setProperty(key, data.getProperty(key))
            }
        }

        if (replayAfter != originalReplay || !replayFile.exists() || hasLegacyPayloadReplayMarkers) {
            saveReplay(replayAfter)
        }
        if (payloadAfter != originalPayload) {
            save(payloadAfter)
        }
        result
    }

    fun consent(enabled: Boolean) = transaction(revoking = !enabled) { data, _ ->
        if (enabled) data.setProperty("grant", UUID.randomUUID().toString()) else data.remove("grant")
        Unit
    }

    fun erase() = exclusive {
        if (replayIsQuarantined()) {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(pending.toPath())
            syncDirectory()
            return@exclusive Unit
        }

        val payload = try {
            load()
        } catch (error: Exception) {
            if (!replayFile.exists()) {
                // A corrupt legacy payload may hold the only replay markers.
                try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                    error.addSuppressed(quarantineError)
                    throw IOException("Cannot safely erase legacy replay state", error)
                }
            } else {
                // The independent ledger is the authoritative replay barrier. Verify it
                // before deleting a corrupt experience payload.
                try {
                    val replay = loadReplay(Properties())
                    validateReplayLedger(replay)
                } catch (ledgerError: Exception) {
                    if (!replayIsQuarantined()) throw ledgerError
                }
            }
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(pending.toPath())
            syncDirectory()
            return@exclusive Unit
        }

        val replay = try {
            loadReplay(payload)
        } catch (error: Exception) {
            if (!replayIsQuarantined()) throw error
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(pending.toPath())
            syncDirectory()
            return@exclusive Unit
        }
        try {
            validateReplayLedger(replay)
            // Migration of any remaining legacy r.* keys must reach durable storage
            // before the old payload is removed.
            saveReplay(replay)
        } catch (error: Exception) {
            if (!replayIsQuarantined()) {
                try { quarantineReplayRegistryLocked() } catch (quarantineError: Exception) {
                    error.addSuppressed(quarantineError)
                }
            }
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(pending.toPath())
            syncDirectory()
            return@exclusive Unit
        }

        Files.deleteIfExists(file.toPath())
        Files.deleteIfExists(pending.toPath())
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
        data.containsKey(replayKey(operationId, UUID.fromString(data.getProperty("iid")))) || data.containsKey("r." + operationId)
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
                        val replayKey = replayKey(op.id, UUID.fromString(data.getProperty("iid")))
                        val replayTtlMs = result.replayTtlMillis(System.nanoTime())
                        val replayCount = data.stringPropertyNames().count { it.startsWith("r.") }
                        if (!consumed || data.containsKey(replayKey) || data.containsKey("r." + op.id) ||
                            replayCount >= MAX_REPLAY_TOMBSTONES || replayTtlMs == null ||
                            result.elapsedMs !in 0L..60_000L ||
                            result.outcome !in setOf(Outcome.VERIFIED_SUCCESS, Outcome.VERIFIED_FAILURE))
                            return@authorized Admission.REJECTED
                        // The installation-scoped SHA-256 tombstone and payload commit
                        // together. Tombstones are not evicted while their D validity lives.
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
                } catch (_: Exception) {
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
