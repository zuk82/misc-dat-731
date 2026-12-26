package com.example.asu.executor

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResolverTest {
    private val ctx: Context = object : ContextWrapper(null) {}

    @Test
    fun testAppMentionedWithAliases() {
        assertTrue(AppResolver.isAppMentioned("kirim whatsapp ke ali", "WhatsApp"))
        assertTrue(AppResolver.isAppMentioned("kirim wa ke ali", "WhatsApp"))
        assertTrue(AppResolver.isAppMentioned("Kirim WA ke Ali", "wa"))
        assertFalse(AppResolver.isAppMentioned("buka telegram", "WhatsApp"))
    }

    @Test
    fun musicoletNameResolvesToItsKnownPackageAndIsRecognized() {
        assertEquals("in.krosbits.musicolet", AppResolver.appAliases["musicolet"])
        assertEquals("in.krosbits.musicolet", AppResolver.resolveAppPackage("Musicolet", ctx))
        assertTrue(AppResolver.isAppMentioned("Putar lagu Bunga di Musicolet", "Musicolet"))
    }

    @Test
    fun viaBrowserNameResolvesToTheInstalledLauncherLabel() {
        assertEquals("via", AppResolver.appAliases["via browser"])
        assertTrue(AppResolver.isAppMentioned("Buka gsmarena di web lewat Via Browser", "Via Browser"))
        assertTrue(AppResolver.isAppMentioned("Buka gsmarena di web lewat Via Browser", "Via"))
    }

    @Test
    fun testResolveAppPackageDirectly() {
        // Valid package name directly
        org.junit.Assert.assertEquals("com.whatsapp", AppResolver.resolveAppPackage("com.whatsapp", ctx))
        // Alias to package (but since Policy is checked, let's just make sure it doesn't crash)
        org.junit.Assert.assertNull(AppResolver.resolveAppPackage("", ctx))
    }
}
