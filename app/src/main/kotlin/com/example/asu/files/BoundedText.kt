package com.example.asu.files

import java.io.*
import java.util.zip.ZipInputStream
import java.util.concurrent.CancellationException

/** Reads at most a fixed buffer beyond the visible prefix. No line or XML token allocation. */
internal object BoundedText {
    const val LIMIT = 50_000
    const val TRUNCATED = "\n…[Teks terpotong pada batas 50.000 karakter]"
    class Full : IOException()
    fun active() {
        if (Thread.currentThread().isInterrupted) throw CancellationException("Pembacaan dibatalkan")
    }

    class Output : Writer() {
        private val content = StringBuilder()
        override fun close() = Unit
        override fun flush() = Unit
        override fun write(buf: CharArray, off: Int, len: Int) {
            active()
            val n = minOf(len, LIMIT - content.length)
            content.append(buf, off, n)
            if (n < len) throw Full()
        }
        fun finish(full: Boolean): String {
            if (content.lastOrNull()?.isHighSurrogate() == true) content.setLength(content.length - 1)
            return content.toString() + if (full) TRUNCATED else ""
        }
    }

    fun render(block: (Output) -> Unit): String {
        val sink = Output()
        return try { block(sink); sink.finish(false) } catch (_: Full) { sink.finish(true) }
    }

    fun text(input: InputStream, xml: Boolean = false) = render { out ->
        val reader = InputStreamReader(input, Charsets.UTF_8)
        val buf = CharArray(2048)
        var tag = false
        var quote = ' '
        while (true) {
            active()
            val n = reader.read(buf)
            if (n < 0) break
            if (!xml) out.write(buf, 0, n)
            else for (i in 0 until n) {
                val c = buf[i]
                when {
                    !tag && c == '<' -> { tag = true; out.write(32) }
                    !tag -> out.write(c.code)
                    quote != ' ' -> if (quote == c) quote = ' '
                    c == '"' || c.code == 39 -> quote = c
                    c == '>' -> tag = false
                }
            }
        }
    }

    fun limited(input: InputStream, bytes: Int) = object : FilterInputStream(input) {
        var left = bytes
        override fun read(): Int {
            active()
            val c = super.read()
            if (c >= 0 && --left < 0) throw IOException("Batas ukuran dokumen terlampaui")
            return c
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            active()
            val n = super.read(b,off,minOf(len,left+1))
            if (n > 0) left -= n
            if (left < 0) throw IOException("Batas ukuran dokumen terlampaui")
            return n
        }
        override fun skip(n: Long): Long = super.skip(minOf(n,left.toLong())).also { left -= it.toInt() }
    }

    fun archive(input: InputStream, docx: Boolean): String =
        ZipInputStream(limited(input, 16 shl 20)).use { zip ->
            // nextEntry drains the preceding entry. Count decompressed bytes ourselves.
            val expanded = limited(zip, 8 shl 20)
            val buffer = ByteArray(4096)
            val listing = Output()
            listing.write("Daftar file di dalam ZIP:\n")
            repeat(if (docx) 256 else 50) { i ->
                active()
                val entry = zip.nextEntry ?: return@use if (docx) "Tidak ditemukan teks DOCX." else listing.finish(false)
                if (docx && entry.name == "word/document.xml") return@use text(expanded, true)
                if (!docx) {
                    try { listing.write("- " + entry.name + "\n") }
                    catch (_: Full) { return@use listing.finish(true) }
                    if (i == 49) return@use listing.finish(false) + "[Maksimal 50 entri]"
                }
                while (expanded.read(buffer) >= 0) active()
            }
            "Batas pemindaian arsip tercapai."
        }
}
