package com.example.asu.chat

import android.content.pm.PackageInfo
import com.example.asu.core.*
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ToolRegistry
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileHistoryTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val owner = FileGoal.digest("one")
    private fun pending(name: String, time: Long) = JSONObject()
        .put("scope", owner).put("id", UUID.randomUUID().toString()).put("time", time)
        .put("kind", "CREATE").put("path", "~/asu-$name.txt").put("source", "")
        .put("expected", FileGoal.digest("Uji")).put("provider", FileGoal.digest("fixture"))
        .put("status", "belum terverifikasi")

    @Test fun legacyImportIsIdempotentAcrossRollbackAndNeverResurrectsWithdrawnRows() {
        val legacy = File(app.noBackupFilesDir, "file-effect.json")
        val row = pending("Catatan", 500).put("payload", "not for storage")
        val tag = FileHistory.tag(row)
        val path = row.getString("path")
        val db = AppDatabase.create(app, "legacy14.db", true)
        try {
            legacy.writeText(row.toString())
            val history = FileHistory(db)
            check(history.open(app, FileGoal.digest("other"), 600).records.isEmpty())
            check(!legacy.exists())
            val first = history.open(app, owner, 600)
            check(!first.matches(tag).single().has("payload"))
            check(first.matches(path.lowercase()).isEmpty())
            check(first.matches(path).size == 1)
            history.forget(row)
            legacy.writeText(row.toString())
            check(history.open(app, owner, 600).records.isEmpty())
            check(db.openHelper.writableDatabase.version == 18)
        } finally { db.close() }
    }

    @Test fun boundedIndexExpiresAndNeverSubstitutesAnotherItem() {
        val db = AppDatabase.create(app, "bounded14.db", true)
        try {
            val history = FileHistory(db)
            history.open(app, owner, 500)
            repeat(70) { history.begin(pending("nama$it", 500)) }
            val rows = history.open(app, owner, 501)
            check(rows.records.size == 64 && rows.matches("~/asu-nama5.txt").isEmpty())
            val newest = requireNotNull(rows.latest)
            check(newest.getString("path") == "~/asu-nama69.txt")
            history.forget(newest)
            val withdrawn = history.open(app, owner, 502)
            check(withdrawn.latest == null && withdrawn.records.size == 63)
            check(withdrawn.matches("~/asu-nama6.txt").size == 1)
            check(history.open(app, owner, 86_400_501).records.isEmpty())
        } finally { db.close() }
    }

    @Test fun sessionPurgeHonoursOwnershipAndRejectsAmbiguousReferences() = runBlocking {
        val db = AppDatabase.create(app, "purge14.db", true)
        try {
            val prefs = UserPrefs(app)
            val scope = requireNotNull(prefs.currentChatHistoryScope())
            val key = FileGoal.digest("${scope.profileId}/${scope.sessionId}/${scope.generation}")
            val history = FileHistory(db)
            history.open(app, owner, 600)
            history.begin(pending("keep", 500))
            repeat(2) { history.begin(pending("same", 500).put("scope", key)) }
            check(history.open(app, key, 600).matches("~/asu-same.txt").size == 2)
            check(prefs.rotateChatHistorySession())
            history.clear(app, scope)
            check(history.open(app, key, 600).records.isEmpty())
            check(history.open(app, owner, 600).records.size == 1)
            history.clear(app, null)
            check(history.open(app, owner, 600).records.isEmpty())
        } finally { db.close() }
    }

    @Test fun preciseRecoveryAndIndependentExperienceRevocationAfterReopen() = runBlocking {
        val dbName = "reopen14.db"
        var db = AppDatabase.create(app, dbName, true)
        val old = TermuxJobDispatcherRegistry.dispatcher
        val home = Files.createTempDirectory("reopen14").toFile()
        try {
            shadowOf(app.packageManager).installPackage(PackageInfo().apply {
                packageName = "com.termux"; firstInstallTime = 123L; versionName = "fixture"
            })
            shadowOf(app).grantPermissions("com.termux.permission.RUN_COMMAND")
            val prefs = UserPrefs(app)
            check(ModeStore(app).set(AsuMode.ON))
            prefs.termuxSafeMode = false
            var writes = 0
            var reads = 0
            var lastId = ""
            var fault = ""
            TermuxJobDispatcherRegistry.dispatcher = TermuxJobDispatcher { _, script, id, step, _, _ ->
                val mutation = step == "file-effect"
                if (mutation) {
                    writes++
                    lastId = id
                    if (fault == "race") File(home, "asu-Nota.txt").writeText("Changed")
                } else reads++
                val proc = ProcessBuilder("bash", "-c", script).apply { environment()["HOME"] = home.path }.start()
                val exit = proc.waitFor()
                if (mutation && fault == "lost") TermuxJobDispatchResult("RESULT_UNKNOWN", "lost")
                else TermuxJobDispatchResult(if (exit == 0) "SUCCEEDED" else "FAILED", "", exit,
                    proc.inputStream.bufferedReader().readText(), proc.errorStream.bufferedReader().readText())
            }
            var memory = AsuChatOrchestrator(db, prefs).memoryManager
            check(memory.setMemoryEnabled(true))
            var effects = FileEffects(prefs, ActionExecutor.default, memory, db)
            suspend fun ask(text: String) = effects.handle(app, requireNotNull(FileGoal.parse(text)))
            suspend fun approve(text: String): String = ask(ask(text).substringAfter("Ketik "))
            suspend fun count() = memory.listDVerifiedExperiences(action = ToolRegistry.RUN_TERMUX_SCRIPT).size
            val first = approve("Buat berkas ~/asu-Nota.txt di Termux berisi Lama")
            val firstId = Regex("#[a-f0-9]{12}").find(first)!!.value
            check("terverifikasi dua kali" in approve("Buat berkas ~/asu-nota.txt di Termux berisi Baru"))
            fault = "lost"
            check("belum pasti" in approve("Buat berkas ~/asu-tunda.txt di Termux berisi Biru"))
            val pendingId = "#" + lastId.replace("-", "").take(12)
            fault = "race"
            check("belum pasti" in approve("Salin berkas ~/asu-Nota.txt ke ~/asu-arsip.txt di Termux"))
            check(!File(home, "asu-arsip.txt").exists())
            db.termuxJobDao().insertJob(TermuxJobEntity("job", "token", "[Termux · berkas kerja]", "FAILED", 44,
                stderr = "secret\nASU_FILE_precondition\n", taskId = lastId, stepId = "file-effect"))
            check(count() == 2)
            db.close()
            db = AppDatabase.create(app, dbName, true)
            memory = AsuChatOrchestrator(db, prefs).memoryManager
            effects = FileEffects(prefs, ActionExecutor.default, memory, db)
            val before = reads
            val list = ask("Daftar bukti berkas Termux")
            check(list.lines().count { it.startsWith("#") } == 4 && "Biru" !in list)
            val status = ask("Lihat bukti berkas Termux terakhir")
            check("FAILED" in status && "44" in status && "precondition" in status && "secret" !in status)
            check("D terverifikasi" in ask("Lihat bukti berkas Termux $firstId"))
            check(reads == before)
            check("belum cocok" in ask("Periksa ulang hasil Termux $firstId"))
            check("sekarang cocok" in ask("Cek hasil Termux $pendingId"))
            check("belum terverifikasi" in ask("Lihat bukti berkas Termux $pendingId"))
            check("sekarang cocok" in ask("Cek hasil Termux ~/asu-nota.txt"))
            check(reads == before + 5 && writes == 4 && count() == 2)
            check("dicabut" in ask("Cabut bukti berkas Termux $firstId"))
            check("Tidak ada bukti" in ask("Cabut bukti berkas Termux $firstId"))
            check(count() == 1 && "D terverifikasi" in ask("Lihat bukti berkas Termux ~/asu-nota.txt"))
            check(prefs.rotateChatHistorySession())
            check("Tidak ada bukti" in ask("Cek hasil Termux $pendingId"))
            check("Tidak ada bukti" in ask("Daftar bukti berkas Termux"))
            check(reads == before + 5 && writes == 4)
        } finally {
            TermuxJobDispatcherRegistry.dispatcher = old
            db.close()
            home.deleteRecursively()
        }
    }
}
