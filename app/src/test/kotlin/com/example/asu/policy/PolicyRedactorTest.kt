package com.example.asu.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyRedactorTest {
    @Test fun userAllowCannotOverrideExactCoreHardBlock() {
        val result = Policy.decidePure("com.google.android.apps.authenticator2", PackageRulesStore.Tier.ALLOW, approved = true)
        assertTrue(result is Policy.Decision.HardBlock)
    }

    @Test fun realDeviceHardBlocksAreEnforced() {
        val hardBlocked = listOf(
            "com.paypal.android.p2pmobile",
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            "com.microsoft.authenticator"
        )
        for (pkg in hardBlocked) {
            val result = Policy.decidePure(pkg, PackageRulesStore.Tier.ALLOW, approved = true)
            assertTrue("Package $pkg must be HARD BLOCKED even with user ALLOW", result is Policy.Decision.HardBlock)
        }
    }

    @Test fun realDeviceSoftBlocksRequireApproval() {
        val softBlocked = listOf(
            "com.whatsapp",
            "com.gdn.blibli.mta",
            "com.shopee.id"
        )
        for (pkg in softBlocked) {
            val result = Policy.decidePure(pkg, null, approved = false)
            assertTrue("Package $pkg must require approval", result is Policy.Decision.NeedApproval)
        }
    }

    @Test fun userAllowCannotOverrideCoreSensitiveKeyword() {
        // "authenticator" dan "passwordmanager" ada di CORE_HARD_BLOCK_KEYWORDS
        val result = Policy.decidePure("org.example.authenticator", PackageRulesStore.Tier.ALLOW, true)
        assertTrue(result is Policy.Decision.HardBlock)
    }

    @Test fun malformedPackageFailsClosed() {
        assertTrue(Policy.decide("?", null) is Policy.Decision.HardBlock)
        assertTrue(Policy.decide(null, null) is Policy.Decision.HardBlock)
        assertFalse(Policy.isValidPackageName("com"))
        assertTrue(Policy.isValidPackageName("com.example.app_1"))
    }

    @Test fun redactTwentyFourSensitivePatterns() {
        val sensitive = listOf(
            "user@example.com", "+62 812-3456-7890", "No HP: 081234567890",
            "Your verification code is 482913", "482913 adalah kode OTP Anda",
            "G-482913 is your verification code", "482913", "PIN: 123456",
            "password: hunter2", "Bearer abcdefghijklmnopqrstuvwxyz123456",
            "sk-abcdefghijklmnop1234567890", "gsk_abcdefghijklmnop1234567890",
            "ghp_abcdefghijklmnopqrstuvwxyz123456", "AIzaAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            "eyJabcdefghijk.abcdefghijk.abcdefghijk", "1234567890123456",
            "1234 5678 9012 3456", "NPWP: 12.345.678.9-123.456",
            "nomor telepon 021-555-1212", "otp 778899", "+1 (415) 555-0132",
            "api_key=abcdefghijk1234567890", "12345678901", "12.345.678.9-123.456",
        )
        assertEquals("Expected exactly 24 sensitive regression inputs", 24, sensitive.size)
        sensitive.forEach { value ->
            assertNotEquals("Should redact: $value", value, Redactor.redact(value))
        }
    }

    @Test fun preserveFourteenCommonNonSensitiveStrings() {
        val benign = listOf(
            "Rp 1.500.000", "16-10-2026", "08-10-2026", "2026-10-16",
            "barcode 123456", "Kode pos 40123", "Total 9800 rupiah",
            "Nomor invoice 123456", "Tanggal lahir 12041990", "Pesan terkirim",
            "Status: berhasil disimpan", "Kode warna #123456",
            "Version 1234567", "Pesan OTP dikirim ke nomor terdaftar",
        )
        assertEquals("Expected exactly 14 benign regression inputs", 14, benign.size)
        benign.forEach { value -> assertEquals("Should preserve: $value", value, Redactor.redact(value)) }
    }
}
