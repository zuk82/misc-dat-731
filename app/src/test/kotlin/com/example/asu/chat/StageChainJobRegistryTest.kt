package com.example.asu.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StageChainJobRegistryTest {
    @Test
    fun stopRequestedDuringInitialStageSurvivesFollowUpLaunch() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val observedStop = CompletableDeferred<Boolean>()

        try {
            assertTrue(registry.register("logical-chain"))
            assertTrue(registry.isActive("logical-chain"))
            assertTrue(registry.requestStop("logical-chain"))

            assertTrue(registry.launch(scope, "logical-chain") {
                observedStop.complete(registry.isStopRequested("logical-chain"))
            })
            assertTrue(observedStop.await())
            withTimeout(2_000L) {
                while (registry.isActive("logical-chain")) delay(10L)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun stopRequestRacingInitialRegistrationCreatesReservationWithoutLosingSignal() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val observedStop = CompletableDeferred<Boolean>()

        try {
            // A new user message can arrive after the goal is published but just before register().
            assertTrue(registry.requestStop("racing-chain"))
            assertFalse(registry.register("racing-chain"))
            assertTrue(registry.launch(scope, "racing-chain") {
                observedStop.complete(registry.isStopRequested("racing-chain"))
            })
            assertTrue(observedStop.await())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unregisterRemovesAnUnusedInitialStageReservation() {
        val registry = StageChainJobRegistry()
        assertTrue(registry.register("unused-chain"))
        assertTrue(registry.isActive("unused-chain"))
        assertTrue(registry.unregister("unused-chain"))
        assertFalse(registry.isActive("unused-chain"))
    }

    @Test
    fun requestStopIfActiveDoesNotCreateAStaleReservation() {
        val registry = StageChainJobRegistry()

        assertFalse(registry.requestStopIfActive("not-registered"))
        assertFalse(registry.isActive("not-registered"))
        assertFalse(registry.isStopRequested("not-registered"))
    }

    @Test
    fun requestStopIfActivePreservesSignalForAnExistingInitialReservation() {
        val registry = StageChainJobRegistry()
        assertTrue(registry.register("pending-plan"))

        assertTrue(registry.requestStopIfActive("pending-plan"))
        assertTrue(registry.isStopRequested("pending-plan"))
        assertTrue(registry.isActive("pending-plan"))
    }

    @Test
    fun duplicateLaunchForSameTaskDoesNotRunTwice() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var duplicateRan = false

        try {
            assertTrue(registry.launch(scope, "task-1") {
                started.complete(Unit)
                release.await()
            })
            started.await()

            assertFalse(registry.launch(scope, "task-1") {
                duplicateRan = true
            })

            release.complete(Unit)
            withTimeout(2_000L) {
                while (registry.isActive("task-1")) delay(10L)
            }
            assertFalse(duplicateRan)
        } finally {
            release.complete(Unit)
            scope.cancel()
        }
    }

    @Test
    fun differentTasksCanRunIndependently() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val release = CompletableDeferred<Unit>()

        try {
            assertTrue(registry.launch(scope, "task-a") { release.await() })
            assertTrue(registry.launch(scope, "task-b") { release.await() })
            withTimeout(2_000L) {
                while (!registry.isActive("task-a") || !registry.isActive("task-b")) delay(10L)
            }
            assertTrue(registry.isActive("task-a"))
            assertTrue(registry.isActive("task-b"))
        } finally {
            release.complete(Unit)
            scope.cancel()
        }
    }
    @Test
    fun stopRequestIsCooperativeAndDoesNotCancelTheRunningJob() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val entered = CompletableDeferred<Unit>()
        val observedStop = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        try {
            assertTrue(registry.launch(scope, "logical-chain") {
                entered.complete(Unit)
                withTimeout(2_000L) {
                    while (!registry.isStopRequested("logical-chain")) delay(5L)
                }
                observedStop.complete(Unit)
                release.await()
            })
            entered.await()

            assertTrue(registry.requestStop("logical-chain"))
            observedStop.await()
            assertTrue(registry.isActive("logical-chain"))
            assertFalse(registry.requestStop("logical-chain"))

            release.complete(Unit)
            withTimeout(2_000L) {
                while (registry.isActive("logical-chain")) delay(10L)
            }
        } finally {
            release.complete(Unit)
            scope.cancel()
        }
    }

    @Test
    fun completedTaskChainCanBeLaunchedAgain() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val registry = StageChainJobRegistry()
        val firstFinished = CompletableDeferred<Unit>()
        val secondFinished = CompletableDeferred<Unit>()

        try {
            assertTrue(registry.launch(scope, "task-retry") {
                firstFinished.complete(Unit)
            })
            firstFinished.await()
            withTimeout(2_000L) {
                while (registry.isActive("task-retry")) delay(10L)
            }

            assertTrue(registry.launch(scope, "task-retry") {
                secondFinished.complete(Unit)
            })
            secondFinished.await()
        } finally {
            scope.cancel()
        }
    }

}
