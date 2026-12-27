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
    suspend fun readAttachment(context: Context, uri: Uri) = runInterruptible { extractText(context, uri) }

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

    fun extractText(context: Context, uri: Uri): String = try {
        val ext = getFileName(context, uri).substringAfterLast('.', "")
        context.contentResolver.openInputStream(uri)?.use { input ->
            when (ext) {
                "pdf" -> PDDocument.load(BoundedText.limited(input, 16 shl 20),
                    MemoryUsageSetting.setupTempFileOnly(64L shl 20)).use { doc ->
                    BoundedText.render { out ->
                        if (doc.numberOfPages > 10) out.write("[Hanya 10 halaman pertama]\n")
                        PDFTextStripper().apply { endPage = 10 }.writeText(doc, out)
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
