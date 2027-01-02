package com.example.asu.observe

import android.content.Context
import android.content.ContextWrapper
import com.example.asu.accessibility.prioritizeScreenObservationPackages
import com.example.asu.accessibility.resolveObservedScreenPackage
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.ActionStatus
import com.example.asu.executor.ToolRegistry
import com.example.asu.monitor.AsuMode
import com.example.asu.policy.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuardTest {
    private fun digest(pkg: String, vararg lines: String) = ScreenDigest(pkg, lines.toList())

    @Test
    fun systemBlockerWindowsArePrioritizedBeforeApplicationWindows() {
        val ordered = prioritizeScreenObservationPackages(
            listOf(
                "com.whatsapp",
                "com.android.systemui",
                "com.samsung.android.packageinstaller",
                "com.example.largeapp",
                "com.android.permissioncontroller"
            )
        )

        assertEquals(
            listOf(
                "com.android.permissioncontroller",
                "com.samsung.android.packageinstaller",
                "com.android.systemui",
                "com.whatsapp",
                "com.example.largeapp"
            ),
            ordered
        )
    }

    @Test
    fun normalAppScreensAreNeverBlocked() {
        assertFalse(ScreenGuard.assess(digest("com.whatsapp", "Ali", "Ketik pesan", "Kirim")).blocked)
        assertFalse(ScreenGuard.assess(digest("com.android.chrome", "Cari hotel")).blocked)
        assertFalse(ScreenGuard.assess(null).blocked)
    }

    @Test
    fun clickTargetMustExistInObservedScreenText() {
        val observed = digest("com.musicolet.android", "[com.musicolet.android] Cari", "[com.musicolet.android] Playlist")
        assertTrue(ScreenGuard.containsVisibleTarget(observed, "Cari"))
        assertFalse(ScreenGuard.containsVisibleTarget(observed, "Search"))
    }

    @Test
    fun clickTargetFromBackgroundWindowIsNotAcceptedAsForegroundEvidence() {
        val observed = digest(
            "com.android.systemui",
            "[com.android.systemui] Notifikasi",
            "[in.krosbits.musicolet] Cari",
            "[com.sec.android.app.sbrowser] Search"
        )
        assertFalse(ScreenGuard.containsVisibleTarget(observed, "Cari"))
        assertFalse(ScreenGuard.containsVisibleTarget(observed, "Search"))
    }

    @Test
    fun activeAppIdentityIsNotReplacedByPrioritizedSystemOverlay() {
        assertEquals(
            "in.krosbits.musicolet",
            resolveObservedScreenPackage(
                "in.krosbits.musicolet",
                listOf("com.android.systemui", "in.krosbits.musicolet")
            )
        )
    }

    @Test
    fun systemPermissionAndSystemDialogsBlock() {
        assertTrue(ScreenGuard.assess(digest("com.google.android.permissioncontroller", "Izinkan", "Tolak")).blocked)
        assertTrue(ScreenGuard.assess(digest("com.android.permissioncontroller")).blocked)
        assertTrue(ScreenGuard.assess(digest("com.samsung.android.packageinstaller", "Instal", "Batal")).blocked)
        assertTrue(ScreenGuard.assess(digest("android", "Buka dengan")).blocked)
    }

    @Test
    fun systemOverlayTaggedLinesAreDetectedWhileAnotherAppIsForeground() {
        assertTrue(
            ScreenGuard.assess(
                digest("com.whatsapp", "[com.android.permissioncontroller] Izinkan", "[com.whatsapp] Kirim")
            ).blocked
        )
        assertTrue(
            ScreenGuard.assess(
                digest("com.example.app", "[com.android.systemui] Masukkan PIN", "[com.example.app] Beranda")
            ).blocked
        )
        assertTrue(
            ScreenGuard.assess(
                digest("com.example.app", "[android] Buka dengan", "[com.example.app] Beranda")
            ).blocked
        )
        assertTrue(
            ScreenGuard.assess(
                digest("com.whatsapp", "[com.samsung.android.packageinstaller] Instal", "[com.whatsapp] Beranda")
            ).blocked
        )
    }

    @Test
    fun lockScreenBlocksOnlyWithLockHints() {
        assertTrue(ScreenGuard.assess(digest("com.android.systemui", "Masukkan PIN")).blocked)
        assertFalse(ScreenGuard.assess(digest("com.android.systemui", "Notifikasi", "Pengaturan cepat")).blocked)
    }

    @Test
    fun notRespondingDialogBlocks() {
        assertTrue(ScreenGuard.assess(digest("com.whatsapp", "WhatsApp tidak merespons", "Tutup aplikasi")).blocked)
        assertTrue(ScreenGuard.assess(digest("com.x", "Chrome keeps stopping")).blocked)
    }

    @Test
    fun renderIsBoundedAndRedacted() {
        val d = ScreenDigest("com.bank", List(80) { "baris $it" } + "password: rahasia123")
        val text = d.render()
        assertTrue(text.length <= 3_000)
        assertFalse(text.contains("rahasia123"))
        assertTrue(text.contains("Aplikasi di depan: com.bank"))
    }

    @Test fun foregroundOutputExcludesForeignAndEditorContent() {
        val screen = ScreenDigest("com.front", listOf("[com.front] Berkas", "[com.other] PRIVATE_MARKER"))
        assertFalse(screen.render().contains("PRIVATE_MARKER"))
        assertTrue(screen.render().contains("Berkas"))
        val editor = UiElementSnapshot("field","com.front","EDIT_TEXT","EditText", text="PRIVATE_MARKER",
            left=0,top=0,right=200,bottom=50,editable=true)
        assertFalse(screen.copy(elements=listOf(editor)).render().contains("PRIVATE_MARKER"))
        assertFalse(screen.copy(lines=listOf("[com.android.permissioncontroller] PRIVATE_MARKER")).render().contains("PRIVATE_MARKER"))
    }

    private val ctx: Context = object : ContextWrapper(null) {}

    private fun executor(mode: AsuMode) =
        ActionExecutor(serviceProvider = { null }, modeProvider = { mode }, policyChecker = { _, _ -> Policy.Decision.Allowed("ok") })

    @Test
    fun observeScreenToolReturnsDigestWhenOn() {
        val e = executor(AsuMode.ON)
        e.screenObserverOverride = { digest("com.whatsapp", "Ali", "Kirim") }
        val result = e.executeAction(ToolRegistry.OBSERVE_SCREEN, "", ctx)
        assertEquals(ActionStatus.SUCCEEDED, result.status)
        assertTrue(result.message.contains("com.whatsapp"))
        assertNotNull(result.packageName)
    }

    @Test
    fun observeScreenToolRejectedWhenOffAndFailsWithoutAccessibility() {
        assertEquals(ActionStatus.REJECTED, executor(AsuMode.OFF).executeAction(ToolRegistry.OBSERVE_SCREEN, "", ctx).status)
        assertEquals(ActionStatus.FAILED, executor(AsuMode.ON).executeAction(ToolRegistry.OBSERVE_SCREEN, "", ctx).status)
    }
}
