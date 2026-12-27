package com.example.asu.policy

import java.text.Normalizer
import java.util.concurrent.CopyOnWriteArrayList

object Redactor {
    private const val MAX_INPUT_CHARS = 4096
    private const val MAX_REGISTERED_SECRETS = 128
    private const val MAX_SECRET_LENGTH = 4096

    private val knownSecrets = CopyOnWriteArrayList<String>()

    private val datePattern = Regex(
        """(?<!\d)(?:\d{1,2}[./-]\d{1,2}[./-]\d{2,4}|\d{4}[./-]\d{1,2}[./-]\d{1,2})(?!\d)"""
    )
    private val providerCodePattern = Regex("""\b[A-Z]-\d{4,8}\b""")
    private val secretHint = Regex("(?i)token|pass|pwd|sandi|secret|key|bearer|sk|ghp|github_pat|xox|akia|aiza|eyj")

    private val secretPatterns: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\btoken\b[ \t]*[:=][ \t]*\S[^\r\n]*""") to "[SECRET]",
        Regex("""(?i)\btoken\b[ \t]+(?=[A-Za-z0-9._~+/=-]*\d)[A-Za-z0-9._~+/=-]{4,}""") to "[SECRET]",
        Regex("""(?im)\b(?:password|passwd|pwd|passcode|passphrase|kata[ \t]+sandi|sandi|api[_ -]?key|client[_ -]?secret|access[_ -]?token|refresh[_ -]?token|secret)\b(?:[ \t]*[:=][ \t]*|[ \t]+is[ \t]+)\S[^\r\n]*""") to "[SECRET]",
        Regex("""(?i)\bBearer[ \t]+[^\s,;]+""") to "[SECRET]",
        Regex("""(?i)\b(?:gsk|sk|ghp|github_pat|xox[a-z])[-_][A-Za-z0-9_./=-]{16,}""") to "[SECRET]",
        Regex("""\bAKIA[0-9A-Z]{16}\b""") to "[SECRET]",
        Regex("""\bAIza[A-Za-z0-9_-]{30,}\b""") to "[SECRET]",
        Regex("""\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\b""") to "[SECRET]",
    )

    private val groupedPatterns: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\b(?:otp|one[- ]time\s+(?:password|code)|kode(?!\s+pos\b)|verifikasi|verification|code|pin|token)\b[^\d\n]{0,25}(?<!#)\d(?:[ -]?\d){3,7}\b""") to "[OTP]",
        Regex("""(?i)\b\d(?:[ -]?\d){3,7}\b[^\d\n]{0,25}\b(?:otp|kode(?!\s+pos\b)|verifikasi|verification|code|pin|token)\b""") to "[OTP]",
        Regex("""^\s*\d{3}[ -]\d{3}\s*$""") to "[NUM]",
        Regex("""^\s*(?:\d ){3,7}\d\s*$""") to "[NUM]",
    )

    private val dataPatterns: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}\b""") to "[EMAIL]",
        Regex("""(?i)\b(?:otp|one[- ]time\s+(?:password|code)|kode(?!\s+pos\b)(?:\s+verifikasi)?|verifikasi|verification(?:\s+code)?|security\s+code|code|pin|token)\b[^\d\n]{0,35}(?<!#)\d{4,8}\b""") to "[OTP]",
        Regex("""(?i)(?<!#)\b\d{4,8}\b[^\d\n]{0,35}\b(?:otp|kode(?!\s+pos\b)|verifikasi|verification|code|pin|token)\b""") to "[OTP]",
        Regex("""(?<!\d)(?:\d{4}[ -]){3}\d{4}(?!\d)""") to "[CARD]",
        Regex("""(?<!\d)\d{16}(?!\d)""") to "[ID_OR_CARD]",
        Regex("""(?i)(?:\bnpwp\b\s*[:#-]?\s*)?\d{2}\.\d{3}\.\d{3}\.\d-\d{3}\.\d{3}\b""") to "[NPWP]",
        Regex("""(?i)\b(?:phone|mobile|telephone|tel|whatsapp|nomor\s*(?:hp|telepon)|no\.?\s*(?:hp|telp|telepon))\b[^\d\n]{0,12}\+?\d[\d\s().-]{6,}\d""") to "[PHONE]",
        Regex("""(?<![\d.,])\+\d{1,3}(?:[ .()\-]*\d){7,12}(?!\d)""") to "[PHONE]",
        Regex("""(?<![\d.,])(?:\+62|62|0)[ .\-]?\(?\d{2,4}\)?[ .\-]?\d{3,4}[ .\-]?\d{3,5}(?!\d)""") to "[PHONE]",
        Regex("""(?<!\d)\d{10,19}(?!\d)""") to "[NUMBER]",
        Regex("""^\s*\d{4,8}\s*$""") to "[NUM]",
    )

    @Synchronized
    fun registerSecret(secret: String): Boolean {
        val normalized = normalizeForMatching(secret)
        if (normalized.length < 8 || normalized.length > MAX_SECRET_LENGTH) return false
        if (normalized in knownSecrets) return true
        if (knownSecrets.size >= MAX_REGISTERED_SECRETS) return false
        knownSecrets.add(normalized)
        return true
    }

    @Synchronized
    fun unregisterSecret(secret: String): Boolean = knownSecrets.remove(normalizeForMatching(secret))

    @Synchronized
    fun clearSecrets() = knownSecrets.clear()

    private fun isAscii(s: String): Boolean {
        for (i in 0 until s.length) if (s[i].code >= 0x80) return false
        return true
    }

    private fun hasZeroWidth(s: String): Boolean {
        for (i in 0 until s.length) {
            when (s[i].code) { 0x200B, 0x200C, 0x200D, 0x2060, 0xFEFF -> return true }
        }
        return false
    }

    private fun stripZeroWidth(s: String): String {
        val sb = StringBuilder(s.length)
        for (i in 0 until s.length) {
            when (s[i].code) { 0x200B, 0x200C, 0x200D, 0x2060, 0xFEFF -> Unit; else -> sb.append(s[i]) }
        }
        return sb.toString()
    }

    private fun normalizeForMatching(value: String): String {
        if (isAscii(value)) return value
        val n = Normalizer.normalize(value, Normalizer.Form.NFKC)
        return if (hasZeroWidth(n)) stripZeroWidth(n) else n
    }

    private fun hasDigitOrAt(s: String): Boolean {
        for (i in 0 until s.length) {
            val c = s[i]
            if (c in '0'..'9' || c == '@') return true
        }
        return false
    }

    /**
     * Seperti [redact] tetapi untuk teks panjang (hasil Termux, halaman file, catatan): disensor per potongan
     * pada batas baris/spasi agar tidak terpotong di 4096 karakter. Batas mutlak [maxChars].
     */
    internal fun containsRegisteredSecret(value: String) = knownSecrets.any { it in value }

    fun redactLarge(text: String, maxChars: Int = 400_000): String {
        if (text.length <= MAX_INPUT_CHARS) return redact(text)
        val bounded = if (text.length > maxChars) text.substring(0, maxChars) else text
        val out = StringBuilder(bounded.length)
        var start = 0
        while (start < bounded.length) {
            var end = minOf(start + MAX_INPUT_CHARS, bounded.length)
            if (end < bounded.length) {
                val newline = bounded.lastIndexOf('\n', end - 1)
                if (newline > start) {
                    end = newline + 1
                } else {
                    val space = bounded.lastIndexOf(' ', end - 1)
                    if (space > start) end = space + 1
                }
            }
            out.append(redact(bounded.substring(start, end)))
            start = end
        }
        return out.toString()
    }

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        val bounded = if (text.length > MAX_INPUT_CHARS) text.substring(0, MAX_INPUT_CHARS) else text
        var out = normalizeForMatching(bounded)

        for (secret in knownSecrets) out = out.replace(secret, "[SECRET]")

        val numeric = hasDigitOrAt(out)
        var protectedDates: ArrayList<String>? = null
        if (numeric) {
            out = providerCodePattern.replace(out, "[OTP]")
            val dates = ArrayList<String>(2)
            out = datePattern.replace(out) { match ->
                val index = dates.size
                dates.add(match.value)
                "\u0001ASU_DATE_${index}\u0002"
            }
            if (dates.isNotEmpty()) protectedDates = dates
        }

        if (secretHint.containsMatchIn(out)) {
            for ((regex, replacement) in secretPatterns) out = regex.replace(out, replacement)
        }

        if (numeric) {
            for ((regex, replacement) in groupedPatterns) out = regex.replace(out, replacement)
            for ((regex, replacement) in dataPatterns) out = regex.replace(out, replacement)
        }

        if (protectedDates != null) {
            for (index in protectedDates.indices) {
                out = out.replace("\u0001ASU_DATE_${index}\u0002", protectedDates[index])
            }
        }
        return out
    }

    fun redactAll(items: List<String>): List<String> {
        if (items.isEmpty()) return emptyList()
        val result = ArrayList<String>(items.size)
        for (item in items) result.add(redact(item))
        return result
    }
}
