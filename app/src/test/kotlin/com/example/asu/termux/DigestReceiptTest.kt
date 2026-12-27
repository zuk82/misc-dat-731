package com.example.asu.termux

import com.example.asu.policy.Redactor
import org.junit.Test

class DigestReceiptTest {
    @Test fun numericRunInsideDigestIsOnlyAcceptedForExactScopedRead() {
        val hash = "089001a35679a33ef3db0ca350db9b9a2f0136e0e327577b04b3b98127470961"
        val line = "$hash  /data/data/com.termux/files/home/asu-late.txt\n"
        val command = "sha256sum ~/asu-late.txt"
        check(Redactor.redactLarge(line) != line)
        check(TermuxBridge.digestReceipt(command,line) == line)
        check(TermuxBridge.digestReceipt("cat ~/asu-late.txt",line) == null)
        check(TermuxBridge.digestReceipt(command,line + line) == null)
        check(TermuxBridge.digestReceipt(command,line.replace("late","other")) == null)
        check(Redactor.registerSecret(hash))
        try { check(TermuxBridge.digestReceipt(command,line) == null) }
        finally { Redactor.unregisterSecret(hash) }
    }
}
