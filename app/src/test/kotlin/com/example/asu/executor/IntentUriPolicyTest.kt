package com.example.asu.executor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntentUriPolicyTest {
    @Test
    fun acceptsExplicitlyAllowedWebAndAppDeepLinks() {
        listOf(
            "https://wa.me/628123456789?text=Halo",
            "https://example.com/path?q=hello",
            "geo:0,0?q=Surabaya",
            "mailto:hello@example.com"
        ).forEach { value ->
            assertEquals(value, IntentUriPolicy.normalize(value))
        }
    }

    @Test
    fun rejectsUnlistedActionAndAppSchemes() {
        listOf(
            "tel:+628123456789",
            "sms:+628123456789?body=Halo",
            "market://details?id=com.example.app",
            "ftp://example.com/file",
            "customapp://open/action",
            "tg://resolve?domain=example",
            "intent://send#Intent;scheme=https;end"
        ).forEach { value ->
            assertNull(value, IntentUriPolicy.normalize(value))
        }
    }

    @Test
    fun rejectsUnsafeOrUnresolvableUriShapes() {
        listOf(
            "",
            "example.com",
            "javascript:alert(1)",
            "file:///data/local/tmp/file",
            "content://com.example.provider/private",
            "https:///missing-host",
            "https://user:pass@example.com/path",
            "https://example.com/has space"
        ).forEach { value ->
            assertNull(value, IntentUriPolicy.normalize(value))
        }
    }

    @Test
    fun rejectsOversizedUri() {
        assertNull(IntentUriPolicy.normalize("https://example.com/" + "a".repeat(2_100)))
    }
}
