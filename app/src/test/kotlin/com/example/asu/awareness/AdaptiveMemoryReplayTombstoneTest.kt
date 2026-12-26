package com.example.asu.awareness

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.Properties
import java.util.zip.CRC32
import java.util.UUID

class AdaptiveMemoryReplayTombstoneTest {
    private fun readChecksummedProperties(file: java.io.File): Properties {
        val bytes = file.readBytes()
        require(bytes.size >= 9) { "Checksummed state file is truncated" }
        val contentLength = bytes.size - java.lang.Long.BYTES
        val expected = ByteBuffer.wrap(bytes, contentLength, java.lang.Long.BYTES).long
        val actual = CRC32().apply { update(bytes, 0, contentLength) }.value
        require(expected == actual) { "Checksummed state file is corrupt" }
        return Properties().apply {
            ByteArrayInputStream(bytes, 0, contentLength).use(::load)
        }
    }

    private fun writeChecksummedProperties(file: java.io.File, state: Properties) {
        val content = ByteArrayOutputStream().apply { state.store(this, null) }.toByteArray()
        val checksum = CRC32().apply { update(content) }.value
        file.outputStream().use { stream ->
            stream.write(content)
            DataOutputStream(stream).writeLong(checksum)
            stream.fd.sync()
        }
    }

    private fun attestedResult(operation: Operation): ActionResult {
        // Reflection is confined to this regression test. Production has no result issuer.
        val constructor = ActionResult::class.java.declaredConstructors.single().apply {
            isAccessible = true
        }
        return constructor.newInstance(
            operation,
            Outcome.VERIFIED_SUCCESS,
            17L,
            operation.started,
            operation.started + 60_000_000_000L,
            86_400_000L
        ) as ActionResult
    }

