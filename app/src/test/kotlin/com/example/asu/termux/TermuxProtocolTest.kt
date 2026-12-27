package com.example.asu.termux

import android.content.Intent
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TermuxProtocolTest {
    private fun parse(exit: Int?, error: Int = -1) = TermuxBridge.parseCallback(
        Intent().putExtra("exitCode", 0).putExtra("result", Bundle().apply {
            putInt("err", error)
            if (exit != null) putInt("exitCode", exit)
            putString("stdout", "ok")
        }))

    @Test fun officialEnvelope() {
        assertEquals(TermuxStatus.SUCCEEDED, parse(0).status)
        assertEquals("ok", parse(0).stdout)
        assertEquals(7, parse(7).exitCode)
        assertEquals(TermuxStatus.FAILED, parse(7).status)
    }
    @Test fun transportErrorOrMissingChildStatusCannotFallThrough() {
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(null).status)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(0, 0).status)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, parse(0, 1).status)
    }
}
