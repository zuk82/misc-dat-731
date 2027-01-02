package com.example.asu.chat

import com.example.asu.planner.*
import com.example.asu.termux.TermuxJobEntity
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class JournalRecoveryTest {
    @Test fun receiptOverridesStaleReadyWithoutClaimingGoal() = runBlocking {
        val prior = PlanStep("old","prepared","runTermux","test -e ~/asu-a.txt",
            status=PlannerStatus.SUCCEEDED,dispatchStarted=true)
        val next = PlanStep("next","observe","runTermux","test -e ~/asu-b.txt",dependencies=listOf("old"),dispatchStarted=false)
        val row = PlannerEntity("owner","check",PlannerStatus.READY,PlannerEntity.serializeSteps(listOf(prior,next)),
            1,createdAt=10,updatedAt=10)
        val job = TermuxJobEntity("job","tag",next.target,"RESULT_UNKNOWN",taskId=row.taskId,stepId=next.stepId)
        suspend fun checkJob(receipt: TermuxJobEntity?) = YesterdayWork.priorReceipt(row) { id, step ->
            check(id == row.taskId && step == next.stepId)
            receipt
        }
        check(checkJob(null)==null)
        check("belum pasti" in checkJob(job)!!)
        check("berbeda" in checkJob(job.copy(command="changed"))!!)
        check("berbeda" in checkJob(job.copy(createdAt=1))!!)
        check("kode nol" in checkJob(job.copy(status="SUCCEEDED",exitCode=0))!!)
        check("gagal" in checkJob(job.copy(status="FAILED",exitCode=1))!!)
    }

    @Test fun verificationRequiresOneSupportedOperation() {
        val write = "Di Termux buat ~/asu-test.txt berisi Awan lalu baca kembali"
        val copy = "Salin ~/asu-test.txt ke ~/asu-b.txt lalu cocokkan SHA256 via Termux"
        check(FileGoal.withVerification(write)?.kind == FileGoal.Kind.CREATE)
        check(FileGoal.withVerification(copy)?.kind == FileGoal.Kind.COPY)
        check(FileGoal.withVerification(copy.replace("asu-b","b"))?.kind == FileGoal.Kind.HOLD)
        check(FileGoal.withVerification(write + " lalu unggah") == null)
        check(FileGoal.withVerification(write.replace("baca kembali","bandingkan hash")) == null)
        check(FileGoal.withVerification(write.replace("Di Termux ","")) == null)
    }
}
