package com.example.asu.memory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Builds a real SQLite file with the table layouts used by Room database
 * versions 3 and 4. The production Room Migration objects are then run when
 * AppDatabase opens this file in the Robolectric tests.
 */
internal object LegacyRoomMigrationDatabase {
    const val PLANNER_TASK_ID = "legacy-task"
    const val TERMUX_JOB_ID = "legacy-job"
    const val CREATED_AT = 1_700_000_123L

    fun create(context: Context, databaseName: String, version: Int) {
        require(version == 3 || version == 4) { "Only database versions 3 and 4 are supported" }
        context.deleteDatabase(databaseName)

        val database = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null)
        try {
            database.execSQL(
                """
                CREATE TABLE messages (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    timestamp INTEGER NOT NULL
                )
                """.trimIndent()
            )
            database.execSQL(
                """
                CREATE TABLE memory_facts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    fact_key TEXT NOT NULL,
                    fact_value TEXT NOT NULL,
                    timestamp INTEGER NOT NULL,
                    category TEXT NOT NULL DEFAULT 'FACT',
                    source TEXT NOT NULL DEFAULT 'USER_STATED',
                    verification_status TEXT NOT NULL DEFAULT 'VERIFIED',
                    confidence REAL NOT NULL DEFAULT 1.0,
                    updated_at INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            database.execSQL(
                """
                CREATE TABLE termux_jobs (
                    jobId TEXT NOT NULL,
                    token TEXT NOT NULL,
                    command TEXT NOT NULL,
                    status TEXT NOT NULL,
                    exit_code INTEGER,
                    stdout TEXT NOT NULL,
                    stderr TEXT NOT NULL,
                    summary TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY(jobId)
                )
                """.trimIndent()
            )
            database.execSQL(
                """
                CREATE TABLE planner_tasks (
                    taskId TEXT NOT NULL,
                    user_goal TEXT NOT NULL,
                    status TEXT NOT NULL,
                    steps_json TEXT NOT NULL,
                    current_step_index INTEGER NOT NULL,
                    checkpoint TEXT NOT NULL,
                    error_summary TEXT NOT NULL,
                    retry_count INTEGER NOT NULL,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY(taskId)
                )
                """.trimIndent()
            )
            database.execSQL("CREATE UNIQUE INDEX index_memory_facts_fact_key ON memory_facts(fact_key)")
            database.execSQL("CREATE UNIQUE INDEX index_termux_jobs_token ON termux_jobs(token)")

            if (version == 4) {
                database.execSQL("ALTER TABLE planner_tasks ADD COLUMN priority INTEGER NOT NULL DEFAULT 0")
                database.execSQL("ALTER TABLE planner_tasks ADD COLUMN queued_at INTEGER NOT NULL DEFAULT 0")
            }

            database.execSQL(
                """
                INSERT INTO memory_facts (fact_key, fact_value, timestamp)
                VALUES ('legacy_fact', 'preserve_me', 1000)
                """.trimIndent()
            )
            database.execSQL(
                """
                INSERT INTO termux_jobs
                    (jobId, token, command, status, exit_code, stdout, stderr, summary, created_at, updated_at)
                VALUES
                    ('legacy-job', 'legacy-token', 'echo migration-test', 'SUCCEEDED', 0, '', '', 'legacy result',
                     $CREATED_AT, ${CREATED_AT + 1})
                """.trimIndent()
            )

            if (version == 3) {
                database.execSQL(
                    """
                    INSERT INTO planner_tasks
                        (taskId, user_goal, status, steps_json, current_step_index, checkpoint,
                         error_summary, retry_count, created_at, updated_at)
                    VALUES
                        ('legacy-task', 'preserve planner row', 'RUNNING', '[]', 0, '', '', 0,
                         $CREATED_AT, ${CREATED_AT + 1})
                    """.trimIndent()
                )
            } else {
                database.execSQL(
                    """
                    INSERT INTO planner_tasks
                        (taskId, user_goal, status, steps_json, current_step_index, checkpoint,
                         error_summary, retry_count, created_at, updated_at, priority, queued_at)
                    VALUES
                        ('legacy-task', 'preserve planner row', 'RUNNING', '[]', 0, '', '', 0,
                         $CREATED_AT, ${CREATED_AT + 1}, 7, ${CREATED_AT + 50})
                    """.trimIndent()
                )
            }

            database.version = version
        } finally {
            database.close()
        }
    }

    fun columnDefault(
        database: SupportSQLiteDatabase,
        table: String,
        column: String
    ): String? {
        val cursor = database.query("PRAGMA table_info($table)")
        return cursor.use {
            val nameIndex = it.getColumnIndexOrThrow("name")
            val defaultIndex = it.getColumnIndexOrThrow("dflt_value")
            while (it.moveToNext()) {
                if (it.getString(nameIndex) == column) {
                    return@use if (it.isNull(defaultIndex)) null else it.getString(defaultIndex)
                }
            }
            null
        }
    }
}
