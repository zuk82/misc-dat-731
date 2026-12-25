package com.example.asu.awareness

import java.io.IOException

/** The host must distinguish direct keyboard submissions from voice, intents and model text. */
class LocalMemory(private val memory: AdaptiveMemory) {
    fun command(text: String, typed: Boolean): String {
        if (!typed) return "Ketik langsung perintah /memori di chat."
        val args = text.trim().lowercase().split(Regex("\\s+"))
        if (args.first() != "/memori") return "Gunakan /memori untuk bantuan."
        return try {
            when (args.drop(1)) {
                listOf("aktif") -> {
                    memory.consent(true)
                    "Penyimpanan preferensi lokal aktif untuk profil perangkat ini."
                }
                listOf("nonaktif") -> {
                    memory.consent(false)
                    "Penggunaan dan penyimpanan dimatikan. Data lama masih dapat diperiksa."
                }
                listOf("lihat") -> memory.inspect().joinToString("\n") {
                    "${it.key} = ${it.value} · ${it.provenance} · sampai ${java.time.Instant.ofEpochMilli(it.expires)}"
                }.ifEmpty { "Tidak ada preferensi aktif." }
                listOf("hapus","semua") -> {
                    memory.erase()
                    "Memori adaptif dihapus dan dinonaktifkan. Riwayat chat dan data lama terpisah."
                }
                else -> when {
                    args.size == 3 && args[1] == "hapus" ->
                        if (memory.forget(args[2])) "Preferensi dihapus." else "Tidak ditemukan."
                    args.size == 4 && args[1] == "simpan" -> memory.session().use {
                        if (it.confirm(args[2], args[3])) "Disimpan lokal selama 90 hari."
                        else "Belum aktif atau pilihan tidak didukung."
                    }
                    else -> "Ketik /memori aktif, nonaktif, lihat, simpan gaya ringkas, simpan gaya rinci, hapus gaya, atau hapus semua. Berlaku untuk jawaban baterai pada profil perangkat."
                }
            }
        } catch (_: IOException) { "Penyimpanan tidak tersedia. Perubahan belum dapat dikonfirmasi." }
        catch (_: SecurityException) { "Akses penyimpanan ditolak." }
    }

    fun conciseBattery(): Boolean = memory.session().use { session ->
        session.view(Purpose.PERSONALIZE, setOf("gaya")).use {
            it.find("baterai").singleOrNull()?.value == "ringkas"
        }
    }
}
