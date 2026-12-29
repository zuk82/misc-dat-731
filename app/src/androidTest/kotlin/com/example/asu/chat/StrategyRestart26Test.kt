package com.example.asu.chat

import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.ExecutionControl
import com.example.asu.chat.ReadStrategy.*
import com.example.asu.chat.ReadStrategy.Method.*
import org.junit.Test

/** Only run against a disposable AVD. Android storage, synthetic probe faults. */
class StrategyRestart26Test {
    @Test fun restart() {
        val test=InstrumentationRegistry.getInstrumentation()
        val ctx=test.targetContext
        val phase=InstrumentationRegistry.getArguments().getString("strategy26")
        check(phase=="before" || phase=="after")
        val first=phase=="before"
        val pid=java.io.File(ctx.noBackupFilesDir,"fixture26.pid")
        if(first) pid.writeText(android.os.Process.myPid().toString())
        else check(pid.readText()!=android.os.Process.myPid().toString())
        val book=StrategyBook(ctx.noBackupFilesDir,"fixture26","fixture")
        val ticket=ExecutionControl.Ticket("fixture","local")
        for (pair in listOf(PROPERTY to BROADCAST,STAT to FILE)) {
            val trace=mutableListOf<Method>()
            val strategy=ReadStrategy()
            val state=checkNotNull(book.load())
            strategy.preferred=state.pick(pair.first.goal)
            val fresh=if(first) 18 else 35
            val result=strategy.read<Int>(pair.first.goal,ticket,{true},setOf(pair.first,pair.second)) {
                trace.add(it)
                if(it==pair.first) Sample(Status.INVALID) else Sample(Status.VERIFIED,fresh)
            }
            check(result==fresh)
            if(first) {
                check(trace==listOf(pair.first,pair.second))
                check(book.learn(state,pair.second,Status.INVALID))
            } else check(trace==listOf(pair.second))
        }
        if(!first) {
            book.command("hapus")
            check(book.load()!!.pick(Goal.BATTERY)==null && book.load()!!.pick(Goal.STORAGE)==null)
            pid.delete()
        }
    }
}
