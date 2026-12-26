package com.example.asu.awareness

import com.example.asu.memory.ActiveMemoryManager
import com.example.asu.memory.AppDatabase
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
    fun batteryAdaptationUsesTheSameRoomPreferenceAsLocalMemoryCommands() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val databaseName = "device-awareness-${System.nanoTime()}.db"
        val database = AppDatabase.create(context, databaseName, allowMainThreadQueries = true)
        try {
            val memory = ActiveMemoryManager.fromDatabase(database)
            val awareness = DeviceAwareness(context, memory)

            // The default is conservative and does not silently opt into terse replies.
            check(!awareness.conciseBatteryPreferred())

            memory.savePreference("gaya", "ringkas")
            check(awareness.conciseBatteryPreferred())

            // Preference updates are read from the same Room record.
            memory.savePreference("gaya", "rinci")
            check(!awareness.conciseBatteryPreferred())

            // A fact with a matching value is not treated as a preference.
            memory.saveFact("format_bukti", "ringkas")
            check(!awareness.conciseBatteryPreferred())
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }
}
