package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.ActionApprovalManager
import com.example.asu.policy.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ActionExecutorApprovalTest {

    private fun createFakeContext(packageName: String = "com.example.asu"): Context {
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = packageName
        }
    }

    @Before
    fun setUp() {
        ActionApprovalManager.clearAll()
    }

    @Test
    fun testNeedApprovalTriggersRequestCreationAndReturnsNeedApproval() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.Decision.NeedApproval(pkg ?: "com.target.app", "Package butuh approval")
            }
        )

        val context = createFakeContext()
        val result = executor.executeAction("runTermux", "uname -a", context)

        assertEquals("Hasil aksi yang butuh izin harus NEED_APPROVAL", ActionStatus.NEED_APPROVAL, result.status)
        assertTrue(result.message.contains("Persetujuan diperlukan"))

        // Pastikan request persetujuan tercipta di ActionApprovalManager
        val pendingList = ActionApprovalManager.getPendingRequests()
        assertTrue("Request persetujuan baru harus ada di pending list", pendingList.isNotEmpty())
        val req = pendingList.first()
        assertEquals("runTermux", req.action)
        assertEquals("uname -a", req.target)
    }

    @Test
    fun testApprovalConsumptionAllowsExecutionProceeding() {
        var callCount = 0
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                callCount++
                Policy.Decision.NeedApproval(pkg ?: "com.termux", "Butuh izin")
            }
        )

        val context = createFakeContext()

        // 1. Eksekusi pertama -> butuh approval
        val result1 = executor.executeAction("runTermux", "uptime", context)
        assertEquals(ActionStatus.NEED_APPROVAL, result1.status)

        val pending = ActionApprovalManager.getPendingRequests().first()
        assertEquals("runTermux", pending.action)
        assertEquals("uptime", pending.target)

        // 2. Pengguna menyetujui
        val approved = ActionApprovalManager.approve(pending.requestId)
        assertTrue(approved)

        // 3. Eksekusi kedua dengan parameter yang persis sama -> approval dikonsumsi
        val result2 = executor.executeAction("runTermux", "uptime", context)
        assertNotEquals("Setelah disetujui, status tidak boleh lagi NEED_APPROVAL", ActionStatus.NEED_APPROVAL, result2.status)

        // 4. Eksekusi ketiga (ulang) -> approval sudah habis dikonsumsi (Single-Use), harus NEED_APPROVAL lagi
        val result3 = executor.executeAction("runTermux", "uptime", context)
        assertEquals("Approval single-use harus habis setelah 1x eksekusi", ActionStatus.NEED_APPROVAL, result3.status)
    }

    @Test
    fun testHardBlockCannotBeApprovedInActionExecutor() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.Decision.HardBlock(pkg ?: "com.paypal.android.p2pmobile", "Daftar HardBlock Inti")
            }
        )

        val context = createFakeContext()
        val result = executor.executeAction("runTermux", "ls", context)
        assertEquals("HardBlock harus selalu mengembalikan REJECTED", ActionStatus.REJECTED, result.status)
        assertTrue(result.message.contains("diblokir permanen"))

        // Tidak boleh membuat request persetujuan yang pending
        val pendingList = ActionApprovalManager.getPendingRequests()
        assertTrue("HardBlock tidak boleh memasukkan request ke daftar pending", pendingList.isEmpty())
    }

    @Test
    fun testParameterTamperingRejectedInActionExecutor() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.Decision.NeedApproval(pkg ?: "com.termux", "Aksi teknis butuh persetujuan")
            }
        )

        val context = createFakeContext()

        // 1. Permintaan awal dengan detail tertentu
        val result1 = executor.executeAction(
            action = "runTermux",
            target = "ssh -p 22 user@server",
            context = context,
            details = "Target: server1, Port: 22"
        )
        assertEquals(ActionStatus.NEED_APPROVAL, result1.status)

        val pending = ActionApprovalManager.getPendingRequests().first()
        // Pengguna menyetujui permintaan dengan detail asli
        ActionApprovalManager.approve(pending.requestId)

        // 2. Upaya eksekusi diam-diam dengan detail yang diubah (Target: server2)
        val tamperedResult = executor.executeAction(
            action = "runTermux",
            target = "ssh -p 22 user@server",
            context = context,
            details = "Target: server2, Port: 2222"
        )

        // Harus ditahan dan memerlukan persetujuan baru (fail-closed)
        assertEquals("Eksekusi dengan parameter yang diubah harus ditahan", ActionStatus.NEED_APPROVAL, tamperedResult.status)

        // 3. Karena parameter telah berubah pada langkah 2, persetujuan lama telah dibatalkan (invalidated).
        // Sehingga aksi ini memerlukan persetujuan baru (fail-closed).
        val secondResult = executor.executeAction(
            action = "runTermux",
            target = "ssh -p 22 user@server",
            context = context,
            details = "Target: server1, Port: 22"
        )
        assertEquals("Persetujuan lama harus hangus/dibatalkan setelah parameter berubah", ActionStatus.NEED_APPROVAL, secondResult.status)
    }

    @Test
    fun monitorRequestsApprovalForContextualHighImpactClickOnAllowedPackage() {
        val executor = ActionExecutor(
            modeProvider = { AsuMode.MONITOR },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Izin Penuh") }
        )

        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjutkan",
            packageName = "com.example.target",
            context = createFakeContext(),
            taskId = "task-monitor-1",
            stepId = "step-pay-1",
            riskContext = "Membayar pesanan sekarang"
        )

        assertEquals(ActionStatus.NEED_APPROVAL, result?.status)
        val pending = ActionApprovalManager.getPendingRequests()
        assertEquals(1, pending.size)
        assertEquals("clickText", pending.single().action)
        assertEquals("Lanjutkan", pending.single().target)
        assertEquals("task-monitor-1", pending.single().taskId)
        assertEquals("step-pay-1", pending.single().stepId)
    }

    @Test
    fun monitorDoesNotPromptForNegatedContextOnAllowedPackage() {
        val executor = ActionExecutor(
            modeProvider = { AsuMode.MONITOR },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Izin Penuh") }
        )

        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjutkan",
            packageName = "com.example.target",
            context = createFakeContext(),
            riskContext = "Jangan mengirimkan pesan kepada Alex"
        )

        assertNull(result)
        assertTrue(ActionApprovalManager.getPendingRequests().isEmpty())
    }

    @Test
    fun contextualHighImpactApprovalRemainsMonitorOnly() {
        val executor = ActionExecutor(
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Izin Penuh") }
        )

        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjutkan",
            packageName = "com.example.target",
            context = createFakeContext(),
            riskContext = "Membayar pesanan sekarang"
        )

        assertNull(result)
        assertTrue(ActionApprovalManager.getPendingRequests().isEmpty())
    }

    @Test
    fun typedContentIsNotReclassifiedAsACommitClick() {
        val executor = ActionExecutor(
            modeProvider = { AsuMode.MONITOR },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Izin Penuh") }
        )

        val result = executor.verifyPolicy(
            action = "typeText",
            target = "Kirim pesan kepada Alex",
            packageName = "com.example.target",
            context = createFakeContext(),
            riskContext = "Kirim pesan WhatsApp kepada Alex"
        )

        assertNull(result)
        assertTrue(ActionApprovalManager.getPendingRequests().isEmpty())
    }

    @Test
    fun monitorRequestsApprovalForPermissionGrantOnAllowedPackage() {
        val executor = ActionExecutor(
            modeProvider = { AsuMode.MONITOR },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Izin Penuh") }
        )

        val result = executor.verifyPolicy(
            action = "clickText",
            target = "Lanjutkan",
            packageName = "com.example.target",
            context = createFakeContext(),
            taskId = "task-permission-1",
            stepId = "step-camera-permission",
            riskContext = "Izinkan akses kamera"
        )

        assertEquals(ActionStatus.NEED_APPROVAL, result?.status)
        val pending = ActionApprovalManager.getPendingRequests()
        assertEquals(1, pending.size)
        assertEquals("task-permission-1", pending.single().taskId)
        assertEquals("step-camera-permission", pending.single().stepId)
    }

}
