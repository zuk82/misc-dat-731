package com.example.asu.executor

import com.example.asu.core.FailureSignal
import android.content.Context
import com.example.asu.ExecutionControl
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
    private val readPage: ((String) -> WebPageContent)? = null,
    private val searchWeb: ((String) -> List<WebSearchHit>)? = null,
    private val formatSearchResults: (String, List<WebSearchHit>) -> String = { query, hits ->
        WebSearchClient.format(query, hits)
    }
) {
    companion object {
        // The adapter is synchronous. Never inherit the authority of another
        // dispatch, even on the same worker, and never persist the callback.
        private val consent = ThreadLocal<(() -> Boolean)?>()
        fun <T> bound(check: () -> Boolean, action: () -> T): T {
            val previous = consent.get()
            consent.set(check)
            return try { action() } finally { consent.set(previous) }
        }
    }

    /** Membaca halaman HTTPS publik; formulir, login, unduhan dan metode tulis tidak tersedia. */
    fun executeWebOpen(url: String, context: Context): ActionResult {
        val safeUrl = url.trim().take(2_048)
        if (safeUrl.isBlank()) {
            return ActionResult(ActionStatus.REJECTED, "URL kosong.", action = ToolRegistry.WEB_OPEN, target = url)
        }
        val ticket = ExecutionControl.ticket(context)
        modeGateResult(context, ToolRegistry.WEB_OPEN, safeUrl, true)?.let { return it }
        return try {
            val window = com.example.asu.core.DeliveryAuthority.window()
            val original = consent.get()
            val live = { window?.current() == true && ExecutionControl.valid(context, ticket) && original?.invoke() != false }
            check(live()) { "Permintaan web ditahan." }
            val page = readPage?.invoke(safeUrl) ?: WebPageReader.read(safeUrl, admit = live)
            check(live()) { "Hasil web dibuang karena sesi berubah." }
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
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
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
                target = query, failureSignal = FailureSignal.INVALID_INPUT
            )
        }
        val ticket = ExecutionControl.ticket(context)
        modeGateResult(context, ToolRegistry.WEB_SEARCH, safeQuery, false)?.let { return it.copy(failureSignal = FailureSignal.EXPORT_DENIED) }
        val original = consent.get()
        val window = com.example.asu.core.DeliveryAuthority.window()
        val live = { window?.current() == true && ExecutionControl.valid(context, ticket) && original?.invoke() != false }
        // An expired ticket proves nothing about an invocation already in flight.
        // Suppress both results and exception details on every revocation path.
        var revoked = FailureSignal.EXPORT_DENIED
        fun withheld() = ActionResult(ActionStatus.FAILED, "Pencarian ditahan karena sesi berubah.",
            action = ToolRegistry.WEB_SEARCH, target = safeQuery, failureSignal = revoked)
        return try {
            if (!live()) return withheld()
            revoked = FailureSignal.EXPORT_INTERRUPTED
            val started = System.nanoTime()
            val hits = searchWeb?.invoke(safeQuery) ?: WebSearchClient.search(safeQuery,
                operation = com.example.asu.web.WebOperation.currentOrNew(), admit = live)
            revoked = FailureSignal.EXPORT_REVOKED_AFTER_RESPONSE
            if (!live()) return withheld()
            if (hits.isEmpty()) {
                ActionResult(
                    ActionStatus.FAILED,
                    "Pencarian tidak menemukan hasil untuk: $safeQuery",
                    action = ToolRegistry.WEB_SEARCH,
                    target = safeQuery, failureSignal = FailureSignal.EMPTY_SEARCH
                )
            } else {
                val text = formatSearchResults(safeQuery, hits).take(2_000)
                if (!live()) return withheld()
                ActionResult(
                    ActionStatus.SUCCEEDED,
                    text,
                    action = ToolRegistry.WEB_SEARCH,
                    target = safeQuery,
                    stdout = text,
                    searchObservation = com.example.asu.core.SearchObservation(safeQuery,text,hits.size,started)
                )
            }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is InterruptedException) Thread.currentThread().interrupt()
            if (!live()) return withheld()
            ActionResult(
                ActionStatus.FAILED,
                "Pencarian web gagal: ${Redactor.redact(e.message.orEmpty())}",
                action = ToolRegistry.WEB_SEARCH,
                target = safeQuery,
                failureSignal = when {
                    e is java.net.SocketTimeoutException || e is java.net.ConnectException ||
                        e is com.example.asu.web.TemporarySearchFailure -> FailureSignal.SEARCH_TRANSIENT
                    else -> FailureSignal.SEARCH_EXCEPTION
                }
            )
        }
    }
}
