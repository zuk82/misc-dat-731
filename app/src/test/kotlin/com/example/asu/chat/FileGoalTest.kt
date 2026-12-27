package com.example.asu.chat

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileGoalTest {
    @Test fun operationWordsInPathsCannotOverrideAnInspection() {
        val lines = listOf(
            "Bandingkan berkas ~/asu-proof.txt dan ~/asu-copy.txt di Termux",
            "Periksa file ~/asu-hapus.txt di Termux",
            "Pilih cadangan yang cocok untuk ~/asu-ubah.txt antara ~/asu-copy.txt dan ~/asu-buat.txt di Termux")
        for (line in lines) {
            assertNotNull(ShellInspection.parse(line))
            assertNull(FileGoal.parse(line))
        }
        val condition = FileGoal.parse("Cek lagi hasil Termux tadi, jika cocok " + lines.last())
        assertEquals(FileGoal.Kind.RECHECK, condition?.kind)
        assertEquals("~/asu-buat.txt", condition?.next?.fallback)
    }
    @Test fun frozenGrammar() {
        val rows = javaClass.getResourceAsStream("/challenge13.tsv")!!.bufferedReader().readLines()
        assertEquals(28, rows.map { it.substringAfter('\t') }.distinct().size)
        for (line in rows) assertEquals(line, line.substringBefore('\t'),
            FileGoal.parse(line.substringAfter('\t'))?.kind?.name)
    }

    @Test fun publicationFailuresArePrivateAndNeverCountAsWrites() {
        val home = Files.createTempDirectory("goal14").toFile()
        val goal = FileGoal.parse("Buat berkas ~/asu-catatan.txt di Termux berisi Kenari")!!
        val create = goal.script(FileGoal.digest("Kenari"))
        val file = File(home,"asu-catatan.txt")
        fun fail(script: String, stage: String, code: Int? = null, cleanup: Boolean = false) {
            val proc = ProcessBuilder("bash","-c",script).apply { environment()["HOME"] = home.path }.start()
            val exit = proc.waitFor()
            assertTrue(exit != 0)
            if (code != null) assertEquals(code, exit)
            assertEquals("", proc.inputStream.bufferedReader().readText())
            assertEquals((if (cleanup) "ASU_CLEANUP_FAILED\n" else "") + "ASU_FILE_$stage\n",
                proc.errorStream.bufferedReader().readText())
        }
        try {
            fail("mktemp(){ return 17; }\n$create", "temporary", 17)
            fail("sha256sum(){ echo secret >&2; return 19; }\n$create", "digest", 19)
            fail(goal.script(FileGoal.digest("lain")), "digest", 45)
            fail("mv(){ return 1; }\n$create", "publish", 1)
            fail("mv(){ return 0; }\n$create", "publish", 46)
            assertFalse(file.exists())
            file.writeText("Rahasia")
            fail(create, "publish")
            assertEquals("Rahasia", file.readText())
            val copy = FileGoal(FileGoal.Kind.COPY, "~/asu-b.txt", goal.path)
            val changed = "cat(){ command cat \"\$@\"; printf baru > asu-catatan.txt; }\n"
            fail(changed + copy.script(FileGoal.digest("Rahasia")), "precondition", 44)
            assertFalse(File(home, "asu-b.txt").exists())
            assertFalse(home.listFiles()!!.any { it.name.startsWith(".asu.") })
            fail("mv(){ return 53; }\nrm(){ return 7; }\n$create", "publish", 53, true)
        } finally { home.deleteRecursively() }
    }

    @Test fun realBashEffectsInPrivateHome() {
        val home = Files.createTempDirectory("file-goal").toFile()
        fun run(script: String, expected: Boolean = true): String {
            val proc = ProcessBuilder("bash","-c",script).apply { environment()["HOME"] = home.path }.start()
            val output = proc.inputStream.bufferedReader().readText()
            assertEquals(script, expected, proc.waitFor() == 0)
            return output
        }
        try {
            val (create, update, copy, delete) = listOf(0,3,6,9).map {
                FileGoal.parse(javaClass.getResourceAsStream("/challenge13.tsv")!!.bufferedReader()
                    .readLines()[it].substringAfter('\t'))!!
            }
            fun check(goal: FileGoal, value: String) {
                val path = goal.path
                assertEquals(value, FileGoal.receipt(path, run(FileGoal.probe(path))))
                assertNull(FileGoal.receipt(path, run(FileGoal.probe(path)).uppercase()))
            }
            val a = FileGoal.digest("Kenari")
            val b = FileGoal.digest("Merak")
            check(create, FileGoal.ABSENT)
            run(create.script(a))
            check(create, a)
            run(create.script(a), false)
            run(update.script(b))
            check(update, b)
            run(update.script(b), false)
            run(copy.script(a), false)
            check(copy, FileGoal.ABSENT)
            run(copy.script(b))
            check(copy, b)
            run(delete.copy(old = a).script(FileGoal.ABSENT), false)
            run(delete.script(FileGoal.ABSENT))
            check(delete, FileGoal.ABSENT)
            run(delete.script(FileGoal.ABSENT), false)
            Files.createSymbolicLink(File(home, copy.path.drop(2)).toPath(), File(home, "missing").toPath())
            run(FileGoal.probe(copy.path), false)
            run(copy.script(b), false)
            check(update, b)
        } finally { home.deleteRecursively() }
    }
}
