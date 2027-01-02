package com.example.asu.web

import com.example.asu.policy.Redactor
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WebPageContent(val title: String, val url: String, val text: String)

/**
 * Pembaca HTTPS publik. DNS divalidasi pada callback Dns OkHttp, sehingga alamat IP
 * yang lolos pemeriksaan adalah alamat yang benar-benar dipakai untuk membuka socket.
 * Redirect ditangani manual agar setiap tujuan melewati kebijakan URL yang sama.
 */
object WebPageReader {
    private const val MAX_BYTES = 512 * 1024
    private const val MAX_REDIRECTS = 1

    // Compare the destination before validation can perform a DNS lookup.
    internal fun sameDestination(original: String, target: String) = runCatching {
        val first = URI(original)
        val next = URI(target)
        first.scheme.equals("https",true) && next.scheme.equals("https",true) &&
            first.host != null && first.host.equals(next.host,true) && first.port == next.port &&
            first.rawUserInfo == null && next.rawUserInfo == null
    }.getOrDefault(false)
    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
    private val privateSuffixes = listOf(".localhost", ".local", ".internal")
    private val titleRegex = Regex("""(?is)<title\b[^>]*>(.*?)</title\s*>""")
    private val charsetRegex = Regex("""charset\s*=\s*["']?([^;"']+)""")

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    resolvePublicAddresses(hostname)
            })
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun read(url: String, maxChars: Int = 12_000, admit: () -> Boolean = { true }): WebPageContent {
        fun requireLive() {
            check(!Thread.currentThread().isInterrupted && admit()) { "Sesi pembacaan berakhir." }
        }
        // URL validation resolves DNS, including redirect hosts. Check before revealing either.
        requireLive()
        var current = validatePublicHttpsUrl(url)
            ?: throw IllegalArgumentException("URL ditolak: hanya HTTPS menuju host publik yang diizinkan.")
        for (redirect in 0..MAX_REDIRECTS) {
            val request = Request.Builder()
                .url(current)
                .get()
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9")
                .header("Accept-Language", "id-ID,id;q=0.9,en;q=0.8")
                .build()
            requireLive()
            httpClient.newCall(request).execute().use { response ->
                if (response.code in REDIRECT_CODES) {
                    if (redirect >= MAX_REDIRECTS) throw IllegalStateException("Halaman mengalihkan terlalu banyak kali.")
                    val location = response.header("Location")
                        ?: throw IllegalStateException("Redirect tidak memiliki alamat tujuan.")
                    val target = try { URI(current).resolve(location).toString() }
                        catch (_: Exception) { throw IllegalArgumentException("Alamat redirect tidak valid.") }
                    requireLive()
                    check(sameDestination(current, target)) { "Tujuan baru memerlukan izin tersendiri." }
                    current = validatePublicHttpsUrl(target)
                        ?: throw IllegalArgumentException("Redirect ke URL non-HTTPS atau host nonpublik ditolak.")
                    return@use
                }
                if (!response.isSuccessful) throw IllegalStateException("Halaman membalas HTTP ${response.code}.")
                val body = response.body ?: throw IllegalStateException("Halaman tidak memiliki isi.")
                val type = body.contentType()?.toString().orEmpty().lowercase(Locale.ROOT)
                val isHtml = type.contains("text/html") || type.contains("application/xhtml+xml")
                if (!isHtml && !type.contains("text/plain")) {
                    throw IllegalStateException("Hanya halaman HTML atau teks biasa yang bisa dibaca.")
                }
                if (body.contentLength() > MAX_BYTES) throw IllegalStateException("Halaman melebihi batas 512 KB.")
                val bytes = body.byteStream().use { readBounded(it, ::requireLive) }
                val name = charsetRegex.find(type)?.groupValues?.get(1)?.trim()
                val charset = try { if (name.isNullOrBlank()) Charsets.UTF_8 else Charset.forName(name) }
                    catch (_: Exception) { Charsets.UTF_8 }
                return parse(current, String(bytes, charset), isHtml, maxChars)
            }
            // Lanjutkan loop setelah redirect; response sudah ditutup oleh use.
        }
        throw IllegalStateException("Tidak dapat membuka halaman.")
    }

    private fun readBounded(input: java.io.InputStream, requireLive: () -> Unit): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            requireLive()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > MAX_BYTES) throw IllegalStateException("Respons halaman melebihi batas 512 KB.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    internal fun parse(url: String, body: String, isHtml: Boolean, maxChars: Int = 12_000): WebPageContent {
        val title = if (isHtml) titleRegex.find(body)?.groupValues?.get(1)?.let(::cleanText).orEmpty() else ""
        val plain = if (isHtml) body
            .replace(Regex("""(?is)<!--.*?-->"""), " ")
            .replace(Regex("""(?is)<(script|style|noscript|svg|iframe|form)\b[^>]*>.*?</\1\s*>"""), " ")
            .replace(Regex("""<[^>]+>"""), " ")
            else body
        val safeText = Redactor.redactLarge(cleanText(plain)).take(maxChars.coerceIn(500, 20_000))
        val host = try { URI(url).host.orEmpty() } catch (_: Exception) { "" }
        return WebPageContent(title.ifBlank { host.ifBlank { "Halaman web" } }, url, safeText)
    }

    internal fun validatePublicHttpsUrl(
        raw: String,
        resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
    ): String? {
        val uri = try { URI(raw.trim()) } catch (_: Exception) { return null }
        if (!uri.isAbsolute || !uri.scheme.equals("https", true) || uri.userInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null
        if (uri.rawAuthority?.contains("%") == true) return null
        val host = uri.host?.trim('[', ']')?.lowercase(Locale.ROOT) ?: return null
        if (host.isBlank() || host.endsWith(".") || host == "localhost" ||
            privateSuffixes.any { suffix -> host.endsWith(suffix) }) return null
        return try {
            resolvePublicAddresses(host, resolver)
            uri.toASCIIString()
        } catch (_: Exception) { null }
    }

    /**
     * Dipanggil langsung oleh OkHttp Dns. Daftar alamat yang telah diperiksa inilah
     * yang OkHttp gunakan untuk koneksi, bukan hasil resolusi terpisah setelah validasi.
     */
    internal fun resolvePublicAddresses(
        host: String,
        resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
    ): List<InetAddress> {
        val addresses = resolver(host)
        if (addresses.isEmpty() || addresses.any { !isPublicAddress(it) }) {
            throw java.net.UnknownHostException("Host mengarah ke alamat IP nonpublik atau terlarang.")
        }
        return addresses
    }

    internal fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress) return false
        val b = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address && b.size == 4) {
            val a = b[0]; val second = b[1]; val third = b[2]
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && second in 64..127) return false // Shared address space (RFC 6598)
            if (a == 169 && second == 254) return false
            if (a == 172 && second in 16..31) return false
            if (a == 192 && (second == 0 || second == 168)) return false
            if (a == 192 && second == 88 && third == 99) return false
            if (a == 198 && (second in 18..19 || (second == 51 && third == 100))) return false
            if (a == 203 && second == 0 && third == 113) return false
            return true
        }
        if (address is Inet6Address && b.size == 16) {
            // Only global-unicast 2000::/3; excludes ULA, link-local, multicast,
            // IPv4-mapped, IPv4-compatible, NAT64 and other special-use ranges.
            if ((b[0] and 0xe0) != 0x20) return false
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && b[3] == 0xb8) return false
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x00) return false // Teredo/special protocol assignments
            if (b[0] == 0x20 && b[1] == 0x02) return false // 6to4 can embed nonpublic IPv4
            return true
        }
        return false
    }

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    private fun cleanText(source: String): String = decodeEntities(source)
        .replace(Regex("""<[^>]+>"""), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun decodeEntities(source: String): String = source
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'")
        .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&nbsp;", " ")
}
