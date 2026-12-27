package com.example.asu.chat

import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import com.example.asu.prefs.UserPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LocalReceiptTest {
    @Test fun lossBeforeAcknowledgmentAndTwoLookups() {
        val app = RuntimeEnvironment.getApplication()
        val mode = ModeStore(app)
        val prefs = UserPrefs(app)
        requireNotNull(prefs.currentChatHistoryScope())
        check(mode.set(AsuMode.ON))
        val root = app.noBackupFilesDir
        val log = File(root, "local-receipt-log")
        val response = LocalReceipt.run(app, "Tes pemulihan jaringan lokal")
        check("tepat satu" in response) { response + " bytes=" + log.length() }
        val receipt = log.readLines().single()
        repeat(2) { check("tepat satu" in LocalReceipt.run(app, "Periksa tanda terima jaringan lokal")) }
        check(log.readLines().single() == receipt)
        log.appendText(receipt + "\n")
        check("belum pasti" in LocalReceipt.run(app, "Cek pemulihan jaringan lokal"))
        check(prefs.rotateChatHistorySession())
        check("Tidak ada" in LocalReceipt.run(app, "Cek pemulihan jaringan lokal"))
        check(mode.set(AsuMode.OFF))
        check("ditahan" in LocalReceipt.run(app, "Tes pemulihan jaringan lokal"))
        check(log.readLines().size == 2)
    }

    @Test fun independentSocketPeerChecksWireAndRestartedClient() {
        val pool = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0,2,InetAddress.getLoopbackAddress()).use { server ->
                server.soTimeout = 3000
                val id = UUID.randomUUID()
                val peer = pool.submit<List<String>> {
                    List(4) { n ->
                        server.accept().use { s ->
                            s.soTimeout = 1500
                            val line = s.getInputStream().bufferedReader().readLine()
                            val answer = when (n) {
                                0 -> ""
                                1 -> "ONE $id"
                                2 -> "ONE ${UUID.randomUUID()}\n"
                                else -> "ONE $id\n"
                            }
                            s.getOutputStream().write(answer.toByteArray())
                            line
                        }
                    }
                }
                fun exchange(write: Boolean = false) = LocalReceipt.Client(server.localPort).exchange(id, write) { true }
                check(!exchange(true) && !exchange() && !exchange() && exchange())
                check(peer.get() == listOf("POST $id","GET $id","GET $id","GET $id"))
            }
        } finally { pool.shutdownNow() }
    }
}
