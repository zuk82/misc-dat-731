package com.example.asu.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ActionApprovalManagerTest {

    @Before
    fun setUp() {
        ActionApprovalManager.clearAll()
    }

    @Test
    fun testCreateAndApproveRequest() {
        val req = ActionApprovalManager.createRequest(
            action = "openApp",
            target = "WhatsApp",
            packageName = "com.whatsapp",
            reason = "Package sensitif perpesanan"
        )

        assertEquals("openApp", req.action)
        assertEquals("WhatsApp", req.target)
        assertEquals("com.whatsapp", req.packageName)
        assertEquals(ApprovalRequestStatus.PENDING, req.status)
        assertFalse(req.isExpired)

        val approved = ActionApprovalManager.approve(req.requestId)
        assertTrue("Approval harus berhasil", approved)

        val updated = ActionApprovalManager.getRequest(req.requestId)
        assertNotNull(updated)
        assertEquals(ApprovalRequestStatus.APPROVED, updated?.status)
    }

    @Test
    fun testRejectRequest() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Transfer",
            packageName = "com.android.settings",
            reason = "Aksi sensitif"
        )

        val rejected = ActionApprovalManager.reject(req.requestId)
        assertTrue("Reject harus berhasil", rejected)

        val updated = ActionApprovalManager.getRequest(req.requestId)
        assertEquals(ApprovalRequestStatus.REJECTED, updated?.status)

        // Tidak boleh bisa dikonsumsi
        val consumed = ActionApprovalManager.consumeApproval("clickText", "Transfer", "com.android.settings")
        assertFalse("Permintaan yang ditolak tidak boleh bisa dikonsumsi", consumed)
    }

    @Test
    fun testSingleUseApprovalConsumption() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "Kirim pesan"
        )
        ActionApprovalManager.approve(req.requestId)

        // Pertama kali konsumsi harus berhasil
        val consumedFirst = ActionApprovalManager.consumeApproval("clickText", "Kirim", "com.whatsapp")
        assertTrue("Konsumsi pertama harus berhasil", consumedFirst)

        // Kedua kali konsumsi harus gagal (Single-Use protection)
        val consumedSecond = ActionApprovalManager.consumeApproval("clickText", "Kirim", "com.whatsapp")
        assertFalse("Konsumsi kedua harus gagal karena izin hanya berlaku sekali pakai (Single-Use)", consumedSecond)
    }

    @Test
    fun markConsumedFinalizesAndRemovesRequestById() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "Test atomic consume"
        )
        assertTrue(ActionApprovalManager.approve(req.requestId))

        assertTrue(ActionApprovalManager.markConsumed(req.requestId))
        assertEquals(ApprovalRequestStatus.CONSUMED, req.status)
        assertNull(ActionApprovalManager.getRequest(req.requestId))
        assertFalse(ActionApprovalManager.markConsumed(req.requestId))
    }

    @Test
    fun markRejectedFinalizesAndRemovesRequestById() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.whatsapp",
            reason = "Test atomic reject"
        )
        assertTrue(ActionApprovalManager.approve(req.requestId))

        assertTrue(ActionApprovalManager.markRejected(req.requestId))
        assertEquals(ApprovalRequestStatus.REJECTED, req.status)
        assertNull(ActionApprovalManager.getRequest(req.requestId))
        assertFalse(ActionApprovalManager.markRejected(req.requestId))
        assertFalse(ActionApprovalManager.consumeApproval("clickText", "Kirim", "com.whatsapp"))
    }

    @Test
    fun testContextBindingMismatchRejected() {
        val req = ActionApprovalManager.createRequest(
            action = "typeText",
            target = "Halo",
            packageName = "com.whatsapp",
            reason = "Ketik teks"
        )
        ActionApprovalManager.approve(req.requestId)

        // Beda target
        val diffTarget = ActionApprovalManager.consumeApproval("typeText", "Password123", "com.whatsapp")
        assertFalse("Target berbeda harus ditolak", diffTarget)

        // Beda action
        val diffAction = ActionApprovalManager.consumeApproval("clickText", "Halo", "com.whatsapp")
        assertFalse("Action berbeda harus ditolak", diffAction)

        // Beda package
        val diffPkg = ActionApprovalManager.consumeApproval("typeText", "Halo", "com.android.chrome")
        assertFalse("Package berbeda harus ditolak", diffPkg)

        // Target asli yang cocok tetap dapat dikonsumsi
        val exactMatch = ActionApprovalManager.consumeApproval("typeText", "Halo", "com.whatsapp")
        assertTrue("Parameter yang persis sama harus dapat dikonsumsi", exactMatch)
    }

    @Test
    fun testHardBlockCannotBeApprovedOrConsumed() {
        val hardBlockPackages = listOf(
            "com.paypal.android.p2pmobile",
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.example.crypto.wallet",
            "com.bitwarden.app"
        )

        for (pkg in hardBlockPackages) {
            val req = ActionApprovalManager.createRequest(
                action = "openApp",
                target = "Bank/Auth",
                packageName = pkg,
                reason = "Aplikasi terlarang"
            )
            assertEquals("Permintaan untuk HardBlock harus langsung REJECTED", ApprovalRequestStatus.REJECTED, req.status)

            val approveAttempt = ActionApprovalManager.approve(req.requestId)
            assertFalse("Upaya menyetujui HardBlock harus gagal", approveAttempt)

            val consumeAttempt = ActionApprovalManager.consumeApproval("openApp", "Bank/Auth", pkg)
            assertFalse("HardBlock tidak boleh pernah bisa dikonsumsi", consumeAttempt)
        }
    }

    @Test
    fun testExpiredApprovalCannotBeConsumed() {
        val req = ActionApprovalRequest(
            requestId = "expired_req_1",
            action = "clickText",
            target = "OK",
            packageName = "com.whatsapp",
            reason = "Test expired",
            status = ApprovalRequestStatus.APPROVED,
            expiresAtMs = System.currentTimeMillis() - 1000 // Sudah kedaluwarsa 1 detik lalu
        )
        // Manual simpan untuk simulasi waktu lampau
        val clazz = ActionApprovalManager::class.java
        val field = clazz.getDeclaredField("requests")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val map = field.get(ActionApprovalManager) as java.util.concurrent.ConcurrentHashMap<String, ActionApprovalRequest>
        map[req.requestId] = req

        val consumed = ActionApprovalManager.consumeApproval("clickText", "OK", "com.whatsapp")
        assertFalse("Persetujuan yang telah kedaluwarsa (expired) tidak boleh dapat dikonsumsi", consumed)
    }

    @Test
    fun testParameterDetailsMismatchAndTamperingRejected() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim Saldo",
            packageName = "com.wallet.app",
            reason = "Transfer dana",
            details = "Nominal: Rp 100.000, Penerima: 0812345678"
        )
        ActionApprovalManager.approve(req.requestId)

        // Upaya konsumsi dengan nominal/detail yang telah diubah (tampered)
        val tamperedConsumed = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Kirim Saldo",
            packageName = "com.wallet.app",
            details = "Nominal: Rp 10.000.000, Penerima: 0899999999"
        )
        assertFalse("Konsumsi harus ditolak jika detail parameter telah diubah", tamperedConsumed)

        // Upaya konsumsi tanpa menyertakan detail spesifik
        val emptyDetailsConsumed = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Kirim Saldo",
            packageName = "com.wallet.app",
            details = ""
        )
        assertFalse("Konsumsi harus ditolak jika detail yang dibutuhkan tidak disertakan", emptyDetailsConsumed)

        // Konsumsi dengan detail yang identik harus berhasil
        val exactMatchConsumed = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Kirim Saldo",
            packageName = "com.wallet.app",
            details = "Nominal: Rp 100.000, Penerima: 0812345678"
        )
        assertTrue("Konsumsi dengan detail identik harus berhasil", exactMatchConsumed)
    }

    @Test
    fun testParameterAlterationInvalidatesPreviousRequest() {
        val req1 = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.app.pay",
            reason = "Transfer v1",
            details = "Nominal: 50000"
        )
        assertEquals(ApprovalRequestStatus.PENDING, req1.status)

        // User mengubah parameter / detail -> buat request baru untuk sasaran yang sama
        val req2 = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Kirim",
            packageName = "com.app.pay",
            reason = "Transfer v2",
            details = "Nominal: 100000"
        )

        // Request 1 yang lama harus otomatis di-invalidasi (REJECTED)
        assertEquals("Request lama dengan parameter berbeda harus dibatalkan", ApprovalRequestStatus.REJECTED, req1.status)
        assertEquals(ApprovalRequestStatus.PENDING, req2.status)
    }
}
