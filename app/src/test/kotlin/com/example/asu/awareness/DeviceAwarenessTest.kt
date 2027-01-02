package com.example.asu.awareness

import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DeviceAwarenessTest {
    @Test
    fun currentInstructionOverridesPreferenceWithoutReplacingIt() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "battery-test.db", true)
        try {
            val prefs = UserPrefs(app)
            prefs.activeMemoryEnabled = true
            val memory = ActiveMemoryManager.fromDatabase(db, { prefs.activeMemoryEnabled }, { prefs.currentChatHistoryScope() })
            val device = DeviceAwareness(app, memory)
            app.sendStickyBroadcast(android.content.Intent(android.content.Intent.ACTION_BATTERY_CHANGED)
                .putExtra("level", 7).putExtra("scale", 100).putExtra("status", 3))
            memory.savePreference("gaya", "ringkas")
            check(device.batteryReply() == "7%")
            val query = com.example.asu.chat.LocalAdvice.parse("Cek sisa baterai, jawab rinci dan beri saran") as com.example.asu.chat.LocalAdvice.Battery
            val response = device.batteryReply(query.concise, query.suggest)
            check("Tidak mengisi" in response && "Tunda tugas" in response) { response }
            check(device.batteryReply() == "7%")
            check(memory.setMemoryEnabled(false))
            check(device.batteryReply().startsWith("Baterai 7%"))
        } finally { db.close() }
    }

    @Test
    fun batteryAdaptationUsesTheSameRoomPreferenceAsLocalMemoryCommands() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "device-awareness-${System.nanoTime()}.db"
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val prefs = UserPrefs(context)
            prefs.activeMemoryEnabled = true
            val memory = ActiveMemoryManager.fromDatabase(database, { prefs.activeMemoryEnabled }, { prefs.currentChatHistoryScope() })
            val awareness = DeviceAwareness(context, memory)
            check(memory.isMemoryEnabled())

            // Voice/model-originated calls cannot write local preference state.
            check(awareness.localReply("/memori simpan gaya ringkas", typed = false)
                .contains("Ketik langsung"))
            check(!awareness.conciseBatteryPreferred())

            // Explicit typed commands write to the same Room preference read by
            // battery adaptation; there is no second file-backed preferences store.
            check(awareness.localReply("/memori simpan gaya ringkas", typed = true)
                .contains("disimpan"))
            check(awareness.conciseBatteryPreferred())
            check(awareness.localReply("/memori lihat", typed = true).contains("gaya: ringkas"))

            // Preference updates are read from that same Room row.
            memory.savePreference("gaya", "rinci")
            check(!awareness.conciseBatteryPreferred())

            // A fact with a matching value is not treated as a preference.
            memory.saveStructuredFact("format_bukti", "ringkas")
            check(!awareness.conciseBatteryPreferred())

            // Disabling memory takes effect synchronously for model context, writes
            // and battery adaptation, while explicit deletion remains available.
            check(awareness.localReply("/memori nonaktif", typed = true).contains("dinonaktifkan"))
            check(!prefs.activeMemoryEnabled)
            check(!memory.isMemoryEnabled())
            check(!awareness.conciseBatteryPreferred())
            check(memory.retrieveRelevantContext("gaya") .isEmpty())
            check(awareness.localReply("/memori simpan gaya ringkas", typed = true)
                .contains("Memori nonaktif"))
            check(runCatching { memory.saveStructuredFact("blocked_write", "value") }.isFailure)
            check(runCatching {
                database.factDao().upsertMergedFact(
                    com.example.asu.memory.FactEntity(factKey = "room_bypass", factValue = "blocked")
                )
            }.isFailure)
            check(runCatching {
                database.factDao().insertFact(
                    com.example.asu.memory.FactEntity(factKey = "insert_bypass", factValue = "blocked")
                )
            }.isFailure)
            check(runCatching {
                database.factDao().insertFactRow(
                    com.example.asu.memory.FactEntity(factKey = "raw_insert_bypass", factValue = "blocked")
                )
            }.isFailure)
            check(runCatching {
                database.factDao().insertFactRow(
                    com.example.asu.memory.FactEntity(
                        factKey = "task_memory_bypass",
                        factValue = "dispatch is not evidence",
                        category = "TASK_MEMORY",
                        source = "ACTION_OBSERVED",
                        verificationStatus = "VERIFIED"
                    )
                )
            }.isFailure)

            // Explicit delete works even when memory is disabled.
            check(awareness.localReply("/memori hapus format_bukti", typed = true).contains("dihapus"))
            check(memory.listMemorySummaries(50).none { it.factKey == "format_bukti" })

            check(awareness.localReply("/memori aktif", typed = true).contains("Memori aktif"))
            check(prefs.activeMemoryEnabled)
            check(memory.isMemoryEnabled())
            check(awareness.localReply("/memori simpan fakta baru: boleh", typed = true)
                .contains("disimpan"))
            check(awareness.localReply("/memori hapus semua", typed = true).contains("dihapus"))
            check(memory.listMemorySummaries(50).isEmpty())
            check(!awareness.conciseBatteryPreferred())

            // Missing/corrupt consent metadata must never silently restore a grant.
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM active_memory_control WHERE id = 1"
            )
            check(!memory.isMemoryEnabled())
            check(runCatching {
                database.factDao().insertFact(
                    com.example.asu.memory.FactEntity(factKey = "missing_consent", factValue = "blocked")
                )
            }.isFailure)
            check(runCatching {
                database.factDao().insertFactRow(
                    com.example.asu.memory.FactEntity(factKey = "missing_consent_raw", factValue = "blocked")
                )
            }.isFailure)
            check(awareness.localReply("/memori aktif", typed = true).contains("Memori aktif"))
            check(memory.isMemoryEnabled())
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }
}
