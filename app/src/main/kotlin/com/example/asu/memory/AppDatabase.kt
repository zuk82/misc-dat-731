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
    entities = [MessageEntity::class, FactEntity::class, TermuxJobEntity::class, PlannerEntity::class],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun chatDao(): ChatDao
    abstract fun factDao(): FactDao
    abstract fun termuxJobDao(): TermuxJobDao
    abstract fun plannerDao(): PlannerDao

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

        private val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7
        )

        @Volatile
        private var instance: AppDatabase? = null

        /** Satu-satunya tempat konfigurasi database dibuat (dipakai produksi dan tes). */
        internal fun create(context: Context, name: String, allowMainThreadQueries: Boolean = false): AppDatabase {
            val builder = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*ALL_MIGRATIONS)
                // Memasang APK lebih lama di atas database yang lebih baru tidak boleh membuat aplikasi crash.
                .fallbackToDestructiveMigrationOnDowngrade()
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

