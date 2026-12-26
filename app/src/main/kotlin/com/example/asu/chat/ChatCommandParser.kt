package com.example.asu.chat

import java.util.Locale

internal object ChatCommandParser {
    fun isApproveCmd(trimmed: String): Boolean = trimmed.matches(Regex("""^(setuju|setujui|approve|ya setuju)(\s+[a-zA-Z0-9_\-]+)?$""", RegexOption.IGNORE_CASE))
    fun isRejectCmd(trimmed: String): Boolean = trimmed.matches(Regex("""^(tolak|batal|reject)(\s+[a-zA-Z0-9_\-]+)?$""", RegexOption.IGNORE_CASE))
    fun isTermuxStatusCmd(lower: String): Boolean = lower == "status termux" || lower == "job termux" || lower == "jobs termux" || lower == "termux jobs"
    fun isPlannerStatusCmd(lower: String): Boolean = lower == "status planner" || lower == "status tugas" || lower == "rencana" || lower == "status rencana"
    fun isRegularMessage(trimmed: String): Boolean {
        val lower = trimmed.lowercase(Locale.ROOT)
        return !isApproveCmd(trimmed) && !isRejectCmd(trimmed) && !isTermuxStatusCmd(lower) && !isPlannerStatusCmd(lower)
    }
}
