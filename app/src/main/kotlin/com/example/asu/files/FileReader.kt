package com.example.asu.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runInterruptible
import java.util.concurrent.CancellationException

object FileReader {
    private val reading = kotlinx.coroutines.sync.Mutex()
    suspend fun readAttachment(context: Context, uri: Uri): String {
        reading.lock()
        try {
            return runInterruptible(kotlinx.coroutines.Dispatchers.IO) { extractText(context, uri) }
        } finally { reading.unlock() }
    }

    private fun getFileName(context: Context, uri: Uri): String {
        var name = ""
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                name = cursor.getString(nameIndex) ?: ""
            }
        }
        return name.lowercase()
    }

    fun extractText(context: Context, uri: Uri): String = try {
        val ext = getFileName(context, uri).substringAfterLast('.', "")
        context.contentResolver.openInputStream(uri)?.use { input ->
            when (ext) {
                "pdf" -> PDDocument.load(BoundedText.limited(input, 16 shl 20),
                    MemoryUsageSetting.setupTempFileOnly(64L shl 20).setTempDir(context.cacheDir)).use { doc ->
                    BoundedText.render { out ->
                        if (doc.numberOfPages > 10) out.write("[Hanya 10 halaman pertama]\n")
                        for (page in 1..minOf(doc.numberOfPages,10)) {
                            BoundedText.active()
                            PDFTextStripper().apply {
                                startPage = page
                                endPage = page
                            }.writeText(doc, out)
                        }
                    }
                }
                "zip", "docx" -> BoundedText.archive(input, ext == "docx")
                else -> BoundedText.text(input)
            }.ifBlank { "File kosong." }
        } ?: "Berkas tidak tersedia."
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        BoundedText.active()
        "Berkas tidak dapat dibaca atau melebihi batas sumber daya."
    }
}
