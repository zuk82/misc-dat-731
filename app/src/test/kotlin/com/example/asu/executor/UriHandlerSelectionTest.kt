package com.example.asu.executor

import com.example.asu.executor.UriHandlerResolution.NoHandler
import com.example.asu.executor.UriHandlerResolution.ResolverRequired
import com.example.asu.executor.UriHandlerResolution.Resolved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * (M-1) Urutan pemilihan handler URI: aplikasi eksplisit menang, lalu hasil resolusi
 * konkret Android. `ResolverRequired` (chooser) TIDAK PERNAH jatuh ke native hint, karena
 * Android yang menawarkan pilihan bukan berarti pengguna sudah memilih. Native hint hanya
 * boleh dipakai ketika tidak ada aplikasi yang dapat menangani URI sama sekali.
 */
class UriHandlerSelectionTest {

    private val youtube = "com.google.android.youtube"

    @Test
    fun explicitAppOutranksResolverRequiredAndNativeHint() {
        assertEquals(
            "com.android.chrome",
            selectUriHandlerPackage("com.android.chrome", ResolverRequired, youtube)
        )
    }

    @Test
    fun explicitAppOutranksConcreteResolution() {
        assertEquals(
            "com.android.chrome",
            selectUriHandlerPackage("com.android.chrome", Resolved("org.mozilla.firefox"), youtube)
        )
    }

    @Test
    fun concreteResolvedDefaultIsSelected() {
        assertEquals(
            "org.mozilla.firefox",
            selectUriHandlerPackage(null, Resolved("org.mozilla.firefox"), youtube)
        )
    }

    @Test
    fun concreteResolvedDefaultOutranksNativeHint() {
        assertEquals(
            "org.mozilla.firefox",
            selectUriHandlerPackage(null, Resolved("org.mozilla.firefox"), youtube)
        )
    }

    @Test
    fun resolverRequiredWithNativeHintNeverSelectsTheHint() {
        assertNull(
            "Chooser bukan pilihan pengguna: native hint tidak boleh dipakai",
            selectUriHandlerPackage(null, ResolverRequired, youtube)
        )
    }

    @Test
    fun resolverRequiredWithoutHintSelectsNothing() {
        assertNull(selectUriHandlerPackage(null, ResolverRequired, null))
    }

    @Test
    fun noHandlerUsesNativeHint() {
        // preferredHandler hanya non-null bila paket hint benar-benar menangani URI ini.
        assertEquals(youtube, selectUriHandlerPackage(null, NoHandler, youtube))
    }

    @Test
    fun noHandlerWithoutHintSelectsNothing() {
        assertNull(selectUriHandlerPackage(null, NoHandler, null))
    }

    @Test
    fun resolverActivityIsNotAConcreteHandler() {
        assertFalse(isConcreteUriHandler("android", "com.android.internal.app.ResolverActivity"))
    }

    @Test
    fun chooserActivityIsNotAConcreteHandler() {
        assertFalse(
            isConcreteUriHandler("com.android.intentresolver", "com.android.intentresolver.ChooserActivity")
        )
    }

    @Test
    fun concreteApplicationActivityIsAHandler() {
        assertTrue(isConcreteUriHandler("org.mozilla.firefox", "org.mozilla.firefox.App"))
    }

    @Test
    fun blankOrNullPackageIsNotAHandler() {
        assertFalse(isConcreteUriHandler(null, "whatever"))
        assertFalse(isConcreteUriHandler("", "whatever"))
    }
}
