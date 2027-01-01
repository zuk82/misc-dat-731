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
    private companion object {
        // Exact closed Room CAS, including predicates and placeholders. Any
        // statement change, raw write or unknown binding uses the global fence.
        const val PRIORITY = "UPDATE planner_tasks SET priority = ?, updated_at = ? WHERE taskId = ? " +
            "AND status = ? AND status IN ('PLANNED', 'READY') AND priority = ? AND updated_at = ? " +
            "AND steps_json = ? AND current_step_index = ? AND stage_chain_state = ?"
    }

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
        private inline fun <T> mutate(task: String? = null, operation: () -> T): T {
            if (task == null) return SearchPublication.plannerWrite { tracked(operation) }
            return SearchPublication.priorityWrite(task) { tracked(operation) }
        }

        private inline fun <T> tracked(operation: () -> T): T {
            // Test at execution, including when Room reuses a cached statement
            // compiled outside the transaction or on another thread.
            if (db.inTransaction() && writer.get() == null) {
                writer.set(Writer())
                SearchPublication.transactionStarted()
            }
            return operation()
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
            if (sql.contains("planner_tasks", ignoreCase = true)) mutate(operation=operation)
            else operation()

        override fun compileStatement(sql: String): SupportSQLiteStatement {
            val statement = db.compileStatement(sql)
            if (!sql.contains("planner_tasks", ignoreCase = true)) return statement
            val typed = sql.trim().replace(Regex("\\s+"), " ") == PRIORITY
            return object : SupportSQLiteStatement by statement {
                private var priorityTask: String? = null
                override fun clearBindings() {
                    priorityTask = null
                    statement.clearBindings()
                }
                override fun bindString(index: Int, value: String) {
                    statement.bindString(index,value)
                    if (typed && index == 3) priorityTask = value.takeIf { it.isNotBlank() }
                }
                override fun bindLong(index: Int, value: Long) {
                    if (index == 3) priorityTask = null
                    statement.bindLong(index,value)
                }
                override fun bindDouble(index: Int, value: Double) {
                    if (index == 3) priorityTask = null
                    statement.bindDouble(index,value)
                }
                override fun bindBlob(index: Int, value: ByteArray) {
                    if (index == 3) priorityTask = null
                    statement.bindBlob(index,value)
                }
                override fun bindNull(index: Int) {
                    if (index == 3) priorityTask = null
                    statement.bindNull(index)
                }
                override fun execute() = mutate { statement.execute() }
                override fun executeInsert() = mutate { statement.executeInsert() }
                override fun executeUpdateDelete(): Int {
                    val task = priorityTask
                    priorityTask = null
                    return mutate(task) { statement.executeUpdateDelete() }
                }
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
