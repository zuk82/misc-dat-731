package com.example.asu.termux

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class ScriptExitTest {
    @get:Rule val home = TemporaryFolder()

    private fun checkExit(script: String, code: Int, setup: String = "", error: String = "") {
        val wrapper = TermuxBridge.scriptWrapper(script)
        assertEquals(script, TermuxBridge.extractWrapperScript(wrapper))
        val plan = TermuxBridge.resolveExecutionPlan(wrapper)
        assertFalse(plan.isDirectBinary)
        val builder = ProcessBuilder("bash", plan.arguments[0], setup + plan.arguments[1])
        builder.environment()["HOME"] = home.root.absolutePath
        val process = builder.start()
        assertTrue(process.waitFor(5, TimeUnit.SECONDS))
        assertEquals(code, process.exitValue())
        val stderr = process.errorStream.bufferedReader().readText().trim()
        if (code == 143) assertFalse(stderr.contains("ASU_CLEANUP_FAILED")) else assertEquals(error, stderr)
        assertEquals("", process.inputStream.bufferedReader().readText())
        if (!setup.startsWith("rm")) assertTrue(home.root.list()!!.isEmpty())
    }

    @Test fun middleFailure() = checkExit("true\nfalse\ntrue",1)
    @Test fun failedPipeline() = checkExit("false | true\ntrue",1)
    @Test fun emptyOutput() = checkExit("true", 0)
    @Test fun originalFailure() = checkExit("echo failed >&2; exit 7", 7, error = "failed")
    @Test fun preparation() = checkExit("exit 0", 9, "chmod() { return 9; }; ")
    @Test fun cleanup() = checkExit("exit 7", 7, "rm() { return 8; }; ", "ASU_CLEANUP_FAILED")
    @Test fun cleanupAfterSuccess() = checkExit("true", 0, "rm() { return 8; }; ", "ASU_CLEANUP_FAILED")
    @Test fun interruption() = checkExit("kill -TERM $$", 143)
}
