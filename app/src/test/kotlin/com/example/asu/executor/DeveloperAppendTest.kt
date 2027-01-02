package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeAction
import com.example.asu.monitor.ModeGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DeveloperAppendTest {
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private fun decodePython(script: String): String {
        val outer = Regex("b64decode\\(\"([A-Za-z0-9+/=]+)\"\\)").find(script)!!.groupValues[1]
        return String(Base64.getDecoder().decode(outer), Charsets.UTF_8)
    }

    @Test
    fun appendScriptOpensInAppendModeWithSymlinkAndSizeGuards() {
        val built = DeveloperWorkspaceScripts.appendFile("~/projects/demo/src/Besar.kt", "bagian kedua\n")
        assertNotNull(built)
        val python = decodePython(built!!.script)
        assertTrue(python.contains("O_APPEND"))
        assertTrue(python.contains("O_NOFOLLOW"))
        assertTrue(python.contains("target symlink rejected"))
        assertTrue(python.contains("file would exceed 1 MB"))
        assertFalse(python.contains("os.replace"))
        assertTrue(built.description.contains("~/projects/demo/src/Besar.kt"))
    }

    @Test
    fun appendRejectsEmptyOversizedAndUnsafePaths() {
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/a.txt", ""))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/a.txt", "x".repeat(DeveloperWorkspacePolicy.MAX_WRITE_BYTES + 1)))
        assertNotNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/a.txt", "x".repeat(DeveloperWorkspacePolicy.MAX_WRITE_BYTES)))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/Download/a.txt", "x"))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/.env", "x"))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/.git/config", "x"))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/../.ssh/id_rsa", "x"))
        assertNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo", "x"))
    }

    @Test
    fun appendIsRejectedWhenAsuIsOffAndDispatchedWhenOn() {
        var dispatched = 0
        val off = DeveloperWorkspaceActionExecutor(
            modeProvider = { AsuMode.OFF },
            dispatchScript = { _, _, _, _, _, _ -> dispatched++; ActionResult(ActionStatus.DISPATCHED, "queued") }
        )
        assertEquals(ActionStatus.REJECTED, off.executeAppend("~/projects/demo/a.txt", "x", context).status)
        assertEquals(0, dispatched)

        val on = DeveloperWorkspaceActionExecutor(
            modeProvider = { AsuMode.ON },
            dispatchScript = { _, _, _, _, _, _ -> dispatched++; ActionResult(ActionStatus.DISPATCHED, "queued") }
        )
        val ok = on.executeAppend("~/projects/demo/a.txt", "tambahan", context)
        assertEquals(ActionStatus.DISPATCHED, ok.status)
        assertEquals(ToolRegistry.APPEND_FILE, ok.action)
        assertEquals(1, dispatched)

        val bad = on.executeAppend("~/.ssh/authorized_keys", "x", context)
        assertEquals(ActionStatus.REJECTED, bad.status)
        assertEquals(1, dispatched)
    }

    @Test
    fun appendIsRegisteredAsynchronousNeverRetriedAndGatedLikeWrite() {
        val def = ToolRegistry.find(ToolRegistry.APPEND_FILE)!!
        assertTrue(def.asynchronous)
        assertEquals(ToolRegistry.RetrySafety.NEVER_AUTO_RETRY, def.retrySafety)
        assertTrue(ToolRegistry.isTermuxBacked(ToolRegistry.APPEND_FILE))
        assertTrue(ToolRegistry.promptSection().contains("appendFile"))
        assertEquals(ModeAction.DEVELOPER_WRITE, ModeGate.forTool("appendFile"))
    }
}
