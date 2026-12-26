package asu.sim

import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AuthorizationIntegrityTest {
    private val dir = Files.createTempDirectory("authorization-")
    private val id = UUID.randomUUID()
    private val web = Target(Task.OPEN_WEB, "https")
    private val audio = Target(Task.PLAY_AUDIO, "audio/mpeg")
    private val app = Component("fixture.app", "Show")
    private val yes = Conditions(1, true, 10)
    private val no = Conditions(3, false, 0)
    private val steps = listOf(Step("web", web), Step("audio", audio))
    private fun offer(t: Target) = Offer(app, t.task, t.format,
        if (t === web) Boundary.NETWORK else Boundary.LOCAL)
    private fun env(t: Target) = Inventory(t, 34, true, listOf(offer(t)))
    private fun forbidden(t: Target): Inventory = error("Unexpected lookup ${t.task}")
    private fun create() = DurableSession.create(dir, id, steps)
    private fun reopen() = DurableSession.open(dir, id, steps.associate { it.target.revision to it.target })
    @After fun cleanup() { dir.toFile().deleteRecursively() }

    @Test fun staleWorkCannotRefreshConditions() {
        create().use { s ->
            val old = s.plan("web", ::env)!!
            val current = s.plan("web", ::env)!!
            assertTrue(s.approve(current))
            assertNull(s.prepare(current, no, ::forbidden))
            assertNull(s.prepare(old, yes.copy(now=100), ::forbidden))
            assertNull(s.prepare(current, ::forbidden))
            assertNull(s.prepare(current, yes, ::forbidden))
            assertEquals(0, s.attempts("web"))
            s.pause()
            assertEquals(Action.PAUSED,s.tick(no.copy(now=4),::forbidden).decision.action)
            s.resume()
            val renewed = s.plan("web",::env)!!
            assertTrue(s.approve(renewed))
            assertNull(s.prepare(renewed,::forbidden))
            assertNotNull(s.prepare(renewed, yes.copy(now=5), ::env))
        }
    }

    @Test fun oldDecisionAcrossRestartAndBudgetRecovery() {
        val d = DurableSession.create(dir, id, steps.take(1)).use { s ->
            val initial = s.tick(yes, ::env).decision
            val latest = s.tick(yes.copy(now=2), ::env).decision
            assertNull(s.approveAndPrepare(latest, no, ::forbidden))
            initial
        }
        reopen().use { s ->
            val w = s.plan("web", ::env)!!
            assertTrue(s.approve(w))
            assertNull(s.approveAndPrepare(d, yes.copy(now=4), ::forbidden))
            assertNull(s.prepare(w, ::forbidden))
            assertNull(s.prepare(w, yes, ::forbidden))
            assertEquals(Action.REPLAN, s.tick(yes, ::forbidden).decision.action)
            assertEquals(0, s.attempts("web"))
            assertNotNull(s.prepare(w, yes.copy(now=5), ::env))
        }
    }

    @Test fun foreignAndUnapprovedWorkCannotPoisonAnotherStep() {
        create().use { s ->
            val local = s.plan("audio", ::env)!!
            val request = s.plan("web", ::env)!!
            assertTrue(s.approve(request))
            assertNull(s.prepare(request, no, ::forbidden))
            val foreign = Workflow(steps).plan("audio", ::env)!!
            assertNull(s.prepare(foreign, yes.copy(now=4), ::forbidden))
            assertNull(s.prepare(local, ::forbidden))
            val unapproved = s.plan("web", ::env)!!
            assertNull(s.prepare(unapproved, yes.copy(now=5), ::forbidden))
            assertNull(s.prepare(local, ::forbidden))
            assertNotNull(s.prepare(local, Conditions(4, false, 1), ::env))
            s.pause()
            assertEquals(Action.PAUSED,s.tick(no.copy(now=6),::forbidden).decision.action)
            s.resume()
            val next = s.plan("web",::env)!!
            assertTrue(s.approve(next))
            assertNull(s.prepare(next,yes.copy(now=5),::forbidden))
            assertNotNull(s.prepare(next,yes.copy(now=7),::env))
        }
    }

    @Test fun consumedInnerRouteCannotUpdatePolicy() {
        create().use { s ->
            val retired = s.plan("audio", ::env)!!
            assertNull(s.prepare(retired, yes) { Inventory(it,34,false,emptyList()) })
            val w = s.plan("web", ::env)!!
            assertTrue(s.approve(w))
            assertNull(s.prepare(w, no, ::forbidden))
            assertNull(s.prepare(retired, yes.copy(now=8), ::forbidden))
            assertNull(s.prepare(w, ::forbidden))
            assertNotNull(s.prepare(w, yes.copy(now=4), ::env))
        }
    }

    @Test fun restartForgetsOnlineButRetainsBudgetFloor() {
        create().use { s ->
            assertNull(s.prepare(s.plan("audio", ::env)!!, no, ::forbidden))
        }
        reopen().use { s ->
            val local = s.plan("audio", ::env)!!
            assertNull(s.prepare(local, ::forbidden))
            assertNotNull(s.prepare(local, yes.copy(now=4), ::env))
        }
        reopen().use { s ->
            val work = s.plan("web", ::env)!!
            assertTrue(s.approve(work))
            assertNull(s.prepare(work, ::forbidden))
            assertNull(s.prepare(work, Conditions(now=5, budget=10), ::forbidden))
            assertNull(s.prepare(work, yes.copy(now=5), ::forbidden))
            assertNotNull(s.prepare(work, yes.copy(now=6), ::env))
        }
    }

    @Test fun staticLocalOperationNeedsNoNetworkOrPrompt() {
        create().use { s ->
            val w = s.plan("audio", ::env)!!
            assertEquals(Gate.READY, w.route.gate)
            assertNotNull(s.prepare(w, ::env))
        }
        // A first offline poll still bounds more expensive non-network work.
        DurableSession.create(dir,UUID.randomUUID(),steps.takeLast(1)).use { s ->
            s.pause()
            assertEquals(Action.PAUSED,s.tick(Conditions(2,false,1),::forbidden).decision.action)
            s.resume()
            fun external(t: Target) = Inventory(t,34,true,listOf(offer(t).copy(boundary=Boundary.OTHER_APP)))
            val w = s.plan("audio",::external)!!
            assertNull(s.prepare(w,::forbidden))
            assertNotNull(s.prepare(w,Conditions(3,false,2),::external))
        }
    }

    @Test fun diamondValidatesSharedInputOncePerPass() {
        val targets = List(4) { Target(Task.PLAY_AUDIO, "audio/mpeg") }
        val graph = listOf(Step("root",targets[0]), Step("a",targets[1],setOf("root")),
            Step("b",targets[2],setOf("root")), Step("join",targets[3],setOf("a","b")))
        var reads = 0
        var valid = true
        var omit = false
        fun current(t: Target) = if (t === targets[0] && !omit)
            Inventory(t,34,true,listOf(offer(t))) { reads++; valid } else env(t)
        DurableSession.create(dir,id,graph).use { s ->
            for (step in graph.take(3)) {
                val p = s.prepare(s.plan(step.key,::current)!!,::current)!!
                assertTrue(s.observe(p, Outcome.AUDIO_PLAYING))
            }
            assertEquals(5, reads)
            val w = s.plan("join",::current)!!
            assertEquals(6, reads)
            omit = true
            assertNull(s.prepare(w,::current))
            assertEquals(6, reads)
        }
        DurableSession.open(dir,id,targets.associateBy { it.revision }).use { s ->
            assertEquals(Gate.PERMISSION, s.plan("join",::current)!!.route.gate)
            omit = false
            valid = false
            assertEquals(Gate.PERMISSION, s.plan("join",::current)!!.route.gate)
            valid = true
            assertNotNull(s.tick(yes,::current).issued)
            assertEquals(9, reads)
            assertEquals(1, s.attempts("join"))
        }
    }

    @Test fun lostCallbackCannotReturnViaChoiceOrGraphEdit() {
        val a = offer(audio).copy(boundary=Boundary.OTHER_APP)
        val b = a.copy(id=Component("fixture.other","Show"))
        val rows = listOf(a,b)
        val dynamic = Inventory(audio,34,true,rows) { true }
        val plain = Inventory(audio,34,true,rows)
        create().use { s ->
            val pick = s.plan("audio") { dynamic }!!
            assertEquals(Gate.CHOOSE,pick.route.gate)
            assertEquals(Gate.PERMISSION,s.choose(pick,b.id) { plain }!!.route.gate)
            assertTrue(s.revise(steps.take(1)))
            assertTrue(s.revise(steps))
        }
        reopen().use { s ->
            assertEquals(Gate.PERMISSION, s.plan("audio") { plain }!!.route.gate)
            val pick = s.plan("audio") { dynamic }!!
            val selected = s.choose(pick,b.id) { dynamic }!!
            assertEquals(b.id,s.prepare(selected) { dynamic }!!.component)
        }
    }

    @Test fun callbackMustExistWhenDeclared() {
        val registry = Registry(audio)
        val missing = Inventory(audio,34,true,listOf(offer(audio)),Validation.GRANT,null)
        assertEquals(Gate.PERMISSION,registry.plan(missing).gate)
        assertEquals(Gate.PERMISSION,registry.plan(env(audio)).gate)
        var calls = 0
        val restored = Inventory(audio,34,true,listOf(offer(audio))) { calls++; true }
        assertNotNull(registry.simulate(registry.plan(restored),restored))
        assertEquals(1,calls)
    }

    @Test fun completionWinsAgainstLateCancellation() {
        DurableSession.create(dir,id,steps.takeLast(1)).use { s ->
            val p = s.tick(yes,::env).issued!!
            assertTrue(s.observe(p,Outcome.AUDIO_PLAYING))
            repeat(3) { s.cancel() }
            assertTrue(s.complete())
        }
        reopen().use { s ->
            s.cancel()
            assertEquals(Action.COMPLETE,s.tick(yes,::forbidden).decision.action)
            assertTrue(s.complete())
            assertNull(s.pending("audio"))
        }
    }

    @Test fun partialCompletionKeepsUncertainSibling() {
        val event = create().use { s ->
            val p = s.tick(yes,::env).issued!!
            val q = s.approveAndPrepare(s.tick(yes,::env).decision,yes,::env)!!
            assertTrue(s.observe(p,Outcome.AUDIO_PLAYING))
            s.cancel()
            q
        }
        reopen().use { s ->
            s.cancel()
            assertEquals(Progress.VERIFIED,s.progress("audio"))
            assertEquals(Progress.CANCELLED,s.progress("web"))
            assertFalse(s.observe(event, Outcome.PAGE_VISIBLE))
            assertFalse(s.confirmedNotSent(event))
            assertEquals(event,s.pending("web"))
            assertNull(s.tick(yes,::forbidden).issued)
        }
    }

    @Test fun witnessLossCannotReclassifyModernDataAsLegacy() {
        create().close()
        Files.delete(dir.resolve("$id.lock"))
        Files.delete(dir.resolve("$id.head"))
        val e = assertThrows(IllegalStateException::class.java) { reopen().close() }
        assertEquals("Missing session witnesses",e.message)
        assertFalse(Files.exists(dir.resolve("$id.head")))
    }

    @Test fun detachedOwnerCannotReleaseAttempt() {
        create().use { s ->
            val work = s.plan("audio", ::env)!!
            Files.delete(dir.resolve("$id.lock"))
            val e = assertThrows(NoSuchFileException::class.java) { s.prepare(work, ::env) }
            assertEquals(NoSuchFileException::class.java, e.javaClass)
            assertThrows(IllegalStateException::class.java) { s.ready() }
        }
    }

    @Test fun replacedOwnerWithCopiedContentsCannotCommit() {
        create().use { s ->
            val path = dir.resolve("$id.lock")
            val copy = dir.resolve("saved")
            Files.move(path,copy)
            Files.copy(copy,path)
            val e = assertThrows(IllegalStateException::class.java) { s.tick(yes,::env) }
            assertEquals("Session owner replaced",e.message)
        }
        reopen().use { s -> assertEquals(0,s.attempts("audio")) }
    }
}
