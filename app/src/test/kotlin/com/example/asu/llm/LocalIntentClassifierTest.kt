package com.example.asu.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalIntentClassifierTest {
    @Test
    fun recognizesExplicitLocalQuestionsAndCommands() {
        assertEquals(LocalIntentType.TIME, LocalIntentClassifier.classify("Jam berapa sekarang?")?.type)
        assertEquals(LocalIntentType.DATE, LocalIntentClassifier.classify("hari ini tanggal berapa?")?.type)
        assertEquals(LocalIntentType.BATTERY, LocalIntentClassifier.classify("status baterai")?.type)
        assertEquals(LocalIntentType.BACK, LocalIntentClassifier.classify("KEMBALI")?.type)
    }


    @Test
    fun recognizesExplicitReadOnlyScreenAndNotificationInspection() {
        assertEquals(LocalIntentType.OBSERVE_SCREEN, LocalIntentClassifier.classify("lihat layar sekarang")?.type)
        assertEquals(LocalIntentType.OBSERVE_SCREEN, LocalIntentClassifier.classify("Apa yang terlihat di layar?")?.type)
        assertEquals(LocalIntentType.OBSERVE_NOTIFICATIONS, LocalIntentClassifier.classify("cek notifikasi terbaru")?.type)
        assertEquals("5", LocalIntentClassifier.classify("lihat 5 notifikasi terbaru?")?.argument)
        assertEquals("20", LocalIntentClassifier.classify("baca 20 notifikasi")?.argument)
    }

    @Test
    fun doesNotMisclassifyExplanationsOrOutOfRangeNotificationRequests() {
        assertNull(LocalIntentClassifier.classify("Tolong jelaskan cara cek notifikasi"))
        assertNull(LocalIntentClassifier.classify("Buat analisis tentang cara membaca layar"))
        assertNull(LocalIntentClassifier.classify("cek 0 notifikasi"))
        assertNull(LocalIntentClassifier.classify("lihat 21 notifikasi terbaru"))
        assertNull(LocalIntentClassifier.classify("lihat notifikasi WhatsApp dan email"))
    }

    @Test
    fun recognizesExistingDirectActionCommands() {
        assertEquals("WhatsApp Business", LocalIntentClassifier.classify("buka aplikasi WhatsApp Business")?.argument)
        assertEquals(LocalIntentType.OPEN_APP, LocalIntentClassifier.classify("buka WhatsApp")?.type)
        assertEquals("ls -la", LocalIntentClassifier.classify("jalankan termux ls -la")?.argument)
        assertEquals("pwd", LocalIntentClassifier.classify("termux pwd")?.argument)
    }

    @Test
    fun recognizesExplicitMemoryCommands() {
        val fact = LocalIntentClassifier.classify("ingat bahwa kota saya: Surabaya")
        assertEquals(LocalIntentType.SAVE_FACT, fact?.type)
        assertEquals("kota saya: Surabaya", fact?.argument)

        val preference = LocalIntentClassifier.classify("preferensi bahasa: Indonesia")
        assertEquals(LocalIntentType.SAVE_PREFERENCE, preference?.type)
        assertEquals("bahasa: Indonesia", preference?.argument)

        assertEquals(LocalIntentType.LIST_MEMORY, LocalIntentClassifier.classify("daftar memori")?.type)
    }

    @Test
    fun doesNotMisclassifyIncidentalKeywordMentionsAsLocalCommands() {
        assertNull(LocalIntentClassifier.classify("Tolong jelaskan kenapa jam berapa muncul di dokumen ini"))
        assertNull(LocalIntentClassifier.classify("Apa arti status baterai dalam aplikasi tersebut?"))
        assertNull(LocalIntentClassifier.classify("Saya ingin membahas tombol kembali pada desain UI"))
        assertNull(LocalIntentClassifier.classify("Buat analisis tentang aplikasi WhatsApp"))
    }

    @Test
    fun rejectsIncompleteLocalCommands() {
        assertNull(LocalIntentClassifier.classify("buka aplikasi"))
        assertNull(LocalIntentClassifier.classify("buka aplikasi?"))
        assertNull(LocalIntentClassifier.classify("open app"))
        assertNull(LocalIntentClassifier.classify("launch"))
        assertNull(LocalIntentClassifier.classify("jalankan termux"))
        assertNull(LocalIntentClassifier.classify("ingat bahwa"))
        assertNull(LocalIntentClassifier.classify("preferensi"))
        assertNull(LocalIntentClassifier.classify("   "))
    }
}
