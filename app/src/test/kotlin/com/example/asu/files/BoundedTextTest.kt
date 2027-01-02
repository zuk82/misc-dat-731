package com.example.asu.files

import java.io.*
import java.util.zip.*
import org.junit.Test
import java.util.concurrent.CancellationException

object HeapRead {
    @JvmStatic fun main(args: Array<String>) {
        val src = object : InputStream() {
            var consumed = 0
            override fun read() = if (consumed++ < 8 * 1024 * 1024) 65 else -1
        }
        val text = BoundedText.text(src)
        check(text == "A".repeat(50000) + BoundedText.TRUNCATED)
        check(src.consumed <= 65536)
        println("8 MiB single line, consumed=${src.consumed}, retained=50000")
    }
}

class BoundedTextTest {
    @Test fun textLimits() {
        HeapRead.main(emptyArray())
        fun read(s: String) = BoundedText.text(s.byteInputStream())
        check(read("").isEmpty())
        check(read("a\n".repeat(30000)) == "a\n".repeat(25000) + BoundedText.TRUNCATED)
        check(read("東".repeat(50000)) == "東".repeat(50000))
        check(read("a" + "🌍".repeat(30000)) == "a" + "🌍".repeat(24999) + BoundedText.TRUNCATED)
        check(BoundedText.text(byteArrayOf(-61,40).inputStream()) == "\uFFFD(")
    }

    @Test fun boundedArchive() {
        fun zip(count: Int): InputStream {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use {
                it.putNextEntry(ZipEntry("media"))
                val buf = ByteArray(4096)
                repeat(count) { _ -> it.write(buf) }
                it.putNextEntry(ZipEntry("word/document.xml"))
                it.write(("<t>" + "字".repeat(80000) + "</t>").toByteArray())
            }
            return bytes.toByteArray().inputStream()
        }
        check(BoundedText.archive(zip(1),true).endsWith(BoundedText.TRUNCATED))
        check("document.xml" in BoundedText.archive(zip(1),false))
        for (doc in listOf(true,false))
            check(runCatching { BoundedText.archive(zip(2049),doc) }.exceptionOrNull() is IOException)
    }
    @Test fun stop() {
        Thread.currentThread().interrupt()
        try { check(runCatching { BoundedText.text("x".byteInputStream()) }.exceptionOrNull() is CancellationException) }
        finally { Thread.interrupted() }
    }
}
