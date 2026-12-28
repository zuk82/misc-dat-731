package com.example.asu.chat

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.example.asu.chat.ReadStrategy.Sample
import com.example.asu.chat.ReadStrategy.Status

/** A condition can narrow only the existing read-only continuation.
 * The default follows the 20% low-power cutoff used in Chat focus planning. */
internal data class PowerRecovery(val above: Int) {
    companion object {
        private val prefix = Regex("""^(?:tolong )?(?:cek|periksa|lihat) (?:baterai|batre|daya)(?: dulu)?[.,]? (?:kalau|jika|bila) (?:(?:baterai|daya)(?:nya)? )?(?:masih )?(?:cukup|(?:di atas|lebih dari) (\d{1,3})\s*(?:persen|%)),? """)
        fun split(line: String): Pair<PowerRecovery, String>? {
            val match = prefix.find(line) ?: return null
            val limit = match.groupValues[1].ifEmpty { "20" }.toIntOrNull()?.takeIf { it in 0..100 } ?: return null
            return PowerRecovery(limit) to line.drop(match.value.length)
        }
        fun broadcast(context: Context): Sample<Int> {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return Sample(Status.TEMPORARY)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (intent.action != Intent.ACTION_BATTERY_CHANGED ||
                !intent.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ||
                scale <= 0 || level !in 0..scale) return Sample(Status.INVALID)
            return Sample(Status.VERIFIED, (100L * level / scale).toInt())
        }

        fun read(context: Context): Int? = try { broadcast(context).value }
            catch (_: RuntimeException) { null }
    }

    fun permits(level: Int?) = level != null && level in 0..100 && level > above

    suspend fun run(level: Int?, resume: suspend () -> String): String {
        val report = level?.takeIf { it in 0..100 }?.let { "Baterai $it%." } ?: "Baterai belum diketahui."
        return "$report Syarat di atas $above%.\n" + if (permits(level)) resume()
            else "Pemeriksaan pekerjaan kemarin ditahan. Tidak ada langkah yang diulang."
    }
}
