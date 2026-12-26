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
        for (path in listOf("memory/FactEntity.kt", "planner/PlannerEntity.kt", "termux/TermuxJobEntity.kt")) {
            assertFalse("$path memuat defaultValue", source(path).contains("defaultValue"))
        }
    }

    @Test
    fun databaseVersionMatchesTheLastMigration() {
        val text = source("memory/AppDatabase.kt")
        assertTrue(text.contains("version = 7,"))
        assertTrue(text.contains("MIGRATION_6_7"))
        assertTrue(text.contains("fallbackToDestructiveMigrationOnDowngrade()"))
    }
}
