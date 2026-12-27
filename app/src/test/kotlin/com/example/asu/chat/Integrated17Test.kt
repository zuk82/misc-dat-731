package com.example.asu.chat

import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.core.DVerifiedExperienceSummary
import com.example.asu.llm.ProviderMeter
import com.example.asu.specialist.DependencyPreview
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Test

class Integrated17Test {
    @Test fun scopesAndCorrections() {
        val owner = ChatHistoryScope("self","chat",1L)
        var clock = 1L
        val inquiry = LocalInquiry { clock }
        val draft = "Tulis draf pesan ke Sari soal jadwal latihan, tanpa mengirim"
        check(inquiry.answer(draft,owner,true)!!.contains("latihan"))
        check(inquiry.answer("ubah latihan menjadi renang",owner,true)!!.contains("jadwal renang"))
        check(inquiry.answer("ubah renang menjadi rapat",owner.copy(sessionId="other"),true) == null)
        inquiry.answer(draft,owner,true)
        clock += 300001L
        check(inquiry.answer("ubah latihan menjadi lari",owner,true) == null)
        check(inquiry.answer("Bank buka 10:00-15:00, jam 12:30 masih buka?",owner,true)!!.contains("masuk"))
        check(inquiry.answer("Kalau pukul 15:00?",owner,true)!!.contains("di luar"))
        check(inquiry.answer("Kalau pukul 13:00?",owner,true) == null)
    }

    @Test fun closedPlans() {
        val parallel = DependencyPreview.plan("Hitung waktu paralel, olah data 11 menit dan cetak 8 menit lalu kumpulkan 6 menit.")
        check(parallel!!.contains("Minimum 17 menit") && "11–17  kumpulkan" in parallel)
        check(DependencyPreview.plan("Punya 24 menit. Rencanakan jemur 5 menit setelah cuci 18 menit, sisakan 4 menit.")!!.contains("Kurang 3"))
        check(DependencyPreview.plan("Susun agenda, A setelah B dan B setelah A.")!!.contains("Konflik"))
        check(DeviceRequest.parse("Buka Contoh hanya jika daya di atas 40%")?.threshold == 40)
        check(DeviceRequest.parse("Buka Uji lalu buka Lain")?.next == "Lain")
        check(DeviceRequest.parse("Buka Uji lalu buka Uji") == null)
        check(DeviceRequest.redirect("Batalkan Uji saja, tetap buka Lain.") == ("Uji" to "Lain"))
        check(DeviceRequest.redirect("Batalkan Uji saja, tetap buka Uji.") == null)
        check("14:25" in FocusSession().timeQuestion("dari 13:00 hingga 14:25 atau 15:10"))
        check(DeviceRequest.parse("Jangan buka Contoh dan cek baterai") == null)
        check(DeviceRequest.parse("Buka X atau Y dan cek baterai") == null)
        check(DeviceRequest.parse("Buka X kalau belum tersedia buka Z")?.names == listOf("X","Z"))
        check(FileGoal.parse("Via Termux buat ~/asu-baru.txt berisi aman")?.kind == FileGoal.Kind.CREATE)
        check(FileGoal.parse("buat ~/asu-baru.txt berisi aman") == null)
    }

    @Test fun olderAdviceStillRequiresLiveEvidence() {
        val latest = DVerifiedExperienceSummary("openApp","a","org.example.new",null,null,null,300L)
        val older = latest.copy(targetPackage="org.example.old",verifiedAt=200L)
        val advice = LocalAdvice.parse("Tinjau aplikasi sebelumnya") as LocalAdvice.Experience
        check("org.example.old" in advice.explain(listOf(latest,older,latest),400L))
        check("org.example.old" !in advice.explain(listOf(latest),400L))
        check("org.example.old" !in advice.explain(listOf(latest,older),40L * 86400000))
    }

    @Test fun readsOverlapAndParentStillCancels() = runBlocking {
        val plan = BriefPlan(linkedSetOf(BriefPlan.Topic.BATTERY,BriefPlan.Topic.WORK),null)
        val both = java.util.concurrent.CountDownLatch(2)
        val text = plan.compose {
            both.countDown()
            check(both.await(2,java.util.concurrent.TimeUnit.SECONDS))
            "ready-${it.name}"
        }
        check("ready-BATTERY" in text && "ready-WORK" in text)
        val started = CompletableDeferred<Unit>()
        val job = async { plan.compose { started.complete(Unit); awaitCancellation() } }
        started.await()
        job.cancelAndJoin()
        check(job.isCancelled)
    }

    @Test fun cancellationAndPartialFailureAreNotSuccess() = runBlocking {
        val meter = ProviderMeter()
        val start = CompletableDeferred<Unit>()
        val task = launch { meter.measure { flow { emit("part"); start.complete(Unit); awaitCancellation() } }.collect() }
        start.await()
        task.cancelAndJoin()
        check(meter.usage.cancelled == 1 && meter.usage.succeeded == 0)
        val failure = runCatching { meter.measure { flow { emit("part"); error("disconnect") } }.collect() }
        check(failure.isFailure && meter.usage.failed == 1 && meter.usage.attempts == 2)
    }
}
