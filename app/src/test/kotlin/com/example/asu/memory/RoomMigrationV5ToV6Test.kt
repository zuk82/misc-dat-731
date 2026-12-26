package com.example.asu.memory

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class RoomMigrationV5ToV6Test {
    private class SqlRecorder : InvocationHandler {
        val statements = mutableListOf<String>()

        override fun invoke(proxy: Any?, method: Method?, args: Array<out Any?>?): Any? {
            if (method?.name == "execSQL") {
                statements += (args?.getOrNull(0) as? String).orEmpty()
            }
            return null
        }
    }

    @Test
    fun migrationAddsDurableStageChainStateWithoutRebuildingPlannerRows() {
        val recorder = SqlRecorder()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            recorder
        ) as SupportSQLiteDatabase

        val migration = AppDatabase.MIGRATION_5_6
        assertEquals(5, migration.startVersion)
        assertEquals(6, migration.endVersion)

        migration.migrate(db)

        assertEquals(1, recorder.statements.size)
        val sql = recorder.statements.single()
        assertTrue(sql.contains("ALTER TABLE `planner_tasks` ADD COLUMN `stage_chain_state` TEXT NOT NULL DEFAULT ''"))
    }
}
