package com.example.asu.chat

import android.content.pm.PackageInfo
import android.os.Looper
import com.example.asu.core.*
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import com.example.asu.termux.TermuxBridge
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.*

/** Android Chat and D/E1, local real Bash instead of provider IPC. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FileChatTest {
    @Test fun completeChallenge() {
        val app = RuntimeEnvironment.getApplication()
        val db = AppDatabase.create(app, "file13.db", true)
        val old = TermuxJobDispatcherRegistry.dispatcher
        val worker = Executors.newSingleThreadExecutor()
        val home = Files.createTempDirectory("chat13").toFile()
        try {
            shadowOf(app.packageManager).installPackage(PackageInfo().apply {
                packageName = "com.termux"; firstInstallTime = 123L; versionName = "fixture"
            })
            shadowOf(app).grantPermissions("com.termux.permission.RUN_COMMAND")
            val prefs = UserPrefs(app)
            check(ModeStore(app).set(AsuMode.ON))
            prefs.termuxSafeMode = false
            val calls = mutableSetOf<Pair<String,String>>()
            var writes = 0
            var fault = ""
            TermuxJobDispatcherRegistry.dispatcher = TermuxJobDispatcher { _, script, id, step, _, _ ->
                check(calls.add(id to step))
                check(TermuxBridge.validateScriptContent(script, false).first)
                if (step == "file-effect") writes++
                val actual = if (step == "file-effect" && fault == "noop") "true" else script
                val proc = ProcessBuilder("bash","-c",actual).apply { environment()["HOME"] = home.path }.start()
                val exit = proc.waitFor()
                if (step == "file-effect" && fault == "lost") TermuxJobDispatchResult("RESULT_UNKNOWN","lost")
                else TermuxJobDispatchResult(if (exit == 0) "SUCCEEDED" else "FAILED","",exit,
                    proc.inputStream.bufferedReader().readText(), proc.errorStream.bufferedReader().readText())
            }
            val job = worker.submit<Unit> {
                runBlocking {
                    val chat = AsuChatOrchestrator(db, prefs)
                    check(chat.memoryManager.setMemoryEnabled(true))
                    val messages = mutableListOf<String>()
                    val listener = object : ChatOrchestratorListener {
                        override fun onUserMessageAdded(text: String) = Unit
                        override fun onAiMessageAdded(text: String) { messages.add(text) }
                        override fun onAiMessageUpdated(text: String) = Unit
                        override fun onSpeechRequested(text: String) = Unit
                        override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
                    }
                    suspend fun send(text: String): String {
                        messages.clear()
                        chat.handleMessage(text, app, listener)
                        return messages.single()
                    }
                    suspend fun execute(text: String): String {
                        val n = calls.size
                        val prompt = send(text)
                        check("Ketik setujui berkas" in prompt && n == calls.size) { prompt }
                        val agree = prompt.substringAfter("Ketik ")
                        val response = send(agree)
                        val after = calls.size
                        check("tidak berlaku" in send(agree) && calls.size == after)
                        return response
                    }
                    val rows = javaClass.getResourceAsStream("/challenge13.tsv")!!.bufferedReader().readLines()
                    val paths = listOf("catatan","pagi","nota","catatan","hari","note","duplikat","arsip","akhir","duplikat","sisa")
                    val expected = listOf("Kenari","Pagi cerah","Nota 17","Merak","Minggu","versi 2","Merak","Laporan","Awal",null,null)
                    fun file(name: String) = File(home,"asu-$name.txt")
                    for ((key, value) in mapOf("hari" to "Sabtu", "note" to "versi 1", "laporan" to "Laporan",
                        "awal" to "Awal", "sisa" to "sisa lama")) file(key).writeText(value)
                    for ((index, row) in rows.withIndex()) {
                        val (kind,text) = row.split('\t')
                        val start = System.nanoTime()
                        val oldCalls = calls.size
                        val count = writes
                        val answer = if (index < 11) execute(text) else send(text)
                        val pass = when (kind) {
                            "HOLD" -> "Ditahan" in answer && oldCalls == calls.size
                            "RECHECK" -> "sekarang cocok" in answer && calls.size == oldCalls+2
                            "STATUS" -> "D terverifikasi" in answer && oldCalls == calls.size
                            "REVOKE" -> "dicabut" in answer && oldCalls == calls.size
                            else -> {
                                val target = file(paths[index])
                                "terverifikasi dua kali" in answer && "Pengalaman tersimpan" in answer &&
                                    (if (expected[index] == null) !target.exists() else target.readText() == expected[index])
                            }
                        }
                        check(pass && writes-count == if (index < 11) 1 else 0) { "$index $answer $writes" }
                        println("CH13|${index+1}|$kind|${writes-count}|${calls.size-oldCalls}|${System.nanoTime()-start}")
                    }
                    check(writes == 11)
                    val test = "Buat file ~/asu-extra.txt di Termux berisi Uji"
                    fault = "noop"
                    check("belum pasti" in execute(test) && !file("extra").exists())
                    fault = "lost"
                    check("belum pasti" in execute(test) && file("extra").readText() == "Uji")
                    check("sekarang cocok" in send("Periksa ulang hasil Termux tadi"))
                    check("sudah sesuai" in execute(test) && writes == 13)
                    // CH14. The lost reply and earlier noop share one target. Reconcile only
                    // its newest intention, without changing its journal or granting another write.
                    suspend fun continuation(text: String, expectedReads: Int, expectedText: String) {
                        val count = calls.size
                        val response = send(text)
                        check(expectedText in response && calls.size == count + expectedReads && writes == 13) { response }
                        check(calls.drop(count).all { it.second.startsWith("resume-") })
                    }
                    continuation("Lanjutkan pekerjaan berkas yang belum pasti", 2, "kondisi sesuai")
                    continuation("Cek tugas berkas barusan. Jika cocok, cocokkan dengan cadangan ~/asu-catatan.txt",
                        6, "~/asu-catatan.txt · berbeda")
                    continuation("Bandingkan hasil pekerjaan terakhir dengan cadangan ~/asu-pagi.txt, ralat ~/asu-akhir.txt",
                        4, "~/asu-akhir.txt · berbeda")
                    continuation("Periksa pekerjaan tadi. Kalau berkasnya sudah benar, lanjutkan pemeriksaan berikutnya tanpa menulis ulang.",
                        2, "Tidak ada pemeriksaan tertunda lainnya")
                    continuation("Periksa pekerjaan berkas terakhir lalu hapus cadangan", 0, "Ditahan")
                    check("belum terverifikasi" in send("Lihat bukti berkas Termux terakhir"))
                    val chained = "Pastikan hasil Termux tadi. Kalau sesuai periksa berkas ~/asu-catatan.txt di Termux"
                    file("extra").writeText("Berubah")
                    continuation("Periksa tugas berkas tadi, bila sesuai bandingkan dengan cadangan ~/asu-catatan.txt",
                        2, "kondisi berbeda")
                    val before = calls.size
                    check("belum cocok" in send(chained) && calls.size == before + 1)
                    check("Ditahan" in send(chained.substringBefore("periksa") + test))
                    val confirm = send(test).substringAfter("Ketik ")
                    check(prefs.rotateChatHistorySession())
                    check("tidak berlaku" in send(confirm))
                    check("Tidak ada bukti" in send("Lihat bukti berkas Termux terakhir") && writes == 13)
                }
            }
            val end = System.nanoTime() + 90000000000L
            while (!job.isDone && System.nanoTime() < end) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(2)
            }
            job.get(1, TimeUnit.SECONDS)
        } finally {
            worker.shutdownNow()
            TermuxJobDispatcherRegistry.dispatcher = old
            db.close()
            home.deleteRecursively()
        }
    }
}
