package com.example.asu.chat

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.sqlite.db.*
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.asu.memory.AppDatabase
import com.example.asu.planner.PlannerEntity
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.lang.reflect.*
import java.util.concurrent.atomic.AtomicInteger

/** Diagnostic only. The factory is between SearchWrites and Android SQLite.
 * Its independent ledger pairs mutations with physical ends on each session. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33], application=android.app.Application::class)
class Probe30 {
    private class Meter(val id:Int):SupportSQLiteOpenHelper.Factory {
        val start=AtomicInteger()
        val end=AtomicInteger()
        val single=AtomicInteger()
        var failEnd=false
        val active=ThreadLocal<Int>()
        private fun event(s:String)=println("PROBE $id "+Thread.currentThread().id+" "+s)
        private fun write(db:SupportSQLiteDatabase,op:String) {
            if(!db.inTransaction()) {
                single.incrementAndGet()
                event("single $op")
            } else {
                if(active.get()==null) {
                    active.set(start.incrementAndGet())
                    event("register "+active.get())
                }
                event("write "+active.get()+" "+op)
            }
        }
        private fun invoke(target:Any,method:Method,args:Array<out Any?>?):Any?=try {
            method.invoke(target,*(args ?: emptyArray()))
        } catch(e:InvocationTargetException) { throw e.targetException }
        private inline fun <reified T> proxy(handler:InvocationHandler)=
            Proxy.newProxyInstance(T::class.java.classLoader,arrayOf(T::class.java),handler) as T
        private fun watch(db:SupportSQLiteDatabase)=proxy<SupportSQLiteDatabase> { _,m,args ->
            val op=m.name
            val planner=args?.firstOrNull().toString().contains("planner_tasks",true)
            if(planner && op in listOf("execSQL","update","delete","insert")) write(db,op)
            val result=invoke(db,m,args)
            if(op=="compileStatement" && planner) {
                val stmt=checkNotNull(result)
                return@proxy proxy<SupportSQLiteStatement> { _,call,a ->
                    if(call.name.startsWith("execute")) write(db,call.name)
                    invoke(stmt,call,a)
                }
            }
            if(op.startsWith("beginTransaction")) event("$op "+db.inTransaction())
            if(op=="endTransaction" && active.get()!=null) {
                if(db.inTransaction()) event("nested "+active.get())
                else {
                    event((if(failEnd) "unconfirmed " else "finished ")+active.get())
                    end.incrementAndGet()
                    active.remove()
                    if(failEnd) { failEnd=false; throw Unconfirmed() }
                }
            }
            result
        }
        override fun create(configuration:SupportSQLiteOpenHelper.Configuration):SupportSQLiteOpenHelper {
            val raw=FrameworkSQLiteOpenHelperFactory().create(configuration)
            return object:SupportSQLiteOpenHelper by raw {
                override val writableDatabase get()=watch(raw.writableDatabase)
                override val readableDatabase get()=watch(raw.readableDatabase)
            }
        }
    }
    private class Unconfirmed:RuntimeException()
    @Test fun boundaries()= runBlocking(Dispatchers.IO) {
        val ctx=RuntimeEnvironment.getApplication()
        val name="isolated-probe-"+System.nanoTime()
        val meters=listOf(Meter(1),Meter(2))
        val stores=meters.map { Room.databaseBuilder(ctx,AppDatabase::class.java,name).openHelperFactory(it).build() }
        val row=PlannerEntity("B","cek","READY","[]")
        stores.first().plannerDao().insertTaskIfAbsent(row)
        for((i,db) in stores.withIndex()) {
            val m=meters[i]
            val helper=db.openHelper
            check(helper===db.openHelper && helper.writableDatabase!==helper.writableDatabase)
            val sql=helper.writableDatabase
            val read=helper.readableDatabase
            val cached=sql.compileStatement("UPDATE planner_tasks SET priority=priority+1 WHERE taskId='B'")
            val before=m.start.get()
            val singles=m.single.get()
            cached.executeUpdateDelete()
            val old=db.plannerDao().getTask("B")!!
            for(wal in listOf(false,true)) {
                if(wal) sql.beginTransactionNonExclusive() else sql.beginTransaction()
                cached.execute()
                val ticket=checkNotNull(m.active.get())
                read.beginTransaction()
                cached.executeUpdateDelete()
                read.execSQL("UPDATE planner_tasks SET priority=priority WHERE taskId=?",arrayOf("B"))
                read.setTransactionSuccessful()
                read.endTransaction()
                check(ticket==m.active.get() && sql.inTransaction())
                helper.writableDatabase.update("planner_tasks",SQLiteDatabase.CONFLICT_ABORT,
                    ContentValues().apply { put("priority",old.priority+2) },"taskId=?",arrayOf("B"))
                read.delete("planner_tasks","taskId=?",arrayOf("absent"))
                check(runCatching { sql.insert("planner_tasks",SQLiteDatabase.CONFLICT_ABORT,
                    ContentValues().apply { put("taskId","not-complete") }) }.isFailure)
                if(wal) read.setTransactionSuccessful()
                check(m.active.get()==ticket)
                helper.writableDatabase.endTransaction()
                check(m.active.get()==null)
                check(db.plannerDao().getTask("B")!!.priority==old.priority+if(wal) 2 else 0)
            }
            // Repeat a statement on the Room transaction thread, including child DAO writes.
            val snapshot=db.plannerDao().getTask("B")!!
            db.withTransaction {
                check(db.plannerDao().insertTaskIfAbsent(row.copy(taskId="child$i"))>=0)
                check(db.plannerDao().compareAndSet(snapshot,snapshot)==1)
                cached.execute()
                check(m.active.get()!=null)
            }
            val after=db.plannerDao().getTask("B")!!
            val entered=CompletableDeferred<Unit>()
            val job=launch {
                db.withTransaction {
                    cached.execute()
                    entered.complete(Unit)
                    awaitCancellation()
                }
            }
            entered.await()
            job.cancelAndJoin()
            check(db.plannerDao().getTask("B")==after)
            sql.beginTransaction()
            sql.execSQL("UPDATE planner_tasks SET priority=priority")
            m.failEnd=true
            check(runCatching { read.endTransaction() }.exceptionOrNull() is Unconfirmed)
            check(!sql.inTransaction() && m.active.get()==null)
            sql.beginTransaction()
            check(sql.inTransaction())
            sql.endTransaction()
            cached.execute()
            cached.close()
            check(m.start.get()-before==5 && m.start.get()==m.end.get() && m.single.get()-singles==2)
            println("PAIRED ${i+1} delta=5 total=${m.start.get()} ends=${m.end.get()} autocommit=2")
        }
        stores.forEach { it.close() }
        ctx.deleteDatabase(name)
        Unit
    }
}
