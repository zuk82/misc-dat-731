package com.example.asu.chat

import android.os.Looper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.ThreadContextElement
import org.json.JSONArray
import java.util.concurrent.*
import java.util.concurrent.atomic.*
import kotlin.coroutines.CoroutineContext

/** Below Room's QueryInterceptor, so "end" means the framework call returned. */
internal class OuterSql30(val case: String) {
    val trace = JSONArray()
    val start = System.nanoTime()
    val selects = AtomicInteger()
    val writes = AtomicInteger()
    val mainSql = AtomicInteger()
    val round = ThreadLocal<Int>()
    val reads = ConcurrentHashMap<Int, ConcurrentHashMap<String, AtomicInteger>>()
    val writer = ThreadLocal<Boolean>()
    var delayed:(()->Unit)?=null
    val reading=CountDownLatch(1)
    val readDone=CountDownLatch(1)
    val outside = ThreadLocal<Boolean>()
    val inGap = CompletableFuture<Unit>()
    val release = CountDownLatch(1)
    val empty = AtomicBoolean()
    val conflictOwner = AtomicReference<String>()
    val resumed = AtomicBoolean()
    val inserted = AtomicBoolean()
    val updated = AtomicBoolean()
    val lostEnd = AtomicBoolean()
    val history = AtomicBoolean()
    val number = AtomicInteger()
    val ids = ConcurrentHashMap<String,String>()
    private val live = ConcurrentHashMap<Long,String>()
    private val counter = AtomicInteger()
    private val depth = ThreadLocal.withInitial { 0 }
    private val tx = ThreadLocal<Int>()
    fun time() = (System.nanoTime()-start)/1000
    @Synchronized fun log(k:String, v:Any="") {
        trace.put(JSONArray(listOf(time(),k,v,Thread.currentThread().id,tx.get() ?: 0,depth.get())))
    }
    fun atOffer() {
        check(Looper.myLooper()==Looper.getMainLooper())
        log("active",live.values.sorted().joinToString())
        check("sender" !in live.values)
    }
    // Main may finish the rejected offer before dispatch returns. In that
    // case the sender reaches awaitWriters without another context install.
    // Sample rejection on worker suspension, never on Main or the losing job.
    val turn = object:ThreadContextElement<Boolean> {
        override val key = object:CoroutineContext.Key<ThreadContextElement<Boolean>> {}
        override fun updateThreadContext(context:CoroutineContext):Boolean =
            Looper.myLooper()!=Looper.getMainLooper()
        override fun restoreThreadContext(context:CoroutineContext,oldState:Boolean) {
            if (!oldState || !empty.get() || case=="longWriter") return
            if (case.endsWith("Race") && context[kotlinx.coroutines.CoroutineName]?.name != conflictOwner.get()) return
            if (resumed.compareAndSet(false,true)) {
                log("yield")
                release.countDown()
            }
        }
    }
    fun factory(handle:Int)=SupportSQLiteOpenHelper.Factory { config ->
        val helper=FrameworkSQLiteOpenHelperFactory().create(config)
        object:SupportSQLiteOpenHelper by helper {
            override val writableDatabase get()=wrap(helper.writableDatabase,handle)
            override val readableDatabase get()=wrap(helper.readableDatabase,handle)
        }
    }
    private fun wrap(db:SupportSQLiteDatabase, handle:Int)=object:SupportSQLiteDatabase by db {
        private fun enter(mode:String) {
            if(depth.get()==0) {
                tx.set(counter.incrementAndGet())
                val kind=when {
                    writer.get()==true -> "B"
                    Thread.currentThread().stackTrace.any { it.className.startsWith("androidx.room.InvalidationTracker") } -> "refresh"
                    else -> "sender"
                }
                live[Thread.currentThread().id]=kind
            }
            depth.set(depth.get()+1)
            if(writer.get()==true) log("begin", "$handle/$mode")
        }
        override fun beginTransaction() { db.beginTransaction(); enter("exclusive") }
        override fun beginTransactionNonExclusive() { db.beginTransactionNonExclusive(); enter("wal") }
        override fun setTransactionSuccessful() {
            db.setTransactionSuccessful()
            if(writer.get()==true) log("success")
        }
        override fun endTransaction() {
            db.endTransaction()
            val outer=!db.inTransaction()
            val b=writer.get()==true
            if(b || history.get()) log("end","$handle/$outer")
            depth.set(depth.get()-1)
            check(outer==(depth.get()==0))
            if (outer) {
                live.remove(Thread.currentThread().id)
                tx.remove()
                if ((b && case=="endFailure" && updated.get() ||
                    case=="commitUnknown" && history.get() && !b && Thread.currentThread().stackTrace.none {
                        it.className.startsWith("androidx.room.InvalidationTracker")
                    }) && lostEnd.compareAndSet(false,true)) {
                    log("ambiguous",if(b) "B" else "history")
                    throw LostEnd()
                }
            }
        }
    }
    class LostEnd: IllegalStateException("injected after delegate end")
    fun query(handle:Int,q:String,args:List<Any?>) {
        if(Looper.myLooper()==Looper.getMainLooper()) mainSql.incrementAndGet()
        val sql=q.trim().uppercase()
        val op=sql.substringBefore(' ')
        val b=writer.get()==true
        val table=when {
            "PLANNER_TASKS" in sql -> "P"
            "MESSAGES" in sql -> "H"
            "ROOM_TABLE_MODIFICATION" in sql -> "R"
            else -> "X"
        }
        if(op=="SELECT") {
            selects.incrementAndGet()
            val id=if(table=="P") (args.firstOrNull() as? String)?.let { ids[it] ?: "A" } ?: "*" else "-"
            val n=round.get()
            if(n!=null && table=="P") reads.computeIfAbsent(n){ConcurrentHashMap()}
                .computeIfAbsent(id){AtomicInteger()}.incrementAndGet()
            log("q","$handle/$table/$id/"+when {
                b -> "B"
                outside.get()==true -> "outside"
                n!=null -> "v$n"
                else -> "other"
            })
            if(outside.get()==true && table=="P") {
                reading.countDown()
                check(readDone.await(5,TimeUnit.SECONDS))
            }
            if(n!=null && table=="P") delayed?.let { delayed=null; it() }
            if(b && inserted.get() && !updated.get() && !inGap.isDone) {
                check(depth.get()>0)
                log("gap")
                inGap.complete(Unit)
                check(release.await(12,TimeUnit.SECONDS)) { "sender never suspended" }
                log("released")
            }
        } else if (op in listOf("INSERT","DELETE","UPDATE")) {
            if(table!="R") writes.incrementAndGet()
            log("w","$handle/$op/$table/"+if(b) "B" else "other")
            if (b && table=="P") {
                if(op=="INSERT") inserted.set(true)
                if(op=="UPDATE") updated.set(true)
            }
            if(case=="commitUnknown" && op=="INSERT" && table=="H") history.set(true)
        }
    }
}
