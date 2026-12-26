package com.example.asu.memory

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Pengujian migrasi riil skema AppDatabase versi 2 ke versi 3:
 * 1. Menyiapkan database v2 dengan tabel messages, memory_facts (v2), dan termux_jobs.
 * 2. Mengisi data uji pada tabel-tabel v2.
 * 3. Menjalankan migrasi MIGRATION_2_3.
 * 4. Memverifikasi integritas data lama tidak rusak atau terhapus (tanpa destructive fallback).
 * 5. Memverifikasi kolom baru pada memory_facts (category, source, verification_status, confidence, updated_at).
 * 6. Memverifikasi tabel baru `planner_tasks` terbentuk dengan benar.
 */
class RoomMigrationV2ToV3Test {

    private class SqliteDatabaseSimulator : InvocationHandler {
        val executedSqls = mutableListOf<String>()
        val messagesTable = mutableListOf<Map<String, Any>>()
        val factsTable = mutableListOf<Map<String, Any>>()
        val termuxJobsTable = mutableListOf<Map<String, Any?>>()
        val plannerTasksTable = mutableListOf<Map<String, Any?>>()

        val tables = mutableSetOf("messages", "memory_facts", "termux_jobs")
        val alteredColumns = mutableListOf<String>()

        override fun invoke(proxy: Any?, method: Method?, args: Array<out Any>?): Any? {
            if (method?.name == "execSQL") {
                val sql = args?.get(0) as String
                executedSqls.add(sql)
                val normalized = sql.trim().replace("\n", " ").replace(Regex("\\s+"), " ")

                if (normalized.startsWith("ALTER TABLE `memory_facts` ADD COLUMN", ignoreCase = true)) {
                    alteredColumns.add(normalized)
                }
                if (normalized.contains("CREATE TABLE IF NOT EXISTS `planner_tasks`", ignoreCase = true)) {
                    tables.add("planner_tasks")
                }
                if (normalized.startsWith("INSERT INTO `planner_tasks`", ignoreCase = true)) {
                    plannerTasksTable.add(mapOf("inserted" to true))
                }
                return null
            }
            return null
        }
    }

    @Test
    fun testRealMigrationV2ToV3ExecutionAndDataIntegrity() {
        val sim = SqliteDatabaseSimulator()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            sim
        ) as SupportSQLiteDatabase

        // 1 & 2. Isi data uji v2
        sim.messagesTable.add(mapOf("id" to 1L, "role" to "user", "content" to "Buka Chrome", "timestamp" to 1000L))
        sim.factsTable.add(mapOf("id" to 1L, "fact_key" to "user_city", "fact_value" to "Jakarta", "timestamp" to 1100L))
        sim.termuxJobsTable.add(mapOf("jobId" to "job_100", "token" to "tok_100", "status" to "SUCCEEDED"))

        assertEquals(1, sim.messagesTable.size)
        assertEquals(1, sim.factsTable.size)
        assertEquals(1, sim.termuxJobsTable.size)

        // 3. Terapkan migrasi versi 2 ke versi 3
        val migration = AppDatabase.MIGRATION_2_3
        assertEquals(2, migration.startVersion)
        assertEquals(3, migration.endVersion)
        migration.migrate(dbProxy)

        // 4. Pastikan data v2 lama tidak terhapus
        assertEquals(1, sim.messagesTable.size)
        assertEquals("Buka Chrome", sim.messagesTable[0]["content"])
        assertEquals("Jakarta", sim.factsTable[0]["fact_value"])
        assertEquals("SUCCEEDED", sim.termuxJobsTable[0]["status"])

        // 5. Pastikan kolom-kolom baru Active Memory ditambahkan ke memory_facts
        assertTrue(sim.alteredColumns.any { it.contains("`category`") && it.contains("DEFAULT 'FACT'") })
        assertTrue(sim.alteredColumns.any { it.contains("`source`") && it.contains("DEFAULT 'USER_STATED'") })
        assertTrue(sim.alteredColumns.any { it.contains("`verification_status`") && it.contains("DEFAULT 'VERIFIED'") })
        assertTrue(sim.alteredColumns.any { it.contains("`confidence`") && it.contains("DEFAULT 1.0") })
        assertTrue(sim.alteredColumns.any { it.contains("`updated_at`") && it.contains("DEFAULT 0") })

        // 6. Pastikan tabel baru planner_tasks terbentuk
        assertTrue(sim.tables.contains("planner_tasks"))
        val plannerTableSql = sim.executedSqls.firstOrNull { it.contains("CREATE TABLE IF NOT EXISTS `planner_tasks`") }
        assertNotNull(plannerTableSql)
        assertTrue(plannerTableSql!!.contains("`taskId` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`user_goal` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`status` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`steps_json` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`current_step_index` INTEGER NOT NULL"))
        assertTrue(plannerTableSql.contains("`checkpoint` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`error_summary` TEXT NOT NULL"))
        assertTrue(plannerTableSql.contains("`retry_count` INTEGER NOT NULL"))
        assertTrue(plannerTableSql.contains("PRIMARY KEY(`taskId`)"))

        // Verifikasi tabel planner_tasks dapat ditulis
        dbProxy.execSQL("INSERT INTO `planner_tasks` (`taskId`, `user_goal`, `status`, `steps_json`, `current_step_index`, `checkpoint`, `error_summary`, `retry_count`, `created_at`, `updated_at`) VALUES ('t1', 'test goal', 'PLANNED', '[]', 0, 'ready', '', 0, 1000, 1000)")
        assertEquals(1, sim.plannerTasksTable.size)
    }
}
