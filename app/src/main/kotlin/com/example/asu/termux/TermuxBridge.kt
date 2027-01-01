package com.example.asu.termux

import com.example.asu.core.StructuredErrorLogger
import com.example.asu.core.WorkFileProbe
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.example.asu.core.DiagnosticLog as Log
import androidx.core.content.ContextCompat
import com.example.asu.policy.Policy
import com.example.asu.policy.Redactor
import com.example.asu.prefs.UserPrefs
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Status eksekusi perintah Termux.
 */
enum class TermuxStatus {
    REJECTED,
    DISPATCH_FAILED,
    CREATED,
    QUEUED,
    DISPATCHED,
    RUNNING,
    WAITING_APPROVAL,
    PAUSED,
    CANCELLED,
    SUCCEEDED,
    FAILED,
    TIMED_OUT,
    RESULT_UNKNOWN
}

/**
 * Hasil eksekusi atau status pengiriman perintah Termux.
 */
data class TermuxResult(
    val status: TermuxStatus,
    val exitCode: Int? = null,
    val stdout: String = "",
    val stderr: String = "",
    val message: String = "",
    val token: String = ""
)


/**
 * Jembatan eksekusi Termux aman:
 * - Request Code dan Action ID unik per eksekusi untuk mencegah tabrakan hasil.
 * - Batas waktu per perintah untuk membersihkan receiver bila Termux tidak merespons.
 * - Pencegahan shell injection ketat (regex karakter aman, menolak operator kendali shell).
 * - Pembersihan Receiver dijamin melalui mekanisme deliver dan pembatalan pemantauan.
 * - Menggunakan applicationContext agar tidak menyebabkan Activity leak.
 * - Status eksekusi akurat: REJECTED, DISPATCH_FAILED, DISPATCHED, SUCCEEDED, FAILED, TIMED_OUT, RESULT_UNKNOWN.
 */
object TermuxBridge {
    private const val TAG = "aSuTermuxBridge"
    private const val HOME = "/data/data/com.termux/files/home"
    private const val ACTION_RESULT_BASE = "com.example.asu.TERMUX_RESULT"
    private const val EXTRA_RESULT_BUNDLE = "com.termux.RUN_COMMAND_RESULT_BUNDLE"
    const val TIMEOUT_MS = 120_000L
    /** Skrip multi-baris (setup/deploy) boleh berjalan lama; Termux tetap menjalankannya di latar belakang. */
    const val SCRIPT_TIMEOUT_MS = 30 * 60_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sequence = AtomicInteger(1000)
    private val activeCommands = ConcurrentHashMap<String, ActiveExecution>()

    // Mengizinkan karakter argumen teknis/SSH (@, :, ~, ,, +, [, ]) dengan batas panjang 1024 karakter
    private val SAFE_COMMAND_REGEX = Regex("""^[a-zA-Z0-9_\-./= @:~,+\[\]]{1,1024}$""")
    // Menolak operator pemisah perintah, piping, substitusi, pengalihan, dan quote yang tidak terlindungi
    private val FORBIDDEN_SHELL_CHARS = charArrayOf(';', '|', '&', '$', '`', '<', '>', '(', ')', '{', '}', '\n', '\r', '\\', '"', '\'')

