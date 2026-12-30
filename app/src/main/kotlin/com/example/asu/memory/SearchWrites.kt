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

    private class Observed(private val db: SupportSQLiteDatabase) : SupportSQLiteDatabase by db {
        private inline fun <T> writing(sql: String, operation: () -> T): T =
            if (sql.contains("planner_tasks", ignoreCase = true)) SearchPublication.plannerWrite(operation)
            else operation()

        override fun compileStatement(sql: String): SupportSQLiteStatement {
            val statement = db.compileStatement(sql)
            if (!sql.contains("planner_tasks", ignoreCase = true)) return statement
            return object : SupportSQLiteStatement by statement {
                override fun execute() = SearchPublication.plannerWrite { statement.execute() }
                override fun executeInsert() = SearchPublication.plannerWrite { statement.executeInsert() }
                override fun executeUpdateDelete() = SearchPublication.plannerWrite { statement.executeUpdateDelete() }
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
