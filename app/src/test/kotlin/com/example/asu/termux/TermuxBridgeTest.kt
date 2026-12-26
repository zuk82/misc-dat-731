package com.example.asu.termux

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionStatus
import com.example.asu.policy.Redactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class TermuxBridgeTest {

    private fun createFakeContext(safeMode: Boolean = true): Context {
        val memory = mutableMapOf<String, Any?>("termux_safe_mode" to safeMode)
        val sharedPrefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getBoolean" -> memory[args[0] as String] as? Boolean ?: (args[1] as Boolean)
                "getString" -> memory[args[0] as String] as? String ?: (args[1] as? String)
                else -> null
            }
        } as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = sharedPrefs
            override fun getPackageName(): String = "com.example.asu"
        }
    }

    // 1. Validasi penolakan karakter kendali shell (injeksi shell)
    @Test
    fun shellInjectionCharactersAreRejected() {
        val ctx = createFakeContext(safeMode = false)
        val injectionCommands = listOf(
            "ls; rm -rf /",
            "ls | grep test",
            "echo hello & whoami",
            "echo `whoami`",
            "echo \$(whoami)",
            "cat < /etc/passwd",
            "echo test > file.txt",
            "ssh host && ls",
            "sh -c \"whoami\"",
            "cat 'file.txt'"
        )

        for (cmd in injectionCommands) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Perintah '$cmd' harus ditolak karena injeksi shell", valid)
            assertTrue("Alasan harus jelas: $reason", reason.startsWith("Ditolak: Perintah mengandung karakter kendali shell"))
        }
    }

    // 2. Destructive command detection
    @Test
    fun destructiveCommandsAreRejectedEvenWithSafeModeOff() {
        val ctx = createFakeContext(safeMode = false)
        val destructive = listOf(
            "rm -rf /",
            "rm -fr /",
            "su",
            "su root",
            "mkfs /dev/sda"
        )
        for (cmd in destructive) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Perintah destruktif '$cmd' harus ditolak", valid)
            assertTrue(reason.contains("Ditolak: Perintah tergolong berbahaya"))
        }
    }

    // 3. Safe Mode allowlist
    @Test
    fun safeModeRejectsNonWhitelistedCommandsWithClearReason() {
        val ctx = createFakeContext(safeMode = true)
        val nonWhitelisted = listOf(
            "ssh user@192.168.1.1",
            "python script.py",
            "curl https://example.com",
            "reboot"
        )
        for (cmd in nonWhitelisted) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Perintah '$cmd' harus ditolak dalam Safe Mode", valid)
            assertTrue("Alasan harus menyebutkan Safe Mode: $reason", reason.contains("Safe Mode aktif"))
        }

        // Whitelisted commands in Safe Mode should pass validation
        val whitelisted = listOf("ls", "pwd", "echo hello", "date", "whoami", "uptime", "termux-battery-status", "cat ~/notes.txt")
        for (cmd in whitelisted) {
            val (valid, _) = TermuxBridge.validateCommand(ctx, cmd)
            assertTrue("Perintah safe '$cmd' harus diizinkan dalam Safe Mode", valid)
        }
    }

    // 4. SSH / technical command syntax supported when Safe Mode is disabled
    @Test
    fun sshAndTechnicalArgumentsAllowedWhenSafeModeOff() {
        val ctx = createFakeContext(safeMode = false)
        val legitimateCommands = listOf(
            "ssh user@192.168.1.100",
            "ssh -p 2222 admin@remote.server.com",
            "git status",
            "ping -c 3 8.8.8.8",
            "uname -a"
        )
        for (cmd in legitimateCommands) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertTrue("Perintah '$cmd' harus valid saat Safe Mode off: $reason", valid)
        }
    }

    // 5. Bundle parsing: Exit Code 0 ditandai SUCCEEDED
    @Test
    fun bundleWithExitCodeZeroIsMarkedSucceeded() {
        val result = TermuxBridge.parseResult("Total 42 files", "", 0)
        assertEquals(TermuxStatus.SUCCEEDED, result.status)
        assertEquals(0, result.exitCode)
        assertEquals("Total 42 files", result.stdout)
        assertEquals("Total 42 files", result.message)
    }

    // 6. Bundle parsing: Exit Code bukan nol ditandai FAILED
    @Test
    fun bundleWithNonZeroExitCodeIsMarkedFailed() {
        val result = TermuxBridge.parseResult("", "sh: command not found: unknown_cmd", 127)
        assertEquals(TermuxStatus.FAILED, result.status)
        assertEquals(127, result.exitCode)
        assertEquals("sh: command not found: unknown_cmd", result.stderr)
        assertEquals("sh: command not found: unknown_cmd", result.message)
    }

    // 7. Bundle parsing: Hasil tidak diketahui (null atau tidak ada exit code) ditandai RESULT_UNKNOWN
    @Test
    fun nullOrMalformedBundleIsMarkedResultUnknown() {
        val nullResult = TermuxBridge.parseResultBundle(null)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, nullResult.status)

        val unknownResult = TermuxBridge.parseResult("Some partial text", "", null)
        assertEquals(TermuxStatus.RESULT_UNKNOWN, unknownResult.status)
    }

    // 8. Error log dan pesan hasil tidak membocorkan rahasia (Redactor enforcement)
    @Test
    fun sensitiveTokensInOutputOrErrorAreRedacted() {
        val secretToken = "gsk_abcdefghijklmnop1234567890"
        val result = TermuxBridge.parseResult("", "Error: failed authentication with token: $secretToken", 1)
        assertEquals(TermuxStatus.FAILED, result.status)
        assertFalse("Secret token tidak boleh muncul dalam stderr", result.stderr.contains(secretToken))
        assertTrue("Stderr harus memuat [SECRET]", result.stderr.contains("[SECRET]"))
        assertFalse("Message tidak boleh memuat secret token", result.message.contains(secretToken))
    }

    // 9. Dispatching awal tidak pernah mengklaim SUCCEEDED
    @Test
    fun initialDispatchDoesNotClaimSucceeded() {
        val ctx = createFakeContext(safeMode = true)
        // Command yang ditolak langsung REJECTED
        val rejectedResult = TermuxBridge.execute(ctx, "invalid_command_xyz") { }
        assertEquals(TermuxStatus.REJECTED, rejectedResult.status)
        assertNotEquals(TermuxStatus.SUCCEEDED, rejectedResult.status)
    }

    // 10. Dukungan format SSH: normalisasi otomatis ssh user@host:port menjadi ssh -p port user@host
    @Test
    fun sshCommandSyntaxNormalizationSupportsStandardAndNonStandard() {
        val nonStandard1 = "ssh root@192.168.1.50:2222"
        val normalized1 = TermuxBridge.normalizeCommand(nonStandard1)
        assertEquals("ssh -p 2222 root@192.168.1.50", normalized1)

        val nonStandard2 = "ssh myhost.domain.com:22"
        val normalized2 = TermuxBridge.normalizeCommand(nonStandard2)
        assertEquals("ssh -p 22 myhost.domain.com", normalized2)

        val standard = "ssh -p 22 user@host"
        val normalizedStandard = TermuxBridge.normalizeCommand(standard)
        assertEquals("ssh -p 22 user@host", normalizedStandard)

        val ctx = createFakeContext(safeMode = false)
        val (valid, _) = TermuxBridge.validateCommand(ctx, nonStandard1)
        assertTrue("Format SSH yang dinormalisasi harus valid saat safeMode = false", valid)
    }

    // 11. Verifikasi pemisahan langsung binary dan argumen (Direct Binary Execution Plan)
    @Test
    fun directBinaryExecutionPlanSeparatesBinaryAndArgumentsWithoutShellInterpreter() {
        // Command standar ls -la harus dipetakan ke binary langsung
        val planLs = TermuxBridge.resolveExecutionPlan("ls -la /sdcard")
        assertEquals("/data/data/com.termux/files/usr/bin/ls", planLs.executablePath)
        assertTrue("Direct binary harus true", planLs.isDirectBinary)
        assertEquals(2, planLs.arguments.size)
        assertEquals("-la", planLs.arguments[0])
        assertEquals("/sdcard", planLs.arguments[1])

        // Command uptime tanpa argumen
        val planUptime = TermuxBridge.resolveExecutionPlan("uptime")
        assertEquals("/data/data/com.termux/files/usr/bin/uptime", planUptime.executablePath)
        assertTrue("Uptime adalah direct binary", planUptime.isDirectBinary)
        assertEquals(0, planUptime.arguments.size)

        // Command ssh dengan port dan remote command
        val planSsh = TermuxBridge.resolveExecutionPlan("ssh -p 2222 user@host df -h")
        assertEquals("/data/data/com.termux/files/usr/bin/ssh", planSsh.executablePath)
        assertTrue("SSH adalah direct binary", planSsh.isDirectBinary)
        assertEquals(listOf("-p", "2222", "user@host", "df", "-h"), planSsh.arguments.toList())

        // Command yang secara eksplisit memanggil shell
        val planSh = TermuxBridge.resolveExecutionPlan("sh script.sh")
        assertEquals("/data/data/com.termux/files/usr/bin/sh", planSh.executablePath)
        assertFalse("sh bukan direct binary", planSh.isDirectBinary)
        assertEquals(listOf("script.sh"), planSh.arguments.toList())
    }

    // 12. Normalisasi SSH menjaga argumen flags dan tidak merusak perintah non-SSH atau port invalid
    @Test
    fun sshNormalizationPreservesFlagsAndRejectsCorruptingUnrelatedStrings() {
        // Flags di depan host:port
        val withFlags = "ssh -v -i id_rsa user@server.com:2222 ls -la"
        val normWithFlags = TermuxBridge.normalizeCommand(withFlags)
        assertEquals("ssh -v -i id_rsa -p 2222 user@server.com ls -la", normWithFlags)

        // Host:port tanpa user namun dengan flags
        val hostOnlyWithFlags = "ssh -v host.com:8080"
        val normHostOnly = TermuxBridge.normalizeCommand(hostOnlyWithFlags)
        assertEquals("ssh -v -p 8080 host.com", normHostOnly)

        // Port tidak valid (> 65535) tidak dinormalisasi
        val invalidPort = "ssh user@host:80000"
        assertEquals(invalidPort, TermuxBridge.normalizeCommand(invalidPort))

        // Path bukan port (misalnya :22/path) tidak dinormalisasi
        val pathNotPort = "ssh user@host:22/path"
        assertEquals(pathNotPort, TermuxBridge.normalizeCommand(pathNotPort))

        // Perintah non-ssh dengan titik dua dan port tidak boleh diubah
        val pingCmd = "ping 192.168.1.1:80"
        assertEquals(pingCmd, TermuxBridge.normalizeCommand(pingCmd))

        val echoCmd = "echo user@host:2222"
        assertEquals(echoCmd, TermuxBridge.normalizeCommand(echoCmd))
    }

    // 13. Destructive commands tambahan ditolak
    @Test
    fun additionalDestructiveCommandsAreDetected() {
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf /*"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -fr /"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -r -f /"))
        assertTrue(TermuxBridge.isDestructiveCommand("sudo reboot"))
        assertTrue(TermuxBridge.isDestructiveCommand("su"))
        assertTrue(TermuxBridge.isDestructiveCommand("dd if=/dev/zero of=/dev/sda"))
    }

    // 14. Pengujian negatif: Karakter path traversal (..) dan tab (\t) ditolak secara eksplisit
    @Test
    fun pathTraversalAndTabCharactersAreExplicitlyRejected() {
        val ctx = createFakeContext(safeMode = false)

        val traversalCommands = listOf(
            "cat ../../etc/passwd",
            "ls ../secret",
            "/data/data/com.termux/files/usr/bin/../../bin/sh",
            "cat dir/.."
        )
        for (cmd in traversalCommands) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Path traversal '$cmd' harus ditolak", valid)
            assertTrue("Alasan harus menyebutkan path traversal: $reason", reason.contains("path traversal"))
        }

        val tabCommand = "ls\t-la"
        val (tabValid, tabReason) = TermuxBridge.validateCommand(ctx, tabCommand)
        assertFalse("Karakter tab harus ditolak", tabValid)
        assertTrue("Alasan harus menyebutkan tab: $tabReason", tabReason.contains("tab"))
    }

    // 15. Pengujian negatif: Kutip, path berspasi tidak aman, pipeline, dan redireksi ditolak eksplisit
    @Test
    fun quotesPipelinesRedirectionsAndSubstitutionsRejectedExplicitly() {
        val ctx = createFakeContext(safeMode = false)

        // Path ber-spasi dengan kutip atau escape ditolak karena kutip/backslash adalah shell metacharacters
        val quotedPathCommands = listOf(
            "cat \"my file.txt\"",
            "cat 'my file.txt'",
            "ls my\\ file.txt"
        )
        for (cmd in quotedPathCommands) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Perintah dengan kutip/escape '$cmd' harus ditolak", valid)
            assertTrue("Alasan harus menyebutkan karakter kendali shell: $reason", reason.startsWith("Ditolak: Perintah mengandung karakter kendali shell"))
        }

        // Pipeline, redireksi, dan substitusi perintah
        val shellMetaCommands = listOf(
            "cat file | grep secret",
            "echo 1 > output.txt",
            "cat < input.txt",
            "echo \$(id)",
            "echo `whoami`",
            "ls; pwd",
            "uptime && whoami",
            "{ echo 1; }"
        )
        for (cmd in shellMetaCommands) {
            val (valid, reason) = TermuxBridge.validateCommand(ctx, cmd)
            assertFalse("Metakarakter shell '$cmd' harus ditolak", valid)
            assertTrue("Alasan penolakan harus jelas: $reason", reason.startsWith("Ditolak: Perintah mengandung karakter kendali shell"))
        }
    }

    // 16. Verifikasi shell interpreter diperluas pada resolveExecutionPlan
    @Test
    fun extendedShellInterpretersDetectedInExecutionPlan() {
        val shells = listOf("sh", "bash", "zsh", "dash", "ksh", "csh", "/system/bin/sh", "/bin/sh")
        for (sh in shells) {
            val plan = TermuxBridge.resolveExecutionPlan("$sh script.sh")
            assertFalse("Shell '$sh' tidak boleh dianggap direct binary", plan.isDirectBinary)
            assertEquals(listOf("script.sh"), plan.arguments.toList())
        }
    }
    // 17. Regex perlindungan penghapusan massal harus terinisialisasi dan mengenali target berisiko.
    @Test
    fun massDeleteRegexInitializesAndDetectsDangerousTargets() {
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf \$HOME/*"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf \${HOME}"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf ~/*"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf ~/"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -r /sdcard/*"))
        assertTrue(TermuxBridge.isDestructiveCommand("rm -rf /storage/emulated/0"))

        // Path build/proyek yang spesifik tetap tidak dikategorikan sebagai hapus massal.
        assertFalse(TermuxBridge.isDestructiveCommand("rm -rf ~/app/build"))
    }

}
