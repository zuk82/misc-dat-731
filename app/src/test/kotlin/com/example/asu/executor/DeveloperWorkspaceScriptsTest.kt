package com.example.asu.executor

import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperWorkspaceScriptsTest {
    @Test
    fun writeFileAcceptsWorkspaceAndKeepsUserContentOutOfShellSource() {
        val secretLikeText = "println(\"hello\") ; echo not-shell"
        val built = DeveloperWorkspaceScripts.writeFile("~/projects/demo/src/Main.kt", secretLikeText)
        assertNotNull(built)
        val script = built!!.script
        assertFalse(script.contains(secretLikeText))
        assertTrue(script.startsWith("python3 -c "))
        assertTrue(script.contains("b64decode"))
        assertTrue(built.description.contains("backup"))
        val encodedPython = script.substringAfter("b64decode(\"").substringBefore("\"))")
        val python = String(Base64.getDecoder().decode(encodedPython), Charsets.UTF_8)
        assertTrue(python.contains("os.path.islink"))
        assertTrue(python.contains("shutil.copy2"))
        assertTrue(python.contains("os.replace"))
    }

    @Test
    fun writeFileRejectsSensitivePathsAndOversizedContent() {
        assertNull(DeveloperWorkspaceScripts.writeFile("~/projects/demo/.env", "x"))
        assertNull(DeveloperWorkspaceScripts.writeFile("~/projects/demo/keys/release.jks", "x"))
        assertNull(DeveloperWorkspaceScripts.writeFile("~/projects/demo/src/Main.kt", "x".repeat(DeveloperWorkspacePolicy.MAX_WRITE_BYTES + 1)))
    }

    @Test
    fun gitAndTestScriptsUseFixedAllowlistedArguments() {
        val gitRequest = DeveloperWorkspacePolicy.parseGitRequest("status")!!
        val git = DeveloperWorkspaceScripts.git("~/projects/demo", gitRequest) ?: error("Git script should be built")
        val encodedPython = git.script.substringAfter("b64decode(\"").substringBefore("\"))")
        val python = String(Base64.getDecoder().decode(encodedPython), Charsets.UTF_8)
        assertTrue(python.contains("allowed_env="))
        assertTrue(python.contains("GIT_TERMINAL_PROMPT"))
        assertTrue(python.contains("TemporaryFile"))
        assertFalse(git.script.contains("git status"))

        assertNotNull(DeveloperWorkspaceScripts.tests("~/projects/demo", "gradle testDebugUnitTest"))
        assertNull(DeveloperWorkspaceScripts.tests("~/projects/demo", "gradle test; rm -rf ~"))
        assertNull(DeveloperWorkspaceScripts.tests("~/projects/demo", "python3 -c print(1)"))
    }

    @Test
    fun gitMutationRequestsRemainNarrowAndMarked() {
        val add = DeveloperWorkspacePolicy.parseGitRequest("add app/src/Main.kt")
        assertNotNull(add)
        assertTrue(add!!.mutatesRepository)
        assertNull(DeveloperWorkspacePolicy.parseGitRequest("push --force"))
        assertNull(DeveloperWorkspacePolicy.parseGitRequest("reset --hard"))
    }
}
