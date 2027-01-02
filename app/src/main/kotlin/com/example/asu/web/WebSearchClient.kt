package com.example.asu.web

import com.example.asu.policy.Redactor
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

internal class TemporarySearchFailure(cause: Throwable? = null) : java.io.IOException("Transient search failure", cause)

data class WebSearchHit(val title: String, val url: String, val snippet: String)

/**
 * Pencarian web tanpa API key (DuckDuckGo HTML). Hanya membaca; tidak mengirim data pengguna selain kueri
 * yang sudah disensor. Hasil adalah DATA tidak tepercaya, bukan instruksi.
 */
object WebSearchClient {
    private const val ENDPOINT = "https://html.duckduckgo.com/html/"
    private const val BACKUP_ENDPOINT = "https://www.bing.com/search"
    private const val MAX_RESPONSE_CHARS = 600_000
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    private val ANCHOR_REGEX = Regex("""<a\b([^>]*)>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val HREF_REGEX = Regex("""href\s*=\s*"([^"]*)"""")

    /** Dapat diganti pada tes agar tidak memakai jaringan. */
    private val network: (String) -> String = { httpGet(it) { true } }
    @Volatile
    var fetcher: (String) -> String = network

    fun search(query: String, maxResults: Int = 6,
               operation: WebOperation = WebOperation.currentOrNew(), admit: () -> Boolean = { true }): List<WebSearchHit> {
        check(operation.start() && operation.claim()) { "Operasi pencarian sudah ditutup." }
        val transport = fetcher
        fun current() = operation.current() && !Thread.currentThread().isInterrupted && admit()
        fun request(endpoint: String, url: String): String {
            check(url.startsWith("$endpoint?") && current() && operation.debit(endpoint))
            val result = if (transport === network) httpGet(url, ::current) else transport(url)
            check(current())
            return result
        }
        val encoded = URLEncoder.encode(query, "UTF-8")
        val primaryUrl = ENDPOINT + "?q=" + encoded + "&kl=id-id"
        check(!Thread.currentThread().isInterrupted && admit()) { "Sesi pencarian berakhir." }
        var primaryFailure: Exception? = null
        try {
            val primary = parseResults(request(ENDPOINT,primaryUrl), maxResults)
            if (primary.isNotEmpty()) return primary
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException || e is InterruptedException) throw e
            primaryFailure = e
        }

        // Provider cadangan hanya dipanggil bila DDG gagal atau tidak mengembalikan hasil.
        check(!Thread.currentThread().isInterrupted && admit()) { "Sesi pencarian berakhir." }
        val backupUrl = BACKUP_ENDPOINT + "?q=" + encoded + "&setlang=id"
        try {
            val backup = parseBingResults(request(BACKUP_ENDPOINT,backupUrl), maxResults)
            if (backup.isNotEmpty()) return backup
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException || e is InterruptedException) throw e
            if (primaryFailure != null) {
                fun transient(t: Exception) = t is TemporarySearchFailure || t is java.net.SocketTimeoutException || t is java.net.ConnectException
                if (transient(primaryFailure) && transient(e)) throw TemporarySearchFailure(e)
                throw IllegalStateException("Pencarian utama dan cadangan gagal.", e)
            }
            throw e
        }

        if (primaryFailure != null) {
            throw IllegalStateException("Pencarian utama gagal dan mesin cadangan tidak menemukan hasil.", primaryFailure)
        }
        return emptyList()
    }

    private fun httpGet(url: String, current: () -> Boolean): String {
        check(current())
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "GET"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
            check(current() && conn.url.toExternalForm() == url)
            val code = conn.responseCode
            if (code == 408 || code in 500..504) throw TemporarySearchFailure()
            if (code !in 200..299) throw IllegalStateException("Mesin pencari membalas HTTP $code")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { readBounded(it, MAX_RESPONSE_CHARS) }
        } finally {
            conn.disconnect()
        }
    }

    /** Reads at most [maxChars] decoded characters without materializing the full response. */
    internal fun readBounded(reader: Reader, maxChars: Int): String {
        val limit = maxChars.coerceAtLeast(0)
        if (limit == 0) return ""

        val output = StringBuilder(minOf(limit, 8 * 1024))
        val buffer = CharArray(minOf(limit, 8 * 1024))
        while (output.length < limit) {
            val count = reader.read(buffer, 0, minOf(buffer.size, limit - output.length))
            if (count < 0) break
            if (count == 0) {
                val next = reader.read()
                if (next < 0) break
                output.append(next.toChar())
            } else {
                output.append(buffer, 0, count)
            }
        }
        return output.toString()
    }

    internal fun parseResults(html: String, max: Int): List<WebSearchHit> {
        val hits = mutableListOf<MutableHit>()
        for (match in ANCHOR_REGEX.findAll(html)) {
            val attrs = match.groupValues[1]
            val inner = match.groupValues[2]
            if (attrs.contains("result__a")) {
                val href = HREF_REGEX.find(attrs)?.groupValues?.get(1).orEmpty()
                val url = resolveUrl(href) ?: continue
                if (hits.any { it.url == url }) continue
                val title = cleanHtml(inner)
                if (title.isNotBlank()) hits.add(MutableHit(title, url, ""))
            } else if (attrs.contains("result__snippet")) {
                val last = hits.lastOrNull()
                if (last != null && last.snippet.isEmpty()) last.snippet = cleanHtml(inner)
            }
        }
        return hits.take(max.coerceAtLeast(1)).map { WebSearchHit(it.title, it.url, it.snippet) }
    }

    private class MutableHit(val title: String, val url: String, var snippet: String)

    /**
     * Parser cadangan Bing HTML. URL hasil divalidasi sebagai alamat HTTP(S) absolut;
     * elemen lain/iklan tidak pernah diperlakukan sebagai tautan hasil.
     */
    internal fun parseBingResults(html: String, max: Int): List<WebSearchHit> {
        val resultRegex = Regex(
            """(?is)<li\b(?=[^>]*class\s*=\s*["'][^"']*\bb_algo\b[^"']*["'])[^>]*>(.*?)</li>"""
        )
        val linkRegex = Regex(
            """(?is)<h2\b[^>]*>\s*<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>"""
        )
        val snippetRegex = Regex(
            """(?is)<div\b[^>]*class\s*=\s*["'][^"']*\bb_caption\b[^"']*["'][^>]*>.*?<p\b[^>]*>(.*?)</p>"""
        )
        val hits = mutableListOf<WebSearchHit>()
        for (result in resultRegex.findAll(html)) {
            val block = result.groupValues[1]
            val link = linkRegex.find(block) ?: continue
            val url = validateResultUrl(decodeEntities(link.groupValues[1])) ?: continue
            if (hits.any { it.url == url }) continue
            val title = cleanHtml(link.groupValues[2])
            if (title.isBlank()) continue
            val snippet = snippetRegex.find(block)?.groupValues?.get(1)?.let(::cleanHtml).orEmpty()
            hits.add(WebSearchHit(title, url, snippet))
            if (hits.size >= max.coerceAtLeast(1)) break
        }
        return hits
    }

    private fun validateResultUrl(raw: String): String? = try {
        val uri = java.net.URI(raw.trim())
        if (!uri.isAbsolute || uri.userInfo != null ||
            !(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) ||
            uri.host.isNullOrBlank()
        ) null else uri.toASCIIString()
    } catch (_: Exception) {
        null
    }

    /** Hanya http/https; tautan iklan dan redirect dibuka ke URL tujuan asli. */
    internal fun resolveUrl(rawHref: String): String? {
        val href = decodeEntities(rawHref).trim()
        if (href.isEmpty()) return null
        val target = if (href.contains("uddg=")) {
            val encoded = href.substringAfter("uddg=").substringBefore("&")
            try { URLDecoder.decode(encoded, "UTF-8") } catch (_: Exception) { return null }
        } else if (href.startsWith("//")) "https:$href" else href
        if (target.contains("duckduckgo.com/y.js") || target.contains("ad_provider")) return null
        return if (target.startsWith("http://") || target.startsWith("https://")) target else null
    }

    internal fun cleanHtml(s: String): String =
        decodeEntities(s.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun decodeEntities(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")

    /** Format ringkas, sudah disensor, untuk disimpan pada hasil langkah dan dikirim ke pengguna. */
    fun format(query: String, hits: List<WebSearchHit>): String = buildString {
        append("Hasil pencarian \"").append(query).append("\":\n")
        hits.forEachIndexed { i, hit ->
            append(i + 1).append(". ").append(hit.title).append('\n')
            if (hit.snippet.isNotBlank()) append("   ").append(hit.snippet.take(220)).append('\n')
            append("   ").append(hit.url).append('\n')
        }
    }.let { Redactor.redact(it) }
}
