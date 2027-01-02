package asu.sim

import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class SessionIntegrityTest {
    private val dir = Files.createTempDirectory("ucb-session")
    private val id = UUID.randomUUID()
    private val target = Target(Task.OPEN_WEB, "https")
    private val state = dir.resolve("$id.state")
    private val head = dir.resolve("$id.head")
    private val normal = Conditions(1, true, 4)
    private val offer = Offer(Component("test.web","Browser"), target.task, target.format, Boundary.NETWORK)
    private fun inventory(t: Target) = Inventory(t, 34, true, listOf(offer))
    private fun create() = DurableSession.create(dir, id, listOf(Step("web", target)))
    private fun open() = DurableSession.open(dir, id, mapOf(target.revision to target))

    @After fun cleanup() { dir.toFile().deleteRecursively() }

    private inline fun <reified T: Throwable> exact(noinline block: () -> Unit) {
        val error = assertThrows(T::class.java) { block() }
        assertEquals(T::class.java, error.javaClass)
    }

    private fun denied(c: Conditions) {
        create().use { s ->
            val d = s.tick(normal, ::inventory).decision
            val w = requireNotNull(d.work)
            assertTrue(s.approve(w))
            assertNull(s.prepare(w,c) { error("Blocked before lookup") })
            assertNull(s.approveAndPrepare(d,c) { error("Blocked before lookup") })
            assertNull(s.prepare(w) { error("Cannot ignore latest denial") })
            assertEquals(0, s.attempts("web"))
            assertNotNull(s.prepare(w,normal.copy(now=3),::inventory))
            assertEquals(1, s.attempts("web"))
        }
    }
    @Test fun manualOffline() = denied(Conditions(2,false,4))
    @Test fun manualOverBudget() = denied(Conditions(2,true,3))
    @Test fun networkNeedsConditions() {
        create().use { s ->
            val w = requireNotNull(s.plan("web", ::inventory))
            assertTrue(s.approve(w))
            assertNull(s.prepare(w, ::inventory))
            assertNotNull(s.prepare(w, normal, ::inventory))
        }
    }
    @Test fun cancellationPreservesUnresolvedAttempt() {
        val p = create().use { s ->
            val d = s.tick(normal, ::inventory).decision
            val issued = requireNotNull(s.approveAndPrepare(d, normal, ::inventory))
            s.cancel()
            assertEquals(issued, s.pending("web"))
            issued
        }
        open().use { s ->
            s.resume()
            assertFalse(s.observe(p, Outcome.PAGE_VISIBLE))
            assertFalse(s.confirmedNotSent(p))
            assertEquals(p, s.pending("web"))
            assertEquals(Action.CANCELLED, s.tick(normal) { error("cancelled") }.decision.action)
            assertEquals(1, s.attempts("web"))
            assertFalse(s.complete())
        }
    }
    @Test fun oldStateCannotEraseCancellation() {
        val prior = create().use { Files.readAllBytes(state) }
        open().use { it.cancel() }
        val current = Files.readAllBytes(state)
        Files.write(state, prior)
        exact<IllegalStateException> { open().close() }
        assertArrayEquals(prior, Files.readAllBytes(state))
        Files.write(state, current)
        open().use { assertEquals(Progress.CANCELLED, it.progress("web")) }
    }
    @Test fun changedWhileOpen() {
        create().use { s ->
            val old = Files.readAllBytes(state)
            s.pause()
            Files.write(state,old)
            exact<IllegalStateException> { s.resume() }
            exact<IllegalStateException> { s.ready() }
        }
    }
    @Test fun missingHeadIsNotLegacy() {
        create().close()
        Files.delete(head)
        exact<NoSuchFileException> { open().close() }
    }
    @Test fun corruptHeadRejected() {
        create().close()
        Files.write(head,ByteArray(32))
        exact<IllegalStateException> { open().close() }
    }
    @Test fun writerAndSessionGuards() {
        exact<NoSuchFileException> { open().close() }
        create().use { exact<OverlappingFileLockException> { open().close() } }
        exact<IllegalStateException> { create().close() }
        exact<IllegalArgumentException> { DurableSession.open(dir,id,emptyMap()).close() }
        exact<IllegalArgumentException> {
            DurableSession.open(dir,id,mapOf(target.revision to Target(Task.OPEN_WEB,"https"))).close()
        }
        exact<IllegalArgumentException> {
            DurableSession.open(dir,id,mapOf(target.revision to Target(Task.SEARCH_WEB,"query",revision=target.revision))).close()
        }
    }
    @Test fun strictInputGuards() {
        exact<IllegalArgumentException> { IntentIndex(extra=mapOf("new" to setOf("jangan"))) }
        exact<IllegalArgumentException> { IntentIndex(extra=mapOf("new" to setOf("invoice"))) }
        exact<IllegalArgumentException> { Target(Task.OPEN_WEB,"file") }
    }

    @Test fun restoringStateAndHeadStillRequiresOwnerAgreement() {
        create().close()
        val oldState = Files.readAllBytes(state)
        val oldHead = Files.readAllBytes(head)
        open().use { it.cancel() }
        Files.write(state, oldState)
        Files.write(head, oldHead)
        exact<IllegalStateException> { open().close() }
    }
    @Test fun legacyCorruptionAndSessionMixing() {
        create().close()
        val bytes = Files.readAllBytes(state)
        val other = UUID.randomUUID()
        Files.copy(state, dir.resolve("$other.state"))
        exact<IllegalArgumentException> { DurableSession.open(dir,other,mapOf(target.revision to target)).close() }
        Files.write(state, bytes.copyOf(20))
        exact<IllegalArgumentException> { open().close() }
        bytes[42] = (bytes[42].toInt() xor 1).toByte()
        Files.write(state, bytes)
        exact<IllegalStateException> { open().close() }
        assertArrayEquals(bytes,Files.readAllBytes(state))
    }
    @Test fun storageLossBeforeRelease() {
        val missing = dir.resolveSibling(dir.fileName.toString()+"-moved")
        create().use { s ->
            val d = s.tick(normal, ::inventory).decision
            Files.move(dir, missing)
            try {
                exact<NoSuchFileException> { s.approveAndPrepare(d,normal,::inventory) }
                exact<IllegalStateException> { s.ready() }
            } finally { Files.move(missing, dir) }
        }
        open().use { assertEquals(0,it.attempts("web")) }
    }
    @Test fun lostProofCannotErasePending() {
        val missing = dir.resolveSibling(dir.fileName.toString()+"-moved")
        val issued = create().use { s ->
            val d = s.tick(normal, ::inventory).decision
            val p = requireNotNull(s.approveAndPrepare(d,normal,::inventory))
            Files.move(dir, missing)
            try {
                exact<NoSuchFileException> { s.observe(p, Outcome.PAGE_VISIBLE) }
            } finally { Files.move(missing, dir) }
            p
        }
        open().use { assertEquals(issued,it.pending("web")) }
    }
    @Test fun rejectionOracleRejectsWrongExceptionAndNormalReturn() {
        assertThrows(AssertionError::class.java) { exact<IllegalArgumentException> { error("wrong error") } }
        assertThrows(AssertionError::class.java) { exact<IllegalArgumentException> { Unit } }
    }
}