    // Pembungkus skrip resmi dari executeScript. Harus cocok PERSIS; isi skrip didekode lalu diperiksa baris demi baris.
    private val SCRIPT_WRAPPER_REGEX = Regex("""^echo ([A-Za-z0-9+/=]+) \| base64 -d > (~/asu_script_[0-9]+_[a-f0-9]{32}\.sh) && chmod \+x \2 && bash (?:-e -o pipefail )?\2; rc=\$\?; rm -f \2 \|\| echo ASU_CLEANUP_FAILED >&2; exit "[$]rc"$""")
    private val PIPE_TO_SHELL_REGEX = Regex("""(curl|wget)\b[^\n]*\|\s*(sudo\s+)?(ba|z|da)?sh\b""", RegexOption.IGNORE_CASE)
    private val DECODE_TO_SHELL_REGEX = Regex("""base64\s+-d[^\n]*\|\s*(ba|z|da)?sh\b""", RegexOption.IGNORE_CASE)
    // Hapus massal pada HOME / penyimpanan utama (path proyek spesifik seperti ~/app/build tetap boleh).
    private val MASS_DELETE_REGEX = Regex("""rm\s+-\S*[rR]\S*\s+([$]HOME(?:/[*]?)?|[$][{]HOME[}](?:/[*]?)?|~(?:/[*]?)?|/data\S*|/sdcard\S*|/storage\S*)(\s|$)""", RegexOption.IGNORE_CASE)
    // Mengirim kunci/secret keluar lewat jaringan.
    private val SECRET_PATH = """(\.ssh/|id_rsa|id_ed25519|\.gnupg|\.env\b)"""
    private val SECRET_EXFIL_PIPE_REGEX = Regex(SECRET_PATH + """[^\n]*\|\s*(curl|wget|nc|ncat)\b""", RegexOption.IGNORE_CASE)
    private val SECRET_EXFIL_UPLOAD_REGEX = Regex("""(curl|wget)\b[^\n]*(-d|--data\S*|-F|-T|--upload-file)\s+@?\S*""" + SECRET_PATH, RegexOption.IGNORE_CASE)
    // Safe Mode: operator berantai tidak boleh ada pada baris skrip.
    private val SAFE_MODE_SCRIPT_FORBIDDEN = charArrayOf(';', '|', '&', '$', '`', '<', '>', '(', ')', '{', '}')
    const val MAX_SCRIPT_BYTES = 32 * 1024

    private class ActiveExecution(
        val receiver: BroadcastReceiver,
        val onResult: (TermuxResult) -> Unit,
        val timeoutRunnable: Runnable,
        val action: String = "",
    )

