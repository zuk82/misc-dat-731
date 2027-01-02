package com.example.asu.memory

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.example.asu.prefs.ChatHistoryScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * CP-08E/CP-08A-R1: 14 -> 16, 15 -> 16 and 11 -> 16 migrations verified on real SQLite.
 *
 * The historical fixtures are built with real SQLite DDL and then upgraded with the
 * production [AppDatabase.MIGRATION_*] objects. Room validates the migrated schema against
 * the current entities on open, so an inaccurate fixture fails loudly instead of passing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RoomMigration16Test {

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val names = mutableListOf<String>()
    private val profileA = ChatHistoryScope("profile-A", "session-A", 1L)
    private val profileB = ChatHistoryScope("profile-B", "session-B", 2L)

    @After
    fun tearDown() {
        names.forEach { app.deleteDatabase(it) }
    }

    private fun newName(tag: String): String = "cp08e-$tag-${System.nanoTime()}.db".also { names += it }

    // ---------- historical fixture ----------

    private fun openHistorical(name: String): SupportSQLiteOpenHelper {
        val config = SupportSQLiteOpenHelper.Configuration.builder(app)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(11) {
                override fun onCreate(db: SupportSQLiteDatabase) = createV11Schema(db)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config)
    }

    /** Schema as it exists at version 11: the last state before the D permit tables. */
    private fun createV11Schema(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `memory_facts` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fact_key` TEXT NOT NULL,
                `fact_value` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `category` TEXT NOT NULL DEFAULT 'FACT',
                `source` TEXT NOT NULL DEFAULT 'USER_STATED',
                `verification_status` TEXT NOT NULL DEFAULT 'VERIFIED',
                `confidence` REAL NOT NULL DEFAULT 1.0,
                `updated_at` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_memory_facts_fact_key` ON `memory_facts` (`fact_key`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `messages` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `role` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `timestamp` INTEGER NOT NULL,
                `owner_profile_id` TEXT NOT NULL,
                `conversation_session_id` TEXT NOT NULL,
                `prompt_eligible` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `termux_jobs` (
                `jobId` TEXT NOT NULL,
                `token` TEXT NOT NULL,
                `command` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `exit_code` INTEGER,
                `stdout` TEXT NOT NULL,
                `stderr` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `task_id` TEXT NOT NULL DEFAULT '',
                `step_id` TEXT NOT NULL DEFAULT '',
                PRIMARY KEY(`jobId`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_termux_jobs_token` ON `termux_jobs` (`token`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `planner_tasks` (
                `taskId` TEXT NOT NULL,
                `user_goal` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `steps_json` TEXT NOT NULL,
                `current_step_index` INTEGER NOT NULL,
                `checkpoint` TEXT NOT NULL,
                `error_summary` TEXT NOT NULL,
                `retry_count` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                `priority` INTEGER NOT NULL DEFAULT 0,
                `queued_at` INTEGER NOT NULL DEFAULT 0,
                `stage_chain_state` TEXT NOT NULL DEFAULT '',
                PRIMARY KEY(`taskId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `active_memory_control` (
                `id` INTEGER NOT NULL,
                `enabled` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL("INSERT OR IGNORE INTO `active_memory_control` (`id`, `enabled`, `updated_at`) VALUES (1, 1, 0)")
        // Triggers that already exist at version 11.
        AppDatabase.createMemoryConsentTriggers(db)
        AppDatabase.createTaskMemoryDenyTriggers(db)
    }

    private fun createV14Database(name: String, seed: (SupportSQLiteDatabase) -> Unit) {
        val helper = openHistorical(name)
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_11_12.migrate(db)
        AppDatabase.MIGRATION_12_13.migrate(db)
        AppDatabase.MIGRATION_13_14.migrate(db)
        db.execSQL("PRAGMA user_version = 14")
        seed(db)
        helper.close()
    }

    /** A real v15 database: everything up to and including the profile-ownership migration. */
    private fun createV15Database(name: String, seed: (SupportSQLiteDatabase) -> Unit) {
        val helper = openHistorical(name)
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_11_12.migrate(db)
        AppDatabase.MIGRATION_12_13.migrate(db)
        AppDatabase.MIGRATION_13_14.migrate(db)
        AppDatabase.MIGRATION_14_15.migrate(db)
        db.execSQL("PRAGMA user_version = 15")
        seed(db)
        helper.close()
    }

    /** A real v16 database: everything up to and including the CP-08A-R1 ownership migration. */
    private fun createV16Database(name: String, seed: (SupportSQLiteDatabase) -> Unit) {
        val helper = openHistorical(name)
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_11_12.migrate(db)
        AppDatabase.MIGRATION_12_13.migrate(db)
        AppDatabase.MIGRATION_13_14.migrate(db)
        AppDatabase.MIGRATION_14_15.migrate(db)
        AppDatabase.MIGRATION_15_16.migrate(db)
        db.execSQL("PRAGMA user_version = 16")
        seed(db)
        helper.close()
    }

    /** A real v17 database: the first remediation audit schema. */
    private fun createV17Database(name: String, seed: (SupportSQLiteDatabase) -> Unit) {
        val helper = openHistorical(name)
        val db = helper.writableDatabase
        AppDatabase.MIGRATION_11_12.migrate(db)
        AppDatabase.MIGRATION_12_13.migrate(db)
        AppDatabase.MIGRATION_13_14.migrate(db)
        AppDatabase.MIGRATION_14_15.migrate(db)
        AppDatabase.MIGRATION_15_16.migrate(db)
        AppDatabase.MIGRATION_16_17.migrate(db)
        db.execSQL("PRAGMA user_version = 17")
        seed(db)
        helper.close()
    }

    private fun createV11Database(name: String, seed: (SupportSQLiteDatabase) -> Unit) {
        val helper = openHistorical(name)
        seed(helper.writableDatabase)
        helper.close()
    }

    private fun seedLegacyFact(db: SupportSQLiteDatabase, key: String, value: String, category: String = "FACT") {
        db.execSQL(
            """
            INSERT INTO memory_facts
            (`fact_key`, `fact_value`, `timestamp`, `category`, `source`, `verification_status`, `confidence`, `updated_at`)
            VALUES ('$key', '$value', 1000, '$category', 'USER_STATED', 'VERIFIED', 1.0, 1000)
            """.trimIndent()
        )
    }

    private fun openMigrated(name: String): AppDatabase = AppDatabase.create(app, name, allowMainThreadQueries = true)

    private fun userVersion(db: AppDatabase): Int =
        db.openHelper.writableDatabase.query("PRAGMA user_version").use { c ->
            if (c.moveToFirst()) c.getInt(0) else -1
        }

    private fun memoryFactTriggers(db: AppDatabase): Set<String> =
        db.openHelper.writableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'trigger' AND tbl_name = 'memory_facts'")
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    private fun memoryFactIndexes(db: AppDatabase): Set<String> =
        db.openHelper.writableDatabase.query("PRAGMA index_list(`memory_facts`)").use { c ->
            val index = c.getColumnIndex("name")
            buildSet { while (c.moveToNext()) add(c.getString(index)) }
        }

    // ---------- Path B: 14 -> 15 ----------

    @Test
    fun path14To16PreservesLegacyDataAndQuarantinesIt() = runBlocking {
        val name = newName("14-16-data")
        createV14Database(name) { db ->
            seedLegacyFact(db, "kota", "Jakarta")
            seedLegacyFact(db, "gaya", "ringkas", category = "PREFERENCE")
            db.execSQL(
                "INSERT INTO messages (role, content, timestamp, owner_profile_id, conversation_session_id, prompt_eligible) " +
                    "VALUES ('user', 'halo', 1, '', '', 0)"
            )
            db.execSQL(
                "INSERT INTO planner_tasks (taskId, user_goal, status, steps_json, current_step_index, checkpoint, " +
                    "error_summary, retry_count, created_at, updated_at, priority, queued_at, stage_chain_state) " +
                    "VALUES ('t1', 'goal', 'READY', '[]', 0, '', '', 0, 1, 1, 0, 1, '')"
            )
        }

        val db = openMigrated(name)
        try {
            assertEquals("migrated to the current schema", 18, userVersion(db))
            assertEquals("legacy facts are preserved in place", 2, db.factDao().countQuarantinedFacts())
            assertEquals("no legacy row is auto-assigned", 0, db.factDao().countFactsForProfile(profileA.profileId))
            assertNull(db.factDao().getFactEntity(profileA.profileId, "kota"))

            val managerA = ActiveMemoryManager.fromDatabase(db, { true }, { profileA })
            assertFalse(
                "quarantined evidence must never reach model context",
                managerA.retrieveRelevantContext("kota").contains("Jakarta")
            )

            assertEquals("unrelated rows survive", 1, db.chatDao().getRecentMessages(10).size)
            assertNotNull(db.plannerDao().getTask("t1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun path14To16SwapsGlobalIndexForProfileScopedIndex() {
        val name = newName("14-16-index")
        createV14Database(name) { }
        val db = openMigrated(name)
        try {
            val indexes = memoryFactIndexes(db)
            assertTrue(
                "profile-scoped unique index must exist: $indexes",
                indexes.contains("index_memory_facts_profile_id_fact_key")
            )
            assertFalse(
                "the old global fact_key uniqueness must be gone: $indexes",
                indexes.contains("index_memory_facts_fact_key")
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun path14To16KeepsEveryRequiredTrigger() {
        val name = newName("14-16-triggers")
        createV14Database(name) { }
        val db = openMigrated(name)
        try {
            val triggers = memoryFactTriggers(db)
            assertEquals(
                "every memory_facts trigger must survive the migration: $triggers",
                setOf(
                    "block_memory_facts_insert_when_disabled",
                    "block_memory_facts_update_when_disabled",
                    "deny_unattested_task_memory_insert",
                    "deny_unattested_task_memory_update",
                    "consume_d_task_memory_permit_after_insert",
                    "consume_d_task_memory_permit_after_update",
                    "purge_d_verified_experience_after_fact_delete",
                    "deny_unowned_memory_fact_insert",
                    "deny_unowned_memory_fact_update"
                ),
                triggers
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun path14To16TriggersStillEnforceTheirRules() {
        val name = newName("14-16-enforce")
        createV14Database(name) { }
        val db = openMigrated(name)
        val raw = db.openHelper.writableDatabase
        try {
            // A TASK_MEMORY row without a D permit must abort after migration.
            val taskMemory = runCatching {
                raw.execSQL(
                    "INSERT INTO memory_facts (fact_key, fact_value, timestamp, category, source, " +
                        "verification_status, confidence, updated_at, profile_id) " +
                        "VALUES ('t', 'v', 1, 'TASK_MEMORY', 'D_ATTESTED_ACTION', 'VERIFIED', 1.0, 1, '${profileA.profileId}')"
                )
            }
            assertTrue("unattested task memory must still abort", taskMemory.isFailure)

            // An E experience without a permit must abort after migration.
            val experience = runCatching {
                raw.execSQL(
                    "INSERT INTO d_verified_action_experiences (fact_key, profile_digest, scope_digest, action, " +
                        "target_summary, target_package, provider_package, provider_install_time, provider_version, " +
                        "authorization_generation, evidence_digest, verified_at, issued_at, attestation_expires_at, recorded_at) " +
                        "VALUES ('k', '${"a".repeat(24)}', '${"b".repeat(24)}', 'openApp', 'x', NULL, NULL, NULL, NULL, " +
                        "1, '${"c".repeat(64)}', 1, 1, 2, 1)"
                )
            }
            assertTrue("E experience without a D permit must still abort", experience.isFailure)
        } finally {
            db.close()
        }
    }

    @Test
    fun path14To16EnforcesProfileScopedUniqueness() = runBlocking {
        val name = newName("14-16-unique")
        createV14Database(name) { }
        val db = openMigrated(name)
        val raw = db.openHelper.writableDatabase
        try {
            fun insertFact(profileId: String, key: String) = raw.execSQL(
                "INSERT INTO memory_facts (fact_key, fact_value, timestamp, category, source, " +
                    "verification_status, confidence, updated_at, profile_id) " +
                    "VALUES ('$key', 'v', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, '$profileId')"
            )
            insertFact(profileA.profileId, "kota")
            insertFact(profileB.profileId, "kota")
            assertEquals("same key per profile is allowed", 1, db.factDao().countFactsForProfile(profileB.profileId))

            val duplicate = runCatching { insertFact(profileA.profileId, "kota") }
            assertTrue("a duplicate inside one profile must still abort", duplicate.isFailure)
        } finally {
            db.close()
        }
    }

    // ---------- Path A: 11 -> 12 -> 13 -> 14 -> 15 ----------

    @Test
    fun path11ThroughFullChainTo16PreservesDataAndBuildsFinalSchema() = runBlocking {
        val name = newName("11-16-chain")
        createV11Database(name) { db ->
            seedLegacyFact(db, "kota", "Jakarta")
            db.execSQL(
                "INSERT INTO messages (role, content, timestamp, owner_profile_id, conversation_session_id, prompt_eligible) " +
                    "VALUES ('user', 'halo', 1, '', '', 0)"
            )
            db.execSQL(
                "INSERT INTO planner_tasks (taskId, user_goal, status, steps_json, current_step_index, checkpoint, " +
                    "error_summary, retry_count, created_at, updated_at, priority, queued_at, stage_chain_state) " +
                    "VALUES ('t1', 'goal', 'READY', '[]', 0, '', '', 0, 1, 1, 0, 1, '')"
            )
        }

        val db = openMigrated(name)
        try {
            assertEquals("migrated to the current schema", 18, userVersion(db))
            assertEquals("legacy row survives the whole chain", 1, db.factDao().countQuarantinedFacts())
            assertNull(db.factDao().getFactEntity(profileA.profileId, "kota"))

            val tables = db.openHelper.writableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'table'")
                .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
            listOf(
                "d_verified_memory_write_permits",
                "d_verified_action_experiences",
                "memory_consent_snapshots"
            ).forEach { assertTrue("table $it must exist after the chain", tables.contains(it)) }

            assertTrue(
                "profile-scoped unique index after the chain",
                memoryFactIndexes(db).contains("index_memory_facts_profile_id_fact_key")
            )
            assertTrue(
                "D write triggers after the chain",
                memoryFactTriggers(db).contains("deny_unattested_task_memory_insert")
            )
            assertNotNull(db.plannerDao().getTask("t1"))
        } finally {
            db.close()
        }
    }

    @Test
    fun path15To16PreservesOwnedAndQuarantinedRowsAndTightensRules() = runBlocking {
        val name = newName("15-16-direct")
        createV15Database(name) { db ->
            // One owned v15 row and one legacy NULL-owned row.
            db.execSQL(
                "INSERT INTO memory_facts (fact_key, fact_value, timestamp, category, source, " +
                    "verification_status, confidence, updated_at, profile_id) " +
                    "VALUES ('kota', 'Bandung', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, '${profileA.profileId}')"
            )
            db.execSQL(
                "INSERT INTO memory_facts (fact_key, fact_value, timestamp, category, source, " +
                    "verification_status, confidence, updated_at, profile_id) " +
                    "VALUES ('legacy_kota', 'Jakarta', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, NULL)"
            )
        }

        val db = openMigrated(name)
        try {
            assertEquals("migrated to the current schema", 18, userVersion(db))
            assertEquals("owned row survives", "Bandung", db.factDao().getFact(profileA.profileId, "kota"))
            assertEquals("legacy row stays quarantined, not deleted", 1, db.factDao().countQuarantinedFacts())
            assertNull(db.factDao().getFact(profileA.profileId, "legacy_kota"))

            val triggers = memoryFactTriggers(db)
            assertTrue(triggers.contains("deny_unowned_memory_fact_insert"))
            assertTrue(triggers.contains("deny_unowned_memory_fact_update"))

            // The upgraded v15 database must now refuse a new ownerless row.
            val unowned = runCatching {
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO memory_facts (fact_key, fact_value, timestamp, category, source, " +
                        "verification_status, confidence, updated_at, profile_id) " +
                        "VALUES ('new_legacy', 'x', 1, 'FACT', 'USER_STATED', 'VERIFIED', 1.0, 1, NULL)"
                )
            }
            assertTrue("v15->v16 must block new unowned rows", unowned.isFailure)
        } finally {
            db.close()
        }
    }

    @Test
    fun path16To18AddsRemediationTableWithoutTouchingCheckpoints() = runBlocking {
        val name = newName("16-17")
        createV16Database(name) { db ->
            db.execSQL(
                "INSERT INTO planner_tasks (taskId, user_goal, status, steps_json, current_step_index, " +
                    "checkpoint, error_summary, retry_count, created_at, updated_at, stage_chain_state) " +
                    "VALUES ('t-corrupt', 'goal-t-corrupt', 'READY', '', 0, '', '', 0, 1, 1, '{not valid json')"
            )
        }

        val db = openMigrated(name)
        try {
            assertEquals("migrated to the current schema", 18, userVersion(db))
            val raw = db.openHelper.writableDatabase
            raw.query("SELECT name FROM sqlite_master WHERE type='table' AND name='stage_chain_remediations'")
                .use { c -> assertTrue("the remediation audit table must exist", c.moveToFirst()) }
            assertEquals(
                "existing checkpoint evidence must survive the migration",
                "{not valid json",
                db.plannerDao().getTask("t-corrupt")!!.stageChainState
            )
            assertEquals("a freshly migrated database has no remediation records", 0, db.stageChainRemediationDao().all().size)
            db.stageChainRemediationDao().insertIfAbsent(
                com.example.asu.planner.StageChainRemediationEntity(
                    taskId = "t-corrupt",
                    evidenceSha256 = "abc",
                    evidence = "{not valid json",
                    state = "INTENT",
                    actor = "device-owner(foreground-ui)",
                    reason = "uji migrasi",
                    operationIds = "[]",
                    revokedIds = "[]",
                    failedIds = "[]",
                    createdAt = 1,
                    updatedAt = 1
                )
            )
            assertEquals(1, db.stageChainRemediationDao().all().size)
        } finally {
            db.close()
        }
    }

    @Test fun migration18Journal() = runBlocking {
        val name = newName("18-19")
        createV17Database(name) { db ->
            AppDatabase.MIGRATION_17_18.migrate(db)
            db.execSQL("PRAGMA user_version = 18")
            for ((id,status) in listOf("a" to "RESULT_UNKNOWN","b" to "REJECTED")) {
                db.execSQL("INSERT INTO termux_jobs (jobId,token,command,status,stdout,stderr,summary,created_at,updated_at,task_id,step_id) " +
                    "VALUES ('$id','$id','masked','$status','','','history',10,10,'t','s')")
            }
        }
        val db = openMigrated(name)
        try {
            assertEquals(18,userVersion(db))
            val dao = db.termuxJobDao()
            val rows = dao.getRecentJobs()
            check(rows.size == 2 && rows.all { it.summary=="history" && com.example.asu.data.TermuxJobManager.binding(db,it)==null })
            check(dao.latestForStep("t","s")?.status=="RESULT_UNKNOWN")
        } finally { db.close() }
    }

    @Test
    fun path17To18KeepsExistingRemediationEvidenceAndAddsInventory() = runBlocking {
        val name = newName("17-18")
        createV17Database(name) { db ->
            db.execSQL(
                "INSERT INTO stage_chain_remediations (taskId, evidenceSha256, evidence, state, actor, " +
                    "reason, operationIds, revokedIds, failedIds, blockedReason, createdAt, updatedAt) " +
                    "VALUES ('t-old', 'deadbeef', '{corrupt', 'BLOCKED', 'device-owner', 'lama', " +
                    "'[\"op-1\"]', '[]', '[\"op-1\"]', 'identitas tidak terbukti', 11, 12)"
            )
        }

        val db = openMigrated(name)
        try {
            assertEquals("migrated to the current schema", 18, userVersion(db))
            val record = db.stageChainRemediationDao().get("t-old", "deadbeef")!!
            assertEquals("raw evidence survives the migration", "{corrupt", record.evidence)
            assertEquals("the archived operation inventory survives", "[\"op-1\"]", record.operationIds)
            assertEquals("a v17 row gains an empty latest inventory", "[]", record.latestIds)
            assertEquals("a v17 row gains an empty transition log", "", record.transitionLog)
            assertEquals("BLOCKED", record.state)
            val dao = db.stageChainRemediationDao()
            assertEquals(-1L, dao.insertIfAbsent(record.copy(state = "RESOLVED", evidence = "replacement")))
            assertEquals(record, dao.forTask("t-old").single())
            db.openHelper.readableDatabase.query("PRAGMA index_list(stage_chain_remediations)").use { cursor ->
                val indexes = mutableSetOf<String>()
                while (cursor.moveToNext()) indexes += cursor.getString(1)
                assertTrue("index_stage_chain_remediations_taskId" in indexes)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun path11To16ProducesUsableProfileScopedMemory() = runBlocking {
        val name = newName("11-16-usable")
        createV11Database(name) { db -> seedLegacyFact(db, "kota", "Jakarta") }

        val db = openMigrated(name)
        try {
            val managerA = ActiveMemoryManager.fromDatabase(db, { true }, { profileA })
            managerA.saveStructuredFact("kota", "Bandung")

            assertEquals("Bandung", managerA.getFact("kota"))
            assertEquals("the quarantined legacy row is still there", 1, db.factDao().countQuarantinedFacts())
            assertFalse(managerA.retrieveRelevantContext("kota").contains("Jakarta"))
        } finally {
            db.close()
        }
    }

    @Test
    fun newerSchemaRefusesDowngradeWithoutErasingEvidence() {
        val name = newName("unsupported")
        val fixture = openMigrated(name)
        try {
            val raw = fixture.openHelper.writableDatabase
            raw.execSQL("CREATE TABLE future_evidence(value TEXT)")
            raw.execSQL("INSERT INTO future_evidence VALUES ('keep')")
            raw.execSQL("PRAGMA user_version = 19")
        } finally {
            fixture.close()
        }
        val candidate = openMigrated(name)
        try {
            val error = runCatching { candidate.openHelper.writableDatabase }.exceptionOrNull()
            assertTrue(error.toString(), error is IllegalStateException)
        } finally {
            candidate.close()
        }
        android.database.sqlite.SQLiteDatabase.openDatabase(
            app.getDatabasePath(name).path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        ).use { raw ->
            assertEquals(19, raw.version)
            raw.rawQuery("SELECT value FROM future_evidence", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("keep", it.getString(0))
            }
        }
    }
}
