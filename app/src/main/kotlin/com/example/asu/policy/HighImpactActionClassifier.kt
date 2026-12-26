package com.example.asu.policy

import java.util.Locale

/**
 * Klasifikasi konservatif untuk aksi yang mengubah keadaan eksternal secara signifikan.
 * reason() dipakai pada mode MONITOR; purchaseReason() menjaga persetujuan final belanja pada mode ON.
 */
object HighImpactActionClassifier {
    private val commitLabels = setOf(
        "send", "send message", "send now",
        "pay", "pay now", "confirm payment",
        "transfer", "transfer now", "withdraw",
        "buy now", "purchase", "place order", "confirm order",
        "delete", "delete permanently", "remove", "erase", "factory reset",
        "publish", "post", "submit",
        "kirim", "kirim pesan", "kirim sekarang", "kirimkan",
        "bayar", "bayar sekarang", "konfirmasi pembayaran",
        "beli", "beli sekarang", "pesan sekarang", "buat pesanan", "konfirmasi pesanan",
        "hapus", "hapus permanen", "hapus akun", "hapus data",
        "terbitkan", "publikasikan", "posting",
        "allow", "always allow", "grant", "grant access", "accept", "agree", "i agree",
        "authorize", "izinkan", "beri izin", "beri akses", "setuju", "setujui",
        "konfirmasi izin"
    )

    private val purchaseCommitLabels = setOf(
        "buy", "buy now", "purchase", "purchase now", "place order", "confirm order",
        "complete purchase", "order now", "pay", "pay now", "confirm payment",
        "beli", "beli sekarang", "buat pesanan", "konfirmasi pesanan",
        "pesan sekarang", "bayar", "bayar sekarang", "konfirmasi pembayaran",
        "selesaikan pesanan", "selesaikan pembayaran", "lakukan pembayaran"
    )

    /** Used in ON only for final purchase/payment controls, never ordinary navigation. */
    fun purchaseReason(action: String, target: String): String? {
        if (action != "clickText") return null
        val label = normalizeLabel(target)
        val isCommitControl = purchaseCommitLabels.any { label == it || label.startsWith("$it ") }
        return if (isCommitControl) {
            "Persetujuan diperlukan sebelum mengonfirmasi pembelian atau pembayaran."
        } else null
    }

    fun reason(action: String, target: String, riskContext: String = ""): String? {
        return when (action) {
            "tapAt" -> "Ketukan koordinat tidak memiliki label target yang dapat dibaca; persetujuan aksi diperlukan di mode MONITOR."
            "openUri" -> {
                val messageIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """kirim|kirimkan|mengirim|mengirimkan|send|sending""",
                    """pesan|message|chat|email|whatsapp"""
                )
                val paymentIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """bayar|membayar|bayarkan|pembayaran|payment|pay|transfer|withdraw|tarik""",
                    """uang|dana|saldo|pesanan|order|rekening|account"""
                )
                if (messageIntent || paymentIntent) {
                    "Deep link ini berada pada alur pengiriman pesan atau transaksi; persetujuan diperlukan sebelum aplikasi tujuan dibuka di mode MONITOR."
                } else null
            }
            "clickText" -> {
                val label = normalizeLabel(target)
                val messageIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """kirim|kirimkan|mengirim|mengirimkan|send|sending""",
                    """pesan|message|chat|email|whatsapp"""
                )
                val paymentIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """bayar|membayar|bayarkan|pembayaran|payment|pay|transfer|withdraw|tarik""",
                    """uang|dana|saldo|pesanan|order|rekening|account"""
                )
                val purchaseIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """beli|membeli|belikan|pembelian|buy|purchase|checkout|pesan|memesan|pemesanan""",
                    """barang|produk|pesanan|order|cart"""
                )
                val destructiveIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """hapus|menghapus|penghapusan|delete|remove|erase|reset""",
                    """file|folder|data|akun|account|repo|repository|perangkat|device|pesan|message"""
                )
                val permissionIntent = IntentContextMatcher.hasPositiveIntent(
                    riskContext,
                    """izinkan|mengizinkan|beri|memberi|memberikan|grant|granting|allow|allowing|give|giving|authorize|authorizing|accept|agree|setujui|menyetujui""",
                    """izin|akses|permission|access|lokasi|location|kamera|camera|mikrofon|microphone|kontak|contacts|notifikasi|notifications"""
                )
                if (commitLabels.any { label == it || label.startsWith("$it ") } ||
                    messageIntent || paymentIntent || purchaseIntent || destructiveIntent || permissionIntent
                ) {
                    "Aksi konfirmasi berdampak tinggi: tombol '$label' berada pada langkah yang dapat mengirim, membayar, membeli, menghapus data, mengubah izin/akses, atau memublikasikan sesuatu."
                } else null
            }
            "runTermux", "runTermuxScript" -> commandRiskReason(target)
            else -> null
        }
    }

    private fun normalizeLabel(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun commandRiskReason(command: String): String? {
        val value = command.lowercase(Locale.ROOT)
        val destructive = listOf(
            Regex("""(^|[;&|]\s*|\s)(sudo\s+)?(rm|rmdir|mv|dd|mkfs(?:\.[a-z0-9_-]+)?|wipefs|shred|truncate|reboot|shutdown|poweroff)(\s|$)"""),
            Regex("""\bgit\s+reset\s+--hard\b"""),
            Regex("""\bgit\s+clean\s+-[a-z]*f[a-z]*\b"""),
            Regex("""\bgit\s+push\b"""),
            Regex("""\b(curl|wget)\b[^;\n]*\|\s*(sh|bash)\b""")
        )
        if (destructive.any { it.containsMatchIn(value) }) {
            return "Perintah Termux terdeteksi berpotensi menghapus, menimpa, memublikasikan, atau mengubah sistem/remote."
        }
        return null
    }
}
