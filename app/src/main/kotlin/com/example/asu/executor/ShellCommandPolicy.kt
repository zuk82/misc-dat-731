package com.example.asu.executor

/**
 * Classifies a shell command by its whole effect, not by its first word.
 *
 * A read-only mandate must not be bypassed with `cat file; rm file`, a pipeline
 * ending in `tee`, or a script whose later line mutates state. The classifier is
 * deliberately conservative: unknown commands are not read-only.
 */
object ShellCommandPolicy {
    enum class Effect {
        READ_ONLY,
        MUTATING,
        UNKNOWN
    }

    data class Analysis(val effect: Effect, val reason: String)

    private val readOnlyBases = setOf(
        "ls", "cat", "head", "tail", "grep", "wc", "df", "du", "ps", "pgrep", "uname", "which", "id",
        "hostname", "pwd", "date", "echo", "printf", "ping", "stat", "file", "uptime", "whoami",
        "readlink", "realpath", "basename", "dirname", "sha256sum", "sha1sum", "md5sum", "cksum",
        "sort", "uniq", "cut", "tr", "nl", "strings", "diff", "cmp", "test", "[", "true", "false"
    )
    private val mutatingBases = setOf(
        "pkg", "apt", "apt-get", "npm", "npx", "pip", "pip3", "git", "systemctl", "service", "mkdir",
        "cp", "mv", "rm", "rmdir", "unlink", "ssh", "scp", "rsync", "docker", "docker-compose", "sed", "awk", "tee", "touch",
        "chmod", "chown", "chgrp", "ln", "truncate", "install", "curl", "wget", "python", "python3",
        "node", "bash", "sh", "zsh", "fish", "make", "cargo", "go", "java", "javac", "gradle", "adb",
        "am", "pm", "svc", "settings", "input", "cmd", "su", "sudo", "env", "xargs", "find", "dd"
    )
    private val gitReadOnly = setOf(
        "status", "diff", "log", "show", "rev-parse", "ls-files", "ls-tree", "cat-file", "blame",
        "shortlog", "describe", "grep", "whatchanged", "count-objects", "fsck"
    )
    private val gitMutating = setOf(
        "add", "am", "apply", "checkout", "cherry-pick", "clean", "clone", "commit", "fetch", "gc",
        "init", "merge", "mv", "prune", "pull", "push", "rebase", "reset", "restore", "revert",
        "rm", "switch", "update-ref", "update-index", "write-tree", "read-tree", "symbolic-ref"
    )

    fun analyze(raw: String): Analysis {
        val command = raw.trim()
        if (command.isEmpty()) return Analysis(Effect.UNKNOWN, "perintah kosong")
        if (command.any { it == '\u0000' || (it.code < 0x20 && it != '\n' && it != '\t') }) {
            return Analysis(Effect.UNKNOWN, "perintah memuat karakter kontrol")
        }
        if (hasCommandSubstitution(command)) {
            return Analysis(Effect.UNKNOWN, "substitusi perintah tidak dapat dinilai aman")
        }

        val lexed = lex(command) ?: return Analysis(Effect.UNKNOWN, "kutip atau operator shell tidak lengkap")
        if (lexed.isEmpty()) return Analysis(Effect.UNKNOWN, "perintah kosong")
        var sawPipeOrSequence = false
        var current = mutableListOf<String>()
        val segments = mutableListOf<List<String>>()
        for (token in lexed) {
            when {
                token.operator -> when (token.value) {
                    "|", ";", "&&", "||", "\n" -> {
                        sawPipeOrSequence = true
                        if (current.isEmpty()) return Analysis(Effect.UNKNOWN, "operator shell tanpa perintah")
                        segments += current.toList()
                        current = mutableListOf()
                    }
                    ">", ">>", "<", "<<", "&", "&>", "<>", "(", ")" ->
                        return Analysis(Effect.MUTATING, "redireksi/operator shell dapat mengubah keadaan")
                    else -> return Analysis(Effect.UNKNOWN, "operator shell tidak dikenal")
                }
                else -> current += token.value
            }
        }
        if (current.isEmpty()) return Analysis(Effect.UNKNOWN, "operator shell di akhir perintah")
        segments += current.toList()
        if (segments.isEmpty()) return Analysis(Effect.UNKNOWN, "perintah kosong")
        if (sawPipeOrSequence && segments.size < 2) return Analysis(Effect.UNKNOWN, "operator shell tidak lengkap")

        var unknown: Analysis? = null
        for (segment in segments) {
            val result = analyzeSimple(segment)
            if (result.effect == Effect.MUTATING) return result
            if (result.effect == Effect.UNKNOWN) unknown = result
        }
        return unknown ?: Analysis(Effect.READ_ONLY, "seluruh operasi bersifat baca-saja")
    }

