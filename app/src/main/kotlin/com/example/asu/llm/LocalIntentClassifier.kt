package com.example.asu.llm

import java.util.Locale

internal enum class LocalIntentType {
    TIME,
    DATE,
    BATTERY,
    BACK,
    OBSERVE_SCREEN,
    OBSERVE_NOTIFICATIONS,
    OPEN_APP,
    TERMUX,
    SAVE_FACT,
    SAVE_PREFERENCE,
    LIST_MEMORY
}

internal data class LocalIntent(
    val type: LocalIntentType,
    val argument: String = ""
)

/**
 * Klasifikasi intent lokal yang konservatif.
 *
 * Hanya pola perintah/pertanyaan yang eksplisit dan sudah didukung adapter
 * yang boleh diproses tanpa Otak Online. Kemiripan kata di tengah kalimat
 * tidak cukup untuk memicu aksi atau jawaban lokal.
 */
internal object LocalIntentClassifier {
    fun classify(prompt: String): LocalIntent? {
        val clean = prompt.trim()
        if (clean.isEmpty()) return null

        val normalized = normalize(clean)

        val timeQueries = setOf(
            "jam berapa",
            "jam berapa sekarang",
            "sekarang jam berapa",
            "pukul berapa",
            "pukul berapa sekarang",
            "sekarang pukul berapa"
        )
        if (normalized in timeQueries) return LocalIntent(LocalIntentType.TIME)

        val dateQueries = setOf(
            "tanggal berapa",
            "tanggal berapa sekarang",
            "sekarang tanggal berapa",
            "hari ini tanggal berapa",
            "hari apa",
            "hari apa sekarang",
            "sekarang hari apa"
        )
        if (normalized in dateQueries) return LocalIntent(LocalIntentType.DATE)

        val batteryQueries = setOf(
            "baterai",
            "status baterai",
            "sisa baterai",
            "baterai berapa",
            "berapa persen baterai",
            "berapa persen baterai sekarang"
        )
        if (normalized in batteryQueries) return LocalIntent(LocalIntentType.BATTERY)

        if (normalized in setOf("kembali", "back", "tombol kembali")) {
            return LocalIntent(LocalIntentType.BACK)
        }


        val screenQueries = setOf(
            "lihat layar",
            "lihat layar sekarang",
            "cek layar",
            "periksa layar",
            "amati layar",
            "amati layar sekarang",
            "baca layar sekarang",
            "apa yang terlihat di layar"
        )
        if (normalized in screenQueries) return LocalIntent(LocalIntentType.OBSERVE_SCREEN)
        if (Regex("""(?i)^(?:lihat|amati|periksa|cek|baca)\s+(?:apa\s+yang\s+)?(?:ada\s+)?(?:di\s+)?layar(?:\s+sekarang)?$""")
                .matches(normalized)
        ) {
            return LocalIntent(LocalIntentType.OBSERVE_SCREEN)
        }

        val notificationQueries = setOf(
            "cek notifikasi",
            "cek notifikasi terbaru",
            "lihat notifikasi",
            "lihat notifikasi terbaru",
            "baca notifikasi",
            "baca notifikasi terbaru",
            "periksa notifikasi",
            "periksa notifikasi terbaru",
            "notifikasi terbaru",
            "ada notifikasi apa",
            "ada notifikasi terbaru"
        )
        if (normalized in notificationQueries) return LocalIntent(LocalIntentType.OBSERVE_NOTIFICATIONS)

        extractArgument(
            normalized,
            Regex("(?i)^(?:cek|lihat|baca|periksa)\\s+(\\d{1,2})\\s+notifikasi(?:\\s+terbaru)?$")
        )?.let { requestedLimit ->
            val limit = requestedLimit.toIntOrNull() ?: return@let
            if (limit in 1..20) return LocalIntent(LocalIntentType.OBSERVE_NOTIFICATIONS, limit.toString())
        }

        LocalAppCommandParser.parseTarget(clean)?.let {
            return LocalIntent(LocalIntentType.OPEN_APP, it)
        }

        extractArgument(clean, Regex("(?i)^jalankan\\s+termux\\s+(.+)$"))?.let {
            return LocalIntent(LocalIntentType.TERMUX, it)
        }
        extractArgument(clean, Regex("(?i)^termux\\s+(.+)$"))?.let {
            return LocalIntent(LocalIntentType.TERMUX, it)
        }

        extractArgument(clean, Regex("(?i)^ingat\\s+bahwa\\s+(.+)$"))?.let {
            return LocalIntent(LocalIntentType.SAVE_FACT, it)
        }
        extractArgument(clean, Regex("(?i)^ingat:\\s*(.+)$"))?.let {
            return LocalIntent(LocalIntentType.SAVE_FACT, it)
        }
        extractArgument(clean, Regex("(?i)^simpan\\s+fakta\\s+(.+)$"))?.let {
            return LocalIntent(LocalIntentType.SAVE_FACT, it)
        }
        extractArgument(clean, Regex("(?i)^preferensi\\s+(.+)$"))?.let {
            return LocalIntent(LocalIntentType.SAVE_PREFERENCE, it)
        }

        if (normalized in setOf("apa yang kamu ingat", "daftar memori", "fakta saya", "fakta")) {
            return LocalIntent(LocalIntentType.LIST_MEMORY)
        }

        return null
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd('?', '.', '!', ',')

    private fun extractArgument(value: String, pattern: Regex): String? =
        pattern.matchEntire(value.trim())?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
}
