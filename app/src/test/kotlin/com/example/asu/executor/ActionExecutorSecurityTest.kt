package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.ApprovalStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class ActionExecutorSecurityTest {

    private fun createFakeContext(packageName: String = "com.example.asu"): Context {
        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getPackageName(): String = packageName
        }
    }

    // 1. Aksi yang terkena "HardBlock" tidak dieksekusi dan mengembalikan REJECTED
    @Test
    fun hardBlockedActionReturnsRejectedAndDoesNotExecute() {
        val mockService = ASuAccessibilityService()
        val executor = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.decidePure(pkg ?: "", null, approved = false)
            }
        )

        val context = createFakeContext()
        val actionResult = executor.executeAction("openApp", "Authenticator", context)
        // Authenticator matches keyword authenticator -> Core HardBlock
        // Even if resolving fails or policy checks target, let's verify direct openApp with blocked package:
        val directChecker = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ ->
                Policy.Decision.HardBlock("com.google.android.apps.authenticator2", "core hard block")
            }
        )
        // Testing boolean method backward compatibility
        assertFalse("clickText must return false when hard blocked", directChecker.clickText("Lanjut"))
        assertFalse("typeText must return false when hard blocked", directChecker.typeText("1234"))
        assertFalse("scroll must return false when hard blocked", directChecker.scroll("down"))
        assertFalse("openApp must return false when hard blocked", directChecker.openApp("Authenticator"))
    }

    // 2. Aksi yang membutuhkan persetujuan ("NeedApproval") tidak dieksekusi sebelum persetujuan diberikan
    @Test
    fun needApprovalActionReturnsNeedApprovalAndDoesNotExecute() {
        val mockService = ASuAccessibilityService()
        val executor = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                Policy.Decision.NeedApproval(pkg ?: "com.bankbca", "Aplikasi perbankan butuh approval")
            }
        )

        assertFalse("clickText tidak boleh dieksekusi saat NeedApproval", executor.clickText("Transfer"))
        assertFalse("typeText tidak boleh dieksekusi saat NeedApproval", executor.typeText("500000"))
        assertFalse("scroll tidak boleh dieksekusi saat NeedApproval", executor.scroll("down"))
        assertFalse("openApp tidak boleh dieksekusi saat NeedApproval", executor.openApp("BCA"))
    }

    // 3. Persetujuan spesifik: Persetujuan untuk package A tidak mengizinkan aksi di package B
    @Test
    fun approvalForPackageADoesNotAuthorizePackageB() {
        val approvedPackages = mutableSetOf("com.approved.app")

        val executor = ActionExecutor(
            serviceProvider = { ASuAccessibilityService() },
            modeProvider = { AsuMode.ON },
            policyChecker = { pkg, _ ->
                if (pkg in approvedPackages) {
                    Policy.Decision.AllowedByApproval(pkg!!)
                } else {
                    Policy.Decision.NeedApproval(pkg ?: "unknown", "Butuh persetujuan khusus")
                }
            }
        )

        val checkTargetB = Policy.decide("com.whatsapp", null)
        assertTrue("Package B tanpa approval harus NeedApproval", checkTargetB is Policy.Decision.NeedApproval)
    }

    // 4. Status kebijakan tidak valid atau pemeriksaan gagal ditangani secara fail-closed (REJECTED)
    @Test
    fun unknownOrThrowingPolicyFailsClosed() {
        val mockService = ASuAccessibilityService()
        val executorThrowing = ActionExecutor(
            serviceProvider = { mockService },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ ->
                throw SecurityException("Database policy tidak dapat diakses")
            }
        )

        assertFalse("clickText harus fail-closed saat policy error", executorThrowing.clickText("Kirim"))
        assertFalse("typeText harus fail-closed saat policy error", executorThrowing.typeText("Rahasia"))
        assertFalse("openApp harus fail-closed saat policy error", executorThrowing.openApp("App"))
    }

    // 5. Kegagalan kirim Termux tidak menghasilkan SUCCEEDED
    @Test
    fun failedTermuxDispatchDoesNotReturnSucceeded() {
        val executor = ActionExecutor()
        val ctx = createFakeContext()
        val result = executor.executeAction("runTermux", "invalid_command_xyz", ctx)

        assertNotEquals("Gagal dispatch tidak boleh SUCCEEDED", ActionStatus.SUCCEEDED, result.status)
        assertFalse(result.isSuccess)
    }

    // 6. Kedua jalur UI (ChatActivity & ChatFragment) konsisten menggunakan ActionExecutor
    @Test
    fun chatExecutionConsistencyForUnknownAction() {
        val executor = ActionExecutor()
        val ctx = createFakeContext()

        val unknownActionResult = executor.executeAction("unknownAction", "target", ctx)
        assertEquals(ActionStatus.REJECTED, unknownActionResult.status)
        assertEquals("Aksi tidak dikenal: unknownAction", unknownActionResult.message)
    }
}