    /**
     * Rencana eksekusi Termux:
     * - executablePath: path langsung ke binary (misalnya /data/data/com.termux/files/usr/bin/ssh atau ls)
     * - arguments: argumen array terpisah yang diteruskan langsung ke binary tanpa melalui shell interpreter
     * - isDirectBinary: true jika binary dipanggil langsung tanpa 'sh -c' atau 'bash -c'
     */
    data class TermuxExecutionPlan(
        val executablePath: String,
        val arguments: Array<String>,
        val isDirectBinary: Boolean
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TermuxExecutionPlan) return false
            return executablePath == other.executablePath &&
                    arguments.contentEquals(other.arguments) &&
                    isDirectBinary == other.isDirectBinary
        }

        override fun hashCode(): Int {
            var result = executablePath.hashCode()
            result = 31 * result + arguments.contentHashCode()
            result = 31 * result + isDirectBinary.hashCode()
            return result
        }
    }

    /**
     * Menentukan rencana eksekusi:
     * Memprioritaskan pemisahan langsung binary dan argumen (direct exec) untuk operasi yang tidak memerlukan shell interpreter.
     * Jika shell secara eksplisit dipanggil (misalnya sh atau bash), flag isDirectBinary diset false dan tetap tunduk pada Policy/Safe Mode.
     */
    fun resolveExecutionPlan(command: String): TermuxExecutionPlan {
        val trimmed = normalizeCommand(command)
        if (SCRIPT_WRAPPER_REGEX.matches(trimmed)) {
            return TermuxExecutionPlan(
                executablePath = "/data/data/com.termux/files/usr/bin/bash",
                arguments = arrayOf("-c", trimmed),
                isDirectBinary = false
            )
        }
        val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) {
            return TermuxExecutionPlan(
                executablePath = "/data/data/com.termux/files/usr/bin/sh",
                arguments = emptyArray(),
                isDirectBinary = false
            )
        }

        val rawBinary = tokens.first()
        val termuxHome = HOME
        val args = tokens.drop(1).map { token ->
            when {
                token == "~" -> termuxHome
                token.startsWith("~/") -> termuxHome + token.substring(1)
                else -> token
            }
        }.let { mapped ->
            // Hanya dd/ls (alat baca readFile/listDir): %20 berarti spasi pada nama file.
            if (rawBinary == "dd" || rawBinary == "ls") mapped.map { it.replace("%20", " ") } else mapped
        }.toTypedArray()

        val isShellInterpreter = rawBinary == "sh" || rawBinary == "bash" ||
                rawBinary == "zsh" || rawBinary == "dash" || rawBinary == "ksh" || rawBinary == "csh" ||
                rawBinary == "/data/data/com.termux/files/usr/bin/sh" ||
                rawBinary == "/data/data/com.termux/files/usr/bin/bash" ||
                rawBinary == "/bin/sh" || rawBinary == "/system/bin/sh"

        return if (isShellInterpreter) {
            val execPath = if (rawBinary.startsWith("/")) rawBinary else "/data/data/com.termux/files/usr/bin/$rawBinary"
            TermuxExecutionPlan(
                executablePath = execPath,
                arguments = args,
                isDirectBinary = false
            )
        } else {
            // Pemanggilan binary langsung tanpa shell interpreter
            val execPath = if (rawBinary.startsWith("/")) rawBinary else "/data/data/com.termux/files/usr/bin/$rawBinary"
            TermuxExecutionPlan(
                executablePath = execPath,
                arguments = args,
                isDirectBinary = true
            )
        }
    }

    /**
     * Memeriksa apakah suatu pekerjaan dengan token tertentu sedang aktif dipantau oleh proses saat ini.
     */
    fun isCommandMonitored(token: String): Boolean = activeCommands.containsKey(token)

    /**
     * Mendapatkan daftar token yang sedang aktif dipantau.
     */
    fun getActiveTokens(): Set<String> = activeCommands.keys.toSet()

    /**
     * Mendapatkan jumlah perintah yang sedang aktif dipantau.
     */
    fun getActiveCount(): Int = activeCommands.size

    /**
     * Membatalkan pemantauan perintah dan membersihkan receiver yang terdaftar.
     */
    fun cancelCommand(appContext: Context, token: String): Boolean {
        val execution = activeCommands.remove(token) ?: return false
        mainHandler.removeCallbacks(execution.timeoutRunnable)
        try {
            appContext.unregisterReceiver(execution.receiver)
        } catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuTermux", "TERMUX_RECEIVER_ALREADY_UNREGISTERED", error)
            } catch (e: Exception) {
            Log.w(TAG, "TERMUX_RECEIVER_UNREGISTER_FAILED (${e.javaClass.simpleName})")
        }
        return true
    }

    // Ownership moves to exactly one terminal callback, including a monitor stop.
    internal fun stopMonitoring(context: Context, token: String) {
        val active = activeCommands[token] ?: return
        deliver(context,token,active,TermuxResult(TermuxStatus.RESULT_UNKNOWN,
            message="Pemantauan dihentikan. Periksa target sebelum mengulang.",token=token))
    }

    internal fun actionForTest(token: String) = activeCommands[token]?.action

    internal fun clearActiveCommandsForTest() {
        for (execution in activeCommands.values) {
            mainHandler.removeCallbacks(execution.timeoutRunnable)
        }
        mainHandler.removeCallbacksAndMessages(null)
        activeCommands.clear()
    }

    internal fun registerActiveCommandForTest(
        token: String,
        receiver: BroadcastReceiver,
        onResult: (TermuxResult) -> Unit
    ) {
        activeCommands[token] = ActiveExecution(receiver, onResult, Runnable {})
    }

    /**
     * Menormalisasi perintah Termux, termasuk mendukung format standar SSH:
     * Mengubah format non-standar 'ssh [flags] user@host:port [cmd]' menjadi standar 'ssh [flags] -p port user@host [cmd]'.
     * Menjamin port hanya 1-5 digit (1..65535) yang diikuti spasi atau akhir baris, sehingga tidak merusak argumen lain atau path.
     */
    fun normalizeCommand(command: String): String {
        val trimmed = command.trim()
        if (!trimmed.startsWith("ssh ") && trimmed != "ssh") return trimmed

        val sshUserHostPortRegex = Regex("""^ssh\s+(.*?)([a-zA-Z0-9_.\-]+)@([a-zA-Z0-9_.\-]+):(\d{1,5})(\s+.*)?$""")
        val match1 = sshUserHostPortRegex.find(trimmed)
        if (match1 != null) {
            val flags = match1.groupValues[1]
            if (!flags.contains('@') && !flags.contains(':')) {
                val user = match1.groupValues[2]
                val host = match1.groupValues[3]
                val portStr = match1.groupValues[4]
                val extra = match1.groupValues[5]
                val portNum = portStr.toIntOrNull()
                if (portNum != null && portNum in 1..65535) {
                    val flagsPrefix = if (flags.isNotBlank()) "${flags.trim()} " else ""
                    return "ssh $flagsPrefix-p $portStr $user@$host$extra".trim()
                }
            }
        }

        val sshHostPortRegex = Regex("""^ssh\s+(.*?)([a-zA-Z0-9_.\-]+):(\d{1,5})(\s+.*)?$""")
        val match2 = sshHostPortRegex.find(trimmed)
        if (match2 != null) {
            val flags = match2.groupValues[1]
            if (!flags.contains(':') && !flags.contains('@')) {
                val host = match2.groupValues[2]
                val portStr = match2.groupValues[3]
                val extra = match2.groupValues[4]
                val portNum = portStr.toIntOrNull()
                if (portNum != null && portNum in 1..65535) {
                    val flagsPrefix = if (flags.isNotBlank()) "${flags.trim()} " else ""
                    return "ssh $flagsPrefix-p $portStr $host$extra".trim()
                }
            }
        }
        return trimmed
    }

    fun isDestructiveCommand(command: String): Boolean {
        val lower = normalizeCommand(command).lowercase(Locale.ROOT)
        if (Regex("""rm\s+-(?:r[fF]|f[rR]|r\s+-f|f\s+-r)\s+(?:/|/\*|~(?=/?\*?(?:\s|$)))""").containsMatchIn(lower)) return true
        if (lower.contains("rm -rf /") || lower.contains("rm -fr /") || lower.contains("rm -r -f /")) return true
        if (lower.contains("mkfs")) return true
        if (MASS_DELETE_REGEX.containsMatchIn(lower)) return true
        if (SECRET_EXFIL_PIPE_REGEX.containsMatchIn(lower) || SECRET_EXFIL_UPLOAD_REGEX.containsMatchIn(lower)) return true
        if (lower.startsWith("dd ") && lower.contains("of=/dev/")) return true
        val tokens = lower.split(Regex("\\s+"))
        if ("su" in tokens || tokens.firstOrNull() == "su" || "sudo" in tokens) return true
        return false
    }

    /** Batas tunggu hasil: skrip pembungkus resmi 30 menit, perintah tunggal 2 menit. */
    fun timeoutFor(command: String): Long =
        if (SCRIPT_WRAPPER_REGEX.matches(normalizeCommand(command))) SCRIPT_TIMEOUT_MS else TIMEOUT_MS

    /** Mengembalikan isi skrip jika [command] persis pembungkus resmi executeScript, selain itu null. */
    fun extractWrapperScript(command: String): String? {
        val match = SCRIPT_WRAPPER_REGEX.matchEntire(normalizeCommand(command)) ?: return null
        return try {
            String(java.util.Base64.getDecoder().decode(match.groupValues[1]), Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /**
     * Memeriksa isi skrip multi-baris (bukan hanya pembungkusnya).
     * Selalu menolak perintah destruktif dan pipe-ke-shell; pada Safe Mode juga memakai whitelist per baris.
     */
    fun validateScriptContent(script: String, safeMode: Boolean): Pair<Boolean, String> {
        if (script.isBlank()) return false to "Ditolak: Skrip kosong."
        if (script.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) {
            return false to "Ditolak: Skrip melebihi batas ${MAX_SCRIPT_BYTES / 1024} KB."
        }
        val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        for (line in lines) {
            if (isDestructiveCommand(line)) {
                return false to "Ditolak: Skrip berisi perintah berbahaya (hapus massal, su, mkfs, kirim kunci/secret keluar)."
            }
            if (PIPE_TO_SHELL_REGEX.containsMatchIn(line) || DECODE_TO_SHELL_REGEX.containsMatchIn(line)) {
                return false to "Ditolak: Skrip menjalankan kode unduhan/terdekode langsung lewat shell."
            }
            if (safeMode) {
                if (line.any { it in SAFE_MODE_SCRIPT_FORBIDDEN }) {
                    return false to "Ditolak: Safe Mode aktif. Skrip berisi operator shell yang tidak diizinkan."
                }
                if (!Policy.isSafeTermuxCommand(line)) {
                    val base = line.split(Regex("\\s+")).firstOrNull().orEmpty()
                    return false to "Ditolak: Safe Mode aktif. Perintah '$base' dalam skrip tidak ada di whitelist."
                }
            }
        }
        return true to "OK"
    }

    private fun isSafeModeOn(context: Context): Boolean = try {
        UserPrefs(context).termuxSafeMode
    } catch (_: Exception) {
        true
    }

    /**
     * Memvalidasi perintah terhadap kebijakan keamanan Termux.
     * Mengembalikan status valid dan alasan penolakan jika tidak valid.
     */
    fun validateCommand(context: Context, command: String): Pair<Boolean, String> {
        val trimmed = normalizeCommand(command)
        val wrapperScript = extractWrapperScript(trimmed)
        if (wrapperScript != null) {
            return validateScriptContent(wrapperScript, isSafeModeOn(context))
        }
        if (trimmed.isEmpty()) {
            return false to "Ditolak: Perintah Termux tidak boleh kosong."
        }
        if (trimmed.contains('\t')) {
            return false to "Ditolak: Karakter tab ('\\t') tidak diizinkan; gunakan spasi biasa."
        }
        for (c in FORBIDDEN_SHELL_CHARS) {
            if (trimmed.indexOf(c) >= 0) {
                return false to "Ditolak: Perintah mengandung karakter kendali shell terlarang ('$c')."
            }
        }
        if (trimmed.split(Regex("\\s+")).any { it == ".." || it.contains("/../") || it.startsWith("../") || it.endsWith("/..") }) {
            return false to "Ditolak: Karakter path traversal ('..') tidak diizinkan."
        }
        if (!SAFE_COMMAND_REGEX.matches(trimmed)) {
            return false to "Ditolak: Format perintah tidak valid atau panjang melebihi batas 1024 karakter."
        }

        return if (isSafeModeOn(context)) {
            val isSafe = Policy.isSafeTermuxCommand(trimmed)
            if (!isSafe) {
                val base = trimmed.split(Regex("\\s+")).firstOrNull().orEmpty()
                false to "Ditolak: Safe Mode aktif. Perintah '$base' tidak terdaftar di whitelist keamanan."
            } else {
                true to "OK"
            }
        } else {
            if (isDestructiveCommand(trimmed)) {
                false to "Ditolak: Perintah tergolong berbahaya dan dilarang (hapus massal, su, mkfs, kirim kunci/secret keluar)."
            } else {
                true to "OK"
            }
        }
    }

    /**
     * Parsing hasil keluaran Termux berdasarkan stdout, stderr, dan exitCode.
     * Murni dan dapat diuji tanpa dependensi Android OS Bundle.
     */
    fun parseResult(stdout: String?, stderr: String?, exitCode: Int?): TermuxResult {
        val safeStdout = Redactor.redactLarge(stdout.orEmpty())
        val safeStderr = Redactor.redactLarge(stderr.orEmpty())

        if (exitCode == null) {
            return TermuxResult(
                status = TermuxStatus.RESULT_UNKNOWN,
                stdout = safeStdout,
                stderr = safeStderr,
                message = "Hasil Termux tidak dapat dipastikan (exit code tidak tersedia)."
            )
        }

        val status = if (exitCode == 0) TermuxStatus.SUCCEEDED else TermuxStatus.FAILED
        val resultText = when {
            safeStdout.isNotBlank() -> safeStdout
            safeStderr.isNotBlank() -> safeStderr
            exitCode == 0 -> "Selesai (Kode: 0, tanpa output)"
            else -> "Gagal dengan kode: $exitCode"
        }

        return TermuxResult(
            status = status,
            exitCode = exitCode,
            stdout = safeStdout,
            stderr = safeStderr,
            message = resultText.trim()
        )
    }

    /**
     * Parsing bundle hasil yang dikembalikan oleh Termux RunCommandService.
     */
    // Keep ordinary output, messages and the durable journal redacted. A numeric
    // run inside an exact SHA-256 receipt is not a phone or account number.
    internal fun digestReceipt(command: String, raw: String): String? {
        if (raw.length !in 67..260 || command.length > 4096) return null
        val hex = raw.take(64)
        val direct = Regex("""sha256sum ~/([a-zA-Z0-9][a-zA-Z0-9_.-]{0,99})""")
            .matchEntire(command)?.groupValues?.get(1)
        val path = if (direct != null) "$HOME/$direct" else {
            val name = raw.removeSuffix("\n").substringAfter("  ", "")
            val script = extractWrapperScript(command) ?: command
            if (!WorkFileProbe.authentic(script, name)) return null
            name
        }
        if (!hex.matches(Regex("[a-f0-9]{64}")) || raw.removeSuffix("\n") != "$hex  $path" ||
            Redactor.redact(path) != path || Redactor.containsRegisteredSecret(raw)) return null
        return raw
    }

    private fun correlatedCallback(intent: Intent?, command: String): TermuxResult {
        val parsed = parseCallback(intent)
        if (parsed.status != TermuxStatus.SUCCEEDED || parsed.exitCode != 0 ||
            parsed.stderr.isNotEmpty() || intent == null) return parsed
        val raw = runCatching {
            val key = if (intent.hasExtra("result")) "result" else EXTRA_RESULT_BUNDLE
            intent.getBundleExtra(key)?.getString("stdout")
        }.getOrNull() ?: return parsed
        return parsed.copy(stdout = digestReceipt(command, raw) ?: return parsed)
    }

    internal fun parseCallback(intent: Intent?): TermuxResult = try {
        when {
            intent == null -> parseResultBundle(null)
            intent.hasExtra("result") -> parseResultBundle(intent.getBundleExtra("result"))
            intent.hasExtra(EXTRA_RESULT_BUNDLE) -> parseResultBundle(intent.getBundleExtra(EXTRA_RESULT_BUNDLE))
            intent.hasExtra("exitCode") -> parseResult(intent.getStringExtra("stdout"),
                intent.getStringExtra("stderr"), intent.getIntExtra("exitCode", -1).takeIf { it >= 0 })
            else -> parseResultBundle(null)
        }
    } catch (_: RuntimeException) { parseResultBundle(null) }

    internal fun parseResultBundle(bundle: Bundle?): TermuxResult {
        if (bundle == null) {
            return TermuxResult(
                status = TermuxStatus.RESULT_UNKNOWN,
                message = "Hasil Termux tidak diketahui (bundle hasil tidak ditemukan)."
            )
        }

        // Termux Errno uses Activity.RESULT_OK (-1), independently of the child exit code.
        if (bundle.containsKey("err") && bundle.getInt("err", 0) != android.app.Activity.RESULT_OK)
            return TermuxResult(TermuxStatus.RESULT_UNKNOWN,
                message = "Termux melaporkan kendala layanan. Periksa izin dan konfigurasi sebelum melanjutkan.")
        val stdout = bundle.getString("stdout")
        val stderr = bundle.getString("stderr")
        val exitCode = if (bundle.containsKey("exitCode")) bundle.getInt("exitCode", -1).takeIf { it >= 0 } else null
        return parseResult(stdout, stderr, exitCode)
    }

    /**
     * Menjalankan perintah Termux dengan pelaporan status lengkap:
     * - Mengembalikan TermuxResult status awal (REJECTED, DISPATCH_FAILED, atau DISPATCHED).
     * - Callback onResult dipanggil saat hasil selesai, gagal, atau timeout.
     */
    fun execute(
        context: Context,
        command: String,
        customToken: String? = null,
        onResult: (TermuxResult) -> Unit
    ): TermuxResult = executeWithTimeout(context, command, customToken, null, onResult)

    fun executeWithTimeout(
        context: Context,
        command: String,
        customToken: String?,
        timeoutOverrideMs: Long?,
        onResult: (TermuxResult) -> Unit
    ): TermuxResult = executeGuarded(context, command, customToken, timeoutOverrideMs, { true }, onResult)

    internal fun executeGuarded(
        context: Context, command: String, customToken: String?, timeoutOverrideMs: Long?,
        stillAdmitted: () -> Boolean, onResult: (TermuxResult) -> Unit
    ): TermuxResult {
        val trimmed = normalizeCommand(command)
        if (trimmed.contains('\n')) {
            return executeGuarded(context, scriptWrapper(trimmed), customToken, timeoutOverrideMs, stillAdmitted, onResult)
        }
        val reqId = sequence.incrementAndGet()
        val token = customToken ?: "req_${reqId}_${System.currentTimeMillis()}"

        if (customToken != null && activeCommands.containsKey(customToken)) {
            Log.w(TAG, "Pengiriman ganda dicegah untuk token aktif: $customToken")
            val duplicateResult = TermuxResult(
                status = TermuxStatus.DISPATCH_FAILED,
                message = "Pengiriman ganda dicegah: Perintah dengan token ini sedang aktif dijalankan.",
                token = customToken
            )
            onResult(duplicateResult)
            return duplicateResult
        }

        val admission = com.example.asu.ExecutionControl.ticket(context)
        if (!com.example.asu.ExecutionControl.valid(context, admission)) {
            return TermuxResult(TermuxStatus.REJECTED, message = "Perintah ditahan. Periksa sesi dan mode.", token = token)
                .also(onResult)
        }
        val (valid, reason) = validateCommand(context, trimmed)
        if (!valid) {
            val safeReason = Redactor.redact(reason)
            Log.w(TAG, "Perintah Termux ditolak: $safeReason")
            val rejected = TermuxResult(
                status = TermuxStatus.REJECTED,
                message = safeReason,
                token = token
            )
            onResult(rejected)
            return rejected
        }

        val appContext = context.applicationContext ?: context
        val action = "$ACTION_RESULT_BASE.$token.${UUID.randomUUID()}"
        lateinit var execution: ActiveExecution

        val timeoutMs = (timeoutOverrideMs ?: timeoutFor(trimmed)).coerceAtLeast(1L)
        val started = android.os.SystemClock.elapsedRealtime()
        val timeoutRunnable = Runnable {
            deliver(
                appContext,
                token, execution,
                TermuxResult(
                    status = TermuxStatus.TIMED_OUT,
                    message = "Timeout: Termux tidak memberikan balasan dalam ${timeoutMs / 1000} detik. Perintah mungkin masih berjalan di latar belakang.",
                    token = token
                )
            )
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action != action) return
                mainHandler.removeCallbacks(timeoutRunnable)

                // Handler uses uptime. A sleeping device can deliver a queued broadcast
                // before its timeout runnable even though the elapsed deadline has passed.
                val parsedResult = when {
                    !com.example.asu.ExecutionControl.valid(appContext, admission) ||
                        !permissionCurrent(appContext) ->
                        TermuxResult(TermuxStatus.RESULT_UNKNOWN, token = token,
                            message = "Sesi atau kontrol berubah. Hasil tidak digunakan.")
                    android.os.SystemClock.elapsedRealtime() - started !in 0L until timeoutMs ->
                        TermuxResult(TermuxStatus.TIMED_OUT, token = token,
                            message = "Balasan melewati batas waktu. Periksa target sebelum mengulang.")
                    else -> correlatedCallback(intent, trimmed).copy(token = token)
                }
                deliver(appContext, token, execution, parsedResult)
            }
        }

        execution = ActiveExecution(receiver, onResult, timeoutRunnable, action)
        if (activeCommands.putIfAbsent(token, execution) != null) {
            return TermuxResult(TermuxStatus.DISPATCH_FAILED, message = "Token masih aktif.", token = token)
                .also(onResult)
        }

        // Only repair local preparation. The same token, monitor and (for
        // journaled commands) in-flight lease remain claimed across both tries.
        fun admittedNow() = com.example.asu.ExecutionControl.valid(appContext, admission) &&
            permissionCurrent(appContext) && stillAdmitted() && activeCommands[token] === execution &&
            android.os.SystemClock.elapsedRealtime() - started in 0L until timeoutMs
        var enteredServiceCall = false
        return try {
            fun register() {
                ContextCompat.registerReceiver(appContext,receiver,IntentFilter(action),
                    ContextCompat.RECEIVER_NOT_EXPORTED)
            }
            try {
                register()
            } catch (first: IllegalStateException) {
                // Clear any partial registration before rebuilding it. No
                // PendingIntent or service request exists at this point.
                try { appContext.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {
                    // Registration never completed.
                }
                if (!admittedNow() || !validateCommand(appContext,trimmed).first) throw first
                register()
            }
            mainHandler.postDelayed(timeoutRunnable, timeoutMs)

            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                reqId,
                Intent(action).setPackage(appContext.packageName),
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE
            )

            val plan = resolveExecutionPlan(trimmed)
            val intent = Intent().apply {
                setClassName("com.termux", "com.termux.app.RunCommandService")
                this.action = "com.termux.RUN_COMMAND"
                putExtra("com.termux.RUN_COMMAND_PATH", plan.executablePath)
                putExtra("com.termux.RUN_COMMAND_ARGUMENTS", plan.arguments)
                putExtra("com.termux.RUN_COMMAND_WORKDIR", HOME)
                putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent)
            }

            val admitted = admittedNow()
            val component = if (admitted) {
                enteredServiceCall = true
                appContext.startService(intent)
            } else null
            if (component == null) {
                mainHandler.removeCallbacks(timeoutRunnable)
                val failMsg = if (admitted) "Gagal mengirim ke Termux: Layanan Termux tidak tersedia."
                    else "Perintah ditahan karena sesi atau izin berubah."
                val failed = TermuxResult(
                    status = TermuxStatus.DISPATCH_FAILED,
                    message = failMsg,
                    token = token
                )
                deliver(appContext, token, execution, failed)
                failed
            } else {
                TermuxResult(
                    status = TermuxStatus.DISPATCHED,
                    message = "Perintah berhasil dikirim ke Termux (menunggu respons)...",
                    token = token
                )
            }
        } catch (e: Exception) {
            // Exception class cannot establish whether Binder delivered the request.
            val failed = if (enteredServiceCall)
                TermuxResult(TermuxStatus.RESULT_UNKNOWN, token=token,
                    message="Pengiriman belum pasti. Periksa target sebelum mengulang.")
            else TermuxResult(TermuxStatus.DISPATCH_FAILED, token=token,
                    message="Persiapan gagal. Perintah belum dikirim.")
            deliver(appContext, token, execution, failed)
            failed
        }
    }

    /**
     * Overload untuk pemanggilan tanpa customToken.
     */
    fun execute(context: Context, command: String, onResult: (TermuxResult) -> Unit): TermuxResult =
        execute(context, command, null, onResult)

    fun executeScript(
        context: Context,
        scriptContent: String,
        customToken: String? = null,
        onResult: (TermuxResult) -> Unit
    ): TermuxResult = executeScriptWithTimeout(context, scriptContent, customToken, null, onResult)

    fun executeScriptWithTimeout(
        context: Context,
        scriptContent: String,
        customToken: String?,
        timeoutOverrideMs: Long?,
        onResult: (TermuxResult) -> Unit
    ): TermuxResult {
        return executeWithTimeout(context, scriptWrapper(scriptContent), customToken, timeoutOverrideMs, onResult)
    }

    internal fun scriptWrapper(scriptContent: String): String {
        val encodedScript = java.util.Base64.getEncoder().encodeToString(scriptContent.toByteArray(Charsets.UTF_8))
        val scriptId = UUID.randomUUID().toString().replace("-", "")
        val scriptName = "asu_script_${System.currentTimeMillis()}_${scriptId}.sh"
        return "echo $encodedScript | base64 -d > ~/$scriptName && chmod +x ~/$scriptName && bash -e -o pipefail ~/$scriptName; rc=\$?; rm -f ~/$scriptName || echo ASU_CLEANUP_FAILED >&2; exit \"\$rc\""
    }

    /**
     * Overload kompatibilitas mundur untuk pemanggil berbasis String.
     * Mengembalikan true HANYA jika perintah berhasil dikirim (DISPATCHED).
     */
    fun executeSimple(context: Context, command: String, onResult: (String) -> Unit): Boolean {
        val dispatchResult = execute(context, command) { tr: TermuxResult ->
            onResult(tr.message)
        }
        return dispatchResult.status == TermuxStatus.DISPATCHED
    }

    internal fun permissionCurrent(ctx: Context) =
        ctx.applicationContext !is android.app.Application ||
            ctx.checkSelfPermission("com.termux.permission.RUN_COMMAND") == android.content.pm.PackageManager.PERMISSION_GRANTED

    // Timeout consumes the one-shot monitor. A later broadcast cannot reopen it.
    private fun deliver(appContext: Context, token: String, execution: ActiveExecution, result: TermuxResult) {
        if (!activeCommands.remove(token, execution)) return
        mainHandler.removeCallbacks(execution.timeoutRunnable)
        try {
            appContext.unregisterReceiver(execution.receiver)
        } catch (error: IllegalArgumentException) {
                StructuredErrorLogger.warn("aSuTermux", "TERMUX_CALLBACK_RECEIVER_ALREADY_UNREGISTERED", error)
            } catch (e: Exception) {
            Log.w(TAG, "Gagal membersihkan receiver Termux: $token", e)
        }

        try {
            execution.onResult(result)
        } catch (e: Exception) {
            Log.e(TAG, "Error saat menjalankan callback onResult Termux", e)
        }
    }
}