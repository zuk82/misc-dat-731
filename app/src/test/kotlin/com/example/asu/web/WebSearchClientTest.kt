package com.example.asu.web

import java.io.Reader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchClientTest {
    private val originalFetcher = WebSearchClient.fetcher

    @After
    fun restore() {
        WebSearchClient.fetcher = originalFetcher
    }

    private val html = """
        <div class="result"><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fhotel-a.example%2Fmalang&amp;rut=abc">Hotel <b>A</b> Malang &amp; Spa</a>
        <a class="result__snippet" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fhotel-a.example">Mulai Rp 250.000 per malam, dekat <b>alun-alun</b>.</a></div>
        <div class="result"><a class="result__a" href="//duckduckgo.com/y.js?ad_provider=bing&amp;u=1">Iklan</a></div>
        <div class="result"><a class="result__a" href="https://hotel-b.example/">Hotel B</a>
        <a class="result__snippet" href="x">Rp 180.000</a></div>
        <div class="result"><a class="result__a" href="javascript:alert(1)">Jahat</a></div>
        <div class="result"><a class="result__a" href="https://hotel-b.example/">Duplikat</a></div>
    """.trimIndent()

    @Test
    fun boundedReaderStopsConsumingAtConfiguredCharacterLimit() {
        val source = "search-result".repeat(2_000)
        var consumed = 0
        val reader = object : Reader() {
            override fun read(buffer: CharArray, offset: Int, length: Int): Int {
                if (consumed >= source.length) return -1
                val count = minOf(length, source.length - consumed)
                source.toCharArray(buffer, offset, consumed, consumed + count)
                consumed += count
                return count
            }

            override fun close() = Unit
        }

        val bounded = WebSearchClient.readBounded(reader, 128)

        assertEquals(128, bounded.length)
        assertEquals(source.take(128), bounded)
        assertEquals(128, consumed)
    }

    @Test
    fun boundedReaderHandlesZeroAndShortInputs() {
        assertEquals("", WebSearchClient.readBounded(java.io.StringReader("data"), 0))
        assertEquals("data", WebSearchClient.readBounded(java.io.StringReader("data"), 20))
    }

    @Test
    fun parsesTitlesSnippetsAndResolvesRedirects() {
        val hits = WebSearchClient.parseResults(html, 10)
        assertEquals(2, hits.size)
        assertEquals("Hotel A Malang & Spa", hits[0].title)
        assertEquals("https://hotel-a.example/malang", hits[0].url)
        assertTrue(hits[0].snippet.contains("Rp 250.000"))
        assertEquals("https://hotel-b.example/", hits[1].url)
    }

    @Test
    fun adsAndNonHttpLinksAreDropped() {
        assertNull(WebSearchClient.resolveUrl("//duckduckgo.com/y.js?ad_provider=bing&u=1"))
        assertNull(WebSearchClient.resolveUrl("javascript:alert(1)"))
        assertEquals("https://x.example/a b", WebSearchClient.resolveUrl("//duckduckgo.com/l/?uddg=https%3A%2F%2Fx.example%2Fa%20b&rut=1"))
    }

    @Test
    fun maxResultsIsRespected() {
        assertEquals(1, WebSearchClient.parseResults(html, 1).size)
    }

    @Test
    fun searchUsesInjectedFetcherAndEncodesQuery() {
        var requested = ""
        WebSearchClient.fetcher = { url -> requested = url; html }
        val hits = WebSearchClient.search("penginapan murah malang", 5)
        assertEquals(2, hits.size)
        assertTrue(requested.contains("q=penginapan+murah+malang"))
    }


    private val bingHtml = """
        <ol id="b_results">
          <li class="b_algo">
            <h2><a href="https://docs.example/guide">Dokumentasi <strong>Contoh</strong></a></h2>
            <div class="b_caption"><p>Panduan resmi untuk pengguna.</p></div>
          </li>
          <li class="b_algo">
            <h2><a href="javascript:alert(1)">Tautan tidak aman</a></h2>
            <div class="b_caption"><p>Harus dibuang.</p></div>
          </li>
          <li class="b_algo">
            <h2><a href="https://shop.example/item">Produk</a></h2>
            <div class="b_caption"><p>Harga mulai Rp 20.000.</p></div>
          </li>
        </ol>
    """.trimIndent()

    @Test
    fun parsesBingBackupResultsAndRejectsNonHttpLinks() {
        val hits = WebSearchClient.parseBingResults(bingHtml, 10)
        assertEquals(2, hits.size)
        assertEquals("Dokumentasi Contoh", hits[0].title)
        assertEquals("https://docs.example/guide", hits[0].url)
        assertTrue(hits[0].snippet.contains("Panduan resmi"))
        assertEquals("https://shop.example/item", hits[1].url)
    }

    @Test
    fun searchFallsBackToBingWhenDuckDuckGoHasNoResults() {
        val requested = mutableListOf<String>()
        WebSearchClient.fetcher = { url ->
            requested.add(url)
            if (url.startsWith("https://html.duckduckgo.com/")) "<html></html>" else bingHtml
        }
        val hits = WebSearchClient.search("panduan aSu", 5)
        assertEquals(2, hits.size)
        assertTrue(requested.first().startsWith("https://html.duckduckgo.com/"))
        assertTrue(requested.last().startsWith("https://www.bing.com/search"))
        assertTrue(requested.last().contains("q=panduan+aSu"))
    }

    @Test
    fun searchFallsBackToBingWhenDuckDuckGoThrows() {
        val requested = mutableListOf<String>()
        WebSearchClient.fetcher = { url ->
            requested.add(url)
            if (url.startsWith("https://html.duckduckgo.com/")) throw IllegalStateException("DDG unavailable")
            bingHtml
        }
        assertEquals(2, WebSearchClient.search("tes", 5).size)
        assertEquals(2, requested.size)
    }

    @Test
    fun formatListsNumberedHitsWithUrls() {
        val text = WebSearchClient.format("hotel", WebSearchClient.parseResults(html, 5))
        assertTrue(text.startsWith("Hasil pencarian \"hotel\""))
        assertTrue(text.contains("1. Hotel A Malang & Spa"))
        assertTrue(text.contains("https://hotel-b.example/"))
    }

    @Test fun cancellationNeverForwardsQueryToFallbackProvider() {
        var calls = 0
        WebSearchClient.fetcher = {
            calls++
            throw java.util.concurrent.CancellationException()
        }
        val failure = runCatching { WebSearchClient.search("private") }.exceptionOrNull()
        assertTrue(failure is java.util.concurrent.CancellationException)
        assertEquals(1, calls)
    }

    @Test fun admissionPrecedesEvenPageUrlValidation() {
        val failure = runCatching { WebPageReader.read("invalid", admit = { false }) }.exceptionOrNull()
        assertEquals("Sesi pembacaan berakhir.", failure?.message)
    }
}
