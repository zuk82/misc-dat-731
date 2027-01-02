package com.example.asu.llm

import java.util.Locale

/**
 * Parser deterministik untuk perintah membuka aplikasi.
 *
 * Prefix yang lebih spesifik harus berada sebelum prefix umumnya agar nama target
 * tidak ikut membawa kata "app"/"aplikasi". Perintah Termux dikecualikan supaya
 * "jalankan termux ..." tidak pernah salah diarahkan sebagai nama aplikasi.
 */
internal object LocalAppCommandParser {
    private val openAppPrefixes = listOf(
        "masuk ke ",
        "bisakah kamu bukakan ",
        "bisakah kamu buka ",
        "bisakah bukakan ",
        "bisakah buka ",
        "bisa tolong bukakan ",
        "bisa tolong buka ",
        "bisa bukakan ",
        "bisa buka ",
        "tolong bantu bukakan ",
        "tolong bantu buka ",
        "tolong bukakan ",
        "tolong buka ",
        "mohon bukakan ",
        "mohon buka ",
        "jalankan aplikasi ",
        "jalankan app ",
        "bukain aplikasi ",
        "bukain app ",
        "bukain ",
        "bukakan ",
        "buka aplikasi ",
        "buka app ",
        "buka ",
        "could you open ",
        "can you open ",
        "would you open ",
        "will you open ",
        "could you please open ",
        "can you please open ",
        "please help open ",
        "please open ",
        "please launch ",
        "could you launch ",
        "can you launch ",
        "open app ",
        "open ",
        "start ",
        "launch "
    )

    // Do not let a direct-open shortcut consume a compound user intention.
    // Returning null allows TwoBrainRouter to pass the complete request to planning.
    private val compoundActionConnector = Regex(
        """(?i)\s+(?:dan|lalu|kemudian|setelah(?:\s+itu)?|sekaligus|sambil|untuk|supaya|agar|biar|bacakan|baca|membaca|ambil|ambilkan|foto|rekam|cari|belanja|belikan|beli|pesan|pindai|scan|kirim|hubungi|telepon|tulis|jalankan|pasang|instal|install|edit|and|then|after(?:\s+that)?|also|while|to)\s+|\s+[&+]\s+"""
    )

    private val commaFollowedByAction = Regex(
        """(?i),\s*(?:kirim|cari|buat|catat|ubah|hapus|hubungi|telepon|tulis|bacakan|baca|ambil|foto|belanja|beli|pesan|pindai|scan|jalankan|pasang|instal|install|search|send|create|save|delete|call|write|run|open|repo(?:sitory|sitori)?|cek|check|periksa|lihat|build|apk|actions?|workflow|hasil)\b"""
    )

    // A constraint after the app name belongs to the request, not to the app name.
    private val targetConstraintBoundary = Regex(
        """(?i)\s+(?:tanpa|without|jangan|dont|do\s+not|but|tapi|tetapi|namun)\s+.*$"""
    )
    private val leadingRequestFiller = Regex(
        """(?i)^(?:(?:aku|saya)\s+(?:mau|ingin|pengen|pingin)\s+|(?:silakan|silahkan|kindly|coba|tolong|mohon|please)\s+)"""
    )
    private val displayOpenTargets = setOf(
        "pengaturan", "settings", "kamera", "camera", "galeri", "gallery", "browser", "file"
    )

    fun parseTarget(command: String): String? {
        if (OpeningContext.information(command)) return null
        if (com.example.asu.discovery.LocalRequests.clarification(command) != null) return null
        val clean = command.trim()
        if (clean.isEmpty()) return null

        val working = clean.replace(leadingRequestFiller, "").trim()
        val normalized = working.lowercase(Locale.ROOT)
            .trimEnd('?', '.', '!', ',')
        if (normalized.startsWith("termux ") || normalized.startsWith("jalankan termux ")) {
            return null
        }
        if (normalized.startsWith("tampilkan ")) {
            val raw = working.substring("tampilkan ".length).trim().trimEnd('?', '.', '!', ',')
            val head = raw.substringBefore(',').trim()
            val key = head.lowercase(Locale.ROOT)
            return when {
                key.startsWith("kamera") || key.startsWith("camera") ->
                    TargetNormalizer.normalize(head)
                key in displayOpenTargets -> TargetNormalizer.normalize(raw)
                else -> null
            }
        }

        // Jangan biarkan prefix umum menganggap kata "app"/"aplikasi" sebagai target
        // ketika prefix khususnya dikirim tanpa nama aplikasi.
        if (openAppPrefixes.any { normalized == it.trim() }) return null

        val prefix = openAppPrefixes.firstOrNull { normalized.startsWith(it) } ?: return null
        val rawTarget = working.substring(prefix.length).trim().trimEnd('?', '.', '!', ',')
        if (com.example.asu.discovery.LocalRequests.parse(clean)?.let { it.quoted && it.purpose == com.example.asu.discovery.Purpose.OPEN } == true) return rawTarget
        if (compoundActionConnector.containsMatchIn(rawTarget) || commaFollowedByAction.containsMatchIn(rawTarget)) {
            return null
        }
        val target = TargetNormalizer.normalize(rawTarget.replace(targetConstraintBoundary, ""))
        return target.takeIf { it.isNotEmpty() }
    }
}
