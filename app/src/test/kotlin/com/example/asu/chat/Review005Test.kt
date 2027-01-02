package com.example.asu.chat

import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.activity.ComponentActivity
import com.example.asu.monitor.AsuMode
import com.example.asu.monitor.ModeStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Review005Test {
    @Test fun offlineReviewAndRecentChoice() {
        val lifecycle = Robolectric.buildActivity(ComponentActivity::class.java).create()
        val activity = lifecycle.get()
        val messages = mutableListOf<String>()
        val controller = WhatsAppDraftController(activity) { messages += it }
        lifecycle.start().resume()
        try {
            check(ModeStore(activity).set(AsuMode.ON))
            val pkg = "com.whatsapp"
            val command = "Siapkan pesan WhatsApp untuk +12025550101, isinya sudah & 😀"
            val host = shadowOf(activity)
            fun handle(text:String) = assertTrue(kotlinx.coroutines.runBlocking { controller.handle(text,activity,activity) })
            fun button(which:Int) = ShadowAlertDialog.getLatestAlertDialog().getButton(which).performClick()
            handle(command)
            assertTrue(messages.last().contains("tidak tersedia"))
            assertNull(host.nextStartedActivity)
            shadowOf(activity.packageManager).addResolveInfoForIntent(
                Intent(Intent.ACTION_VIEW,Uri.parse("https://wa.me/12345678")).setPackage(pkg),
                ResolveInfo().apply { activityInfo=ActivityInfo().apply { packageName=pkg; name="Fake" } })
            handle(command)
            button(AlertDialog.BUTTON_NEGATIVE)
            android.os.Looper.getMainLooper().let { shadowOf(it).idle() }
            assertNull(host.nextStartedActivity)
            handle(command)
            button(AlertDialog.BUTTON_POSITIVE)
            val first = requireNotNull(host.nextStartedActivity)
            assertEquals(Intent.ACTION_VIEW, first.action)
            assertEquals(pkg, first.getPackage())
            assertEquals("sudah & 😀", first.data!!.getQueryParameter("text"))
            handle("Jangan kirim dulu, tunjukkan drafnya")
            assertNull(host.nextStartedActivity)
            button(AlertDialog.BUTTON_POSITIVE)
            handle("Siapkan pesan ke kontak yang tadi saya pilih, isinya baru")
            button(AlertDialog.BUTTON_POSITIVE)
            val second = requireNotNull(host.nextStartedActivity)
            assertEquals(Intent.ACTION_VIEW, second.action)
            assertEquals(first.data!!.path,second.data!!.path)
            assertEquals("baru", second.data!!.getQueryParameter("text"))
            assertNull(host.nextStartedActivity)
            assertTrue(messages.none { it.contains("12025550101") || it.contains("sudah &") })
            handle("Batalkan pengiriman, lanjutkan draf dan ringkas sisanya")
            button(AlertDialog.BUTTON_POSITIVE)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            assertTrue(messages.last().contains("Draf diperbarui sementara"))
            assertNull(host.nextStartedActivity)
            check(com.example.asu.prefs.UserPrefs(activity).rotateChatHistorySession())
            handle("Jangan kirim dulu, tunjukkan drafnya")
            assertTrue(messages.last().contains("Belum ada draf"))
            assertNull(host.nextStartedActivity)
            println("WO005 offlineViews=2 missing=0 cancelled=0 preview=0 send=0")
        } finally {
            controller.clear()
            lifecycle.pause().stop().destroy()
        }
    }
}
