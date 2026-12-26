package com.example.asu.policy

import android.content.Context
import com.example.asu.core.ActionStatus
import com.example.asu.core.AsuMode
import com.example.asu.executor.ActionExecutor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Contract A11.2 / R35a: an unknown package starts at SOFT_PERMISSION and must not
 * be dispatched before a grant or approval exists. These tests exercise the real
 * `verifyPolicy` gate that every action executor calls before dispatch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UnknownPackageAuthorizationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private lateinit var executor: ActionExecutor

    private val unknown = "com.acme.unknown"

    @Before
    fun setUp() {
        context.getSharedPreferences("asu_approval", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("asu_package_rules", Context.MODE_PRIVATE).edit().clear().commit()
        TaskGrantStore.clearAllForTest()
        executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON }
        )
    }

    @After
    fun tearDown() {
        TaskGrantStore.clearAllForTest()
    }

    @Test
    fun unknownPackageRequiresGrantBeforeDispatch() {
        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjut",
            packageName = unknown,
            context = context,
            taskId = "task-unknown",
            stepId = "s1"
        )
        assertNotNull("Paket tidak dikenal tidak boleh dispatch tanpa grant", result)
        assertEquals(ActionStatus.NEED_APPROVAL, result?.status)
    }

    @Test
    fun unknownPackageNamedByUserIsAllowedForThatTaskOnly() {
        TaskGrantStore.grant(context, "task-granted", listOf(unknown))

        val allowed = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjut",
            packageName = unknown,
            context = context,
            taskId = "task-granted",
            stepId = "s1"
        )
        assertNull("Grant tugas untuk paket yang disebut pengguna harus mengizinkan", allowed)

        val otherTask = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjut",
            packageName = unknown,
            context = context,
            taskId = "task-other",
            stepId = "s1"
        )
        assertNotNull("Grant tidak boleh bocor ke task lain", otherTask)
    }

    @Test
    fun knownTermuxCapabilityRemainsAllowed() {
        val result = executor.verifyPolicy(
            action = "runTermux",
            target = "ls",
            packageName = "com.termux",
            context = context,
            taskId = "task-termux",
            stepId = "s1"
        )
        assertNull("Termux adalah kapabilitas lokal dikenal dan tetap ALLOW", result)
    }

    @Test
    fun knownSoftBlockPackageStillRequiresApproval() {
        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjut",
            packageName = "com.whatsapp",
            context = context,
            taskId = "task-wa",
            stepId = "s1"
        )
        assertNotNull(result)
        assertEquals(ActionStatus.NEED_APPROVAL, result?.status)
    }
}