    private fun analyzeSimple(tokens: List<String>): Analysis {
        if (tokens.isEmpty()) return Analysis(Effect.UNKNOWN, "segmen kosong")
        var index = 0
        while (index < tokens.size && isAssignment(tokens[index])) index++
        if (index >= tokens.size) return Analysis(Effect.UNKNOWN, "hanya assignment tanpa perintah")
        val base = tokens[index].substringAfterLast('/')
        if (base != tokens[index]) return Analysis(Effect.UNKNOWN, "path perintah absolut tidak dinilai aman")
        val args = tokens.drop(index + 1)
        if (base == "git") return analyzeGit(args)
        if (base == "dd") {
            val command = (listOf(base) + args).joinToString(" ")
            return if (ReadPathPolicy.isSafeReadDd(command)) {
                Analysis(Effect.READ_ONLY, "dd baca-saja tervalidasi")
            } else Analysis(Effect.MUTATING, "dd tidak memenuhi bentuk baca-saja")
        }
        if (base == "curl") return analyzeCurl(args)
        if (base == "find") return analyzeFind(args)
        if (base == "sort" && args.any { it == "-o" || it.startsWith("--output") }) {
            return Analysis(Effect.MUTATING, "sort menulis output")
        }
        if (base == "uniq" && args.count { !it.startsWith("-") } > 1) {
            return Analysis(Effect.MUTATING, "uniq dengan argumen output menulis file")
        }
        if (base == "diff" && args.any { it.startsWith("--output") }) {
            return Analysis(Effect.MUTATING, "diff menulis output")
        }
        if (base in readOnlyBases) return Analysis(Effect.READ_ONLY, "perintah baca-saja")
        if (base in mutatingBases) return Analysis(Effect.MUTATING, "perintah dapat mengubah keadaan")
        return Analysis(Effect.UNKNOWN, "perintah tidak teridentifikasi")
    }

    private fun analyzeFind(args: List<String>): Analysis {
        val mutating = setOf("-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprint0", "-fprintf", "-fls")
        return if (args.any { it in mutating }) {
            Analysis(Effect.MUTATING, "find dapat menghapus atau mengeksekusi perintah")
        } else Analysis(Effect.READ_ONLY, "find baca-saja")
    }

    private fun analyzeCurl(args: List<String>): Analysis {
        val blocked = setOf(
            "-X", "--request", "-d", "--data", "--data-raw", "--data-binary", "--data-urlencode",
            "-F", "--form", "--form-string", "-T", "--upload-file", "-o", "--output", "-O", "--remote-name",
            "-J", "--remote-header-name", "-D", "--dump-header", "-c", "--cookie-jar", "-b", "--cookie",
            "-K", "--config", "--libcurl", "--trace", "--trace-ascii", "--stderr", "--output-dir",
            "--create-dirs", "--etag-save", "--netrc-file", "--proxy-user", "-u", "--user"
        )
        for (i in args.indices) {
            val arg = args[i]
            if (arg in blocked || blocked.any { arg.startsWith("$it=") }) {
                return Analysis(Effect.MUTATING, "curl memuat opsi yang menulis/mengirim data")
            }
            if (arg == "-X" || arg == "--request") {
                val method = args.getOrNull(i + 1)?.uppercase()
                if (method != null && method != "GET" && method != "HEAD") {
                    return Analysis(Effect.MUTATING, "curl memakai metode non-baca")
                }
            }
        }
        return Analysis(Effect.READ_ONLY, "curl GET/HEAD baca-saja")
    }

