package com.example.asu.llm

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.example.asu.core.ActiveMemoryContext
import com.example.asu.core.MemoryCategories
import com.example.asu.core.MemoryProvenance
import com.example.asu.core.MemoryVerification
import com.example.asu.executor.ToolRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Hasil eksekusi dari Otak Lokal.
 */
data class LocalCapabilityResult(
    val handled: Boolean,
    val responseText: String,
    val actionJson: String? = null,
    val providerName: String = LocalCapabilityAdapter.PROVIDER_NAME
)

/**
 * Adaptor Kemampuan Lokal aSu.
 *
 * Hanya menjalankan intent deterministik yang dikenali secara eksplisit oleh
 * LocalIntentClassifier. Permintaan ambigu diteruskan ke Otak Online.
 */
class LocalCapabilityAdapter(
    private val memoryManager: ActiveMemoryContext? = null,
    private val clock: () -> Date = { Date() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() }
) {

    suspend fun canHandle(prompt: String): Boolean = withContext(Dispatchers.Default) {
        LocalIntentClassifier.classify(prompt) != null
    }

    suspend fun execute(
        prompt: String,
        context: Context?
    ): LocalCapabilityResult = withContext(Dispatchers.Default) {
        val intent = LocalIntentClassifier.classify(prompt)
            ?: return@withContext notHandledResult()

        when (intent.type) {
            LocalIntentType.TIME -> {
                val timeZone = timeZoneProvider()
                val timeStr = SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).apply {
                    this.timeZone = timeZone
                }.format(clock())
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Waktu lokal perangkat adalah pukul $timeStr (${timeZone.id})."
                )
            }

            LocalIntentType.DATE -> {
                val dateStr = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("id", "ID")).apply {
                    timeZone = timeZoneProvider()
                }.format(clock())
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Hari ini adalah $dateStr."
                )
            }

            LocalIntentType.BATTERY -> {
                val batteryLevel = context?.let { ctx ->
                    try {
                        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                        val batteryStatus = ctx.registerReceiver(null, filter)
                        val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                        val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                        if (level >= 0 && scale > 0) (level * 100) / scale else null
                    } catch (_: Exception) {
                        null
                    }
                }
                val text = if (batteryLevel != null) {
                    "Sisa baterai perangkat: $batteryLevel%."
                } else {
                    "Tidak dapat membaca level baterai saat ini."
                }
                LocalCapabilityResult(handled = true, responseText = text)
            }

            LocalIntentType.BACK -> {
                val actionJson = JSONObject().apply {
                    put("action", "globalBack")
                }.toString()
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Menjalankan navigasi kembali...",
                    actionJson = actionJson
                )
            }

            LocalIntentType.OBSERVE_SCREEN -> {
                val actionJson = JSONObject().apply {
                    put("action", ToolRegistry.OBSERVE_SCREEN)
                }.toString()
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Memeriksa keadaan layar saat ini...",
                    actionJson = actionJson
                )
            }

            LocalIntentType.OBSERVE_NOTIFICATIONS -> {
                val actionJson = JSONObject().apply {
                    put("action", ToolRegistry.OBSERVE_NOTIFICATIONS)
                    if (intent.argument.isNotBlank()) put("target", intent.argument)
                }.toString()
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Memeriksa notifikasi terbaru...",
                    actionJson = actionJson
                )
            }

            LocalIntentType.OPEN_APP -> {
                val actionJson = JSONObject().apply {
                    put("action", "openApp")
                    put("target", intent.argument)
                }.toString()
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Membuka aplikasi ${intent.argument}...",
                    actionJson = actionJson
                )
            }

            LocalIntentType.TERMUX -> {
                val actionJson = JSONObject().apply {
                    put("action", "runTermux")
                    put("target", intent.argument)
                }.toString()
                LocalCapabilityResult(
                    handled = true,
                    responseText = "Menjalankan perintah Termux: ${intent.argument}",
                    actionJson = actionJson
                )
            }

            LocalIntentType.SAVE_FACT -> saveFact(intent.argument)

            LocalIntentType.SAVE_PREFERENCE -> savePreference(intent.argument)

            LocalIntentType.LIST_MEMORY -> listMemory()
        }
    }

    private suspend fun saveFact(content: String): LocalCapabilityResult {
        val manager = memoryManager ?: return notHandledResult()
        val parts = content.split(":", limit = 2)
        val key = if (parts.size == 2) parts[0].trim() else "info_${UUID.randomUUID()}"
        val value = if (parts.size == 2) parts[1].trim() else parts[0].trim()
        if (key.isBlank() || value.isBlank()) return notHandledResult()

        val saved = manager.saveStructuredFact(
            key = key,
            value = value,
            category = MemoryCategories.FACT,
            source = MemoryProvenance.USER_STATED,
            verificationStatus = MemoryVerification.VERIFIED
        )
        return LocalCapabilityResult(
            handled = true,
            responseText = "✅ Memori berhasil dicatat: '${saved.factKey}' = '${saved.factValue}' (Kategori: ${saved.category})"
        )
    }

    private suspend fun savePreference(content: String): LocalCapabilityResult {
        val manager = memoryManager ?: return notHandledResult()
        val parts = content.split(":", limit = 2)
        val key = if (parts.size == 2) parts[0].trim() else "pref_${UUID.randomUUID()}"
        val value = if (parts.size == 2) parts[1].trim() else parts[0].trim()
        if (key.isBlank() || value.isBlank()) return notHandledResult()

        val saved = manager.saveStructuredPreference(key, value)
        return LocalCapabilityResult(
            handled = true,
            responseText = "✅ Preferensi berhasil disimpan: '${saved.factKey}' = '${saved.factValue}'"
        )
    }

    private suspend fun listMemory(): LocalCapabilityResult {
        val manager = memoryManager ?: return notHandledResult()
        val allFacts = manager.listMemorySummaries(100)
        val response = if (allFacts.isEmpty()) {
            "Memori aktif saat ini masih kosong."
        } else {
            "Daftar Memori Aktif aSu (${allFacts.size} item):\n" +
                allFacts.take(10).joinToString("\n") {
                    "• [${it.category}] ${it.factKey}: ${it.factValue} (${it.verificationStatus})"
                }
        }
        return LocalCapabilityResult(handled = true, responseText = response)
    }

    private fun notHandledResult() = LocalCapabilityResult(
        handled = false,
        responseText = "Permintaan ini memerlukan penalaran kompleks dari Otak Online (Gemini/Groq). Pastikan koneksi internet aktif dan API Key telah dikonfigurasi di Pengaturan aSu."
    )

    companion object {
        // Needs a foreground ActivityResultCaller. Never serialize a draft as a tool plan.
        internal fun localDraft(prompt: String): WhatsAppDraft? = WhatsAppDraft.parse(prompt)

        const val PROVIDER_NAME = "Kemampuan Lokal (Berbasis Aturan Android)"
    }
}
