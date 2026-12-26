package com.example.asu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MainActivityErrorSanitizationTest {
    @Test fun knownScanErrorIdsReturnConstantMessages() {
        assertEquals("ERROR: SCAN-01 (detail disembunyikan).", scanFailureMessage("SCAN-01"))
        assertEquals("ERROR: SCAN-02 (detail disembunyikan).", scanFailureMessage("SCAN-02"))
        assertEquals("Scan gagal (SCAN-03). Detail disembunyikan.", scanFailureMessage("SCAN-03"))
    }

    @Test fun unknownErrorIdDoesNotEchoCallerText() {
        val message = scanFailureMessage("SCAN-03 secret=abc/private-uri")
        assertEquals("Scan gagal (SCAN-UNKNOWN). Detail disembunyikan.", message)
        assertFalse(message.contains("secret"))
        assertFalse(message.contains("private-uri"))
    }
}
