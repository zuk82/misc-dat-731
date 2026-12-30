package com.example.asu.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.asu.planner.PlannerDao
import com.example.asu.planner.PlannerEntity
import com.example.asu.termux.TermuxJobDao
import com.example.asu.termux.TermuxJobEntity

@Database(
    entities = [MessageEntity::class, FactEntity::class, TermuxJobEntity::class, PlannerEntity::class, ActiveMemoryControlEntity::class, DVerifiedMemoryWritePermitEntity::class, DVerifiedActionExperienceEntity::class, MemoryConsentSnapshotEntity::class, com.example.asu.planner.StageChainRemediationEntity::class],
    version = 18,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    override val openHelper: androidx.sqlite.db.SupportSQLiteOpenHelper by lazy { SearchWrites(super.openHelper) }

    abstract fun chatDao(): ChatDao
    abstract fun factDao(): FactDao
    abstract fun memoryControlDao(): MemoryControlDao
    internal abstract fun dVerifiedMemoryWriteDao(): DVerifiedMemoryWriteDao
    abstract fun termuxJobDao(): TermuxJobDao
    abstract fun plannerDao(): PlannerDao
    abstract fun stageChainRemediationDao(): com.example.asu.planner.StageChainRemediationDao

    companion object {
        private const val DB_NAME = "asu_memory.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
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
                        PRIMARY KEY(`jobId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_termux_jobs_token` ON `termux_jobs` (`token`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Perbarui tabel memory_facts dengan kolom Active Memory baru
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'FACT'")
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'USER_STATED'")
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `verification_status` TEXT NOT NULL DEFAULT 'VERIFIED'")
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `confidence` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0")

                // 2. Buat tabel planner_tasks untuk Multi-Step Planner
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
                        PRIMARY KEY(`taskId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `planner_tasks` ADD COLUMN `priority` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `planner_tasks` ADD COLUMN `queued_at` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `planner_tasks` SET `queued_at` = `created_at` WHERE `queued_at` = 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `termux_jobs` ADD COLUMN `task_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `termux_jobs` ADD COLUMN `step_id` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `planner_tasks` ADD COLUMN `stage_chain_state` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Migrasi KOSONG yang disengaja. Versi 7 menghapus semua `defaultValue` dari entity: Room hanya membandingkan
         * nilai DEFAULT kolom bila entity mendefinisikannya, sehingga database buatan Room (tanpa DEFAULT) dan hasil
         * migrasi lama (dengan DEFAULT) sama-sama lolos validasi. Menaikkan versi juga menghindari galat
         * "Room cannot verify the data integrity" pada database yang hash skemanya sudah usang.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Tidak ada perubahan skema.
            }
        }

        /** SQLite-level guard also blocks direct DAO/raw SQL insert and update paths. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createMemoryConsentTriggers(db)
            }
        }

        /** Until Stage D supplies opaque single-use attestation, no task row can be written. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                createTaskMemoryDenyTriggers(db)
            }
        }

        internal fun createTaskMemoryDenyTriggers(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `deny_unattested_task_memory_insert`
                BEFORE INSERT ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                BEGIN
                    SELECT RAISE(ABORT, 'task memory requires Stage D attestation');
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `deny_unattested_task_memory_update`
                BEFORE UPDATE ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                BEGIN
                    SELECT RAISE(ABORT, 'task memory requires Stage D attestation');
                END
                """.trimIndent()
            )
        }

        /**
         * Permit only the exact D-provenance row while a matching one-shot marker is
         * present in the same Room transaction. All other TASK_MEMORY insert/update
         * attempts continue to fail at SQLite, including raw SQL and generic DAO writes.
         */
        internal fun createDVerifiedTaskMemoryWriteTriggers(db: SupportSQLiteDatabase) {
            db.execSQL("DROP TRIGGER IF EXISTS `deny_unattested_task_memory_insert`")
            db.execSQL("DROP TRIGGER IF EXISTS `deny_unattested_task_memory_update`")
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_unattested_task_memory_insert`
                BEFORE INSERT ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                  AND NOT (
                    UPPER(NEW.`source`) = 'D_ATTESTED_ACTION'
                    AND UPPER(NEW.`verification_status`) = 'VERIFIED'
                    AND EXISTS (
                        SELECT 1 FROM `d_verified_memory_write_permits` p
                        WHERE p.`fact_key` = NEW.`fact_key`
                          AND p.`authorization_generation` > 0
                          AND length(p.`evidence_digest`) = 64
                          AND lower(p.`evidence_digest`) NOT GLOB '*[^0-9a-f]*'
                    )
                  )
                BEGIN
                    SELECT RAISE(ABORT, 'task memory requires a one-shot Stage D permit');
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_unattested_task_memory_update`
                BEFORE UPDATE ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                  AND NOT (
                    UPPER(NEW.`source`) = 'D_ATTESTED_ACTION'
                    AND UPPER(NEW.`verification_status`) = 'VERIFIED'
                    AND EXISTS (
                        SELECT 1 FROM `d_verified_memory_write_permits` p
                        WHERE p.`fact_key` = NEW.`fact_key`
                          AND p.`authorization_generation` > 0
                          AND length(p.`evidence_digest`) = 64
                          AND lower(p.`evidence_digest`) NOT GLOB '*[^0-9a-f]*'
                    )
                  )
                BEGIN
                    SELECT RAISE(ABORT, 'task memory requires a one-shot Stage D permit');
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `consume_d_task_memory_permit_after_insert`
                AFTER INSERT ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                BEGIN
                    DELETE FROM `d_verified_memory_write_permits` WHERE `fact_key` = NEW.`fact_key`;
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `consume_d_task_memory_permit_after_update`
                AFTER UPDATE ON `memory_facts`
                WHEN UPPER(NEW.`category`) = 'TASK_MEMORY'
                BEGIN
                    DELETE FROM `d_verified_memory_write_permits` WHERE `fact_key` = NEW.`fact_key`;
                END
            """.trimIndent())
        }

        /** E projection is immutable and may only accompany an active D one-shot permit. */
        internal fun createDVerifiedActionExperienceTriggers(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `block_d_verified_experience_insert_when_disabled`
                BEFORE INSERT ON `d_verified_action_experiences`
                WHEN COALESCE((SELECT `enabled` FROM `active_memory_control` WHERE `id` = 1), 0) != 1
                BEGIN
                    SELECT RAISE(ABORT, 'active memory disabled');
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_unattested_d_verified_experience_insert`
                BEFORE INSERT ON `d_verified_action_experiences`
                WHEN NOT EXISTS (
                    SELECT 1 FROM `d_verified_memory_write_permits` p
                    WHERE p.`fact_key` = NEW.`fact_key`
                      AND p.`authorization_generation` = NEW.`authorization_generation`
                      AND p.`evidence_digest` = NEW.`evidence_digest`
                      AND p.`authorization_generation` > 0
                      AND length(p.`evidence_digest`) = 64
                      AND lower(p.`evidence_digest`) NOT GLOB '*[^0-9a-f]*'
                )
                BEGIN
                    SELECT RAISE(ABORT, 'E experience requires a Stage D permit');
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_d_verified_experience_update`
                BEFORE UPDATE ON `d_verified_action_experiences`
                BEGIN
                    SELECT RAISE(ABORT, 'D-attested E experiences are immutable');
                END
            """.trimIndent())
            createExperiencePurgeTrigger(db)
        }

        /**
         * A deleted memory row may purge an E projection only when it was itself the
         * D-owned TASK_MEMORY row of that projection. Since v15 an ordinary FACT in another
         * profile may share the same key and must not destroy the experience.
         */
        internal fun createExperiencePurgeTrigger(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `purge_d_verified_experience_after_fact_delete`
                AFTER DELETE ON `memory_facts`
                WHEN UPPER(OLD.`category`) = 'TASK_MEMORY'
                BEGIN
                    DELETE FROM `d_verified_action_experiences` WHERE `fact_key` = OLD.`fact_key`;
                END
            """.trimIndent())
        }

        /**
         * SQLite-level ownership rule. Legacy NULL-owned rows stay quarantined and readable
         * only by maintenance queries, but no new ownerless row may be created and no row may
         * be updated back to an unowned state.
         */
        internal fun createMemoryOwnerTriggers(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_unowned_memory_fact_insert`
                BEFORE INSERT ON `memory_facts`
                WHEN NEW.`profile_id` IS NULL OR TRIM(NEW.`profile_id`) = ''
                BEGIN
                    SELECT RAISE(ABORT, 'memory fact requires a profile owner');
                END
            """.trimIndent())
            db.execSQL("""
                CREATE TRIGGER IF NOT EXISTS `deny_unowned_memory_fact_update`
                BEFORE UPDATE ON `memory_facts`
                WHEN NEW.`profile_id` IS NULL OR TRIM(NEW.`profile_id`) = ''
                BEGIN
                    SELECT RAISE(ABORT, 'memory fact requires a profile owner');
                END
            """.trimIndent())
        }

        internal fun createMemoryConsentTriggers(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `block_memory_facts_insert_when_disabled`
                BEFORE INSERT ON `memory_facts`
                WHEN COALESCE((SELECT `enabled` FROM `active_memory_control` WHERE `id` = 1), 0) != 1
                BEGIN
                    SELECT RAISE(ABORT, 'active memory disabled');
                END
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `block_memory_facts_update_when_disabled`
                BEFORE UPDATE ON `memory_facts`
                WHEN COALESCE((SELECT `enabled` FROM `active_memory_control` WHERE `id` = 1), 0) != 1
                BEGIN
                    SELECT RAISE(ABORT, 'active memory disabled');
                END
                """.trimIndent()
            )
        }

        /** Consent is stored with memory facts so revoke and writes serialize in SQLite. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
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
                db.execSQL(
                    "INSERT OR IGNORE INTO `active_memory_control` (`id`, `enabled`, `updated_at`) VALUES (1, 1, 0)"
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `messages_scoped` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `owner_profile_id` TEXT NOT NULL,
                        `conversation_session_id` TEXT NOT NULL,
                        `prompt_eligible` INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO `messages_scoped`
                    (`id`, `role`, `content`, `timestamp`, `owner_profile_id`, `conversation_session_id`, `prompt_eligible`)
                    SELECT `id`, `role`, `content`, `timestamp`, '', '', 0 FROM `messages`
                """.trimIndent())
                db.execSQL("DROP TABLE `messages`")
                db.execSQL("ALTER TABLE `messages_scoped` RENAME TO `messages`")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `d_verified_memory_write_permits` (
                        `fact_key` TEXT NOT NULL,
                        `evidence_digest` TEXT NOT NULL,
                        `authorization_generation` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`fact_key`)
                    )
                """.trimIndent())
                createDVerifiedTaskMemoryWriteTriggers(db)
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `d_verified_action_experiences` (
                        `fact_key` TEXT NOT NULL,
                        `profile_digest` TEXT NOT NULL,
                        `scope_digest` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `target_summary` TEXT NOT NULL,
                        `target_package` TEXT,
                        `provider_package` TEXT,
                        `provider_install_time` INTEGER,
                        `provider_version` TEXT,
                        `authorization_generation` INTEGER NOT NULL,
                        `evidence_digest` TEXT NOT NULL,
                        `verified_at` INTEGER NOT NULL,
                        `issued_at` INTEGER NOT NULL,
                        `attestation_expires_at` INTEGER NOT NULL,
                        `recorded_at` INTEGER NOT NULL,
                        PRIMARY KEY(`fact_key`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_d_verified_action_experiences_profile_digest_authorization_generation_verified_at` ON `d_verified_action_experiences` (`profile_digest`, `authorization_generation`, `verified_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_d_verified_action_experiences_provider_package_provider_install_time_provider_version_action` ON `d_verified_action_experiences` (`provider_package`, `provider_install_time`, `provider_version`, `action`)")
                createDVerifiedActionExperienceTriggers(db)
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // A monotonic memory-consent epoch makes off/on transitions distinguishable
                // from an old D result that arrives after consent has been re-enabled.
                db.execSQL("ALTER TABLE `active_memory_control` ADD COLUMN `consent_generation` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `memory_consent_snapshots` (
                        `attempt_id` TEXT NOT NULL,
                        `consent_generation` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`attempt_id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_memory_consent_snapshots_created_at` ON `memory_consent_snapshots` (`created_at`)")
            }
        }

        /**
         * Profile ownership for active memory. The old global unique index on `fact_key`
         * becomes `(profile_id, fact_key)`, so two profiles may own the same key while a
         * duplicate inside one profile stays impossible.
         *
         * Existing rows keep `profile_id` NULL. That is the quarantine representation: a
         * legacy row is never assigned to whichever profile happens to be active, and
         * SQLite treats NULL owners as distinct in a unique index, so legacy duplicates
         * survive intact. No table rebuild happens, so every trigger, index and
         * constraint on `memory_facts` is preserved as-is.
         */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `memory_facts` ADD COLUMN `profile_id` TEXT")
                db.execSQL("DROP INDEX IF EXISTS `index_memory_facts_fact_key`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_memory_facts_profile_id_fact_key` " +
                        "ON `memory_facts` (`profile_id`, `fact_key`)"
                )
            }
        }

        /**
         * Tightens the v15 rules in place: an E projection is purged only by deleting its own
         * D-owned TASK_MEMORY row, and no ownerless memory row can be created or updated.
         * Existing NULL-owned legacy rows are preserved untouched.
         */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TRIGGER IF EXISTS `purge_d_verified_experience_after_fact_delete`")
                createExperiencePurgeTrigger(db)
                createMemoryOwnerTriggers(db)
            }
        }

        /**
         * CP-08D-OR1: durable, owner-authorized remediation audit for corrupt checkpoints.
         * Additive only: no existing table, row or trigger is touched.
         */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stage_chain_remediations` (
                        `taskId` TEXT NOT NULL,
                        `evidenceSha256` TEXT NOT NULL,
                        `evidence` TEXT NOT NULL,
                        `state` TEXT NOT NULL,
                        `actor` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `operationIds` TEXT NOT NULL,
                        `revokedIds` TEXT NOT NULL,
                        `failedIds` TEXT NOT NULL,
                        `blockedReason` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`taskId`, `evidenceSha256`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stage_chain_remediations_taskId` " +
                        "ON `stage_chain_remediations` (`taskId`)"
                )
            }
        }

        /**
         * Adds the durable operation inventory (latest authoritative set + append-only
         * transition log) to the remediation audit record. Purely additive: existing version 17
         * rows keep their evidence and gain an empty inventory.
         */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stage_chain_remediations` ADD COLUMN `latestIds` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `stage_chain_remediations` ADD COLUMN `transitionLog` TEXT NOT NULL DEFAULT ''")
            }
        }

        private val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18
        )

        @Volatile
        private var instance: AppDatabase? = null

        /** Satu-satunya tempat konfigurasi database dibuat (dipakai produksi dan tes). */
        internal fun create(context: Context, name: String, allowMainThreadQueries: Boolean = false): AppDatabase {
            val builder = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(object : RoomDatabase.Callback() {
                    // Keep Room v18 readable by the supported rollback APK. Only new
                    // attempts have a binding. Historical journal rows are never rewritten.
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        // AndroidX SQLite 2.4 can delete the database after repeated
                        // SQLiteExceptions from onOpen. Never report contention as
                        // corruption, and avoid taking a writer lock on clean opens.
                        try {
                            db.execSQL("""CREATE TABLE IF NOT EXISTS shell_attempt_v1 (
                                sequence INTEGER PRIMARY KEY AUTOINCREMENT,
                                job_id TEXT NOT NULL UNIQUE,
                                operation_key TEXT NOT NULL,
                                attempt_no INTEGER NOT NULL)""")
                            // Also survive writes from the v18 rollback APK. REPLACE may
                            // bypass DELETE triggers. An ignored INSERT must keep its binding.
                            db.execSQL("""CREATE TRIGGER IF NOT EXISTS shell_attempt_remove_v1
                                AFTER DELETE ON termux_jobs BEGIN
                                DELETE FROM shell_attempt_v1 WHERE job_id=OLD.jobId;
                                END""")
                            db.execSQL("""CREATE TRIGGER IF NOT EXISTS shell_attempt_reset_v1
                                AFTER INSERT ON termux_jobs BEGIN
                                DELETE FROM shell_attempt_v1 WHERE job_id=NEW.jobId;
                                END""")
                            val orphan = "NOT EXISTS (SELECT 1 FROM termux_jobs WHERE jobId=shell_attempt_v1.job_id)"
                            if (db.query("SELECT 1 FROM shell_attempt_v1 WHERE $orphan LIMIT 1").use { it.moveToFirst() }) {
                                db.execSQL("DELETE FROM shell_attempt_v1 WHERE $orphan")
                            }
                        } catch (failure: android.database.sqlite.SQLiteException) {
                            throw IllegalStateException("Cannot initialize shell journal safely", failure)
                        }
                    }
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Only a genuinely new DB receives the historical default grant.
                        // A missing row in an existing DB is treated as revoked/corrupt.
                        db.execSQL(
                            "INSERT OR IGNORE INTO `active_memory_control` (`id`, `enabled`, `updated_at`) VALUES (1, 1, 0)"
                        )
                        createMemoryConsentTriggers(db)
                        createDVerifiedTaskMemoryWriteTriggers(db)
                        createDVerifiedActionExperienceTriggers(db)
                        createMemoryOwnerTriggers(db)
                    }
                })
            // Refuse unknown newer schemas rather than discarding the owner’s audit history.
            if (allowMainThreadQueries) builder.allowMainThreadQueries()
            return builder.build()
        }

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: create(context.applicationContext, DB_NAME).also { instance = it }
            }

        internal fun setInstanceForTest(testDb: AppDatabase?) {
            instance = testDb
        }
    }
}