    private fun analyzeGit(args: List<String>): Analysis {
        var index = 0
        while (index < args.size) {
            val arg = args[index]
            when {
                arg == "-C" || arg == "-c" || arg == "--git-dir" || arg == "--work-tree" -> index += 2
                arg.startsWith("--git-dir=") || arg.startsWith("--work-tree=") -> index++
                arg in setOf("--no-pager", "--paginate", "--bare", "--literal-pathspecs", "--glob-pathspecs",
                    "--noglob-pathspecs", "--icase-pathspecs", "--no-optional-locks", "--version", "--help") -> index++
                arg.startsWith("-") -> return Analysis(Effect.UNKNOWN, "opsi git tidak dikenal")
                else -> break
            }
        }
        if (index >= args.size) return Analysis(Effect.UNKNOWN, "subperintah git tidak ada")
        val sub = args[index]
        val rest = args.drop(index + 1)
        if (sub in gitReadOnly) {
            if (sub == "diff" && rest.any { it.startsWith("--output") || it == "--ext-diff" || it == "--textconv" }) {
                return Analysis(Effect.MUTATING, "git diff dapat menulis atau mengeksekusi program")
            }
            return Analysis(Effect.READ_ONLY, "git $sub baca-saja")
        }
        if (sub == "branch") {
            val readOnlyFlags = setOf("--show-current", "--list", "-a", "-r", "-v", "-vv", "--verbose", "--all",
                "--remotes", "--contains", "--merged", "--no-merged", "--format", "--sort", "--points-at",
                "--column", "--no-column")
            return if (rest.all { it in readOnlyFlags || it.startsWith("--format=") || it.startsWith("--sort=") }) {
                Analysis(Effect.READ_ONLY, "git branch baca-saja")
            } else Analysis(Effect.MUTATING, "git branch dapat membuat/mengubah branch")
        }
        if (sub == "remote") {
            return if (rest.isEmpty() || rest.all { it in setOf("-v", "--verbose", "show", "get-url") }) {
                Analysis(Effect.READ_ONLY, "git remote baca-saja")
            } else Analysis(Effect.MUTATING, "git remote dapat mengubah remote")
        }
        if (sub == "tag") {
            return if (rest.isEmpty() || rest.all { it == "-l" || it == "--list" }) {
                Analysis(Effect.READ_ONLY, "git tag daftar baca-saja")
            } else Analysis(Effect.MUTATING, "git tag dapat membuat/menghapus tag")
        }
        if (sub == "config") {
            return if (rest.any { it in setOf("--get", "--get-all", "--get-regexp", "--list", "-l") }) {
                Analysis(Effect.READ_ONLY, "git config baca-saja")
            } else Analysis(Effect.MUTATING, "git config dapat mengubah konfigurasi")
        }
        if (sub == "stash") {
            return if (rest.firstOrNull() in setOf("list", "show")) Analysis(Effect.READ_ONLY, "git stash baca-saja")
            else Analysis(Effect.MUTATING, "git stash dapat mengubah working tree")
        }
        if (sub == "reflog") {
            return if (rest.firstOrNull() in setOf(null, "show", "list")) Analysis(Effect.READ_ONLY, "git reflog baca-saja")
            else Analysis(Effect.MUTATING, "git reflog dapat mengubah reflog")
        }
        if (sub == "worktree") {
            return if (rest.firstOrNull() == "list") Analysis(Effect.READ_ONLY, "git worktree list baca-saja")
            else Analysis(Effect.MUTATING, "git worktree dapat mengubah worktree")
        }
        if (sub == "submodule") {
            return if (rest.firstOrNull() in setOf("status", "summary")) Analysis(Effect.READ_ONLY, "git submodule baca-saja")
            else Analysis(Effect.MUTATING, "git submodule dapat mengubah submodule")
        }
        return if (sub in gitMutating || sub in mutatingBases) {
            Analysis(Effect.MUTATING, "subperintah git dapat mengubah keadaan")
        } else Analysis(Effect.UNKNOWN, "subperintah git tidak teridentifikasi")
    }

    private fun isAssignment(token: String): Boolean =
        Regex("""^[A-Za-z_][A-Za-z0-9_]*=.*$""").matches(token)

    private fun hasCommandSubstitution(text: String): Boolean {
        var singleQuoted = false
        var escaped = false
        var i = 0
        while (i < text.length) {
            val char = text[i]
            if (escaped) { escaped = false; i++; continue }
            if (char == '\\' && !singleQuoted) { escaped = true; i++; continue }
            if (char == '\'' && !singleQuoted) { singleQuoted = true; i++; continue }
            if (char == '\'' && singleQuoted) { singleQuoted = false; i++; continue }
            if (!singleQuoted && char == '`') return true
            if (!singleQuoted && char == '$' && text.getOrNull(i + 1) == '(') return true
            i++
        }
        return false
    }

    private data class Token(val value: String, val operator: Boolean)

    private fun lex(text: String): List<Token>? {
        val tokens = mutableListOf<Token>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        fun flush() {
            if (current.isNotEmpty()) {
                tokens += Token(current.toString(), false)
                current.setLength(0)
            }
        }
        var i = 0
        while (i < text.length) {
            val char = text[i]
            if (escaped) {
                current.append(char)
                escaped = false
                i++
                continue
            }
            if (char == '\\' && quote != '\'') {
                escaped = true
                i++
                continue
            }
            if (quote != null) {
                if (char == quote) quote = null else current.append(char)
                i++
                continue
            }
            when {
                char == '\'' || char == '"' -> { quote = char; i++ }
                char == '\r' && text.getOrNull(i + 1) == '\n' -> i++
                char == '\n' || char == '\r' -> { flush(); tokens += Token("\n", true); i++ }
                char.isWhitespace() -> { flush(); i++ }
                char == ';' || char == '|' || char == '&' || char == '<' || char == '>' || char == '(' || char == ')' -> {
                    flush()
                    val next = text.getOrNull(i + 1)
                    val value = when {
                        char == '&' && next == '&' -> "&&"
                        char == '|' && next == '|' -> "||"
                        char == '>' && next == '>' -> ">>"
                        char == '<' && next == '<' -> "<<"
                        char == '&' && next == '>' -> "&>"
                        char == '<' && next == '>' -> "<>"
                        else -> char.toString()
                    }
                    tokens += Token(value, true)
                    i += value.length
                }
                else -> { current.append(char); i++ }
            }
        }
        if (escaped || quote != null) return null
        flush()
        return tokens
    }
}
