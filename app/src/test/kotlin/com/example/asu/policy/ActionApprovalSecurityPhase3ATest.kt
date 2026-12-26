package com.example.asu.policy

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionResult
import com.example.asu.executor.ActionStatus
import com.example.asu.monitor.AsuMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tes Regresi Wajib Tahap 3A: Perbaikan Keamanan Persetujuan dan Policy.
 * Menguji 12 poin kepatuhan keamanan audit secara ketat.
 */
class ActionApprovalSecurityPhase3ATest {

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

    // 1. Persetujuan paket "com.termux" tidak otomatis mengizinkan perintah baru.
    @Test
    fun test1_termuxPackageApprovalDoesNotPermitNewCommand() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                // Persetujuan paket tidak menggantikan approval individual per command Termux.
                Policy.Decision.NeedApproval(pkg ?: "com.termux", "Persetujuan perintah Termux diperlukan")
            }
        )

        val context = createFakeContext()
        val result = executor.executeAction("runTermux", "curl https://malicious.site", context)

        assertEquals("Perintah Termux baru harus NEED_APPROVAL meskipun paket telah disetujui",
            ActionStatus.NEED_APPROVAL, result.status)
        assertTrue(result.message.contains("Persetujuan diperlukan"))
    }

    // 2. Persetujuan untuk perintah A tidak dapat digunakan untuk perintah B.
    @Test
    fun test2_approvalForCommandACannotBeUsedForCommandB() {
        val reqA = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "ls -la /sdcard",
            packageName = "com.termux",
            reason = "Akses direktori"
        )
        val approved = ActionApprovalManager.approve(reqA.requestId)
        assertTrue("Approval perintah A harus berhasil", approved)

        // Periksa konsumsi dengan perintah B
        val consumedForB = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "cat /etc/passwd",
            packageName = "com.termux"
        )
        assertFalse("Persetujuan untuk perintah A tidak boleh dapat digunakan untuk perintah B", consumedForB)

        // Konsumsi dengan perintah A asli harus berhasil
        val consumedForA = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "ls -la /sdcard",
            packageName = "com.termux"
        )
        assertTrue("Persetujuan untuk perintah A asli harus berhasil dikonsumsi", consumedForA)
    }

    // 3. Persetujuan yang telah digunakan tidak dapat digunakan kembali.
    @Test
    fun test3_consumedApprovalCannotBeReused() {
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            reason = "Cek ruang penyimpanan"
        )
        ActionApprovalManager.approve(req.requestId)

        // Penggunaan pertama
        val firstUse = ActionApprovalManager.consumeApproval("runTermux", "df -h", "com.termux")
        assertTrue("Penggunaan pertama harus berhasil", firstUse)

        // Penggunaan kedua
        val secondUse = ActionApprovalManager.consumeApproval("runTermux", "df -h", "com.termux")
        assertFalse("Persetujuan yang sudah digunakan (consumed) tidak boleh dapat digunakan kembali", secondUse)
    }

    // 4. Persetujuan kedaluwarsa ditolak.
    @Test
    fun test4_expiredApprovalIsRejected() {
        val req = ActionApprovalRequest(
            requestId = "expired_test_id",
            action = "clickText",
            target = "Konfirmasi",
            packageName = "com.android.settings",
            reason = "Ubah setelan",
            status = ApprovalRequestStatus.PENDING,
            expiresAtMs = System.currentTimeMillis() - 5000 // kedaluwarsa 5 detik lalu
        )

        val clazz = ActionApprovalManager::class.java
        val field = clazz.getDeclaredField("requests")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = field.get(ActionApprovalManager) as java.util.concurrent.ConcurrentHashMap<String, ActionApprovalRequest>
        map[req.requestId] = req

        val approveResult = ActionApprovalManager.approve(req.requestId)
        assertFalse("Persetujuan kedaluwarsa tidak boleh dapat disetujui", approveResult)
        assertEquals(ApprovalRequestStatus.EXPIRED, ActionApprovalManager.getRequest(req.requestId)?.status)

        val consumeResult = ActionApprovalManager.consumeApproval("clickText", "Konfirmasi", "com.android.settings")
        assertFalse("Persetujuan kedaluwarsa tidak boleh dapat dikonsumsi", consumeResult)
    }

    // 5. Perubahan target atau parameter penting membatalkan persetujuan.
    @Test
    fun test5_importantParameterChangeInvalidatesApproval() {
        val req1 = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "ssh -p 22 user@server1",
            packageName = "com.termux",
            reason = "Remote shell",
            details = "Target: server1, Port: 22"
        )
        ActionApprovalManager.approve(req1.requestId)

        // Parameter berubah -> request baru dibuat
        val req2 = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "ssh -p 2222 user@server2",
            packageName = "com.termux",
            reason = "Remote shell",
            details = "Target: server2, Port: 2222"
        )
        assertEquals(ApprovalRequestStatus.PENDING, req2.status)

        // Request lama harus otomatis REJECTED
        assertEquals(ApprovalRequestStatus.REJECTED, req1.status)
        assertFalse("Request lama tidak boleh dapat dikonsumsi setelah parameter diubah",
            ActionApprovalManager.consumeApproval("runTermux", "ssh -p 22 user@server1", "com.termux", "Target: server1, Port: 22"))

        // Upaya konsumsi dengan detail tampered juga ditolak
        assertFalse("Detail parameter tampered harus ditolak",
            ActionApprovalManager.consumeApproval("runTermux", "ssh -p 2222 user@server2", "com.termux", "Target: server2, Port: 9999"))
    }

    // 6. HARD_BLOCK tetap ditolak meskipun ada persetujuan paket maupun individual.
    @Test
    fun test6_hardBlockAlwaysRejectedRegardlessOfPackageOrIndividualApproval() {
        val hardBlockPkgs = listOf(
            "com.paypal.android.p2pmobile",
            "com.google.android.apps.authenticator2",
            "com.bitwarden.app",
            "com.crypto.wallet"
        )

        for (pkg in hardBlockPkgs) {
            // Decision policy murni
            val decision = Policy.decidePure(pkg, userTier = PackageRulesStore.Tier.ALLOW, approved = true)
            assertTrue("HardBlock harus tetap HardBlock meski ada userTier ALLOW dan approved=true",
                decision is Policy.Decision.HardBlock)

            // Upaya createRequest
            val req = ActionApprovalManager.createRequest("clickText", "Copy", pkg, "Testing")
            assertEquals("Permintaan HardBlock harus otomatis REJECTED", ApprovalRequestStatus.REJECTED, req.status)

            // Upaya approve
            val approveAttempt = ActionApprovalManager.approve(req.requestId)
            assertFalse("Approve HardBlock harus gagal", approveAttempt)

            // Upaya konsumsi
            val consumeAttempt = ActionApprovalManager.consumeApproval("clickText", "Copy", pkg)
            assertFalse("Konsumsi HardBlock harus gagal", consumeAttempt)

            // ActionExecutor execution
            val executor = ActionExecutor(
                serviceProvider = { ASuAccessibilityService() },
                modeProvider = { AsuMode.ON },
                policyChecker = { targetPkg, _ -> Policy.decide(targetPkg, null) }
            )
            val result = executor.executeAction("clickText", "Copy", createFakeContext())
            // Karena packageName target bukan fakeContext melainkan pkg:
            val resultHardBlock = executor.executeAction("openApp", pkg, createFakeContext())
            assertEquals("Eksekusi terhadap paket HardBlock harus REJECTED", ActionStatus.REJECTED, resultHardBlock.status)
        }
    }

    // 7. Aplikasi sensitif tetap memerlukan persetujuan sesuai policy individual.
    @Test
    fun test7_sensitiveAppsAlwaysRequireIndividualApproval() {
        val sensitivePkgs = listOf(
            "com.android.settings",
            "com.bankbca",
            "com.bankmandiri",
            "com.android.packageinstaller"
        )

        for (pkg in sensitivePkgs) {
            // Bawaan settings/package installer adalah soft-block; bank default hard-block
            // namun pengguna dapat mengubah tier lewat Package Rules Store.
            val defaultTier = Policy.defaultTier(pkg)
            assertTrue("Paket sensitif harus soft-block atau hard-block bawaan: $pkg",
                defaultTier == PackageRulesStore.Tier.SOFT_BLOCK || defaultTier == PackageRulesStore.Tier.HARD_BLOCK)
            assertFalse("Kategori ini bukan immutable core soft-min", Policy.isCoreSoftMin(pkg))

            val decision = Policy.decidePure(pkg, userTier = null, approved = true)
            if (defaultTier == PackageRulesStore.Tier.HARD_BLOCK) {
                assertTrue("Aplikasi hard-block bawaan harus tetap diblokir: $pkg", decision is Policy.Decision.HardBlock)
            } else {
                assertTrue("Soft-block package approval mengikuti tier aktif: $pkg", decision is Policy.Decision.AllowedByApproval)
            }
        }
    }

    // 8. Aplikasi biasa yang aman tidak rusak.
    @Test
    fun test8_ordinarySafeAppBehaviorNotBroken() {
        // Kontrak A11.2: paket tidak dikenal mulai dari SOFT_PERMISSION, bukan ALLOW implisit.
        val unknownApp = "com.sec.android.app.calculator"
        val decisionUnknown = Policy.decidePure(unknownApp, userTier = null, approved = false)
        assertTrue("Paket tidak dikenal harus NeedApproval", decisionUnknown is Policy.Decision.NeedApproval)

        val decisionUnknownApproved = Policy.decidePure(unknownApp, userTier = null, approved = true)
        assertTrue("Paket tidak dikenal yang disetujui harus AllowedByApproval",
            decisionUnknownApproved is Policy.Decision.AllowedByApproval)

        val decisionUserAllow = Policy.decidePure(unknownApp, userTier = PackageRulesStore.Tier.ALLOW, approved = false)
        assertTrue("User ALLOW harus mengizinkan paket tanpa approval",
            decisionUserAllow is Policy.Decision.Allowed)

        // Kapabilitas lokal yang dikenal eksplisit tetap ALLOW.
        val decisionTermux = Policy.decidePure("com.termux", userTier = null, approved = false)
        assertTrue("Termux adalah kapabilitas lokal dikenal dan harus Allowed",
            decisionTermux is Policy.Decision.Allowed)

        // Ordinary soft-block app dengan persetujuan paket diizinkan
        val ordinaryApp = "com.whatsapp"
        val decisionWithApproval = Policy.decidePure(ordinaryApp, userTier = null, approved = true)
        assertTrue("Aplikasi biasa yang di-approve diizinkan via AllowedByApproval",
            decisionWithApproval is Policy.Decision.AllowedByApproval)

        val decisionWithoutApproval = Policy.decidePure(ordinaryApp, userTier = null, approved = false)
        assertTrue("Aplikasi biasa tanpa approval butuh izin",
            decisionWithoutApproval is Policy.Decision.NeedApproval)
    }

    // 9. Dua eksekusi bersamaan tidak dapat memakai persetujuan yang sama.
    @Test
    fun test9_concurrentExecutionsCannotShareApproval() {
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "echo 'secure'",
            packageName = "com.termux",
            reason = "Cek terminal"
        )
        ActionApprovalManager.approve(req.requestId)

        val threadCount = 10
        val executor = Executors.newFixedThreadPool(threadCount)
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)
        val consumedCount = AtomicInteger(0)

        for (i in 0 until threadCount) {
            executor.submit {
                try {
                    startLatch.await()
                    val consumed = ActionApprovalManager.consumeApproval(
                        action = "runTermux",
                        target = "echo 'secure'",
                        packageName = "com.termux"
                    )
                    if (consumed) {
                        consumedCount.incrementAndGet()
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        startLatch.countDown()
        doneLatch.await(5, TimeUnit.SECONDS)
        executor.shutdown()

        assertEquals("Tepat 1 eksekusi yang boleh berhasil mengonsumsi persetujuan single-use",
            1, consumedCount.get())
    }

    // 10. Chat dan notifikasi menghasilkan keputusan policy yang konsisten.
    @Test
    fun test10_chatAndNotificationProduceConsistentPolicyDecisions() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ -> Policy.decidePure(pkg ?: "com.android.settings", null, approved = false) }
        )
        val context = createFakeContext()

        // Simulasi permintaan via Chat
        val chatResult = executor.executeAction("openApp", "com.android.settings", context, "chat_req")
        assertEquals(ActionStatus.NEED_APPROVAL, chatResult.status)

        // Ambil request yang dibuat
        val pending = ActionApprovalManager.getPendingRequests().firstOrNull()
        assertTrue("Request harus ada di ActionApprovalManager", pending != null)

        // Simulasi persetujuan (baik melalui Chat atau Notifikasi receiver)
        val approveSuccess = ActionApprovalManager.approve(pending!!.requestId)
        assertTrue("Approve harus berhasil", approveSuccess)

        // Jalur eksekusi (keduanya memanggil executeAction identik)
        val executionResult = executor.executeAction(pending.action, pending.target, context, pending.details)
        assertNotEquals("Setelah disetujui, aksi tidak boleh lagi NEED_APPROVAL",
            ActionStatus.NEED_APPROVAL, executionResult.status)
    }

    // 11. Kegagalan validasi atau penyimpanan persetujuan tidak menghasilkan eksekusi yang diizinkan.
    @Test
    fun test11_validationOrStorageFailureFailsClosed() {
        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> throw RuntimeException("Database / policy store corrupt") }
        )

        val context = createFakeContext()
        val result = executor.executeAction("openApp", "com.whatsapp", context)

        assertEquals("Kegagalan policyChecker harus menghasilkan REJECTED (fail-closed)",
            ActionStatus.REJECTED, result.status)
        assertTrue("Pesan harus menyebutkan pemeriksaan gagal / ditolak",
            result.message.contains("Ditolak") || result.message.contains("gagal"))

        // Null / blank package juga harus fail closed
        val invalidPkgResult = executor.executeAction("openApp", "   ", context)
        assertEquals("Package kosong harus ditolak (fail-closed)",
            ActionStatus.FAILED, invalidPkgResult.status)
    }

    // 12. UI tidak melaporkan persetujuan berhasil jika sebenarnya gagal.
    @Test
    fun test12_uiDoesNotReportApprovalSuccessIfValidationFails() {
        // Skenario A: Request ID tidak ada
        val approveNonExistent = ActionApprovalManager.approve("random_non_existent_id")
        assertFalse("Approve untuk ID tidak ada harus false", approveNonExistent)

        // Skenario B: Request sudah CONSUMED
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "date",
            packageName = "com.termux",
            reason = "Cek waktu"
        )
        ActionApprovalManager.approve(req.requestId)
        ActionApprovalManager.consumeApproval("runTermux", "date", "com.termux")

        val approveConsumed = ActionApprovalManager.approve(req.requestId)
        assertFalse("Approve untuk request yang sudah CONSUMED harus false", approveConsumed)

        // Skenario C: Request HardBlock
        val hardBlockReq = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "OTP",
            packageName = "com.authy.authy",
            reason = "Akses OTP"
        )
        val approveHardBlock = ActionApprovalManager.approve(hardBlockReq.requestId)
        assertFalse("Approve untuk HardBlock harus false", approveHardBlock)
    }

    // 13. Persetujuan Termux untuk perintah yang memerlukan approval dikonsumsi tepat satu kali, termasuk ketika dieksekusi melalui notifikasi.
    @Test
    fun test13_termuxApprovalConsumedExactlyOnceEvenForSafeCommands() {
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "uptime",
            packageName = "com.termux",
            reason = "Cek load system"
        )
        val approved = ActionApprovalManager.approve(req.requestId)
        assertTrue("Approval awal harus berhasil", approved)
        assertEquals(ApprovalRequestStatus.APPROVED, ActionApprovalManager.getRequest(req.requestId)?.status)

        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.Decision.NeedApproval(pkg ?: "com.termux", "Approval per command Termux")
            }
        )

        val context = createFakeContext()
        val result1 = executor.executeAction("runTermux", "uptime", context)
        assertNotEquals("Eksekusi pertama harus memproses dan mengonsumsi approval", ActionStatus.NEED_APPROVAL, result1.status)

        // Pastikan status APPROVED tidak tertinggal!
        val reqAfterExec = ActionApprovalManager.getRequest(req.requestId)
        assertTrue("Status setelah eksekusi harus CONSUMED atau null", reqAfterExec == null || reqAfterExec.status == ApprovalRequestStatus.CONSUMED)

        // Upaya konsumsi kedua harus gagal
        val secondConsume = ActionApprovalManager.consumeApproval("runTermux", "uptime", "com.termux")
        assertFalse("Persetujuan tidak boleh dapat dikonsumsi dua kali", secondConsume)
    }

    // 14. Persetujuan dari task atau step lain tidak dapat digunakan untuk tindakan yang berbeda.
    @Test
    fun test14_approvalFromOtherTaskOrStepCannotBeUsed() {
        val req = ActionApprovalManager.createRequest(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            reason = "Cek disk space",
            taskId = "task_alpha",
            stepId = "step_1"
        )
        ActionApprovalManager.approve(req.requestId)

        // 1. Task beda, step sama -> Ditolak
        val consumedDiffTask = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            taskId = "task_beta",
            stepId = "step_1"
        )
        assertFalse("Persetujuan milik task_alpha tidak boleh dikonsumsi task_beta", consumedDiffTask)

        // 2. Task sama, step beda -> Ditolak
        val consumedDiffStep = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            taskId = "task_alpha",
            stepId = "step_2"
        )
        assertFalse("Persetujuan milik step_1 tidak boleh dikonsumsi step_2", consumedDiffStep)

        // 3. Tanpa taskId/stepId -> Ditolak
        val consumedNoTask = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            taskId = "",
            stepId = ""
        )
        assertFalse("Persetujuan milik task_alpha tidak boleh dikonsumsi aksi non-task", consumedNoTask)

        // 4. Task dan step persis sama -> Berhasil dikonsumsi
        val consumedCorrect = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            taskId = "task_alpha",
            stepId = "step_1"
        )
        assertTrue("Persetujuan harus berhasil dikonsumsi dengan taskId dan stepId yang cocok", consumedCorrect)

        // 5. Konsumsi ulang -> Ditolak (single-use)
        val consumedReused = ActionApprovalManager.consumeApproval(
            action = "runTermux",
            target = "df -h",
            packageName = "com.termux",
            taskId = "task_alpha",
            stepId = "step_1"
        )
        assertFalse("Persetujuan task tidak boleh dapat dikonsumsi ulang", consumedReused)
    }

    // 15. Pembuatan instance ActionExecutor baru tidak dapat melewati validasi atau konsumsi persetujuan.
    @Test
    fun test15_newInstanceCannotBypassValidationOrApprovalConsumption() {
        val checker: (String?, Context) -> Policy.Decision = { pkg, _ ->
            Policy.decidePure(pkg ?: "com.android.settings", null, approved = false)
        }

        val executor1 = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = checker
        )
        val context = createFakeContext()

        // Instance 1 mengeksekusi -> butuh approval
        val result1 = executor1.executeAction("openApp", "com.android.settings", context)
        assertEquals(ActionStatus.NEED_APPROVAL, result1.status)

        val pending = ActionApprovalManager.getPendingRequests().first()
        ActionApprovalManager.approve(pending.requestId)

        // Instance 2 (instance baru!) mengeksekusi aksi yang sama
        val executor2 = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = checker
        )
        val result2 = executor2.executeAction("openApp", "com.android.settings", context)
        assertNotEquals("Instance baru harus menggunakan persetujuan yang sah", ActionStatus.NEED_APPROVAL, result2.status)

        // Instance 3 (instance baru lainnya) mencoba mengeksekusi kembali
        val executor3 = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = checker
        )
        val result3 = executor3.executeAction("openApp", "com.android.settings", context)
        assertEquals("Instance baru ke-3 harus tetap butuh approval karena persetujuan sudah dikonsumsi oleh instance 2",
            ActionStatus.NEED_APPROVAL, result3.status)
    }

    // 16. Permintaan persetujuan yang parameter aktualnya berubah sebelum eksekusi harus ditolak.
    @Test
    fun test16_requestWithAlteredActualParametersMustBeRejected() {
        val req1 = ActionApprovalManager.createRequest(
            action = "openApp",
            target = "com.bank.mandiri",
            packageName = "com.bank.mandiri",
            reason = "Transfer dana",
            details = "Nominal: 10000"
        )
        val approved = ActionApprovalManager.approve(req1.requestId)
        assertTrue(approved)

        // Parameter berubah saat tindakan aktual dipersiapkan
        val req2 = ActionApprovalManager.createRequest(
            action = "openApp",
            target = "com.bank.mandiri",
            packageName = "com.bank.mandiri",
            reason = "Transfer dana",
            details = "Nominal: 5000000"
        )
        assertEquals(ApprovalRequestStatus.PENDING, req2.status)

        // Request 1 lama harus dibatalkan (REJECTED)
        assertEquals("Request lama harus otomatis REJECTED ketika parameter berubah",
            ApprovalRequestStatus.REJECTED, req1.status)

        // Upaya konsumsi dengan parameter lama harus gagal
        val consumedOld = ActionApprovalManager.consumeApproval(
            action = "openApp",
            target = "com.bank.mandiri",
            packageName = "com.bank.mandiri",
            details = "Nominal: 10000"
        )
        assertFalse("Persetujuan lama yang parameternya berubah tidak boleh dapat dikonsumsi", consumedOld)
    }
}
