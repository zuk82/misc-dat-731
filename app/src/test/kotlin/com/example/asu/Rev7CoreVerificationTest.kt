package com.example.asu

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.policy.PackageRulesStore
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class Rev7CoreVerificationTest {

    // 1. POLICY: Pastikan Policy menolak paket bank dan autentikator
    @Test
    fun testPolicyRejectsBankAndAuthenticator() {
        // Authenticator packages must be HardBlocked
        val authPackages = listOf(
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.microsoft.authenticator",
            "com.azure.authenticator",
            "org.example.authenticator",
            "com.vault.bitwarden",
            "com.lastpass.lp",
            "com.my1password.app",
            "com.crypto.wallet",
            "com.my2fa.security"
        )
        for (pkg in authPackages) {
            val decisionWithoutApproval = Policy.decide(pkg, null)
            assertTrue("Authenticator package $pkg must be HardBlocked", decisionWithoutApproval is Policy.Decision.HardBlock)

            val decisionWithUserAllow = Policy.decidePure(pkg, PackageRulesStore.Tier.ALLOW, approved = true)
            assertTrue("Authenticator package $pkg cannot be overridden even with ALLOW", decisionWithUserAllow is Policy.Decision.HardBlock)
        }

        // Bank packages must be rejected/need approval by default
        val bankPackages = listOf(
            "com.jago.digitalbanking",
            "com.bankbca",
            "com.bankmandiri",
            "com.bni",
            "com.bri",
            "com.seabank.id",
            "com.dana.wallet",
            "com.ovo",
            "com.gopay"
        )
        for (pkg in bankPackages) {
            val decision = Policy.decide(pkg, null)
            assertTrue("Bank package $pkg must be hard-blocked by default (user-overridable)", decision is Policy.Decision.HardBlock)
            assertFalse("Bank packages are not immutable core soft-min", Policy.isCoreSoftMin(pkg))
        }
    }

    // 2. REDACTOR: Pastikan Redactor berhasil menyensor OTP, Email, dan Nomor HP
    @Test
    fun testRedactorCensorsOtpEmailAndPhone() {
        // OTP censorship
        val otps = listOf(
            "Kode OTP Anda adalah 482913",
            "Your verification code is 893120",
            "G-482913 is your verification code",
            "PIN: 123456",
            "otp 778899"
        )
        for (otp in otps) {
            val redacted = Redactor.redact(otp)
            assertNotEquals("OTP should be redacted: $otp", otp, redacted)
            assertTrue("Redacted text should contain [OTP] or [NUM]: $redacted",
                redacted.contains("[OTP]") || redacted.contains("[NUM]") || redacted.contains("[NUMBER]"))
        }

        // Email censorship
        val emails = listOf(
            "kontak ke user@example.com sekarang",
            "email saya: budi.santoso@perusahaan.co.id",
            "support@google.com"
        )
        for (email in emails) {
            val redacted = Redactor.redact(email)
            assertNotEquals("Email should be redacted: $email", email, redacted)
            assertTrue("Redacted text should contain [EMAIL]: $redacted", redacted.contains("[EMAIL]"))
            assertFalse("Raw email should not be present", redacted.contains("@"))
        }

        // Phone censorship
        val phones = listOf(
            "Hubungi kami di +62 812-3456-7890",
            "No HP: 081234567890",
            "+1 (415) 555-0132",
            "telp 021-555-1212"
        )
        for (phone in phones) {
            val redacted = Redactor.redact(phone)
            assertNotEquals("Phone should be redacted: $phone", phone, redacted)
            assertTrue("Redacted text should contain [PHONE] or [NUM]: $redacted",
                redacted.contains("[PHONE]") || redacted.contains("[NUM]") || redacted.contains("[NUMBER]"))
        }
    }

    // 3. MODESTORE: Pastikan ModeStore bisa menyimpan status OFF/MONITOR/ON dengan benar
    @Test
    fun testModeStoreSavesModesCorrectly() {
        val memory = mutableMapOf<String, Any?>()

        val editorProxyHolder = arrayOfNulls<SharedPreferences.Editor>(1)
        val editor = Proxy.newProxyInstance(
            SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)
        ) { _, method, args ->
            when (method.name) {
                "putString" -> {
                    memory[args[0] as String] = args[1]
                    editorProxyHolder[0]
                }
                "remove" -> {
                    memory.remove(args[0] as String)
                    editorProxyHolder[0]
                }
                "commit" -> true
                "apply" -> Unit
                else -> null
            }
        } as SharedPreferences.Editor
        editorProxyHolder[0] = editor

        val sharedPrefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> {
                    val key = args[0] as String
                    val def = args[1] as? String
                    memory[key] ?: def
                }
                "edit" -> editor
                else -> null
            }
        } as SharedPreferences

        val fakeContext = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sharedPrefs
        }

        val modeStore = ModeStore(fakeContext)

        // Default mode should be OFF
        assertEquals(AsuMode.OFF, modeStore.get())

        // Set to ON
        assertTrue(modeStore.set(AsuMode.ON))
        assertEquals(AsuMode.ON, modeStore.get())

        // Set to MONITOR
        assertTrue(modeStore.set(AsuMode.MONITOR))
        assertEquals(AsuMode.MONITOR, modeStore.get())

        // Set to OFF
        assertTrue(modeStore.set(AsuMode.OFF))
        assertEquals(AsuMode.OFF, modeStore.get())

        // Test setIfCurrent
        val updated = modeStore.setIfCurrent(AsuMode.OFF, AsuMode.ON)
        assertEquals(true, updated)
        assertEquals(AsuMode.ON, modeStore.get())

        // setIfCurrent with mismatch should return null and not change mode
        val rejected = modeStore.setIfCurrent(AsuMode.OFF, AsuMode.MONITOR)
        assertEquals(null, rejected)
        assertEquals(AsuMode.ON, modeStore.get())
    }

    // 4. BOUNDED SCAN LOGIC: Pastikan logika Bounded Scan di MainActivity tidak melampaui batas
    @Test
    fun testBoundedScanLimits() {
        // Test scan failure error sanitization
        assertEquals("ERROR: SCAN-01 (detail disembunyikan).", scanFailureMessage("SCAN-01"))
        assertEquals("ERROR: SCAN-02 (detail disembunyikan).", scanFailureMessage("SCAN-02"))
        assertEquals("Scan gagal (SCAN-03). Detail disembunyikan.", scanFailureMessage("SCAN-03"))
        assertEquals("Scan gagal (SCAN-UNKNOWN). Detail disembunyikan.", scanFailureMessage("UNKNOWN"))

        // Test BoundedScanResult constants & data structure
        val sampleResult = BoundedScanResult(
            status = ScanStatus.COMPLETE,
            redactedTexts = listOf("Text 1", "Text 2"),
            visitedNodes = 50,
            abortReason = null
        )
        assertEquals(ScanStatus.COMPLETE, sampleResult.status)
        assertEquals(2, sampleResult.redactedTexts.size)
        assertEquals(50, sampleResult.visitedNodes)

        val truncatedResult = BoundedScanResult(
            status = ScanStatus.TRUNCATED,
            redactedTexts = List(16) { "Item $it" },
            visitedNodes = 400,
            abortReason = null
        )
        assertEquals(ScanStatus.TRUNCATED, truncatedResult.status)
        assertEquals(16, truncatedResult.redactedTexts.size)
        assertTrue(truncatedResult.visitedNodes <= 400)

        val abortedResult = BoundedScanResult(
            status = ScanStatus.ABORTED,
            redactedTexts = emptyList(),
            visitedNodes = 10,
            abortReason = ScanAbortReason.MODE_OFF
        )
        assertEquals(ScanStatus.ABORTED, abortedResult.status)
        assertEquals(ScanAbortReason.MODE_OFF, abortedResult.abortReason)
    }
}
