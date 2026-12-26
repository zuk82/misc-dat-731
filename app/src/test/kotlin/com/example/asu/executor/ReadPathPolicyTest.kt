package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadPathPolicyTest {
    @Test
    fun allowsBlueprintPathsInWorkLocations() {
        for (p in listOf("~/blueprint/arsitektur.md", "~/blueprint", "/storage/emulated/0/Download/blueprint", "/sdcard/proyek/rencana.txt", "/data/data/com.termux/files/home/proyek")) {
            assertTrue(p, ReadPathPolicy.validate(p).valid)
        }
    }

    @Test
    fun blocksSecretsTraversalAndShellTricks() {
        for (p in listOf(
            "~/.ssh/id_rsa", "~/proyek/.env", "~/.env.production", "~/.gnupg/pubring.kbx", "~/.bash_history",
            "~/blueprint/../.ssh/config", "/etc/passwd", "/data/data/com.example.asu/shared_prefs/x.xml",
            "~/a;rm -rf x", "~/\$(whoami)", "", "relative/path"
        )) {
            assertFalse("Harus ditolak: $p", ReadPathPolicy.validate(p).valid)
        }
    }

    @Test
    fun executorRejectsInvalidPathWithoutTouchingTermux() {
        val ctx: Context = object : ContextWrapper(null) {}
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Aman") }
        )
        val result = executor.executeAction(ToolRegistry.READ_FILE, "~/.ssh/id_rsa", ctx)
        assertEquals(ActionStatus.REJECTED, result.status)
        assertEquals(ActionStatus.REJECTED, executor.executeAction(ToolRegistry.LIST_DIR, "/etc", ctx).status)
    }

    @Test
    fun registryListsReadToolsAsIdempotent() {
        assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, ToolRegistry.find(ToolRegistry.READ_FILE)?.retrySafety)
        assertEquals(ToolRegistry.RetrySafety.IDEMPOTENT, ToolRegistry.find(ToolRegistry.LIST_DIR)?.retrySafety)
    }

    @Test
    fun binaryFilesAreRejected() {
        assertFalse(ReadPathPolicy.validate("~/blueprint/diagram.png").valid)
        assertFalse(ReadPathPolicy.validate("~/proyek/app.apk").valid)
        assertTrue(ReadPathPolicy.validate("~/proyek/README").valid)
    }

    @Test
    fun pagesAreParsedWithinOneMegabyte() {
        assertEquals(1, ReadPathPolicy.parsePage(""))
        assertEquals(3, ReadPathPolicy.parsePage("page=3"))
        assertEquals(32, ReadPathPolicy.parsePage("page=32"))
        assertEquals(null, ReadPathPolicy.parsePage("page=33"))
        assertEquals(null, ReadPathPolicy.parsePage("page=0"))
        assertEquals(null, ReadPathPolicy.parsePage("offset=5"))
        assertEquals(1_048_576, ReadPathPolicy.PAGE_BYTES * ReadPathPolicy.MAX_PAGES)
    }

    @Test
    fun readCommandExpandsHomeAndUsesDirectDd() {
        val cmd = ReadPathPolicy.buildReadCommand("~/blueprint/a.md", 3)
        assertEquals("dd if=/data/data/com.termux/files/home/blueprint/a.md bs=32768 skip=2 count=1 status=none", cmd)
        assertTrue(ReadPathPolicy.isSafeReadDd(cmd))
    }

    @Test
    fun ddIsSafeOnlyForPureReads() {
        assertFalse(ReadPathPolicy.isSafeReadDd("dd if=/data/data/com.termux/files/home/a of=/sdcard/b"))
        assertFalse(ReadPathPolicy.isSafeReadDd("dd if=/data/data/com.termux/files/home/.ssh/id_rsa bs=1 count=1"))
        assertFalse(ReadPathPolicy.isSafeReadDd("dd of=/sdcard/x"))
        assertFalse(ReadPathPolicy.isSafeReadDd("dd if=/etc/passwd"))
        assertTrue(com.example.asu.policy.Policy.isSafeTermuxCommand("dd if=/data/data/com.termux/files/home/a.md bs=32768 skip=0 count=1 status=none"))
        assertFalse(com.example.asu.policy.Policy.isSafeTermuxCommand("dd if=/dev/zero of=/sdcard/x"))
    }

    @Test
    fun executorRejectsBadPageDetail() {
        val ctx: Context = object : ContextWrapper(null) {}
        val executor = ActionExecutor(
            serviceProvider = { null },
            modeProvider = { AsuMode.ON },
            policyChecker = { _, _ -> Policy.Decision.Allowed("Aman") }
        )
        assertEquals(ActionStatus.REJECTED, executor.executeAction(ToolRegistry.READ_FILE, "~/a.md", ctx, details = "page=99").status)
    }

    @Test
    fun pathsWithSpacesAreSupportedViaPercentEncoding() {
        assertTrue(ReadPathPolicy.validate("~/Blueprint Sistem/arsitektur utama.md").valid)
        assertFalse(ReadPathPolicy.validate("~/a  b").valid)
        assertFalse(ReadPathPolicy.validate("~/a\tb").valid)
        val cmd = ReadPathPolicy.buildReadCommand("~/Blueprint Sistem/arsitektur utama.md", 1)
        assertEquals("dd if=/data/data/com.termux/files/home/Blueprint%20Sistem/arsitektur%20utama.md bs=32768 skip=0 count=1 status=none", cmd)
        assertTrue(ReadPathPolicy.isSafeReadDd(cmd))
    }

    @Test
    fun bridgeDecodesPercentTwentyOnlyForReadTools() {
        val dd = com.example.asu.termux.TermuxBridge.resolveExecutionPlan("dd if=/data/data/com.termux/files/home/a%20b.md bs=32768 skip=0 count=1 status=none")
        assertTrue(dd.arguments.contains("if=/data/data/com.termux/files/home/a b.md"))
        val ls = com.example.asu.termux.TermuxBridge.resolveExecutionPlan("ls -laR /data/data/com.termux/files/home/a%20b")
        assertTrue(ls.arguments.contains("/data/data/com.termux/files/home/a b"))
        val curl = com.example.asu.termux.TermuxBridge.resolveExecutionPlan("curl -s http://x.example/a%20b")
        assertTrue(curl.arguments.contains("http://x.example/a%20b"))
    }

    @Test
    fun probePathsAllowBinaryTargetsButRejectSecretsSpacesAndOutsideRoots() {
        assertTrue(ReadPathPolicy.validateProbePath("/storage/emulated/0/big.bin").valid)
        assertTrue(ReadPathPolicy.validateProbePath("~/asu-workspace/a.bin").valid)
        assertFalse(ReadPathPolicy.validateProbePath("~/.ssh/id_rsa").valid)
        assertFalse(ReadPathPolicy.validateProbePath("~/project/a b.txt").valid)
        assertFalse(ReadPathPolicy.validateProbePath("/etc/passwd").valid)
        assertFalse(ReadPathPolicy.validateProbePath("~/project/../secret").valid)
    }

    @Test
    fun probeCommandsAreNarrowlyWhitelisted() {
        assertTrue(Policy.isSafeTermuxCommand("sha256sum ~/asu-workspace/a.txt"))
        assertFalse(Policy.isSafeTermuxCommand("sha256sum ~/.ssh/id_rsa"))
        assertFalse(Policy.isSafeTermuxCommand("sha256sum /etc/passwd"))
        assertFalse(Policy.isSafeTermuxCommand("sha256sum ~/a.txt ~/b.txt"))
        assertTrue(Policy.isSafeTermuxCommand("git -C ~/projects/repo rev-parse HEAD"))
        assertFalse(Policy.isSafeTermuxCommand("git -C ~/.ssh rev-parse HEAD"))
        assertFalse(Policy.isSafeTermuxCommand("git -C ~/projects/repo rev-parse --all"))
        assertTrue(Policy.isSafeTermuxCommand("test -e /storage/emulated/0/big.bin"))
        assertTrue(Policy.isSafeTermuxCommand("test -d /storage/emulated/0"))
        assertTrue(Policy.isSafeTermuxCommand("test -x /storage/emulated/0"))
        assertFalse(Policy.isSafeTermuxCommand("test -e ~/.ssh/id_rsa"))
        assertFalse(Policy.isSafeTermuxCommand("test -e /etc/passwd"))
    }

}
