package com.example.asu.chat

import android.os.SystemClock
import com.example.asu.chat.ReadStrategy.Method.*
import com.example.asu.chat.ReadStrategy.Status.*
import com.example.asu.chat.ReadStrategy.Goal.*
import com.example.asu.ExecutionControl
import java.util.concurrent.Executors
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
class Strategy26Test {
    @Test fun concurrentRevocationAndRollback() {
        val dir=RuntimeEnvironment.getApplication().noBackupFilesDir
        var now=1000L
        var wall=100000L
        fun open(binding:String="s") = StrategyBook(dir,"profile",binding,{now},{wall})
        val book=open()
        book.command("aktif")
        val base=checkNotNull(book.load())
        val pool=Executors.newFixedThreadPool(2)
        try {
            val tasks=listOf(BROADCAST,FILE).map { method ->
                pool.submit<Boolean> { open().learn(base,method,INVALID) }
            }
            check(tasks.count { it.get() }==1)
        } finally { pool.shutdownNow() }
        val first=checkNotNull(open().load())
        check(first.version==base.version+1L)
        val next=if(first.pick(BATTERY)==null) BROADCAST else FILE
        check(book.learn(first,next,TEMPORARY))
        check(book.command("pulihkan").contains("dipulihkan"))
        val restored=checkNotNull(open().load())
        check(restored.version==base.version+3L && restored.pick(next.goal)==null)
        check(open("new").load()!!.pick(BATTERY)==null)
        check(open("new").load()!!.pick(STORAGE)==null)
        wall-=10000
        check(book.load()!!.pick(BATTERY)==null && book.load()!!.pick(STORAGE)==null)
        wall+=10000
        now+=61000
        wall+=61000
        check(book.load()!!.pick(BATTERY)==null && book.load()!!.pick(STORAGE)==null)
        book.command("cabut")
        check(!book.learn(restored,FILE,INVALID))
        check(!book.load()!!.enabled)
        book.command("aktif")
        check(!book.command("pulihkan").contains("dipulihkan"))
        check(book.learn(book.load()!!,FILE,INVALID))
        book.command("hapus")
        check(open().load()!!.pick(STORAGE)==null)
        check(!book.command("pulihkan").contains("dipulihkan"))
        val blocked=java.io.File(dir,"blocked").apply { writeText("fixture") }
        val broken=StrategyBook(blocked,"profile","s",{now},{wall})
        check(broken.load()==null && !broken.learn(base,FILE,INVALID))
    }

    @Test fun permissionDenialCannotSwitchMethods() {
        var attempts=0
        val result=ReadStrategy().read<Int>(STORAGE,ExecutionControl.Ticket("rev","fixture"),{true},setOf(STAT,FILE)) {
            attempts++
            throw SecurityException()
        }
        check(result==null && attempts==1)
    }
}
