package com.example.asu.executor

/**
 * Validasi jalur untuk readFile/listDir. Hanya membaca di lokasi kerja (home Termux, penyimpanan bersama);
 * kunci, kredensial, riwayat shell, dan data aSu sendiri tidak pernah dibaca.
 */
object ReadPathPolicy {
    /** Satu halaman = 32 KB; file hingga 1 MB (32 halaman) dapat dibaca bertahap. */
    const val PAGE_BYTES = 32_768
    const val MAX_PAGES = 32
    const val TERMUX_HOME = "/data/data/com.termux/files/home"
    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "zip", "gz", "tar", "apk", "so", "db", "sqlite", "jar", "pdf",
        "mp3", "mp4", "mkv", "7z", "rar", "bin", "keystore", "jks"
    )
    private val SAFE_CHARS = Regex("^[A-Za-z0-9_@%+=:,./~ -]+$")
    private val ALLOWED_ROOTS = listOf("~/", "/storage/", "/sdcard/", "/data/data/com.termux/files/home/")
    private val SENSITIVE = listOf(
        ".ssh", "id_rsa", "id_ed25519", "id_ecdsa", ".gnupg", ".netrc", ".git-credentials", ".aws",
        ".bash_history", ".zsh_history", "shadow", "shared_prefs", "keystore", "com.example.asu", ".kube"
    )

    data class Result(val valid: Boolean, val reason: String, val path: String)

    fun validate(rawPath: String): Result {
        val path = rawPath.trim()
        if (path.isEmpty()) return Result(false, "Jalur kosong.", path)
        if (!SAFE_CHARS.matches(path) || path.contains("  ")) {
            return Result(false, "Jalur memuat karakter tidak diizinkan (kutip, tab, atau simbol shell).", path)
        }
        if (path != "~" && ALLOWED_ROOTS.none { path.startsWith(it) }) {
            return Result(false, "Jalur harus diawali ~/ atau penyimpanan bersama (/storage, /sdcard).", path)
        }
        val segments = path.split('/')
        if (segments.any { it == ".." }) return Result(false, "Jalur tidak boleh memuat '..'.", path)
        val lower = path.lowercase()
        if (SENSITIVE.any { lower.contains(it) } || segments.any { it == ".env" || it.startsWith(".env.") }) {
            return Result(false, "Jalur berisi kunci/kredensial/data sensitif dan tidak dibaca.", path)
        }
        val extension = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (extension in BINARY_EXTENSIONS) {
            return Result(false, "File biner ($extension) tidak dapat dibaca sebagai teks.", path)
        }
        return Result(true, "OK", path)
    }

    /**
     * Path validation for read-only state probes (existence/hash/HEAD). Binary
     * targets are allowed because their content is hashed, never rendered as text.
     * Spaces are rejected because probes are executed as direct argv tokens.
     */
    fun validateProbePath(rawPath: String): Result {
        val path = rawPath.trim()
        if (path.isEmpty()) return Result(false, "Jalur probe kosong.", path)
        if (!SAFE_CHARS.matches(path) || path.contains(' ')) {
            return Result(false, "Jalur probe harus tanpa spasi dan simbol shell.", path)
        }
        if (path != "~" && ALLOWED_ROOTS.none { path.startsWith(it) }) {
            return Result(false, "Jalur probe harus di home Termux atau penyimpanan bersama.", path)
        }
        val segments = path.split('/')
        if (segments.any { it == ".." }) return Result(false, "Jalur probe tidak boleh memuat '..'.", path)
        val lower = path.lowercase()
        if (SENSITIVE.any { lower.contains(it) } || segments.any { it == ".env" || it.startsWith(".env.") }) {
            return Result(false, "Jalur probe berisi kunci/kredensial/data sensitif.", path)
        }
        return Result(true, "OK", path)
    }

    /** Halaman dari details ("page=3"); kosong berarti halaman 1. Null bila tidak valid. */
    fun parsePage(details: String): Int? {
        val text = details.trim()
        if (text.isEmpty()) return 1
        val match = Regex("""(?i)^page\s*=\s*(\d{1,3})$""").matchEntire(text) ?: return null
        val page = match.groupValues[1].toInt()
        return if (page in 1..MAX_PAGES) page else null
    }

    /** Mengubah ~ menjadi jalur absolut agar dapat dipakai pada argumen if= (direct exec tidak memperluas ~). */
    fun expandHome(path: String): String = when {
        path == "~" -> TERMUX_HOME
        path.startsWith("~/") -> TERMUX_HOME + path.substring(1)
        else -> path
    }

    /** Spasi pada nama file dikodekan %20 (Termux memecah argumen per spasi; TermuxBridge mendekode untuk dd/ls). */
    fun encodeSpaces(path: String): String = path.replace(" ", "%20")

    /** Perintah baca satu halaman tanpa shell. */
    fun buildReadCommand(path: String, page: Int): String =
        "dd if=${encodeSpaces(expandHome(path))} bs=$PAGE_BYTES skip=${page - 1} count=1 status=none"

    private val DD_ARG = Regex("^(bs|skip|count)=\\d{1,9}$")

    /** dd hanya aman (Safe Mode) bila murni membaca file valid ke stdout: if=, bs=, skip=, count=, status=none. */
    fun isSafeReadDd(command: String): Boolean {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.firstOrNull() != "dd") return false
        val args = tokens.drop(1)
        if (args.none { it.startsWith("if=") }) return false
        return args.all { arg ->
            when {
                arg.startsWith("if=") -> validate(arg.removePrefix("if=")).valid
                arg == "status=none" -> true
                else -> DD_ARG.matches(arg)
            }
        }
    }
}
