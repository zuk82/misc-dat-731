package com.example.asu.chat

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FileContinuationTest {
    private val main = "~/asu-Naskah.txt"
    private val other = "~/asu-naskah.txt"
    private val hash = FileGoal.digest("Pagi")
    private val changed = FileGoal.digest("Sore")
    private val comparison = "Bandingkan hasil pekerjaan terakhir dengan cadangan dan jelaskan mana yang sesuai."
    private val conditional = "Periksa pekerjaan tadi. Kalau berkasnya sudah benar, lanjutkan pemeriksaan berikutnya tanpa menulis ulang."
    private val calls = mutableListOf<String>()

    private fun row(path: String, source: String = "", done: Boolean = false): JSONObject =
        JSONObject().put("kind", if (source.isBlank()) "CREATE" else "COPY").put("path", path)
            .put("source", source).put("provider", "p").put("time", System.currentTimeMillis())
            .put("expected", hash).put("status", if (done) "D terverifikasi · SHA-256 dua kali" else "belum terverifikasi")

    private fun inspect(input: String, vararg rows: JSONObject, live: () -> Boolean = { true },
                        value: (String) -> String? = { hash }): String = runBlocking {
        calls.clear()
        val request = requireNotNull(FileGoal.parse(input))
        assertEquals(FileGoal.Kind.RECHECK, request.kind)
        requireNotNull(request.continuation).inspect(rows.toList(), "p", { path, step ->
            calls.add(path)
            assertEquals("resume-" + calls.size, step)
            value(path)
        }, live)
    }

    @Test fun backupAgainstIntendedContentEvenWhenBothCopiesAgreeOnWrongVersion() {
        val latest = row(other, main)
        val report = inspect(comparison, latest) { changed }
        assertTrue("$main · berbeda" in report && "$other · berbeda" in report)
        assertFalse(hash in report || changed in report)
        assertEquals(listOf(other, main, other, main), calls)
        val diverged = inspect(comparison, latest) { if (it == other) hash else FileGoal.ABSENT }
        assertTrue("$other · sesuai" in diverged && "$main · tidak ditemukan" in diverged)
    }

    @Test fun ambiguityAndCorrectionsRespectExactPaths() {
        val rows = arrayOf(row(main), row(other, main), row("~/asu-B.txt", main))
        assertTrue("Sebutkan" in inspect(comparison, *rows))
        assertTrue(calls.isEmpty())
        inspect("Cocokkan tugas terakhir dengan cadangan ~/asu-B.txt, maksudku $other", *rows)
        assertEquals(listOf(main, other, main, other), calls)
        assertTrue("Sebutkan" in inspect("Cocokkan tugas terakhir dengan cadangan $main", *rows))
        assertTrue(calls.isEmpty())
    }

    @Test fun conditionalStopsOnDriftAndNeverChangesPriorStatus() {
        val copy = row(main, "~/asu-Source.txt")
        val before = copy.toString()
        val result = inspect(conditional, copy, row(other)) { if (calls.size == 4) changed else hash }
        assertTrue("belum pasti" in result)
        assertFalse(other in calls)
        assertEquals(before, copy.toString())
        val ok = inspect(conditional, copy, row(other))
        assertTrue("$other · kondisi sesuai" in ok && "Asal perubahan tidak disimpulkan" in ok)
        assertEquals(6, calls.size)
        assertEquals(before, copy.toString())
    }

    @Test fun wrongProviderAndSessionChangeStopBeforeAnotherRead() {
        assertTrue("belum pasti" in inspect(conditional, row(main).put("provider", "old"), row(other)))
        assertTrue(calls.isEmpty())
        assertTrue("belum pasti" in inspect(comparison, row(main, other), live = { calls.isEmpty() }))
        assertEquals(listOf(main), calls)
    }

    @Test fun pendingUsesCalendarDayAndSkipsSupersededOrCompletedTargets() {
        val previous = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
        val report = inspect("Lanjutkan pekerjaan kemarin, tetapi jangan ulangi langkah yang sudah berhasil.",
            row(main, done = true), row(main).put("time", previous), row("~/asu-today.txt"),
            row(other).put("time", previous), row("~/asu-C.txt", done = true).put("time", previous))
        assertEquals(listOf(other, other), calls)
        assertTrue("$other · kondisi sesuai" in report)
    }

    @Test fun partialFailureDoesNotBlockIndependentWorkAndReadsRemainBounded() {
        val response = inspect("Coba teruskan pekerjaan berkas yang tertunda",
            row(main), row(other), row("~/asu-3.txt"), row("~/asu-4.txt")) { if (it == main) null else hash }
        assertTrue("belum pasti" in response && "$other · kondisi sesuai" in response && "Masih ada 1" in response)
        assertEquals(5, calls.size)
        assertFalse("~/asu-4.txt" in calls)
    }

    @Test fun ch15Backup() {
        val request = ch15[14].second
        val result = inspect(request, row(main), row(other,main))
        assertEquals(listOf(main, main, main, other, main, other), calls)
        assertTrue("$main · sesuai" in result && "$other · sesuai" in result)
        inspect(request, row(main), row(other,main)) { changed }
        assertEquals(listOf(main, main), calls)
    }

    @Test fun malformedOrMixedCommandsNeverTriggerObservation() {
        for (suffix in listOf("lalu kirim", "jika benar hapus cadangan", "jangan cek berkas",
            "bila cocok bandingkan dengan cadangan ~/../asu-private.txt",
            "jika cocok bandingkan dengan cadangan ~/ASU-naskah.TXT", "jika benar salin ke $other")) {
            assertTrue("Ditahan" in inspect("Periksa tugas berkas tadi, $suffix", row(main)))
            assertTrue(calls.isEmpty())
        }
        for (text in listOf("Jangan periksa tugas berkas tadi", "Cek tugas tertunda",
            "Kutipkan periksa pekerjaan berkas kemarin", "Periksa hasil pekerjaan Termux terakhir dan jelaskan apa yang benar-benar berhasil.")) {
            assertNull(FileContinuation.parse(text))
        }
        assertNotNull(FileGoal.parse("Periksa hasil pekerjaan Termux tadi, jika cocok periksa berkas $main di Termux")?.next)
    }
}
