package com.example.asu.executor

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import com.example.asu.executor.UriHandlerResolution.NoHandler
import com.example.asu.executor.UriHandlerResolution.ResolverRequired
import com.example.asu.executor.UriHandlerResolution.Resolved
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * (M-1) Integrasi `PackageManager.resolveActivity()` (Robolectric): hasil konkret dipakai,
 * hasil chooser dilaporkan sebagai `ResolverRequired` (bukan "tidak ada handler"), dan
 * ketiadaan handler dilaporkan sebagai `NoHandler`.
 *
 * Batasan: `ShadowPackageManager` adalah tiruan. Perilaku resolver sistem nyata, chooser
 * OEM, dan App Links/domain verification tetap memerlukan validasi perangkat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UriHandlerResolutionRobolectricTest {

    private val app: Application = RuntimeEnvironment.getApplication()
    private val shadowPm = Shadows.shadowOf(app.packageManager)

    private fun intentFor(url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    private fun resolveInfo(activityPackage: String, activityName: String) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = activityPackage
            name = activityName
        }
    }

    @Test
    fun concreteResolveInfoBecomesResolved() {
        val intent = intentFor("https://example.com/a")
        shadowPm.addResolveInfoForIntent(
            intent,
            resolveInfo("org.mozilla.firefox", "org.mozilla.firefox.App")
        )
        assertEquals(Resolved("org.mozilla.firefox"), resolveUriHandler(app.packageManager, intent))
    }

    @Test
    fun resolverActivityBecomesResolverRequired() {
        val intent = intentFor("https://example.com/b")
        shadowPm.addResolveInfoForIntent(
            intent,
            resolveInfo("android", "com.android.internal.app.ResolverActivity")
        )
        assertEquals(ResolverRequired, resolveUriHandler(app.packageManager, intent))
    }

    @Test
    fun noInstalledHandlerBecomesNoHandler() {
        val intent = intentFor("https://example.com/c")
        assertEquals(NoHandler, resolveUriHandler(app.packageManager, intent))
    }

    @Test
    fun nullResolutionWithInstalledHandlersIsResolverRequired() {
        // resolveActivity() == null tetapi ada handler terpasang: Android belum memilih.
        assertEquals(ResolverRequired, classifyUriResolution(null, anyHandlerInstalled = true))
    }

    @Test
    fun nullResolutionWithoutHandlersIsNoHandler() {
        assertEquals(NoHandler, classifyUriResolution(null, anyHandlerInstalled = false))
    }
}
