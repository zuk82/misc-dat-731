package com.example.asu.executor

/**
 * Pembatas workspace untuk alat developer aSu.
 *
 * Semua operasi tulis dan eksekusi kode hanya boleh menyentuh folder kerja eksplisit,
 * bukan seluruh HOME atau penyimpanan bersama. Validasi path fisik/symlink tetap diulang
 * oleh skrip Termux sebelum menyentuh file.
 */
object DeveloperWorkspacePolicy {
    const val MAX_WRITE_BYTES = 12 * 1024
    const val MAX_PATH_CHARS = 300
    private val ALLOWED_ROOTS = setOf("asu-workspace", "projects", "workspace")
    private val BLOCKED_SEGMENTS = setOf(
        ".git", ".ssh", ".gnupg", ".aws", ".kube", ".docker", ".config", ".azure", ".terraform", ".termux", ".asu-backups",
        ".env", ".netrc", ".git-credentials", ".bash_history",
        ".npmrc", ".pypirc", ".envrc", ".credentials", "id_rsa", "id_ed25519"
    )
    private val BLOCKED_SUFFIXES = setOf(".jks", ".keystore", ".pem", ".key", ".p12", ".pfx", ".crt", ".cer", ".der", ".asc")

    data class Validation(val valid: Boolean, val normalizedPath: String = "", val reason: String = "")

    data class GitRequest(
        val arguments: List<String>,
        val description: String,
        val mutatesRepository: Boolean
    )

    fun validateWorkspacePath(rawPath: String): Validation {
        val value = rawPath.trim()
        if (value.isBlank()) return Validation(false, reason = "Jalur workspace kosong.")
        if (value.length > MAX_PATH_CHARS) return Validation(false, reason = "Jalur workspace terlalu panjang.")
        if (!value.startsWith("~/")) {
            return Validation(false, reason = "Jalur harus berada di ~/asu-workspace, ~/projects, atau ~/workspace.")
        }
        if (value.contains('\\') || value.any { it.code < 0x20 || it.code == 0x7f }) {
            return Validation(false, reason = "Jalur berisi karakter yang tidak diizinkan.")
        }
        val segments = value.removePrefix("~/").split('/')
        if (segments.size < 2 || segments.any { it.isBlank() || it == "." || it == ".." || it == "~" }) {
            return Validation(false, reason = "Jalur harus menunjuk ke file/folder di dalam workspace, tanpa traversal.")
        }
        if (segments.first() !in ALLOWED_ROOTS) {
            return Validation(false, reason = "Workspace tidak diizinkan. Gunakan ~/asu-workspace, ~/projects, atau ~/workspace.")
        }
        val blocked = segments.firstOrNull { segment ->
            val normalized = segment.lowercase()
            normalized in BLOCKED_SEGMENTS ||
                BLOCKED_SUFFIXES.any { normalized.endsWith(it) } ||
                normalized.startsWith(".env.")
        }
        if (blocked != null) return Validation(false, reason = "Path sensitif atau metadata internal tidak dapat diakses: $blocked.")
        return Validation(true, "~/" + segments.joinToString("/"))
    }

    fun validateRelativePath(rawPath: String): Validation {
        val value = rawPath.trim()
        if (value.isBlank() || value.length > MAX_PATH_CHARS) {
            return Validation(false, reason = "Path relatif kosong atau terlalu panjang.")
        }
        if (value.startsWith("/") || value.startsWith("~") || value.contains('\\') ||
            value.any { it.code < 0x20 || it.code == 0x7f }
        ) return Validation(false, reason = "Path Git harus relatif terhadap root repository.")
        val segments = value.split('/')
        if (segments.any { it.isBlank() || it == "." || it == ".." || it.lowercase() in BLOCKED_SEGMENTS ||
                BLOCKED_SUFFIXES.any { suffix -> it.lowercase().endsWith(suffix) } ||
                it.lowercase().startsWith(".env.")
            }
        ) return Validation(false, reason = "Path Git mengandung traversal atau file sensitif.")
        return Validation(true, segments.joinToString("/"))
    }

    fun parseGitRequest(rawCommand: String): GitRequest? {
        val command = rawCommand.trim()
        if (command.isBlank() || command.length > 400 || command.any { it.code < 0x20 && it != '\t' }) return null
        return when {
            command == "status" -> GitRequest(listOf("status", "--short", "--branch"), "git status", false)
            command == "diff" -> GitRequest(listOf("diff", "--stat"), "git diff --stat", false)
            command == "log" -> GitRequest(listOf("log", "-5", "--oneline"), "git log -5 --oneline", false)
            command == "branch" -> GitRequest(listOf("branch", "--show-current"), "git branch --show-current", false)
            command == "push" -> GitRequest(listOf("push", "origin", "HEAD"), "git push origin HEAD", true)
            command == "pull" -> GitRequest(listOf("pull", "--ff-only", "origin"), "git pull --ff-only origin", true)
            command == "fetch" -> GitRequest(listOf("fetch", "--prune", "origin"), "git fetch --prune origin", true)
            command.startsWith("add ") -> {
                val path = validateRelativePath(command.removePrefix("add "))
                if (!path.valid) null else GitRequest(listOf("add", "--", path.normalizedPath), "git add ${path.normalizedPath}", true)
            }
            command.startsWith("commit ") -> {
                val message = command.removePrefix("commit ").trim()
                if (message.isBlank() || message.length > 120 ||
                    message.any { it == '\n' || it == '\r' || it == '\u0000' }
                ) null else GitRequest(listOf("commit", "-m", message), "git commit (pesan ${message.length} karakter)", true)
            }
            else -> null
        }
    }

    fun parseTestCommand(rawCommand: String): List<String>? = when (rawCommand.trim()) {
        "gradle test" -> listOf("./gradlew", "test", "--no-daemon", "--console=plain")
        "gradle testDebugUnitTest" -> listOf("./gradlew", "testDebugUnitTest", "--no-daemon", "--console=plain")
        "gradle assembleDebug" -> listOf("./gradlew", "assembleDebug", "--no-daemon", "--console=plain")
        "pytest" -> listOf("python3", "-m", "pytest", "-q")
        "npm test" -> listOf("npm", "test")
        "cargo test" -> listOf("cargo", "test")
        "go test" -> listOf("go", "test", "./...")
        "maven test" -> listOf("mvn", "--batch-mode", "test")
        else -> null
    }
}
