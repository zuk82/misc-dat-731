package com.example.asu.chat

import com.example.asu.executor.*
import com.example.asu.planner.*
import java.time.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SixteenTest {
    @Test fun readinessIsOneShotScopedAndExpires() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        requireNotNull(com.example.asu.prefs.UserPrefs(ctx).currentChatHistoryScope())
        var now = 100L
        val reminder = ReadyReminder { now }
        val request = "Ingatkan saya saat internet kembali dalam 20 menit"
        check(reminder.matches(request))
        check("20 menit" in reminder.handle(ctx,request))
        check(reminder.check(ctx) { false } == null)
        check("Internet" in requireNotNull(reminder.check(ctx) { true }))
        check(reminder.check(ctx) { error("duplicate") } == null)
        reminder.handle(ctx,request)
        now += 1200000L
        check(reminder.check(ctx) { error("expired") } == null)
        reminder.handle(ctx,request)
        reminder.handle(ctx,"batalkan pengingat koneksi")
        check(reminder.check(ctx) { error("cancelled") } == null)
    }

    @Test fun allocatedTimeDoesNotMaskForeignOwners() {
        val review = WorkReview()
        check(review.boundary("Punya dua puluh menit, periksa baterai") == null)
        check(review.boundary("Punya 30 menit, periksa baterai punya Dewi") != null)
        check(review.boundary("Cek baterai milik rekan saya") != null)
    }

    @Test fun clocksAndCorrections() {
        val session = FocusSession { 10L }
        val owner = com.example.asu.prefs.ChatHistoryScope("local", "review", 1L)
        session.remember(owner)
        check(session.parse("Ralat, 35 menit. Susun ulang agenda.",owner)?.minutes == 35)
        check(session.parse("Ralat, 35 menit. Atur ulang sisanya lalu ulangi pembayaran.",owner) == null)
        check(session.parse("Ralat, 35 menit. Ulang pengiriman.",owner) == null)
        val zone = ZoneId.of("Europe/Paris")
        val day = LocalDate.of(2026,3,29)
        fun minutes(s:String) = TimeBudget.parse(s,zone,day)?.minutes
        check(minutes("satu setengah jam") == 90)
        check(minutes("0,25 jam") == 15)
        check(minutes("2 jam 5 menit") == 125)
        check(minutes("1 jam, ralat 40 menit") == 40)
        check(minutes("pukul 01:30 hingga 03:30") == 60)
        check(minutes("pukul 02:30 hingga 04:30") == null)
        check(minutes("09:30 hingga 11:00 atau 13:00") == null)
        check(minutes("satu jam dan dua jam") == null)
        check(minutes("1,07 jam") == null)
        check(TimeBudget.parse("dari 02:00 sampai 04:00",zone,LocalDate.of(2026,10,25)) == null)
        val forward = requireNotNull(TimeBudget.parse("pukul 07:10 hingga 07:50 besok",zone,day))
        check(forward.minutes == 40 && forward.label?.startsWith("2026-03-30 ") == true)
        check(minutes("23:25 sampai 00:45 besok") == 80)
        val span = YesterdayWork.period(zone,day.plusDays(1))
        check(span.last+1-span.first == 23*3600000L)
    }

    @Test fun strictCheckpointAdmission() {
        val first = PlanStep("a","kirim","clickText","Kirim",status=PlannerStatus.SUCCEEDED,dispatchStarted=true)
        val read = PlanStep("b","cek","runTermux","test -e ~/asu-data.txt",dependencies=listOf("a"),dispatchStarted=false)
        fun row(last:PlanStep=read) = PlannerEntity("one","goal",PlannerStatus.READY,
            PlannerEntity.serializeSteps(listOf(first,last)),1,createdAt=10,updatedAt=10)
        check(YesterdayWork.eligible(row(),20))
        check(!YesterdayWork.eligible(row(),86400011))
        for (bad in listOf(read.copy(dispatchStarted=null),read.copy(dispatchStarted=true),
            read.copy(target="test -e ~/asu-data.txt; whoami"),read.copy(action="clickText"),
            read.copy(dependencies=listOf("b")),read.copy(status=PlannerStatus.RESULT_UNKNOWN))) {
            check(!YesterdayWork.eligible(row(bad),20))
        }
    }

    @Test fun stableEvidenceControlsConditionalRead() = runBlocking {
        suspend fun verify(values:String, expected:String) {
            val order = mutableListOf<String>()
            val answer = ShellInspection.conditional("~/a","~/b","~/c") { cmd,_ ->
                val file = cmd.substringAfter("~/")
                order.add(file)
                val digest = values[order.lastIndex].toString().repeat(64)
                ActionResult(ActionStatus.SUCCEEDED,"",exitCode=0,stdout="$digest  ${ReadPathPolicy.TERMUX_HOME}/$file\n")
            }
            check(expected in answer && order.size == values.length)
            if (values.length == 4) check("c" !in order)
        }
        verify("abab","tidak dibaca")
        verify("aaaaaaaa","ketiga berkas cocok")
        verify("aaaababa","ketiga berbeda")
        verify("aaaaab","berubah")
    }

    @Test fun fallbackPreservesTheSameUrlAndRequiresNamedPackages() {
        val start = "Buka https://example.invalid/A via dev.one"
        val candidates = requireNotNull(LaunchPlan.alternatives("$start jika tidak ada pakai dev.two atau dev.three"))
        check(candidates.map { it.pkg } == listOf("dev.one","dev.two","dev.three"))
        check(candidates.all { it.target=="https://example.invalid/A" && it.details=="preferredApp="+it.pkg })
        check(LaunchPlan.alternatives("$start jika tidak ada pakai dev.two dan kirim") == null)
    }
}
