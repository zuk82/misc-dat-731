package com.example.asu.chat

import java.security.MessageDigest
import com.example.asu.llm.StatusClauses
import com.example.asu.core.WorkFileProbe

/** No shell fragments or unbounded paths from a model. Preserve path and payload case. */
internal data class FileGoal(
    val kind: Kind, val path: String = "", val source: String = "",
    val old: String = "", val content: String = "", val code: String = "",
    val reference: String = "",
    val continuation: FileContinuation? = null, val next: ShellInspection.Request? = null,
    val allowProcessSummary: Boolean = false
) {
    enum class Kind { CREATE, UPDATE, COPY, DELETE, LIST, STATUS, RECHECK, REVOKE, HOLD, APPROVE }
    companion object {
        const val ABSENT = "absent"
        private const val FILE = WorkFileProbe.FILE
        private const val TEXT = "([a-zA-Z0-9][a-zA-Z0-9 _-]{0,95})"
        private const val PREFIX = "(?i)(?:tolong |coba |mohon )?(?:((?:di|lewat|melalui|via) termux,? )?)"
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
        // A trailing verification is a postcondition, never a second free-form
        // command. Only the existing bounded file effects can satisfy it.
        private val checked = Regex("""(?i)(.{1,320}?),? (?:lalu|kemudian|dan) (baca (?:kembali|ulang)|(?:bandingkan|cocokkan) (?:hash|sha-?256)(?: keduanya)?)(?: (?:lewat|via|di|melalui) (termux))?[.!]?""")
        fun withVerification(raw: String): FileGoal? {
            if (raw.length > 400) return null
            val (goal,proof,suffix) = checked.matchEntire(raw.trim())?.destructured ?: return null
            if (suffix.isNotEmpty() && goal.contains("termux",true)) return null
            val request = parse(if (suffix.isNotEmpty()) "Di Termux $goal" else goal) ?: return null
            val copy = !proof.startsWith("baca",true)
            if (request.kind == Kind.HOLD) return request
            return request.takeIf {
                if (copy) it.kind == Kind.COPY else it.kind == Kind.CREATE || it.kind == Kind.UPDATE
            }
        }

        // An unqualified private-home path can suggest a provider for preview only.
        // Preserve the explicit parser contract and never infer approval or a read.
        fun suggestion(raw: String): FileGoal? {
            if (raw.length !in 10..340 || !raw.contains("~/asu-") || raw.contains("termux",true)) return null
            val line = raw.trim().replaceFirst(Regex("(?i)^(?:tolong|mohon|coba) "), "")
            return (withVerification("Di Termux $line") ?: parse("Di Termux $line"))?.takeIf { it.kind in setOf(Kind.CREATE,Kind.UPDATE,Kind.DELETE,Kind.COPY) }
        }

        fun parse(raw: String): FileGoal? {
            val s = raw.trim()
            if (s.startsWith("setujui berkas", true)) return approve.matchEntire(s)?.let {
                FileGoal(Kind.APPROVE, code = it.groupValues[1].lowercase())
            } ?: FileGoal(Kind.HOLD)
            val continuation = FileContinuation.parse(s)?.let { FileGoal(Kind.RECHECK, continuation = it) }
            if (!s.contains("termux", true)) return continuation
            FileHistory.parse(s)?.let { return it }
            val clauses = if (s.length <= 600) conditional.split(s, 2) else listOf(s)
            follow.matchEntire(clauses.first())?.let {
                if (clauses.size == 2) {
                    if (it.groupValues[1].lowercase() !in setOf("cek", "periksa", "pastikan")) return FileGoal(Kind.HOLD)
                    val check = ShellInspection.parse(clauses.last()) ?: return continuation ?: FileGoal(Kind.HOLD)
                    return FileGoal(Kind.RECHECK, next = check)
                }
                return FileGoal(when (it.groupValues[1].lowercase()) {
                    "lihat", "tampilkan" -> Kind.STATUS
                    "cabut", "lupakan" -> Kind.REVOKE
                    else -> Kind.RECHECK
                }, allowProcessSummary = StatusClauses.isResult(s.lowercase().removePrefix("tolong ").removeSuffix("?")))
            }
            if (continuation != null) return continuation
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
        private val HEADER = WorkFileProbe.HEADER
        private fun name(path: String) = WorkFileProbe.name(path)
        fun probe(path: String) = WorkFileProbe.script(path)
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
            return "stage=precondition\n[ ! -L $f ] && [ -f $f ] || exit 44\n" +
                "sum=\$(sha256sum $f)\n[ \"\$sum\" = '$hash  $f' ] || exit 44\n"
        }
        if (kind == Kind.DELETE) return HEADER + same(file, old) + "stage=delete\nunlink $file"
        require(kind in listOf(Kind.CREATE, Kind.UPDATE, Kind.COPY))
        require(expected.matches(Regex("[0-9a-f]{64}")))
        val fill = if (kind == Kind.COPY) {
            val src = name(source)
            same(src, expected) + "stage=copy\ncat $src"
        } else {
            require(content.matches(Regex(TEXT)))
            "stage=prepare\nprintf '%s' '$content'"
        }
        // Android can forbid hard links in app-private storage. Move within HOME only.
        // -T never follows a directory target. -n may silently skip an existing target,
        // so require consumption of our temporary file before accepting publication.
        val publish = if (kind == Kind.UPDATE) same(file, old) + "stage=replace\nmv -T \"\$tmp\" $file"
            else (if (kind == Kind.COPY) same(name(source), expected) else "") +
                "stage=publish\nmv -nT \"\$tmp\" $file"
        return HEADER + "stage=temporary\ntmp=\$(mktemp .asu.XXXXXXXX)\n" +
            "$fill > \"\$tmp\"\nstage=digest\nsum=\$(sha256sum \"\$tmp\")\n" +
            "[ \"\$sum\" = \"$expected  \$tmp\" ] || exit 45\n$publish\n" +
            "[ ! -e \"\$tmp\" ] && [ ! -L \"\$tmp\" ] || exit 46\ntmp="
    }
}
