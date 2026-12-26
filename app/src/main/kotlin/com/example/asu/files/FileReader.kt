package com.example.asu.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * Pembaca file aman untuk perangkat 4GB:
 * - Batas ketat 50.000 karakter pada PDF, DOCX, dan teks umum untuk mencegah OOM.
 * - Menggunakan MemoryUsageSetting.setupTempFileOnly() pada PDFBox.
 * - Membaca DOCX secara streaming baris per baris tanpa memuat seluruh XML ke heap.
 */
object FileReader {

    private const val MAX_CHARS = 50_000

    private fun getFileName(context: Context, uri: Uri): String {
        var name = ""
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                name = cursor.getString(nameIndex) ?: ""
            }
        }
        return name.lowercase()
    }

    fun extractText(context: Context, uri: Uri): String {
        val fileName = getFileName(context, uri)
        val ext = fileName.substringAfterLast('.', "")

        return try {
            when (ext) {
                "pdf" -> readPdf(context, uri)
                "zip" -> readZip(context, uri)
                "docx" -> readDocx(context, uri)
                else -> readAsText(context, uri)
            }
        } catch (e: Exception) {
            "Gagal membaca file ($fileName): ${e.message}"
        }
    }

    private fun readAsText(context: Context, uri: Uri): String {
        val sb = StringBuilder()
        var charCount = 0

        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                for (line in lines) {
                    if (charCount + line.length > MAX_CHARS) {
                        val remaining = MAX_CHARS - charCount
                        if (remaining > 0) {
                            sb.append(line.take(remaining))
                        }
                        sb.appendLine("\n...[File terpotong karena melebihi batas 50.000 karakter]...")
                        break
                    }
                    sb.appendLine(line)
                    charCount += line.length + 1
                }
            }
        }
        return sb.toString().ifBlank { "File kosong." }
    }

    private fun readPdf(context: Context, uri: Uri): String {
        val sb = StringBuilder()
        context.contentResolver.openInputStream(uri)?.use { input ->
            PDDocument.load(input, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                val stripper = PDFTextStripper()
                if (doc.numberOfPages > 10) {
                    stripper.startPage = 1
                    stripper.endPage = 10
                    sb.appendLine("[Catatan: Hanya 10 halaman pertama yang dibaca]")
                }
                val text = stripper.getText(doc)
                if (text.length > MAX_CHARS) {
                    sb.append(text.take(MAX_CHARS))
                    sb.appendLine("\n...[Teks PDF terpotong pada 50.000 karakter]...")
                } else {
                    sb.append(text)
                }
            }
        }
        return sb.toString().ifBlank { "Tidak ada teks yang dapat diekstrak dari PDF." }
    }

    private fun readDocx(context: Context, uri: Uri): String {
        val sb = StringBuilder()
        var charCount = 0
        val tagRegex = Regex("<[^>]*>")

        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        BufferedReader(InputStreamReader(zip, Charsets.UTF_8)).useLines { lines ->
                            for (line in lines) {
                                if (charCount >= MAX_CHARS) break
                                val cleaned = tagRegex.replace(line, " ").trim()
                                if (cleaned.isNotEmpty()) {
                                    if (charCount + cleaned.length > MAX_CHARS) {
                                        val takeCount = MAX_CHARS - charCount
                                        sb.append(cleaned.take(takeCount))
                                        sb.appendLine("\n...[DOCX terpotong pada batas 50.000 karakter]...")
                                        charCount = MAX_CHARS
                                        break
                                    } else {
                                        sb.append(cleaned).append(" ")
                                        charCount += cleaned.length + 1
                                    }
                                }
                            }
                        }
                        break
                    }
                    entry = zip.nextEntry
                }
            }
        }
        return sb.toString().ifBlank { "Gagal mengekstrak teks dari DOCX." }
    }

    private fun readZip(context: Context, uri: Uri): String {
        val sb = StringBuilder()
        sb.appendLine("Daftar file di dalam ZIP:")
        var count = 0
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null && count < 50) {
                    sb.appendLine("- ${entry.name}")
                    count++
                    entry = zip.nextEntry
                }
            }
        }
        return sb.toString()
    }
}