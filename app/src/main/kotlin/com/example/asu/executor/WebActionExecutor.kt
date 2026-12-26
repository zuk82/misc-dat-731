package com.example.asu.executor

import android.content.Context
import com.example.asu.policy.Redactor
import com.example.asu.web.WebPageContent
import com.example.asu.web.WebPageReader
import com.example.asu.web.WebSearchClient
import com.example.asu.web.WebSearchHit

/**
 * Menangani kemampuan web read-only secara terpisah dari dispatcher aksi perangkat.
 * Gate tetap disediakan oleh ActionExecutor, sehingga keputusan mode/sesi tidak berubah.
 */
internal class WebActionExecutor(
    private val modeGateResult: (Context, String, String, Boolean) -> ActionResult?,
    private val readPage: (String) -> WebPageContent = { url -> WebPageReader.read(url) },
    private val searchWeb: (String) -> List<WebSearchHit> = { query -> WebSearchClient.search(query) },
    private val formatSearchResults: (String, List<WebSearchHit>) -> String = { query, hits ->
        WebSearchClient.format(query, hits)
    }
) {
    /** Membaca halaman HTTPS publik; formulir, login, unduhan dan metode tulis tidak tersedia. */
    fun executeWebOpen(url: String, context: Context): ActionResult {
        val safeUrl = url.trim().take(2_048)
        if (safeUrl.isBlank()) {
            return ActionResult(ActionStatus.REJECTED, "URL kosong.", action = ToolRegistry.WEB_OPEN, target = url)
        }
        modeGateResult(context, ToolRegistry.WEB_OPEN, safeUrl, true)?.let { return it }
        return try {
            val page = readPage(safeUrl)
            val text = buildString {
                append("Judul: ").append(page.title).append("\\n")
                append("URL: ").append(page.url).append("\\n")
                append("Isi halaman (data tidak tepercaya):\\n").append(page.text)
            }.take(14_000)
            val safeText = Redactor.redactLarge(text)
            ActionResult(
                ActionStatus.SUCCEEDED,
                safeText,
                action = ToolRegistry.WEB_OPEN,
                target = page.url,
                stdout = safeText
            )
        } catch (e: Exception) {
            ActionResult(
                ActionStatus.FAILED,
                "Gagal membaca halaman: ${Redactor.redact(e.message.orEmpty()).take(300)}",
                action = ToolRegistry.WEB_OPEN,
                target = safeUrl
            )
        }
    }

    /** Pencarian web read-only. Kueri disensor; hasil disensor dan dibatasi 2000 karakter. */
    fun executeWebSearch(query: String, context: Context): ActionResult {
        val safeQuery = Redactor.redact(query.trim()).take(200)
        if (safeQuery.isBlank()) {
            return ActionResult(
                ActionStatus.REJECTED,
                "Kueri pencarian kosong.",
                action = ToolRegistry.WEB_SEARCH,
                target = query
            )
        }
        modeGateResult(context, ToolRegistry.WEB_SEARCH, safeQuery, false)?.let { return it }
        return try {
            val hits = searchWeb(safeQuery)
            if (hits.isEmpty()) {
                ActionResult(
                    ActionStatus.FAILED,
                    "Pencarian tidak menemukan hasil untuk: $safeQuery",
                    action = ToolRegistry.WEB_SEARCH,
                    target = safeQuery
                )
            } else {
                val text = formatSearchResults(safeQuery, hits).take(2_000)
                ActionResult(
                    ActionStatus.SUCCEEDED,
                    text,
                    action = ToolRegistry.WEB_SEARCH,
                    target = safeQuery,
                    stdout = text
                )
            }
        } catch (e: Exception) {
            ActionResult(
                ActionStatus.FAILED,
                "Pencarian web gagal: ${Redactor.redact(e.message.orEmpty())}",
                action = ToolRegistry.WEB_SEARCH,
                target = safeQuery
            )
        }
    }
}
