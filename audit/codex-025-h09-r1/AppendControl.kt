package com.example.asu.executor

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Test

/** Host-only control for the existing generator. Never sent through the Android bridge. */
class AppendControl {
    @Test fun fixture() {
        val root=Files.createTempDirectory("r1-append").toFile()
        try {
            val dir=File(root,"projects/demo").apply { mkdirs() }
            val file=File(dir,"target.txt")
            val other=File(dir,"other.txt")
            val suffix="baru\n"
            val built=requireNotNull(DeveloperWorkspaceScripts.appendFile("~/projects/demo/target.txt",suffix))
            fun append() {
                val proc=ProcessBuilder("bash","-c",built.script).directory(root)
                    .apply { environment()["HOME"]=root.absolutePath }.start()
                check(proc.waitFor(4,TimeUnit.SECONDS) && proc.exitValue()==0)
            }
            file.writeText("awal\n")
            other.writeText("tetap")
            val original=file.readBytes()
            append()
            check(file.readBytes().contentEquals(original+suffix.toByteArray()))
            val once=file.readBytes()
            append()
            val twice=once+suffix.toByteArray()
            check(file.readBytes().contentEquals(twice) && other.readText()=="tetap")
            println("R1 host generator exact_prefix=true identical_suffix_added_twice=true other_unchanged=true")
            // A second writer intervenes between snapshot and action.
            file.appendText("luar\n")
            append()
            check(!file.readBytes().contentEquals(twice+suffix.toByteArray()) && file.readText().endsWith(suffix))
            file.writeBytes(twice+suffix.take(1).toByteArray())
            check(!file.readBytes().contentEquals(twice+suffix.toByteArray()))
            println("R1 host external_change_exit_zero=true suffix_insufficient=true partial_mismatch=true")
        } finally { root.deleteRecursively() }
    }
}
