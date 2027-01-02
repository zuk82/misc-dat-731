package com.example.asu.web

import java.net.InetAddress
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPageReaderTest {
    private fun ip(value: String): InetAddress = InetAddress.getByName(value)

    @Test
    fun stripsScriptsStylesFormsAndHiddenContent() {
        val html = """
            <html><head><title>Dokumentasi aSu</title>
            <script>SECRET_SCRIPT</script><style>.hide{display:none}</style></head>
            <body><h1>Judul</h1><p>Isi penting untuk pengguna.</p>
            <form><input value="PRIVATE_FORM"></form>
            <noscript>HIDDEN_NOSCRIPT</noscript></body></html>
        """.trimIndent()
        val page = WebPageReader.parse("https://docs.example/guide", html, true)
        assertEquals("Dokumentasi aSu", page.title)
        assertTrue(page.text.contains("Isi penting untuk pengguna."))
        assertFalse(page.text.contains("SECRET_SCRIPT"))
        assertFalse(page.text.contains("PRIVATE_FORM"))
        assertFalse(page.text.contains("HIDDEN_NOSCRIPT"))
    }

    @Test
    fun plainTextIsBounded() {
        val page = WebPageReader.parse("https://docs.example", "x".repeat(4_000), false, 700)
        assertEquals(700, page.text.length)
    }

    @Test
    fun rejectsUnsafeSchemesHostsPortsAndCredentials() {
        val publicResolver: (String) -> List<InetAddress> = { listOf(ip("93.184.216.34")) }
        assertNull(WebPageReader.validatePublicHttpsUrl("http://example.com", publicResolver))
        assertNull(WebPageReader.validatePublicHttpsUrl("file:///etc/passwd", publicResolver))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://user:pass@example.com", publicResolver))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://localhost", publicResolver))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://printer.local", publicResolver))
        // IP-literal checks use the real numeric resolver, not the public-host test stub.
        assertNull(WebPageReader.validatePublicHttpsUrl("https://127.0.0.1"))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://192.168.1.10"))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://10.0.0.2"))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://example.com:8443", publicResolver))
        assertNull(WebPageReader.validatePublicHttpsUrl("https://example.com./", publicResolver))
    }

    @Test
    fun acceptsOnlyHttpsWithPublicResolvedAddress() {
        val url = WebPageReader.validatePublicHttpsUrl("https://docs.example/guide") {
            listOf(ip("93.184.216.34"))
        }
        assertEquals("https://docs.example/guide", url)
    }

    @Test
    fun dnsResolverRejectsMixedPublicAndPrivateAnswers() {
        assertThrows(UnknownHostException::class.java) {
            WebPageReader.resolvePublicAddresses("rebind.example") {
                listOf(ip("93.184.216.34"), ip("127.0.0.1"))
            }
        }
    }

    @Test
    fun rejectsReservedIpv4AndNonGlobalIpv6Ranges() {
        listOf(
            "0.1.2.3", "100.64.0.1", "169.254.1.1", "172.20.0.1",
            "192.0.2.1", "198.18.0.1", "198.51.100.1", "203.0.113.1", "240.0.0.1"
        ).forEach { assertFalse("Should reject $it", WebPageReader.isPublicAddress(ip(it))) }

        listOf("::1", "fc00::1", "fe80::1", "ff02::1", "2001:db8::1", "2002:0808:0808::1")
            .forEach { assertFalse("Should reject $it", WebPageReader.isPublicAddress(ip(it))) }
        assertTrue(WebPageReader.isPublicAddress(ip("2606:4700:4700::1111")))
    }
}
