package com.example.asu.chat

import com.example.asu.executor.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShellComparisonTest {
    @Test fun explicitPairOnly() {
        val text = "Coba bandingkan berkas ~/laporan.csv dengan ~/arsip.csv di Termux"
        assertEquals("~/arsip.csv", ShellInspection.parse(text)?.other)
        for (value in listOf("laporan.csv", ".ssh", "id_rsa", "a;pwd", "../a", "a b", "x/y"))
            assertNull(ShellInspection.parse(text.replace("arsip.csv", value)))
        assertNull(ShellInspection.parse("Jangan $text"))
        assertNull(ShellInspection.parse("$text lalu hapus"))
    }

    private fun compare(vararg values: Char): String = runBlocking {
        var count = 0
        val reply = ShellInspection.comparePair("~/a", "~/b") { command, step ->
            val path = if (count % 2 == 0) "a" else "b"
            assertEquals("sha256sum ~/$path", command)
            assertEquals("digest-${count+1}", step)
            when (val value = values[count++]) {
                '?' -> null
                '!' -> ActionResult(ActionStatus.NEED_APPROVAL, "")
                else -> ActionResult(ActionStatus.SUCCEEDED, "", exitCode=0,
                    stdout="${value.toString().repeat(64)}  ${ReadPathPolicy.TERMUX_HOME}/$path\n")
            }
        }
        assertEquals(values.size, count)
        reply
    }

    @Test fun stableReceiptsRequired() {
        assertTrue("cocok" in compare('a','a','a','a'))
        assertTrue("berbeda" in compare('a','b','a','b'))
        assertTrue("berubah" in compare('a','a','b'))
        assertTrue("berubah" in compare('a','a','a','b'))
    }

    @Test fun uncertainOrDeniedStopsDependencyChain() {
        assertTrue("belum pasti" in compare('?'))
        assertTrue("belum pasti" in compare('a','x'))
        assertTrue("izin" in compare('a','!'))
        assertTrue("belum pasti" in compare('a','a','a','?'))
    }
}