    @Test
    fun legacyUuidReplayMarkerRemainsReadableAndBlocksTheSameOperation() {
        val root = Files.createTempDirectory("asu-e1-legacy-replay").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, permission = 7L, storageAllowed = true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val binding = Binding(
                owner = owner,
                route = Route.ACC,
                source = provider.install,
                version = provider.version,
                permission = scope.permission,
                task = UUID.randomUUID(),
                step = UUID.randomUUID(),
                attempt = UUID.randomUUID(),
                goal = UUID.randomUUID(),
                targetPackage = provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            val session = memory.session()
            val operation = requireNotNull(session.begin(gate, requireNotNull(gate.pin()), binding))

            // Simulate a legacy version-3 payload marker after the new independent
            // registry has already been created. Migration must persist it to the
            // sidecar before deleting the old payload key.
            val stateFile = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            val state = readChecksummedProperties(stateFile)
            state.setProperty("r.${operation.id}", "10000|70000")
            assertTrue(
                "Legacy fixture must contain only non-empty typed records: " +
                    state.stringPropertyNames().joinToString { "${it}=${state.getProperty(it)}" },
                state.stringPropertyNames().all { state.getProperty(it).isNotBlank() }
            )
            writeChecksummedProperties(stateFile, state)

            assertTrue("Legacy UUID marker must be read and migrated before finish",
                memory.hasReplayTombstone(operation.id))
            assertEquals("An already-consumed legacy UUID marker must block the same operation",
                Admission.REJECTED, session.finish(gate, attestedResult(operation)))
            val migratedPayload = readChecksummedProperties(stateFile)
            assertFalse("Legacy replay marker must be removed from erasable payload",
                migratedPayload.stringPropertyNames().any { it.startsWith("r.") })
            val replayFile = root.resolve(".asu-replay-registry")
            val migratedLedger = readChecksummedProperties(replayFile)
            assertTrue("Legacy raw UUID marker must be migrated to the independent ledger",
                migratedLedger.containsKey("r.${operation.id}"))
            assertTrue(memory.hasReplayTombstone(operation.id))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedLegacyTimestampPersistsQuarantineAndCannotBecomeAReplayMiss() {
        val root = Files.createTempDirectory("asu-e1-malformed-legacy-replay").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, 7L, true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val binding = Binding(
                owner, Route.ACC, provider.install, provider.version, scope.permission,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            val operation = requireNotNull(memory.session().begin(gate, requireNotNull(gate.pin()), binding))
            val payload = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            val state = readChecksummedProperties(payload)
            state.setProperty("r.${operation.id}", "|70000")
            writeChecksummedProperties(payload, state)

            val failure = runCatching { memory.hasReplayTombstone(operation.id) }.exceptionOrNull()
            assertTrue("An empty legacy timestamp is corrupt, not a replay miss", failure is java.io.IOException)
            assertTrue("Malformed replay metadata must leave a durable quarantine barrier",
                root.resolve(".asu-replay-quarantine").exists())
            assertTrue("Quarantined registry must reject subsequent session access",
                runCatching { memory.session() }.exceptionOrNull() is java.io.IOException)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun tombstoneIsHashedAndSurvivesPayloadForgetAndFullErase() {
        val root = Files.createTempDirectory("asu-e1-replay").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, permission = 7L, storageAllowed = true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val binding = Binding(
                owner = owner,
                route = Route.ACC,
                source = provider.install,
                version = provider.version,
                permission = scope.permission,
                task = UUID.randomUUID(),
                step = UUID.randomUUID(),
                attempt = UUID.randomUUID(),
                goal = UUID.randomUUID(),
                targetPackage = provider.name
            )
            val memory = AdaptiveMemory(
                root,
                profile,
                listOf(Schema("player", setOf("alpha"), setOf("music"), Purpose.RESOLVE))
            )
            memory.consent(true)
            val session = memory.session()
            val operation = requireNotNull(session.begin(gate, requireNotNull(gate.pin()), binding))

            assertEquals(Admission.STORED, session.finish(gate, attestedResult(operation)))
            assertTrue(memory.hasReplayTombstone(operation.id))

            // Construct a new store instance to exercise on-disk parsing after process restart.
            val restarted = AdaptiveMemory(
                root,
                profile,
                listOf(Schema("player", setOf("alpha"), setOf("music"), Purpose.RESOLVE))
            )
            assertTrue("Digest marker must load after restart", restarted.hasReplayTombstone(operation.id))

            val installationIdBeforeErase = root.resolve(".asu-installation-id").readText(Charsets.UTF_8)
            val stateFile = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            val state = readChecksummedProperties(stateFile)
            assertFalse("Replay metadata is no longer stored inside erasable payload",
                state.stringPropertyNames().any { it.startsWith("r.") })
            val replayFile = root.resolve(".asu-replay-registry")
            val replay = readChecksummedProperties(replayFile)
            val replayKey = replay.stringPropertyNames().single { it.startsWith("r.") }
            assertTrue(replayKey.matches(Regex("r\\.[0-9a-f]{64}")))
            assertFalse("Raw operation UUID must not be persisted as replay metadata",
                replayKey.contains(operation.id.toString()))

            assertTrue("Forgetting an experience payload must retain its replay barrier",
                restarted.forgetAttempt(operation.id))
            assertTrue(restarted.hasReplayTombstone(operation.id))

            restarted.consent(false)
            restarted.consent(true)
            assertTrue("Grant rotation must not reopen an active replay operation",
                restarted.hasReplayTombstone(operation.id))

            // A distinct operation remains a positive control after grant rotation.
            val renewedSession = restarted.session()
            val fresh = requireNotNull(renewedSession.begin(gate, requireNotNull(gate.pin()), binding))
            assertEquals(Admission.STORED, renewedSession.finish(gate, attestedResult(fresh)))
            assertTrue(restarted.hasReplayTombstone(fresh.id))

            restarted.erase()
            assertTrue("Full erase removes user data but keeps the validity-bound replay barrier",
                restarted.hasReplayTombstone(operation.id))
            assertTrue("Fresh operation remains protected after erase", restarted.hasReplayTombstone(fresh.id))
            assertTrue(restarted.inspect().isEmpty())
            assertEquals(
                "The stable installation identity is not part of erasable user memory",
                installationIdBeforeErase,
                root.resolve(".asu-installation-id").readText(Charsets.UTF_8)
            )
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun missingInstallationIdentityCannotRekeyExistingDigestMarkers() {
        val root = Files.createTempDirectory("asu-e1-missing-install-id").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, 7L, true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val binding = Binding(
                owner, Route.ACC, provider.install, provider.version, scope.permission,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            val session = memory.session()
            val operation = requireNotNull(session.begin(gate, requireNotNull(gate.pin()), binding))
            assertEquals(Admission.STORED, session.finish(gate, attestedResult(operation)))

            assertTrue(root.resolve(".asu-installation-id").delete())
            val restarted = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            assertTrue("A missing salt must not be silently regenerated over an active digest registry",
                runCatching { restarted.hasReplayTombstone(operation.id) }.exceptionOrNull() is java.io.IOException)
            assertTrue(root.resolve(".asu-replay-quarantine").exists())
            assertFalse(root.resolve(".asu-installation-id").exists())
            val payload = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            assertTrue(payload.exists())
            restarted.erase()
            assertFalse("User payload is erasable even after identity ambiguity", payload.exists())
            assertTrue("Replay quarantine remains after erasure", root.resolve(".asu-replay-quarantine").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun orphanedInstallationTempFailsClosedInsteadOfMintingANewIdentity() {
        val root = Files.createTempDirectory("asu-e1-install-id-tmp").toFile()
        try {
            root.resolve(".asu-installation-id.tmp").writeText("partial-identity", Charsets.UTF_8)
            val memory = AdaptiveMemory(root, Profile(UUID.randomUUID(), UUID.randomUUID()), emptyList())
            assertTrue("An orphan identity temp means the prior installation commit is ambiguous",
                runCatching { memory.consent(true) }.exceptionOrNull() is java.io.IOException)
            assertFalse(root.resolve(".asu-installation-id").exists())
            assertTrue(root.resolve(".asu-replay-quarantine").exists())
            assertTrue(runCatching { memory.inspect() }.exceptionOrNull() is java.io.IOException)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun replacedInstallationIdentityIsDetectedAgainstRegistryMetadata() {
        val root = Files.createTempDirectory("asu-e1-replaced-install-id").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            root.resolve(".asu-installation-id").writeText(UUID.randomUUID().toString(), Charsets.UTF_8)

            val restarted = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            assertTrue("The persisted iid binding must detect installation identity replacement",
                runCatching { restarted.inspect() }.exceptionOrNull() is java.io.IOException)
            assertTrue(root.resolve(".asu-replay-quarantine").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pendingRegistryEnforcesTheExact512Boundary() {
        val root = Files.createTempDirectory("asu-e1-pending-capacity").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, permission = 7L, storageAllowed = true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val pin = requireNotNull(gate.pin())
            val binding = Binding(
                owner = owner, route = Route.ACC, source = provider.install,
                version = provider.version, permission = scope.permission,
                task = UUID.randomUUID(), step = UUID.randomUUID(),
                attempt = UUID.randomUUID(), goal = UUID.randomUUID(),
                targetPackage = provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            val session = memory.session()

            repeat(511) {
                assertTrue("Pending entry ${it + 1} must fit", session.begin(gate, pin, binding) != null)
            }
            assertTrue("The 512th pending entry must fit", session.begin(gate, pin, binding) != null)
            assertEquals("The 513th pending entry must be rejected",
                null, session.begin(gate, pin, binding))
            val stateFile = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            val state = readChecksummedProperties(stateFile)
            assertEquals(512, state.stringPropertyNames().count { it.startsWith("p.") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fullReplayRegistryRejectsNewWritesUntilAttestedExpiryThenAcceptsFreshOperation() {
        val root = Files.createTempDirectory("asu-e1-replay-capacity").toFile()
        try {
            var now = 10_000L
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, permission = 7L, storageAllowed = true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val pin = requireNotNull(gate.pin())
            val binding = Binding(
                owner = owner, route = Route.ACC, source = provider.install,
                version = provider.version, permission = scope.permission,
                task = UUID.randomUUID(), step = UUID.randomUUID(),
                attempt = UUID.randomUUID(), goal = UUID.randomUUID(),
                targetPackage = provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { now })
            memory.consent(true)
            val replayFile = root.resolve(".asu-replay-registry")
            val state = readChecksummedProperties(replayFile)
            repeat(4096) { index ->
                state.setProperty("r." + index.toString(16).padStart(64, '0'), "10000|20000")
            }
            writeChecksummedProperties(replayFile, state)

            val session = memory.session()
            val blocked = requireNotNull(session.begin(gate, pin, binding))
            assertEquals("A full live replay registry fails closed",
                Admission.REJECTED, session.finish(gate, attestedResult(blocked)))
            var current = readChecksummedProperties(replayFile)
            assertEquals("No live replay marker may be evicted at capacity",
                4096, current.stringPropertyNames().count { it.startsWith("r.") })

            // Expiry is the sole cleanup authority. Once every barrier expires, a
            // distinct operation is accepted and receives its own durable marker.
            now = 20_000L
            val fresh = requireNotNull(session.begin(gate, pin, binding))
            assertEquals(Admission.STORED, session.finish(gate, attestedResult(fresh)))
            current = readChecksummedProperties(replayFile)
            assertEquals(1, current.stringPropertyNames().count { it.startsWith("r.") })
            assertTrue(memory.hasReplayTombstone(fresh.id))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun incompleteQuarantineSentinelBlocksReadsAndStillAllowsPayloadErasure() {
        val root = Files.createTempDirectory("asu-e1-pending-quarantine").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val memory = AdaptiveMemory(root, profile, emptyList())
            memory.consent(true)
            val payload = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            assertTrue(payload.exists())

            // Crash after sentinel creation/write but before final atomic rename.
            val pendingSentinel = root.resolve(".asu-replay-quarantine.tmp")
            pendingSentinel.writeText("partially-written", Charsets.UTF_8)
            assertTrue(runCatching { memory.inspect() }.exceptionOrNull() is java.io.IOException)

            memory.erase()
            assertFalse("Erasure still removes private payload when quarantine is pending", payload.exists())
            assertTrue("The incomplete sentinel itself remains a durable deny-all barrier",
                pendingSentinel.exists())
            assertTrue(runCatching { memory.session() }.exceptionOrNull() is java.io.IOException)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun corruptPayloadErasePreservesIndependentReplayLedgerAndAllowsFreshOperation() {
        val root = Files.createTempDirectory("asu-e1-corrupt-payload").toFile()
        try {
            val profile = Profile(UUID.randomUUID(), UUID.randomUUID())
            val owner = Owner(profile, UUID.randomUUID())
            val provider = ProviderKey("com.example.player", 1L, UUID.randomUUID())
            val scope = AccessScope(owner, provider, Need.MUSIC, 7L, true)
            val gate = ScopeGate {}.apply { bind(scope) }
            val binding = Binding(
                owner, Route.ACC, provider.install, provider.version, scope.permission,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                provider.name
            )
            val memory = AdaptiveMemory(root, profile, emptyList(), now = { 10_000L })
            memory.consent(true)
            val session = memory.session()
            val consumed = requireNotNull(session.begin(gate, requireNotNull(gate.pin()), binding))
            assertEquals(Admission.STORED, session.finish(gate, attestedResult(consumed)))

            val stateFile = root.resolve("asu-v2-${profile.account}-${profile.profile}")
            val replayFile = root.resolve(".asu-replay-registry")
            assertTrue(stateFile.exists())
            assertTrue(replayFile.exists())

            // Damage only erasable payload. Independent replay ledger remains verifiable.
            stateFile.writeBytes("truncated".toByteArray(Charsets.UTF_8))
            memory.erase()

            assertFalse("Private payload must be deletable when its format is corrupt", stateFile.exists())
            assertTrue("Replay ledger must remain independently durable", replayFile.exists())
            assertFalse("Healthy replay metadata must not be quarantined by payload corruption",
                root.resolve(".asu-replay-quarantine").exists())
            assertTrue("Consumed operation remains a replay barrier after erase",
                memory.hasReplayTombstone(consumed.id))

            memory.consent(true)
            val renewed = memory.session()
            val fresh = requireNotNull(renewed.begin(gate, requireNotNull(gate.pin()), binding))
            assertEquals("A new operation remains available after payload erase",
                Admission.STORED, renewed.finish(gate, attestedResult(fresh)))
            assertTrue(memory.hasReplayTombstone(fresh.id))
        } finally {
            root.deleteRecursively()
        }
    }

}
