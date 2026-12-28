package com.example.asu.awareness

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.example.asu.awareness.DeviceObservation.Use
import com.example.asu.prefs.UserPrefs


fun androidSources(context: Context): List<Provider> {
    val app = context.applicationContext
    fun battery(id: String, topic: Topic, extract: (Intent) -> String?) =
        Provider(id, topic, { true }) {
            app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.let(extract)?.let { Reading(it, System.currentTimeMillis(), 30_000) }
        }
    return listOf(
        localTimeProvider(),
        Provider("power", Topic.POWER_SAVE, { true }) {
            app.getSystemService(android.os.PowerManager::class.java)?.let {
                Reading(it.isPowerSaveMode.toString(), System.currentTimeMillis(), 30_000)
            }
        },
        Provider("locale", Topic.LOCALE, { true }) {
            Reading(java.util.Locale.getDefault().toLanguageTag(), System.currentTimeMillis(), 60_000)
        },
        Provider("zone", Topic.ZONE, { true }) {
            Reading(java.time.ZoneId.systemDefault().id, System.currentTimeMillis(), 60_000)
        },
        battery("battery", Topic.BATTERY) { DeviceFacts.decode(it).forUse(Use.REPORT)?.percent?.toString() },
        battery("charging", Topic.CHARGING) { DeviceFacts.decode(it).forUse(Use.REPORT)?.charging?.toString() }
    )
}

