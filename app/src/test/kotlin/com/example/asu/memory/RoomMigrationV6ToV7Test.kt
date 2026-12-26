package com.example.asu.memory

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class RoomMigrationV6ToV7Test {
    @Test
    fun migrationIsAnIntentionalNoOp() {
        val statements = mutableListOf<String>()
        val db = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL") statements += (args?.getOrNull(0) as? String).orEmpty()
            null
        } as SupportSQLiteDatabase

        assertEquals(6, AppDatabase.MIGRATION_6_7.startVersion)
        assertEquals(7, AppDatabase.MIGRATION_6_7.endVersion)
        AppDatabase.MIGRATION_6_7.migrate(db)
        assertEquals(emptyList<String>(), statements)
    }
}
