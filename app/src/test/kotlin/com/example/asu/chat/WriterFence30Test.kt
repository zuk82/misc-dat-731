package com.example.asu.chat

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.example.asu.core.SearchPublication
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.SearchWrites
import kotlinx.coroutines.*
import java.util.concurrent.Executors
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercises the actual production facade independently of diagnostic SQL callbacks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],application=android.app.Application::class)
class WriterFence30Test {
    private val ctx=RuntimeEnvironment.getApplication()
    private val update="UPDATE planner_tasks SET priority=priority WHERE taskId='absent'"
    private fun exercise(block:suspend CoroutineScope.(SupportSQLiteOpenHelper,SupportSQLiteOpenHelper)->Unit) =
        // Unlike Room.withTransaction, raw SQLite calls do not pin a coroutine
        // across cancelAndJoin(). Keep the session on the original worker.
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { worker ->
            runBlocking(worker) {
                val names=List(2) { "fence-$it-"+System.nanoTime() }
                val db=names.map { AppDatabase.create(ctx,it) }
                try {
                    db.forEach { it.openHelper.writableDatabase }
                    withTimeout(8000) { block(db[0].openHelper,db[1].openHelper) }
                    check(SearchPublication.awaitWriters())
                } finally {
                    db.forEach { it.close() }
                    names.forEach { ctx.deleteDatabase(it) }
                }
            }
        }

    @Test fun twoHelpersOneThread()=exercise { one,two ->
        // Separate files permit simultaneous writers on the same thread.
        val a=one.writableDatabase
        val b=two.writableDatabase
        val compiled=a.compileStatement(update)
        check(SearchPublication.awaitWriters())
        val owner=Thread.currentThread()
        a.beginTransaction()
        check(SearchPublication.awaitWriters()) // read-only
        compiled.executeUpdateDelete()
        val first=async(start=CoroutineStart.UNDISPATCHED) { SearchPublication.awaitWriters() }
        check(!first.isCompleted && SearchPublication.observe()())
        b.beginTransactionNonExclusive()
        b.execSQL(update)
        val rival=async(start=CoroutineStart.UNDISPATCHED) { SearchPublication.awaitWriters() }
        check(!rival.isCompleted)
        rival.cancelAndJoin()
        check(Thread.currentThread()===owner)
        a.beginTransaction()
        val before=SearchPublication.observe()
        compiled.execute()
        check(!before())
        a.setTransactionSuccessful()
        one.readableDatabase.endTransaction()
        check(a.inTransaction() && !first.isCompleted)
        a.setTransactionSuccessful()
        one.writableDatabase.endTransaction()
        check(!a.inTransaction() && b.inTransaction() && !first.isCompleted)
        two.readableDatabase.endTransaction()
        check(first.await())
        val idle=SearchPublication.observe()
        compiled.execute()
        compiled.close()
        check(!idle() && SearchPublication.awaitWriters())
        println("FENCE30|twoHelpers|nested,commit,rollback,autocommit|cancelled=1|notified=1")
    }

    @Test fun finalizerThrowsBeforeAndAfter()=exercise { one,_ ->
        // Inject below the outer observer. Use a new, unobserved framework
        // helper to avoid registration through two instrumentation layers.
        val raw=SearchWrites::class.java.getDeclaredField("helper").run {
            isAccessible=true
            get(one) as SupportSQLiteOpenHelper
        }
        for(mode in listOf("before","nested","after","inspect")) {
            val db=raw.writableDatabase
            var fault=true
            var ended=false
            val delegated=object:SupportSQLiteDatabase by db {
                override fun endTransaction() {
                    if(fault && mode=="before") { fault=false; throw Fault() }
                    db.endTransaction()
                    ended=true
                    if(fault && mode in setOf("after","nested")) { fault=false; throw Fault() }
                }
                override fun inTransaction():Boolean {
                    if(ended && mode=="inspect") throw Fault()
                    return db.inTransaction()
                }
            }
            val observed=SearchWrites(object:SupportSQLiteOpenHelper by raw {
                override val writableDatabase get()=delegated
            })
            val handle=observed.writableDatabase
            val delivery=SearchHandoff { true }
            handle.beginTransaction()
            if(mode=="nested") handle.beginTransaction()
            handle.execSQL(update)
            val joined=async(start=CoroutineStart.UNDISPATCHED) { SearchPublication.awaitWriters() }
            check(!joined.isCompleted)
            check(runCatching { observed.writableDatabase.endTransaction() }.exceptionOrNull() is Fault)
            if(mode in setOf("before","nested")) {
                check(db.inTransaction() && !joined.isCompleted)
                handle.endTransaction()
            }
            check(!db.inTransaction() && !joined.await() && !delivery.current())
            var calls=0
            check(!delivery.send { calls++; SearchHandoff.Outcome.ACCEPTED } && calls==0)
            check(SearchHandoff { true }.send { check(it()); SearchHandoff.Outcome.ACCEPTED })
            println("FENCE30|$mode|signal=false|stale=0|fresh=1")
        }
    }

    @Test fun failureBetweenConflictAndAwait()=exercise { _,_ ->
        val handoff=SearchHandoff { true }
        var attempts=0
        check(!handoff.send {
            attempts++
            SearchPublication.transactionStarted()
            SearchPublication.plannerWrite { Unit }
            SearchPublication.transactionEnded(false)
            SearchHandoff.Outcome.CONFLICT
        })
        check(attempts==1 && SearchPublication.awaitWriters())
        println("FENCE30|beforeAwait|attempts=1|leaks=0")
    }
    private class Fault:RuntimeException()
}
