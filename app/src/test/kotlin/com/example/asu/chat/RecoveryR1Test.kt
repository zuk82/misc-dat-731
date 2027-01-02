package com.example.asu.chat

import android.app.Application
import com.example.asu.ExecutionControl
import com.example.asu.prefs.UserPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.runBlocking

/** Independent component probes. No launch, delivery or external write is credited. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecoveryR1Test {
    @Test fun checkpoints() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val owner = requireNotNull(UserPrefs(ctx).currentChatHistoryScope())
        val scores = mutableListOf<Boolean>()
        val conversation = LocalInquiry { 100L }
        fun turn(line: String) = conversation.answer(line,owner,true).orEmpty()
        turn("Buat draf pesan untuk Intan soal latihan tanpa mengirim")
        turn("cek baterai")
        scores += ("konser" in turn("ubah latihan menjadi konser"))
        scores += ("Intan" in turn("ganti konser menjadi lomba"))
        val source = "Buka https://isi.invalid/A via id.utama"
        val tail = " lalu buka https://isi.invalid/B via id.lain"
        val plan = LinkSequence.resolve("$source bila tidak terpasang gunakan id.cadangan$tail") { it.pkg=="id.cadangan" }
        scores += (plan?.map { it.pkg } == listOf("id.cadangan","id.lain") && plan.first().target=="https://isi.invalid/A")
        scores += (LaunchPlan.alternatives("$source kalau gagal ditemukan pakai id.cadangan")?.last()?.pkg=="id.cadangan")
        val ticket = ExecutionControl.ticket(ctx)
        check(LaunchHistory.reserve(ctx,ticket,"one"))
        check(LaunchHistory.reserve(ctx,ticket,"two"))
        check(LaunchHistory.finish(ctx,"two","blocked"))
        scores += ("belum pasti" in LaunchHistory.read(ctx,false))
        scores += (!LaunchHistory.finish(ctx,"one","verified"))
        val reminder = ReadyReminder { 10L }
        reminder.handle(ctx,"Beri tahu saya saat jaringan tersedia")
        reminder.handle(ctx,"Ingatkan aku saat daya tersambung")
        val power = reminder.check(ctx) { if (it == ReadyReminder.Signal.NETWORK) error("offline") else true }
        scores += (power?.contains("daya")==true && reminder.check(ctx) { true }?.contains("Internet")==true)
        val brief = BriefPlan(linkedSetOf(BriefPlan.Topic.WORK, BriefPlan.Topic.BATTERY),null)
        val report = brief.compose(500) { if (it==BriefPlan.Topic.WORK) kotlinx.coroutines.awaitCancellation() else "level" }
        scores += ("level" in report && "batas waktu" in report)
        scores += (TimeBudget.parse("dari 22:35 hingga 00:10, sisakan dua puluh menit")?.minutes==75)
        println("RREC|" + scores.joinToString(","))
        check(scores.size==9)
    }
}
