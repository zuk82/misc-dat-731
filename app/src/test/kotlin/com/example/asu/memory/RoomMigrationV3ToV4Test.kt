package com.example.asu.memory

import androidx.room.Room
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomMigrationV3ToV4Test {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "migration-v3-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migratesRealSqliteDatabaseToLatestSchemaAndPreservesRows() {
        LegacyRoomMigrationDatabase.create(context, databaseName, version = 3)

        val database = Room.databaseBuilder(context, AppDatabase::class.java, databaseName)
            .addMigrations(
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
                AppDatabase.MIGRATION_11_12
            )
            .allowMainThreadQueries()
            .build()

        try {
            val sqlite = database.openHelper.writableDatabase
            assertEquals(12, sqlite.version)

            sqlite.query(
                "SELECT priority, queued_at, created_at FROM planner_tasks WHERE taskId = 'legacy-task'"
            ).use { cursor ->
                assertTrue("Planner row must survive the migration", cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
                assertEquals(LegacyRoomMigrationDatabase.CREATED_AT, cursor.getLong(1))
                assertEquals(LegacyRoomMigrationDatabase.CREATED_AT, cursor.getLong(2))
            }

            sqlite.query("SELECT fact_value FROM memory_facts WHERE fact_key = 'legacy_fact'").use { cursor ->
                assertTrue("Memory fact must survive the migration", cursor.moveToFirst())
                assertEquals("preserve_me", cursor.getString(0))
            }

            sqlite.query(
                "SELECT task_id, step_id, summary FROM termux_jobs WHERE jobId = 'legacy-job'"
            ).use { cursor ->
                assertTrue("Termux job must survive the migration", cursor.moveToFirst())
                assertEquals("", cursor.getString(0))
                assertEquals("", cursor.getString(1))
                assertEquals("legacy result", cursor.getString(2))
            }

            sqlite.query(
                "SELECT stage_chain_state FROM planner_tasks WHERE taskId = 'legacy-task'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("", cursor.getString(0))
            }

            assertEquals("0", LegacyRoomMigrationDatabase.columnDefault(sqlite, "planner_tasks", "priority"))
            assertEquals("0", LegacyRoomMigrationDatabase.columnDefault(sqlite, "planner_tasks", "queued_at"))
            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "termux_jobs", "task_id"))
            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "termux_jobs", "step_id"))
            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "planner_tasks", "stage_chain_state"))
        } finally {
            database.close()
        }
    }
}
