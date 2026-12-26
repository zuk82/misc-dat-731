package com.example.asu.planner

import com.example.asu.executor.ToolRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * (D-2) Target aplikasi ditentukan dari PERAN SEMANTIK langkah di dalam segmen
 * aplikasinya, bukan dari kata kunci di seluruh userGoal. Tes di bawah menegaskan
 * TARGET yang benar-benar di-resolve (bukan sekadar bahwa aksi didispatch).
 */
class PlannerAppIntentPolicyTest {

    private fun openApp(id: String, target: String, description: String = "Buka $target") =
        PlanStep(id, description, ToolRegistry.OPEN_APP, target)

    private fun click(id: String, target: String, description: String = "Ketuk $target", deps: List<String> = emptyList()) =
        PlanStep(id, description, ToolRegistry.CLICK_TEXT, target, dependencies = deps)

    /** Helper: resolusi target langkah openApp pada indeks [index] dalam [steps]. */
    private fun resolve(goal: String, steps: List<PlanStep>, index: Int): String =
        PlannerAppIntentPolicy.resolveTarget(goal, steps[index], steps, index)

    @Test
    fun genericMusicGoalDoesNotFollowAnUnrequestedVideoApp() {
        val steps = listOf(
            openApp("open", "NewPipe", "Buka aplikasi pemutar video"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open"))
        )
        assertEquals("music", resolve("Putar lagu 'bunga' di app musik", steps, 0))
    }

    @Test
    fun explicitlyNamedMusicoletRemainsTheRequestedApp() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open"))
        )
        assertEquals("Musicolet", resolve("Putar lagu 'bunga' di aplikasi Musicolet", steps, 0))
    }

    @Test
    fun explicitlyRequestedNewPipeIsNotRewritten() {
        val steps = listOf(openApp("open", "NewPipe", "Buka NewPipe"))
        assertEquals("NewPipe", resolve("Buka NewPipe", steps, 0))
    }

    @Test
    fun nonOpenAppActionsAreUnaffected() {
        val steps = listOf(click("c", "NewPipe", "Ketuk NewPipe"))
        assertEquals("NewPipe", resolve("Putar lagu 'bunga' di app musik", steps, 0))
    }

    // ================================================================
    // D-2: target dari peran subgoal langkah, bukan kata kunci userGoal.
    // ================================================================

    @Test
    fun musicPlusIndependentSettingsKeepsSettingsTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("set", "Pengaturan", "Buka Pengaturan"),
            click("wifi", "Wi-Fi", "Aktifkan Wi-Fi", deps = listOf("set"))
        )
        assertEquals("Pengaturan", resolve("Putar lagu Bunga dan buka Pengaturan", steps, 2))
    }

    @Test
    fun compoundMusicThenMessageKeepsWhatsAppTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("wa", "WhatsApp", "Buka WhatsApp"),
            click("send", "Kirim", "Kirim pesan ke Ali", deps = listOf("wa"))
        )
        assertEquals("WhatsApp", resolve("Putar lagu Bunga lalu kirim pesan ke Ali", steps, 2))
    }

    @Test
    fun compoundMusicThenCameraKeepsCameraTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("cam", "Kamera", "Buka Kamera"),
            click("shutter", "Shutter", "Ambil foto", deps = listOf("cam"))
        )
        assertEquals("Kamera", resolve("Putar lagu Bunga lalu ambil foto", steps, 2))
    }

    @Test
    fun musicPlusPhoneKeepsPhoneTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("tel", "Telepon", "Buka aplikasi Telepon"),
            click("dial", "Ali", "Telepon Ali", deps = listOf("tel"))
        )
        assertEquals("Telepon", resolve("Putar lagu Bunga lalu hubungi Ali", steps, 2))
    }

    @Test
    fun musicPlusCalendarKeepsCalendarTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("cal", "Kalender", "Buka Kalender"),
            click("event", "Rapat", "Buat jadwal rapat", deps = listOf("cal"))
        )
        assertEquals("Kalender", resolve("Putar lagu Bunga lalu buka agenda", steps, 2))
    }

    @Test
    fun musicPlusMapsKeepsMapsTarget() {
        val steps = listOf(
            openApp("open", "Musicolet", "Buka Musicolet"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            openApp("maps", "Peta", "Buka aplikasi Peta"),
            click("route", "Kantor", "Lihat rute ke kantor", deps = listOf("maps"))
        )
        assertEquals("Peta", resolve("Putar lagu Bunga lalu lihat rute ke kantor", steps, 2))
    }

    @Test
    fun explicitlyRequestedSpotifyIsPreservedForMusicGoal() {
        val steps = listOf(
            openApp("open", "Spotify", "Buka Spotify"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open"))
        )
        assertEquals("Spotify", resolve("Putar lagu Bunga di Spotify", steps, 0))
    }

    @Test
    fun unknownNonPlayerAppInPlaybackSegmentStillRedirectsToMusicResolver() {
        val steps = listOf(
            openApp("open", "NewPipe", "Buka aplikasi pemutar video"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open"))
        )
        assertEquals("music", resolve("Putar lagu Bunga", steps, 0))
    }

    @Test
    fun pureMusicRequestStillRedirectsHallucinatedMessagingApp() {
        val steps = listOf(
            openApp("open", "WhatsApp", "Buka WhatsApp"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open"))
        )
        assertEquals("music", resolve("Putar lagu Bunga", steps, 0))
    }

    @Test
    fun independentUnrelatedAppWithNoPlaybackSegmentIsNotRewrittenByMusicKeywords() {
        val steps = listOf(
            openApp("notes", "Notes", "Buka Notes"),
            click("type", "catatan", "Ketik catatan", deps = listOf("notes"))
        )
        assertEquals("Notes", resolve("Putar lagu Bunga lalu buka Notes", steps, 0))
    }

    @Test
    fun ambiguousSegmentOwnershipPreservesTargetAndDoesNotHijack() {
        val steps = listOf(
            openApp("open", "NewPipe", "Buka NewPipe"),
            click("play", "Bunga", "Putar lagu Bunga", deps = listOf("open")),
            click("send", "Kirim", "Kirim pesan ke Ali", deps = listOf("open"))
        )
        assertEquals("NewPipe", resolve("Putar lagu Bunga lalu kirim pesan ke Ali", steps, 0))
    }
}
