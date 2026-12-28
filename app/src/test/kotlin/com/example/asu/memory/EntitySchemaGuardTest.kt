package com.example.asu.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Penjaga regresi: entity Room tidak boleh mendeklarasikan `defaultValue`. Room hanya membandingkan DEFAULT bila
 * entity mendefinisikannya; database buatan Room dan hasil migrasi memiliki DEFAULT yang berbeda sehingga validasi
 * skema bisa gagal dan aplikasi crash saat dibuka. Bila ingin mengubah skema, naikkan versi dan tulis migrasi.
 */
class EntitySchemaGuardTest {
    private fun source(relative: String): String {
        val candidates = listOf("src/main/kotlin/com/example/asu/$relative", "app/src/main/kotlin/com/example/asu/$relative")
        val file = candidates.map { File(it) }.firstOrNull { it.exists() }
        assertTrue("Sumber tidak ditemukan: $relative", file != null)
        return file!!.readText()
    }

    @Test
    fun noRoomEntityDeclaresADefaultValue() {
        for (path in listOf("memory/FactEntity.kt", "memory/MessageEntity.kt", "planner/PlannerEntity.kt", "termux/TermuxJobEntity.kt")) {
            assertFalse("$path memuat defaultValue", source(path).contains("defaultValue"))
        }
    }

    @Test
    fun databaseVersionMatchesTheLastMigration() {
        val text = source("memory/AppDatabase.kt")
        assertTrue(text.contains("version = 19,"))
        assertTrue(text.contains("MIGRATION_6_7"))
        assertTrue(text.contains("MIGRATION_7_8"))
        assertTrue(text.contains("MIGRATION_8_9"))
        assertTrue(text.contains("MIGRATION_9_10"))
        assertTrue(text.contains("MIGRATION_10_11"))
        assertTrue(text.contains("MIGRATION_11_12"))
        assertTrue(text.contains("MIGRATION_17_18"))
        assertTrue(text.contains("MIGRATION_18_19"))
        assertTrue(text.contains("block_memory_facts_insert_when_disabled"))
        assertTrue(text.contains("block_memory_facts_update_when_disabled"))
        assertTrue(text.contains("deny_unattested_task_memory_insert"))
        assertTrue(text.contains("deny_unattested_task_memory_update"))
        assertTrue(text.contains("ActiveMemoryControlEntity::class"))
        org.junit.Assert.assertFalse(text.contains("fallbackToDestructiveMigrationOnDowngrade()"))
    }
}
