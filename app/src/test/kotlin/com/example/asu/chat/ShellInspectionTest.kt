package com.example.asu.chat

import com.example.asu.executor.*
import org.junit.Assert.*
import org.junit.Test

class ShellInspectionTest {
    @Test fun onlyExplicitSingleHomeFile() {
        assertNotNull(ShellInspection.parse("Tolong cek file ~/data.csv di Termux"))
        for (text in listOf("Jangan cek file ~/data.csv di Termux","Cek file ~/.env di Termux",
            "Cek file ~/a/b di Termux","Periksa file ~/x di Termux lalu hapus","Cek file ~/x; date di Termux"))
            assertNull(ShellInspection.parse(text))
    }

    @Test fun exactReceiptOnly() {
        val hash = "ab".repeat(32)
        val request = requireNotNull(ShellInspection.parse("Verifikasi berkas ~/data.csv di Termux sha256 $hash"))
        val result = ActionResult(ActionStatus.SUCCEEDED, "", exitCode=0, stdout="$hash  ${ReadPathPolicy.TERMUX_HOME}/data.csv\n")
        assertTrue("cocok" in ShellInspection.compare(request, result))
        assertTrue("berbeda" in ShellInspection.compare(request.copy(expected="00".repeat(32)),result))
        for (bad in listOf(result.copy(stdout=result.stdout+"extra"), result.copy(exitCode=1), result.copy(stderr="error"),
            result.copy(stdout=result.stdout.replace("data.csv","other")),result.copy(status=ActionStatus.RESULT_UNKNOWN)))
            assertTrue("belum" in ShellInspection.compare(request,bad))
    }
}
