package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperWorkspacePolicyTest {
    @Test
    fun acceptsOnlyExplicitWorkspaceRoots() {
        assertTrue(DeveloperWorkspacePolicy.validateWorkspacePath("~/projects/sample/src/Main.kt").valid)
        assertTrue(DeveloperWorkspacePolicy.validateWorkspacePath("~/asu-workspace/new-project/README.md").valid)
        assertTrue(DeveloperWorkspacePolicy.validateWorkspacePath("~/workspace/demo").valid)
        assertFalse(DeveloperWorkspacePolicy.validateWorkspacePath("~/analisis_apk/sample.txt").valid)
        assertFalse(DeveloperWorkspacePolicy.validateWorkspacePath("/sdcard/Download/sample.txt").valid)
    }

    @Test
    fun rejectsTraversalSecretsAndGitInternals() {
        listOf(
            "~/projects/../.ssh/id_rsa",
            "~/projects/app/.env",
            "~/projects/app/.env.production",
            "~/projects/app/.git/config",
            "~/projects/app/.aws/credentials",
            "~/projects/app/keys/release.jks",
            "~/projects/app/keys/certificate.pem",
            "~/projects/app/../other.txt"
        ).forEach { path ->
            assertFalse("Harus ditolak: $path", DeveloperWorkspacePolicy.validateWorkspacePath(path).valid)
        }
    }

    @Test
    fun rejectsInvalidAndOversizedPaths() {
        assertFalse(DeveloperWorkspacePolicy.validateWorkspacePath("").valid)
        assertFalse(DeveloperWorkspacePolicy.validateWorkspacePath("~/projects/").valid)
        assertFalse(DeveloperWorkspacePolicy.validateWorkspacePath("~/projects/" + "a".repeat(400)).valid)
        assertFalse(DeveloperWorkspacePolicy.validateRelativePath("../secret.txt").valid)
        assertFalse(DeveloperWorkspacePolicy.validateRelativePath(".git/config").valid)
        assertTrue(DeveloperWorkspacePolicy.validateRelativePath("app/src/Main.kt").valid)
    }

    @Test
    fun gitCommandAllowlistIsNarrowAndUsesArgumentLists() {
        assertEquals(listOf("status", "--short", "--branch"), DeveloperWorkspacePolicy.parseGitRequest("status")?.arguments)
        assertEquals(listOf("add", "--", "app/src/Main.kt"), DeveloperWorkspacePolicy.parseGitRequest("add app/src/Main.kt")?.arguments)
        assertEquals(listOf("commit", "-m", "Perbaiki tampilan"), DeveloperWorkspacePolicy.parseGitRequest("commit Perbaiki tampilan")?.arguments)
        assertTrue(DeveloperWorkspacePolicy.parseGitRequest("push")!!.mutatesRepository)
        assertTrue(DeveloperWorkspacePolicy.parseGitRequest("pull")!!.mutatesRepository)
        assertFalse(DeveloperWorkspacePolicy.parseGitRequest("status")!!.mutatesRepository)
        listOf("reset --hard", "rebase main", "checkout -- .", "add ../.env", "push --force", "commit x\nrm -rf ~", "git status", "remotes").forEach {
            assertNull("Perintah harus ditolak: $it", DeveloperWorkspacePolicy.parseGitRequest(it))
        }
    }

    @Test
    fun testCommandAllowlistAcceptsKnownTestRunnersOnly() {
        assertNotNull(DeveloperWorkspacePolicy.parseTestCommand("gradle testDebugUnitTest"))
        assertNotNull(DeveloperWorkspacePolicy.parseTestCommand("pytest"))
        assertNotNull(DeveloperWorkspacePolicy.parseTestCommand("npm test"))
        assertNotNull(DeveloperWorkspacePolicy.parseTestCommand("go test"))
        assertNull(DeveloperWorkspacePolicy.parseTestCommand("gradle test; rm -rf ~"))
        assertNull(DeveloperWorkspacePolicy.parseTestCommand("npm install"))
        assertNull(DeveloperWorkspacePolicy.parseTestCommand("python3 -c 'print(1)'"))
    }
}
