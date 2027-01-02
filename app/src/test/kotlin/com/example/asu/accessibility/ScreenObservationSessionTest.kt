package com.example.asu.accessibility

import org.junit.Test
import org.junit.After
import kotlinx.coroutines.runBlocking

class ScreenObservationSessionTest {
    private val store = ScreenObservationStore
    @After fun reset() = store.clearForTest()

    @Test fun oldRequestCannotReadReplacement() = runBlocking {
        val old = store.requestObservation(100)
        check(store.event(99, 101, 1, 1, "alpha") == null)
        check(store.event(101, 101, 1, 1, "alpha") != null)
        check(store.event(101, 102, 1, 1, "alpha") == null)
        val next = store.requestObservation(103)
        check(store.publish("beta", listOf("new"), 104) != null)
        check(store.latestAfter(old, 105) == null)
        check(store.awaitNewerThan(old, 5) == null)
        check(store.latestAfter(next, 105)?.packageName == "beta")
        store.invalidate()
        check(store.latestAfter(next, 106) == null)
    }
}
