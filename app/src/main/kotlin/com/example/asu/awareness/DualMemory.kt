package com.example.asu.awareness

import java.io.IOException

enum class Bank { USER, EXPERIENCE }

// Closed vocabulary keeps credentials, tool output and instructions out of durable storage.
enum class Slot(val bank: Bank, val choices: Set<String>, val terms: Set<String>) {
    LANGUAGE(Bank.USER, setOf("id", "en"), setOf("bahasa", "language")),
    STYLE(Bank.USER, setOf("ringkas", "rinci"), setOf("jawaban", "respons", "style")),
    OFFLINE_RESULT(Bank.EXPERIENCE, setOf("success", "failure"), setOf("offline", "luring")),
    ONLINE_RESULT(Bank.EXPERIENCE, setOf("success", "failure"), setOf("online", "daring"))
}

data class Entry(val slot: Slot, val value: String, val at: Long, val expires: Long) {
    init {
        require(value in slot.choices && at >= 0 && expires > at)
    }
    val provenance get() = if (slot.bank == Bank.USER) "USER_CONFIRMED" else "VERIFIED_OUTCOME"
    val confidence get() = if (slot.bank == Bank.USER) 1.0 else 0.9
}

fun interface MemoryReader {
    @Throws(IOException::class)
    fun search(query: String, limit: Int): List<Entry>
}
