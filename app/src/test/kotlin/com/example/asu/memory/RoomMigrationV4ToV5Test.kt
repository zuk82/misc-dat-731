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
class RoomMigrationV4ToV5Test {
    private val context = RuntimeEnvironment.getApplication()
    private val databaseName = "migration-v4-${System.nanoTime()}.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migratesRealSqliteDatabaseToLatestSchemaAndPreservesExistingOwnershipData() {
        LegacyRoomMigrationDatabase.create(context, databaseName, version = 4)

        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)

        try {
            val sqlite = database.openHelper.writableDatabase
            assertEquals(18, sqlite.version)

            sqlite.query(
                "SELECT task_id, step_id, summary FROM termux_jobs WHERE jobId = 'legacy-job'"
            ).use { cursor ->
                assertTrue("Termux job must survive the migration", cursor.moveToFirst())
                assertEquals("", cursor.getString(0))
                assertEquals("", cursor.getString(1))
                assertEquals("legacy result", cursor.getString(2))
            }

            sqlite.query(
                "SELECT priority, queued_at FROM planner_tasks WHERE taskId = 'legacy-task'"
            ).use { cursor ->
                assertTrue("Planner row must survive the migration", cursor.moveToFirst())
                assertEquals(7, cursor.getInt(0))
                assertEquals(LegacyRoomMigrationDatabase.CREATED_AT + 50, cursor.getLong(1))
            }

            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "termux_jobs", "task_id"))
            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "termux_jobs", "step_id"))
            assertEquals("''", LegacyRoomMigrationDatabase.columnDefault(sqlite, "planner_tasks", "stage_chain_state"))
        } finally {
            database.close()
        }
    }
}
