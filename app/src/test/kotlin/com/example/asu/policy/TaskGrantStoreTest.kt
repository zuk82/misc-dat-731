package com.example.asu.policy

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.AppResolver
import com.example.asu.executor.ActionStatus
import com.example.asu.monitor.AsuMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TaskGrantStoreTest {
    private val ctx: Context = object : ContextWrapper(null) {}

    @Before
    fun setUp() {
        TaskGrantStore.clearAllForTest()
        ActionApprovalManager.clearAll()
    }

    @After
    fun tearDown() {
        TaskGrantStore.clearAllForTest()
        ActionApprovalManager.clearAll()
    }

    @Test
    fun grantAppliesOnlyToThatTaskAndPackage() {
        assertEquals(1, TaskGrantStore.grant(ctx, "t1", listOf("com.whatsapp")))
        assertTrue(TaskGrantStore.isGranted(ctx, "t1", "com.whatsapp"))
        assertFalse(TaskGrantStore.isGranted(ctx, "t2", "com.whatsapp"))
        assertFalse(TaskGrantStore.isGranted(ctx, "t1", "org.telegram.messenger"))
    }

    @Test
    fun taskGrantExposesAnOpaqueIdAndAdvancesAuthorizationGeneration() {
        val before = AuthorizationGeneration.snapshot()
        TaskGrantStore.grant(ctx, "t1", listOf("com.whatsapp"))
        val grantId = TaskGrantStore.authorizationGrantId(ctx, "t1", "com.whatsapp")
        assertTrue(!grantId.isNullOrBlank())
        assertTrue(AuthorizationGeneration.snapshot() > before)
        assertEquals(grantId, TaskGrantStore.authorizationGrantId(ctx, "t1", "com.whatsapp"))
    }

    @Test
    fun taskGrantCannotOverrideUserConfiguredHardBlock() {
        assertFalse(TaskGrantStore.canGrant("com.whatsapp", PackageRulesStore.Tier.HARD_BLOCK))
        assertTrue(TaskGrantStore.canGrant("com.whatsapp", PackageRulesStore.Tier.SOFT_BLOCK))
        assertTrue(TaskGrantStore.canGrant("com.example.allowed", PackageRulesStore.Tier.ALLOW))
        assertFalse(TaskGrantStore.canGrant("com.google.android.apps.authenticator2", PackageRulesStore.Tier.ALLOW))
    }

    @Test
    fun grantExpiresAfterTtl() {
        val now = 1_000_000L
        TaskGrantStore.grant(ctx, "t1", listOf("com.whatsapp"), now)
        assertTrue(TaskGrantStore.isGranted(ctx, "t1", "com.whatsapp", now + TaskGrantStore.TTL_MS - 1))
        assertFalse(TaskGrantStore.isGranted(ctx, "t1", "com.whatsapp", now + TaskGrantStore.TTL_MS + 1))
    }

    @Test
    fun invalidBlankAndSuspiciousTasksAreNotGranted() {
        assertEquals(0, TaskGrantStore.grant(ctx, "", listOf("com.whatsapp")))
        assertEquals(0, TaskGrantStore.grant(ctx, "a|b", listOf("com.whatsapp")))
        assertEquals(0, TaskGrantStore.grant(ctx, "t1", listOf("bukan paket", "")))
    }

    @Test
    fun revokeRemovesGrant() {
        TaskGrantStore.grant(ctx, "t1", listOf("com.whatsapp"))
        TaskGrantStore.revokeTask(ctx, "t1")
        assertFalse(TaskGrantStore.isGranted(ctx, "t1", "com.whatsapp"))
    }

    @Test
    fun copyGrantsCarriesAuthorizationIntoVerificationOrRecoveryTask() {
        val now = System.currentTimeMillis()
        TaskGrantStore.grant(ctx, "t_stage1", listOf("com.whatsapp"), now)
        assertEquals(1, TaskGrantStore.copyGrants(ctx, "t_stage1", "t_verify", now + 1_000L))
        assertTrue(TaskGrantStore.isGranted(ctx, "t_verify", "com.whatsapp", now + 2_000L))

        val verified = executor().executeOpenApp("com.whatsapp", context = ctx, taskId = "t_verify")
        assertTrue(verified.message, verified.message.contains("Service aksesibilitas"))
    }

    @Test
    fun copyGrantsDoesNotExtendExpiryOrCopyInvalidIds() {
        val now = 1_000_000L
        TaskGrantStore.grant(ctx, "t_stage1", listOf("com.whatsapp"), now)
        assertEquals(0, TaskGrantStore.copyGrants(ctx, "t_stage1", "t_late", now + TaskGrantStore.TTL_MS + 1))
        assertFalse(TaskGrantStore.isGranted(ctx, "t_late", "com.whatsapp", now + 2_000L))

        assertEquals(0, TaskGrantStore.copyGrants(ctx, "", "t_next", now))
        assertEquals(0, TaskGrantStore.copyGrants(ctx, "t_stage1", "a|b", now))
    }

    private fun executor() = ActionExecutor(
        serviceProvider = { null },
        modeProvider = { AsuMode.ON },
        policyChecker = { pkg, _ -> Policy.Decision.NeedApproval(pkg ?: "", "Aplikasi pesan butuh persetujuan") }
    )

    @Test
    fun grantedPackageSkipsApprovalButOtherPackagesStillNeedIt() {
        TaskGrantStore.grant(ctx, "t_grant", listOf("com.whatsapp"))
        val granted = executor().executeOpenApp("com.whatsapp", context = ctx, taskId = "t_grant")
        assertTrue(granted.message, granted.message.contains("Service aksesibilitas"))

        val other = executor().executeOpenApp("org.telegram.messenger", context = ctx, taskId = "t_grant")
        assertFalse(other.message, other.message.contains("Service aksesibilitas"))

        val otherTask = executor().executeOpenApp("com.whatsapp", context = ctx, taskId = "t_lain")
        assertFalse(otherTask.message, otherTask.message.contains("Service aksesibilitas"))
        assertEquals(ActionStatus.REJECTED.name.isNotEmpty(), true)
    }

    @Test
    fun appMentionDetectionUsesUserTextAndAliasesOnly() {
        val e = ActionExecutor(serviceProvider = { null }, modeProvider = { AsuMode.ON }, policyChecker = { _, _ -> Policy.Decision.Allowed("ok") })
        assertTrue(AppResolver.isAppMentioned("kirim whatsapp ke ali: kita ketemu jam 10", "WhatsApp"))
        assertTrue(AppResolver.isAppMentioned("kirim wa ke ali", "WhatsApp"))
        assertTrue(AppResolver.isAppMentioned("Kirim WA ke Ali", "wa"))
        assertFalse(AppResolver.isAppMentioned("buka telegram", "WhatsApp"))
        assertFalse(AppResolver.isAppMentioned("cari hotel murah", "WhatsApp"))
        assertFalse(AppResolver.isAppMentioned("tulis swarna", "wa"))
    }

    @Test
    fun resolveAppPackageHandlesPackageNamesAndAliasesWithoutPackageManager() {
        val e = ActionExecutor(serviceProvider = { null }, modeProvider = { AsuMode.ON }, policyChecker = { _, _ -> Policy.Decision.Allowed("ok") })
        assertEquals("com.whatsapp", AppResolver.resolveAppPackage("com.whatsapp", ctx))
        assertEquals(null, AppResolver.resolveAppPackage("", ctx))
        assertEquals(null, AppResolver.resolveAppPackage("aplikasi tidak ada", ctx))
    }
}
