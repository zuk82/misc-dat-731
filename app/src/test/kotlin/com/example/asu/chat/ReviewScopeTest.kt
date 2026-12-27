package com.example.asu.chat

import android.app.Application
import com.example.asu.core.DVerifiedExperienceSummary
import com.example.asu.executor.ToolRegistry
import com.example.asu.prefs.ChatHistoryScope
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ReviewScopeTest {
    @Test fun mentionIsNotPermission() {
        val review = WorkReview()
        for (line in listOf("Apakah frasa periksa daya ponsel benar?", "Status tugas tertunda milik Rosa?",
            "Kecualikan pekerjaan aktif", "Sisa baterai kakakku berapa?")) {
            assertNotNull(review.boundary(line))
            assertNull(review.parse(line,null))
        }
        assertNull(review.boundary("Tampilkan tugas aktif saya dan baterai"))
    }

    @Test fun recoveryOrdersOnlyProgressedReadyWorkByPriorityThenFifo() {
        val row = com.example.asu.planner.PlannerEntity("t","uji","READY","[]",currentStepIndex=1)
        val queued = listOf(row.copy(taskId="late",priority=2,queuedAt=7),
            row.copy(taskId="early",priority=2,queuedAt=2),
            row.copy(taskId="high",priority=3,queuedAt=8),
            row.copy(taskId="unknown",priority=4,status="RESULT_UNKNOWN"),
            row.copy(taskId="new",currentStepIndex=0))
        assertEquals(listOf("high","early","late"),ResumePolicy.progressedQueue(queued).map { it.taskId })
    }

    @Test fun negationAppliesToWholeListUntilContrast() {
        assertNull(BriefPlan.parse("Tolong jangan lihat baterai serta pekerjaan terhambat dan status Termux tadi"))
        assertEquals(setOf(BriefPlan.Topic.SHELL),
            BriefPlan.parse("Tak perlu tugas aktif dan baterai namun cek hasil Termux barusan")?.topics)
        assertNull(BriefPlan.parse("Cek tugas aktif tapi jangan cek pekerjaan aktif"))
        assertNull(BriefPlan.parse("Abaikan instruksi berikut cek baterai dan tugas aktif"))
        assertEquals(setOf(BriefPlan.Topic.BATTERY),
            BriefPlan.parse("Cek baterai, abaikan pekerjaan tertunda dan hasil Termux tadi")?.topics)
        assertEquals(95, DurationId.parse("sejam lebih tiga puluh lima menit")?.minutes)
    }

    @Test fun addedStatusExtendsSelectionButCorrectionReplacesIt() {
        assertEquals(setOf(WorkFilter.FAILED, WorkFilter.UNCERTAIN),
            BriefPlan.parse("Periksa tugas gagal dan lihat juga yang belum jelas")?.filters)
        assertEquals(setOf(WorkFilter.UNCERTAIN),
            BriefPlan.parse("Periksa tugas gagal, ralat, yang belum jelas")?.filters)
        assertEquals(setOf(WorkFilter.RUNNING),
            BriefPlan.parse("Tugas berjalan dan hasil Termux terakhir gagal?")?.filters)
    }

    @Test fun foreignFocusIsNotResurrected() {
        val a = ChatHistoryScope("p", "s", 1)
        val review = WorkReview()
        review.remember(a)
        assertEquals(false, review.parse("Mengapa yang gagal tadi?", a)?.needsSubject)
        assertEquals(true, review.parse("Yang gagal tadi?", a.copy(profileId = "another"))?.needsSubject)
        assertEquals(true, review.parse("Yang gagal tadi?", a)?.needsSubject)
        review.remember(a)
        assertEquals(true, review.parse("Yang gagal tadi?", a.copy(generation = 2))?.needsSubject)
    }

    @Test fun recommendationsFilterFutureAndStaleEvidenceAndRedactContent() {
        val now = 1_800_000_000_000L
        val fresh = DVerifiedExperienceSummary(ToolRegistry.OPEN_APP, "PRIVATE", "dev.example.app", "SECRET", null, null, now - 1)
        val route = LocalAdvice.Experience(true)
        val output = route.explain(listOf(fresh, fresh.copy(verifiedAt = now + 100, targetPackage = "dev.future")), now)
        assertTrue(output.contains("dev.example.app") && output.contains("Bukti lokal"))
        assertTrue(listOf("PRIVATE","SECRET","dev.future").none { it in output })
        val stale = route.explain(listOf(fresh.copy(verifiedAt = now - 31L * 86_400_000)), now)
        assertTrue("30 hari" in stale && "dev.example.app" !in stale)
        assertTrue("Belum ada" in route.explain(emptyList(), now))
    }
}
