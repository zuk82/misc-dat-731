package com.example.asu.chat

import org.junit.Assert.*
import org.junit.Test

class LocalAdviceTest {
    @Test fun readOnlyBoundary() {
        assertEquals(LocalAdvice.Battery(null, false), LocalAdvice.parse("Berapa sisa baterai saya sekarang?"))
        assertEquals(LocalAdvice.Experience(true), LocalAdvice.parse("Aplikasi apa yang berhasil dibuka terakhir?"))
        assertTrue(LocalAdvice.parse("Baterai, jawab rinci dan ringkas") is LocalAdvice.Clarify)
        for (request in listOf("Jangan cek baterai", "Buka aplikasi terakhir", "Cek baterai lalu kirim hasilnya",
            "Rapikan pesan ini: cek baterai", "Apa langkah yang berhasil lalu hapus")) {
            assertNull(request, LocalAdvice.parse(request))
        }
    }
}
