package com.example.asu.chat

import kotlinx.coroutines.runBlocking
import org.junit.Test

class PowerRecoveryTest {
    @Test fun conditionCanOnlyNarrowContinuation() = runBlocking {
        val focus = FocusSession { 100L }
        val start = "Cek baterai dulu. Kalau masih cukup "
        val task = "lanjutkan pekerjaan kemarin yang belum selesai."
        val plan = requireNotNull(focus.parse(start + task, null))
        check(plan.recoverYesterday && plan.continueReads)
        val gate = requireNotNull(plan.powerRecovery)
        for (level in listOf(null,-1,0,20,101)) {
            check("ditahan" in gate.run(level) { error("unexpected continuation") })
        }
        var resumed = 0
        check("21%" in gate.run(21) { resumed++; "result" })
        check(resumed == 1)
        val custom = requireNotNull(focus.parse("Lihat daya, bila di atas 47%, teruskan tugas kemarin",null)?.powerRecovery)
        check(!custom.permits(47) && custom.permits(48))
        for (line in listOf(start+"hapus tugas kemarin", start+task+" Ulang pembayaran",
            "Jangan "+start+task, "Cek daya jika di atas 101% "+task, "Contoh "+start+task))
            check(focus.parse(line,null)?.continueReads != true)
    }
}
