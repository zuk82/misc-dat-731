package com.example.asu.chat

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.example.asu.policy.AttestationLedger
import com.example.asu.prefs.ChatHistoryScope
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecoveryBoundaryTest {
    @Test fun timeChoiceCannotCrossAnInterveningTurnSessionOrTimeout() {
        var clock = 5L
        val focus = FocusSession { clock }
        val context = ChatHistoryScope("user","one",2L)
        val request = "Prioritaskan agenda dari 23:30 sampai 00:10 atau 00:30"
        fun arm() { check(focus.beginTurn(request,context) == null) }
        arm()
        check(focus.choice("yang pertama",context)?.minutes == 40)
        check(focus.beginTurn("ambil kedua",context)?.minutes == 60)
        check(focus.choice("kedua",context) == null)
        arm()
        check(focus.beginTurn("kedua",context.copy(sessionId="new")) == null)
        arm()
        focus.beginTurn("lain",context)
        check(focus.choice("pertama",context) == null)
        arm()
        clock += 300001
        check(focus.choice("pertama",context) == null)
        for (bad in listOf("1 jam, sisakan 60 menit","30 menit, sisakan 5 menit atau 3 menit",
            "30 menit, sisakan 5 menit dan kirim","1 jam potong 1 menit potong 2 menit"))
            check(TimeBudget.parse(bad) == null)
    }

    @Test fun interruptedIsReadOnlyAndFileSuggestionIsNotAGrant() {
        for (bad in listOf("cek baterai lalu kirim pesan","buka aplikasi","lihat tugas teman","cek baterai milik orang lain"))
            check(RecoveryTurn.parse("Proses tadi terputus, $bad") == null)
        val request = requireNotNull(RecoveryTurn.parse("Aplikasi tadi gagal, lihat hasil Termux terakhir serta baterai"))
        check(request.interrupted && !request.cancelSend && !request.nextLink && !request.reviewLinks)
        check(request.inspect?.topics == setOf(BriefPlan.Topic.WORK, BriefPlan.Topic.SHELL, BriefPlan.Topic.BATTERY))
        val natural = "Tolong buat file ~/asu-test.txt berisi Awan"
        check(FileGoal.parse(natural) == null)
        check(FileGoal.suggestion(natural)?.kind == FileGoal.Kind.CREATE)
        for (bad in listOf("jangan $natural","$natural dan kirim", "setujui berkas 123456789012",
            "hapus ~/asu-test.txt", "buat ~/asu-../bad.txt berisi Isi"))
            check(FileGoal.suggestion(bad) == null)
    }

    @Test fun staleInstalledExperienceIsNotReusable() {
        val ctx = RuntimeEnvironment.getApplication()
        val name = "fixture.recovery.app"
        shadowOf(ctx.packageManager).installPackage(PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply { packageName = name; enabled = true }
            firstInstallTime = 912L
            versionName = "v2"
        })
        AttestationLedger(ctx).use { ledger ->
            check(ledger.liveProvider(ctx,name,912L,"v2",false))
            check(!ledger.liveProvider(ctx,name,912L,"v1",false))
            check(!ledger.liveProvider(ctx,name,111L,"v2",false))
            check(!ledger.liveProvider(ctx,name,null,"v2",false))
            check(!ledger.liveProvider(ctx,"fixture.absent",912L,"v2",false))
        }
    }
}
