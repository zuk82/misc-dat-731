package com.example.asu.policy

import com.example.asu.integration.launchReceiverWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ActionApprovalNotificationCycleTest {

    @Before
    fun setUp() {
        ActionApprovalManager.clearAll()
    }

    // 1. Persetujuan via notifikasi tetap terikat pada permintaan dan parameter persis
    @Test
    fun testNotificationApprovalStrictlyBoundToParameters() {
        val req = ActionApprovalManager.createRequest(
            action = "typeText",
            target = "Nomor Rekening",
            packageName = "com.finance.bank",
            reason = "Input nomor rekening",
            details = "Rekening: 1234567890"
        )
        assertTrue("Status awal harus PENDING", req.status == ApprovalRequestStatus.PENDING)

        val approved = ActionApprovalManager.approve(req.requestId)
        assertTrue("Approval harus berhasil", approved)

        // Parameter berbeda: action salah
        assertFalse(
            ActionApprovalManager.consumeApproval(
                action = "clickText",
                target = "Nomor Rekening",
                packageName = "com.finance.bank",
                details = "Rekening: 1234567890"
            )
        )

        // Parameter berbeda: target salah
        assertFalse(
            ActionApprovalManager.consumeApproval(
                action = "typeText",
                target = "PIN Rahasia",
                packageName = "com.finance.bank",
                details = "Rekening: 1234567890"
            )
        )

        // Parameter berbeda: packageName salah
        assertFalse(
            ActionApprovalManager.consumeApproval(
                action = "typeText",
                target = "Nomor Rekening",
                packageName = "com.other.app",
                details = "Rekening: 1234567890"
            )
        )

        // Parameter berbeda: details diubah (tampered)
        assertFalse(
            ActionApprovalManager.consumeApproval(
                action = "typeText",
                target = "Nomor Rekening",
                packageName = "com.finance.bank",
                details = "Rekening: 9999999999"
            )
        )

        // Parameter persis sama
        assertTrue(
            ActionApprovalManager.consumeApproval(
                action = "typeText",
                target = "Nomor Rekening",
                packageName = "com.finance.bank",
                details = "Rekening: 1234567890"
            )
        )
    }

    // 2. Persetujuan bersifat single-use dan tidak dapat digunakan kembali setelah eksekusi
    @Test
    fun testApprovalIsSingleUseOnly() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Konfirmasi Bayar",
            packageName = "com.tokopedia.tkpd",
            reason = "Pembayaran transaksi",
            details = "Total: Rp 50.000"
        )
        ActionApprovalManager.approve(req.requestId)

        // Konsumsi pertama berhasil
        val firstUse = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Konfirmasi Bayar",
            packageName = "com.tokopedia.tkpd",
            details = "Total: Rp 50.000"
        )
        assertTrue("Konsumsi pertama harus berhasil", firstUse)

        // Konsumsi kedua langsung gagal
        val secondUse = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Konfirmasi Bayar",
            packageName = "com.tokopedia.tkpd",
            details = "Total: Rp 50.000"
        )
        assertFalse("Konsumsi kedua harus gagal (single-use)", secondUse)
    }

    // 3. Tidak dapat melewati HARD_BLOCK
    @Test
    fun testHardBlockCannotBeBypassedViaApproval() {
        val hardBlockPkg = "com.google.android.apps.authenticator2"
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Copy Code",
            packageName = hardBlockPkg,
            reason = "Akses 2FA"
        )
        assertEquals("Request awal untuk HardBlock harus REJECTED", ApprovalRequestStatus.REJECTED, req.status)

        // Upaya approve
        val approveResult = ActionApprovalManager.approve(req.requestId)
        assertFalse("Approve terhadap HardBlock harus ditolak", approveResult)

        // Upaya konsumsi
        val consumeResult = ActionApprovalManager.consumeApproval(
            action = "clickText",
            target = "Copy Code",
            packageName = hardBlockPkg
        )
        assertFalse("Konsumsi HardBlock tidak boleh pernah berhasil", consumeResult)
    }

    // 4. Perlindungan eksekusi ganda jika tombol notifikasi ditekan berkali-kali secara cepat (concurrency test)
    @Test
    fun testConcurrentApproveCallsOnlySucceedsOnce() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Lanjut",
            packageName = "com.android.settings",
            reason = "Pengaturan"
        )

        val threadCount = 10
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)
        val successCount = AtomicInteger(0)

        for (i in 0 until threadCount) {
            executor.submit {
                try {
                    latch.await()
                    if (ActionApprovalManager.approve(req.requestId)) {
                        successCount.incrementAndGet()
                    }
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        // Mulai semua thread secara bersamaan
        latch.countDown()
        doneLatch.await(5, TimeUnit.SECONDS)
        executor.shutdown()

        assertEquals("Tepat satu thread yang boleh berhasil menyetujui request", 1, successCount.get())
        assertEquals(ApprovalRequestStatus.APPROVED, ActionApprovalManager.getRequest(req.requestId)?.status)
    }

    // 5. Fail-closed jika data in-memory request hilang karena proses aplikasi mati
    @Test
    fun testFailClosedOnProcessDeath() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "Transfer",
            packageName = "com.bca",
            reason = "Transfer"
        )
        ActionApprovalManager.approve(req.requestId)

        // Simulasi proses mati (memory cleared)
        ActionApprovalManager.clearAll()

        // Pengecekan setelah proses mati harus null dan konsumsi gagal
        assertNull("Request harus null setelah proses restart", ActionApprovalManager.getRequest(req.requestId))
        assertFalse(
            "Konsumsi harus gagal jika proses telah mati dan request hilang dari memori",
            ActionApprovalManager.consumeApproval("clickText", "Transfer", "com.bca")
        )
    }

    // 6. Jika target UI tidak tersedia atau gagal dieksekusi, persetujuan sudah dikonsumsi dan tidak bisa dipakai ulang
    @Test
    fun testConsumedApprovalCannotBeReusedEvenIfUiActionFails() {
        val req = ActionApprovalManager.createRequest(
            action = "clickText",
            target = "TombolTidakAda",
            packageName = "com.android.settings",
            reason = "Klik tombol fiktif"
        )
        ActionApprovalManager.approve(req.requestId)

        // ActionExecutor akan memanggil consumeApproval sebelum mencoba mencari node accessibility
        val consumed = ActionApprovalManager.consumeApproval("clickText", "TombolTidakAda", "com.android.settings")
        assertTrue("Persetujuan dikonsumsi saat verifikasi kebijakan", consumed)

        // UI gagal menemukan elemen (node null) -> aksi selesai dengan isSuccess = false
        // Upaya mencoba kembali tanpa persetujuan baru:
        val retryConsumed = ActionApprovalManager.consumeApproval("clickText", "TombolTidakAda", "com.android.settings")
        assertFalse("Persetujuan lama tidak dapat digunakan kembali setelah kegagalan UI", retryConsumed)
    }
    @Test
    fun receiverAsyncWorkAlwaysFinishesPendingResultOnSuccessAndFailure() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val successfulFinishes = AtomicInteger(0)
        val failedFinishes = AtomicInteger(0)
        val cancelledScopeFinishes = AtomicInteger(0)

        launchReceiverWork(scope, { successfulFinishes.incrementAndGet() }) {
            // Completed successfully.
        }.join()

        launchReceiverWork(scope, { failedFinishes.incrementAndGet() }) {
            throw IllegalStateException("Simulated Room write failure")
        }.join()

        val cancelledParent = SupervisorJob().apply { cancel() }
        val cancelledScope = CoroutineScope(cancelledParent + Dispatchers.Unconfined)
        launchReceiverWork(cancelledScope, { cancelledScopeFinishes.incrementAndGet() }) {
            throw AssertionError("Pekerjaan tidak boleh dimulai dari scope yang sudah dibatalkan")
        }.join()

        assertEquals("PendingResult wajib di-finish setelah jalur sukses", 1, successfulFinishes.get())
        assertEquals("PendingResult wajib di-finish meskipun database gagal", 1, failedFinishes.get())
        assertEquals("PendingResult tetap di-finish bila scope sudah dibatalkan", 1, cancelledScopeFinishes.get())
        scope.cancel()
        cancelledScope.cancel()
    }

}
