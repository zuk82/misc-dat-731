package com.example.asu.chat

import java.security.MessageDigest

/** No shell fragments or unbounded paths from a model. Preserve path and payload case. */
internal data class FileGoal(
    val kind: Kind, val path: String = "", val source: String = "",
    val old: String = "", val content: String = "", val code: String = "",
    val next: ShellInspection.Request? = null
) {
    enum class Kind { CREATE, UPDATE, COPY, DELETE, STATUS, RECHECK, REVOKE, HOLD, APPROVE }
    companion object {
        const val ABSENT = "absent"
        private const val FILE = "(~/asu-[a-zA-Z0-9_-]{1,48}[.]txt)"
        private const val TEXT = "([a-zA-Z0-9][a-zA-Z0-9 _-]{0,95})"
        private const val PREFIX = "(?i)(?:tolong |coba |mohon )?(?:(di termux,? )?)"
        private const val NOUN = "(?:(?:file|berkas) )?"
        private val forbidden = Regex("""(?i)\b(?:atau|dan|lalu|kemudian|selanjutnya|jangan|kecuali|tanpa|besok|nanti|batal|bukan|tapi|kalau|jika|setelah|sebelum|kirim|jalankan|hapus|timpa|gantinya|terus|jadi|menjadi|ke)\b""")
        private val patterns = listOf(
            Kind.CREATE to Regex("$PREFIX(?:buat(?:kan)?|bikin) $NOUN$FILE( di termux)? (?:berisi|isinya|dengan isi) $TEXT"),
            Kind.UPDATE to Regex("$PREFIX(?:ubah|ganti|perbarui|perbaharui) (?:isi )?$NOUN$FILE( di termux)? dari $TEXT (?:menjadi|jadi|ke) $TEXT"),
            Kind.DELETE to Regex("$PREFIX(?:hapus|buang) $NOUN$FILE( di termux)? (?:jika|kalau) (?:isinya|berisi) $TEXT"),
            Kind.COPY to Regex("$PREFIX(?:salin(?:kan)?|kopi|copy) $NOUN$FILE (?:ke|menjadi) $NOUN$FILE( di termux)?")
        )
        private val follow = Regex("""(?i)(?:tolong )?(periksa|cek|pastikan|lihat|tampilkan|cabut|lupakan)(?: ulang| lagi)? (?:hasil|efek|bukti)(?: berkas| perubahan| pekerjaan)? termux(?: tadi| terakhir| sebelumnya)?[?]?""")
        private val conditional = Regex("""(?i)[,.]? (?:kalau|jika|bila) (?:sudah |hasilnya )?(?:sesuai|cocok|berhasil|benar),? (?:lanjut(?:kan)? )?""")
        private val approve = Regex("(?i)setujui berkas ([a-f0-9]{12})")
        private val unsafe = Regex("""(?i)\b(?:buat(?:kan)?|bikin|perbarui|perbaharui|ubah|ganti|salin(?:kan)?|kopi|copy|hapus|buang)\b""")
        fun parse(raw: String): FileGoal? {
            val s = raw.trim()
            if (s.startsWith("setujui berkas", true)) return approve.matchEntire(s)?.let {
                FileGoal(Kind.APPROVE, code = it.groupValues[1].lowercase())
            } ?: FileGoal(Kind.HOLD)
            if (!s.contains("termux", true)) return null
            val clauses = if (s.length <= 600) conditional.split(s, 2) else listOf(s)
            follow.matchEntire(clauses.first())?.let {
                if (clauses.size == 2) {
                    if (it.groupValues[1].lowercase() !in setOf("cek", "periksa", "pastikan")) return FileGoal(Kind.HOLD)
                    val check = ShellInspection.parse(clauses.last()) ?: return FileGoal(Kind.HOLD)
                    return FileGoal(Kind.RECHECK, next = check)
                }
                return FileGoal(when (it.groupValues[1].lowercase()) {
                    "lihat", "tampilkan" -> Kind.STATUS
                    "cabut", "lupakan" -> Kind.REVOKE
                    else -> Kind.RECHECK
                })
            }
            // Recognize complete inspection syntax before looking for verbs. A path may itself contain "copy".
            if (ShellInspection.parse(s) != null) return null
            if (!unsafe.containsMatchIn(s) || !s.contains("~/")) return null
            if (s.length <= 360) for ((kind, pattern) in patterns) {
                val g = pattern.matchEntire(s)?.groupValues ?: continue
                val copy = kind == Kind.COPY
                if (g[1].isBlank() == g[if (copy) 4 else 3].isBlank()) continue
                if (copy && g[2] != g[3]) return FileGoal(kind, g[3], source = g[2])
                if (copy || g.drop(4).any { forbidden.containsMatchIn(it) || it != it.trim() }) continue
                when (kind) {
                    Kind.UPDATE -> if (g[4] != g[5]) return FileGoal(kind, g[2], old = digest(g[4]), content = g[5])
                    Kind.CREATE -> return FileGoal(kind, g[2], content = g[4])
                    Kind.DELETE -> return FileGoal(kind, g[2], old = digest(g[4]))
                    else -> Unit
                }
            }
            return FileGoal(Kind.HOLD)
        }

        fun digest(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }
        private val filename = Regex(FILE)
        private fun name(path: String): String {
            require(filename.matches(path))
            return path.drop(2)
        }
        private const val HEADER = "set -eu\numask 077\ncd \"\$HOME\"\n[ -d . ] && [ -x . ] && [ -r . ] || exit 41\n"
        fun probe(path: String): String {
            val file = name(path)
            return HEADER + """
                [ ! -L $file ] || exit 42
                if [ -e $file ]; then
                  [ -f $file ] && [ -r $file ] || exit 43
                  sha256sum $file
                else
                  printf '%s\n' 'absent  $file'
                fi
            """.trimIndent()
        }
        fun receipt(path: String, stdout: String): String? {
            val line = stdout.removeSuffix("\n")
            val value = line.substringBefore("  ")
            return value.takeIf { (value == ABSENT || value.matches(Regex("[0-9a-f]{64}"))) &&
                line == "$value  ${name(path)}" }
        }
    }

    fun script(expected: String): String {
        val file = name(path)
        fun same(f: String, hash: String): String {
            require(hash.matches(Regex("[0-9a-f]{64}")))
            return "[ ! -L $f ] && [ -f $f ] && [ \"\$(sha256sum $f)\" = '$hash  $f' ] || exit 44\n"
        }
        if (kind == Kind.DELETE) return HEADER + same(file, old) + "unlink $file"
        require(kind in listOf(Kind.CREATE, Kind.UPDATE, Kind.COPY))
        val fill = if (kind == Kind.COPY) {
            val src = name(source)
            same(src, expected) + "cat $src"
        } else {
            require(content.matches(Regex(TEXT)))
            "printf '%s' '$content'"
        }
        // Only publish a complete, verified private temporary file. ln -T never replaces a destination.
        val publish = if (kind == Kind.UPDATE) same(file, old) + "mv -T \"\$tmp\" $file"
            else "ln -T \"\$tmp\" $file"
        require(expected.matches(Regex("[0-9a-f]{64}")))
        return HEADER + "tmp=\$(mktemp .asu.XXXXXXXX)\ntrap 'rm -f \"\$tmp\"' EXIT\n" +
            "$fill > \"\$tmp\"\n[ \"\$(sha256sum \"\$tmp\")\" = \"$expected  \$tmp\" ] || exit 45\n$publish"
    }
}
