package com.example.asu.chat

import android.content.Context
import com.example.asu.ExecutionControl
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Local diagnostic, no configurable host, application data, credentials or internet traffic.
 * One delivery, even if EOF follows a committed effect. A separate connection reads it back.
 */
internal object LocalReceipt {
    private val request = Regex("(?i)(?:tolong )?(uji|tes|periksa|cek) (?:pemulihan|tanda terima) jaringan lokal[?.]?")
    fun matches(line: String) = request.matches(line.trim())

    // The client never opens the service ledger. In particular, a successful write is not proof.
    internal class Client(private val port: Int) {
        fun exchange(id: UUID, deliver: Boolean, current: () -> Boolean): Boolean {
            if (!current()) return false
            return try {
                Socket().use { socket ->
                    socket.soTimeout = 1500
                    socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000)
                    if (!current()) return false
                    socket.getOutputStream().writeUTF8(if (deliver) "POST $id" else "GET $id")
                    val receipt = socket.getInputStream().readUTF8()
                    current() && receipt == "ONE $id"
                }
            } catch (_: java.io.IOException) { false }
        }
    }

    private fun java.io.OutputStream.writeUTF8(line: String) {
        write((line + "\n").toByteArray())
        flush()
    }
    private fun java.io.InputStream.readUTF8(): String? {
        val text = StringBuilder()
        repeat(64) {
            when (val b = read()) {
                10 -> return text.toString()
                in 32..126 -> text.append(b.toChar())
                else -> return null
            }
        }
        return null
    }

    // Test receiver deliberately loses the POST response. Its append-only entry count
    // detects duplicate delivery instead of silently deduplicating the client.
    internal fun serve(server: ServerSocket, id: UUID, ledger: File, current: () -> Boolean) {
        server.accept().use { socket ->
            socket.soTimeout = 1000
            val line = socket.getInputStream().readUTF8()
            if (!current()) return
            if (line == "POST $id") {
                FileOutputStream(ledger, true).use {
                    it.write("$id\n".toByteArray())
                    it.fd.sync()
                }
            } else if (line == "GET $id" && ledger.length() == 37L && ledger.readText() == "$id\n") {
                socket.getOutputStream().writeUTF8("ONE $id")
            }
        }
    }

    @Synchronized fun run(ctx: Context, line: String): String {
        val op = request.matchEntire(line.trim())?.groupValues?.get(1)?.lowercase() ?: return "Permintaan tidak dikenali."
        val ticket = ExecutionControl.ticket(ctx)
        val owner = ticket.owner ?: return "Periksa sesi terlebih dahulu."
        fun live() = ModeStore(ctx).get() == AsuMode.ON && ExecutionControl.valid(ctx, ticket)
        val held = "Uji lokal ditahan. Periksa sesi dan mode ON."
        val unknown = "Tanda terima belum pasti. Gunakan cek pemulihan jaringan lokal tanpa mengirim ulang."
        if (!live()) return held
        val root = ctx.noBackupFilesDir
        val pending = File(root, "local-receipt-id")
        val ledger = File(root, "local-receipt-log")
        val scope = FileGoal.digest(owner)
        val send = op == "uji" || op == "tes"
        val pool = Executors.newSingleThreadExecutor()
        return try {
            java.io.RandomAccessFile(File(root,"local-receipt-lock"),"rw").use { mutex ->
                val lock = mutex.channel.tryLock() ?: return held
                try {
                    val id = if (send) {
                        val newId = UUID.randomUUID()
                        if (!live()) return held
                        FileOutputStream(pending).use {
                            it.write("$scope/$newId".toByteArray())
                            it.fd.sync()
                        }
                        if (ledger.exists() && !ledger.delete()) return unknown
                        newId
                    } else {
                        if (!pending.isFile || pending.length() != 101L ||
                            System.currentTimeMillis() - pending.lastModified() !in 0L..86400000L)
                            return "Tidak ada uji lokal terkini."
                        val prior = pending.readText()
                        if (prior.substringBefore('/') != scope) return "Tidak ada uji lokal sesi ini."
                        UUID.fromString(prior.substringAfter('/'))
                    }
                    ServerSocket(0, 2, InetAddress.getLoopbackAddress()).use { server ->
                        server.soTimeout = 2000
                        val service = pool.submit {
                            repeat(if (send) 2 else 1) { serve(server, id, ledger, ::live) }
                        }
                        val client = Client(server.localPort)
                        if (send) client.exchange(id, true, ::live)
                        val confirmed = client.exchange(id, false, ::live)
                        service.get(3, TimeUnit.SECONDS)
                        if (!confirmed || !live()) unknown else
                            "Layanan lokal mencatat tepat satu efek uji. Pemeriksaan terpisah tanpa pengiriman ulang. Akses internet tidak diuji."
                    }
                } finally { lock.release() }
            }
        } catch (_: Exception) { unknown }
        finally { pool.shutdownNow() }
    }
}