// Device observation uses the existing Room-backed ActiveMemoryContext for adaptation.
// There is no second user-preference file store in the Android execution path.
internal class DeviceAwareness(
    context: Context,
    private val memory: com.example.asu.core.ActiveMemoryContext =
        com.example.asu.memory.ActiveMemoryManager.fromContext(context)
) : com.example.asu.core.DeviceAwarenessPort {
    private val app = context.applicationContext
    private val prefs = UserPrefs(context.applicationContext)

    internal suspend fun conciseBatteryPreferred(): Boolean = try {
        prefs.activeMemoryEnabled && memory.isMemoryEnabled() && memory.listMemorySummaries(100).any {
            it.category == com.example.asu.core.MemoryCategories.PREFERENCE &&
                it.factKey == "gaya" &&
                it.factValue.equals("ringkas", ignoreCase = true) &&
                it.verificationStatus == com.example.asu.core.MemoryVerification.VERIFIED
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    /**
     * Compatibility entry point for ChatFragment's local-only command surface.
     * All durable preference/fact operations use the same Room-backed memory
     * interface; no second Properties/flat-file memory store is created.
     */
    suspend fun localReply(text: String, typed: Boolean): String {
        if (!typed) return "Ketik langsung perintah lokal; perintah dari suara tidak disimpan."
        val clean = text.trim()
        if (clean.equals("/baterai", ignoreCase = true)) return batteryReply()
        val args = clean.split(Regex("\\s+"))
        if (args.firstOrNull()?.equals("/memori", ignoreCase = true) != true) {
            return "Perintah lokal tidak dikenali."
        }

        return try {
            when {
                args.size == 4 &&
                    args[1].equals("simpan", true) &&
                    args[2].equals("gaya", true) &&
                    args[3].lowercase() in setOf("ringkas", "rinci") -> {
                    if (!prefs.activeMemoryEnabled) return "Memori nonaktif. Jalankan /memori aktif untuk mengaktifkan kembali."
                    val result = memory.saveStructuredPreference("gaya", args[3].lowercase())
                    if (result.category == com.example.asu.core.MemoryCategories.PREFERENCE &&
                        result.factKey == "gaya" && result.factValue == args[3].lowercase()
                    ) {
                        "Preferensi gaya jawaban disimpan di memori perangkat."
                    } else {
                        "Preferensi tidak tersimpan; hasil penyimpanan tidak cocok."
                    }
                }
                args.size >= 4 &&
                    args[1].equals("simpan", true) &&
                    args[2].equals("fakta", true) -> {
                    if (!prefs.activeMemoryEnabled) return "Memori nonaktif. Jalankan /memori aktif untuk mengaktifkan kembali."
                    val fact = args.drop(3).joinToString(" ").split(":", limit = 2)
                    if (fact.size != 2 || fact[0].isBlank() || fact[1].isBlank()) {
                        "Format: /memori simpan fakta nama: nilai"
                    } else {
                        val result = memory.saveStructuredFact(fact[0].trim(), fact[1].trim())
                        if (result.category == com.example.asu.core.MemoryCategories.FACT) {
                            "Fakta disimpan di memori perangkat."
                        } else {
                            "Fakta tidak tersimpan; kategori hasil tidak cocok."
                        }
                    }
                }
                args.size == 2 && args[1].equals("lihat", true) -> {
                    val items = memory.listMemorySummaries(50)
                    if (items.isEmpty()) "Belum ada memori tersimpan."
                    else items.joinToString("\\n") {
                        "[${it.category}] ${it.factKey}: ${it.factValue} (${it.verificationStatus})"
                    }
                }
                args.size == 2 && args[1].equals("aktif", true) -> {
                    check(memory.setMemoryEnabled(true)) { "Room consent update failed" }
                    prefs.activeMemoryEnabled = true
                    "Memori aktif. Preferensi dan fakta yang disimpan secara eksplisit dapat digunakan kembali."
                }
                args.size == 2 && args[1].equals("nonaktif", true) -> {
                    check(memory.setMemoryEnabled(false)) { "Room consent update failed" }
                    prefs.activeMemoryEnabled = false
                    "Memori dinonaktifkan. aSu tidak akan membaca memori ke konteks model atau menyimpan perubahan baru."
                }
                args.size == 3 && args[1].equals("hapus", true) && args[2].equals("semua", true) -> {
                    val removed = memory.clearMemories()
                    "Semua memori aktif dihapus ($removed catatan). Riwayat chat dan checkpoint tugas tidak termasuk."
                }
                args.size >= 3 && args[1].equals("hapus", true) -> {
                    val key = args.drop(2).joinToString(" ").trim()
                    if (key.isBlank()) "Format: /memori hapus nama_kunci"
                    else if (memory.deleteMemory(key)) "Memori '$key' dihapus."
                    else "Memori '$key' tidak ditemukan."
                }
                else ->
                    "Perintah: /memori lihat, /memori simpan gaya ringkas, /memori simpan gaya rinci, atau /memori simpan fakta nama: nilai."
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Memori tidak tersedia; perubahan belum dapat dikonfirmasi."
        }
    }

    override suspend fun batteryReply(): String = batteryReply(null, false)

    internal suspend fun batteryReply(concise: Boolean?, suggest: Boolean): String =
        batteryReport(concise,suggest).text

    data class Report(val sample: DeviceObservation<DeviceFacts.Battery>, val text: String)
    suspend fun batteryReport(concise: Boolean?, suggest: Boolean): Report {
        val sample = try {
            DeviceFacts.broadcast(app)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: RuntimeException) {
            DeviceObservation<DeviceFacts.Battery>(DeviceObservation.Source.BATTERY_CHANGED,
                com.example.asu.chat.ReadStrategy.Status.FAILED)
        }
        val short = concise ?: conciseBatteryPreferred()
        val battery = sample.forUse(Use.REPORT) ?: return Report(sample,"Baterai tidak tersedia.")
        val level = battery.percent
        val status = when (battery.charging) {
            true -> " Sedang mengisi daya."
            false -> " Tidak mengisi daya."
            null -> ""
        }
        val report = if (short) "$level%" else "Baterai $level%.$status"
        val advice = when {
            !suggest -> ""
            level < 15 && battery.charging == false -> " Tunda tugas berat sampai ponsel terhubung ke pengisi daya."
            status.isEmpty() -> " Periksa sambungan daya sebelum memulai tugas panjang."
            else -> " Untuk tugas panjang, pantau sisa daya selama proses berlangsung."
        }
        return Report(sample,report+advice)
    }
}
