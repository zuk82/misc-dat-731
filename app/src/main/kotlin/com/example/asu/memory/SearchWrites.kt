package com.example.asu.memory

import android.content.ContentValues
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteStatement
import com.example.asu.core.SearchPublication

/**
 * Cover all AppDatabase handles, including raw maintenance SQL, Room's generated
 * clearAllTables and cached statements. Invalidate on execution, not compilation.
 * Every searchSnapshot takes a SQLite writer transaction, including in WAL mode.
 * It therefore sees any earlier writer's commit or rollback before reading. A
 * concurrent or later statement invalidates the interval before touching SQLite.
 */
internal class SearchWrites(private val helper: SupportSQLiteOpenHelper) : SupportSQLiteOpenHelper by helper {
    override val writableDatabase: SupportSQLiteDatabase get() = Observed(helper.writableDatabase)
    override val readableDatabase: SupportSQLiteDatabase get() = Observed(helper.readableDatabase)

    // Room may use a fresh facade for every access. The SQLite session
    // belongs to the helper and transaction thread, including nested DAO calls.
    private class Writer(var confirmed: Boolean = true)
    private val writer = ThreadLocal<Writer>()

    private fun finish(confirmed: Boolean) {
        writer.remove()
        SearchPublication.transactionEnded(confirmed)
    }

    private inner class Observed(private val db: SupportSQLiteDatabase) : SupportSQLiteDatabase by db {
        private inline fun <T> mutate(operation: () -> T): T = SearchPublication.plannerWrite {
            // Test at execution, including when Room reuses a cached statement
            // compiled outside the transaction or on another thread.
            if (db.inTransaction() && writer.get() == null) {
                writer.set(Writer())
                SearchPublication.transactionStarted()
            }
            operation()
        }

        override fun endTransaction() {
            val active = writer.get() ?: return db.endTransaction()
            try {
                db.endTransaction()
                if (!db.inTransaction()) finish(active.confirmed)
            } catch (failure: Throwable) {
                // A nested failure can leave the parent open. Quarantine that
                // group through the real outer end, even if the caller recovers.
                active.confirmed = false
                if (writer.get() != null && !runCatching { db.inTransaction() }.getOrDefault(false)) {
                    finish(false)
                }
                throw failure
            }
        }

        private inline fun <T> writing(sql: String, operation: () -> T): T =
            if (sql.contains("planner_tasks", ignoreCase = true)) mutate(operation)
            else operation()

        override fun compileStatement(sql: String): SupportSQLiteStatement {
            val statement = db.compileStatement(sql)
            if (!sql.contains("planner_tasks", ignoreCase = true)) return statement
            return object : SupportSQLiteStatement by statement {
                override fun execute() = mutate { statement.execute() }
                override fun executeInsert() = mutate { statement.executeInsert() }
                override fun executeUpdateDelete() = mutate { statement.executeUpdateDelete() }
            }
        }

        override fun execSQL(sql: String) = writing(sql) { db.execSQL(sql) }
        override fun execSQL(sql: String, bindArgs: Array<out Any?>) = writing(sql) { db.execSQL(sql, bindArgs) }
        override fun insert(table: String, conflictAlgorithm: Int, values: ContentValues) =
            writing(table) { db.insert(table, conflictAlgorithm, values) }
        override fun update(table: String, conflictAlgorithm: Int, values: ContentValues, whereClause: String?,
                            whereArgs: Array<out Any?>?) =
            writing(table) { db.update(table, conflictAlgorithm, values, whereClause, whereArgs) }
        override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?) =
            writing(table) { db.delete(table, whereClause, whereArgs) }
    }
}
