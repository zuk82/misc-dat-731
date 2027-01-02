package com.example.asu.llm

import com.example.asu.llm.GoalFrame.Op
import com.example.asu.llm.GoalFrame.Task

/** Unresolved clauses are constraints by default. Only a bounded, separate
 * object or a fully understood modifier can leave a sibling effect enabled. */
internal data class MethodScope(
    val choice: Choice, val target: String, val persistent: Boolean, val origin: Int
) {
    enum class Choice { REQUIRED, ALTERNATIVE, FORBIDDEN, UNRESOLVED, PRIVACY }

    fun blocks(task: Task): Boolean {
        if (task.op == Op.OTHER) return false
        if (choice == Choice.PRIVACY) return task.op !in setOf(Op.POWER,Op.WORK,Op.SHELL_STATUS,Op.MEDIA_LEVEL,Op.STORAGE,Op.CALC,Op.NOTE,Op.READ)
        if (choice == Choice.ALTERNATIVE && task.op == Op.START && !persistent) return false
        if (choice == Choice.REQUIRED && target == "timer chat" && task.op == Op.START && !persistent) return false
        // Pure computation can proceed alongside a restriction specifically on
        // a timer. An unscoped tool requirement also applies to computation.
        if (task.op == Op.CALC && timerOnly.containsMatchIn(target)) return false
        return true
    }

    companion object {
        private val timerOnly = Regex("""\b(?:timer|jam|clock|alarm)\b""")
        private val externalTask = Regex("""(?:cetak|hubungi|pesan(?:kan)?|pindai|terbitkan|unduh|rapikan|cari|periksa) [\p{L}\p{N}]+(?: [\p{L}\p{N}]+){0,3}""")
        private val unsafe = Regex("""\b(?:jangan|kecuali|tanpa|hanya|dengan|lewat|pakai|via|gunakan|kalo|jika|kalau|bila|tunda|batalkan|setelah|sebelum|sampai|agar|tidak|bukan|aplikasi|alat|volume|suara|senter|pengingat|penyimpanan|baterai|waktu|media|itu|tadi|hasilnya)\b""")
        private val method = Regex("""(?:wajib |harus |hanya )?(?:pakai|gunakan|lewat|via|melalui|dengan) (?:aplikasi )?(.+)""")
        private val durable = Regex("""\b(?:persisten|permanen|simpan|latar|notifikasi|bunyi|ditutup|reboot|restart|tetap aktif)\b""")
        private val permitted = Regex("""(?:boleh |bisa )?(?:pakai |gunakan )?(?:timer chat|timer internal) (?:juga boleh|juga bisa|boleh|sebagai alternatif)""")

        fun resolve(index: Int, task: Task): MethodScope? {
            if (task.op != Op.OTHER) return null
            val text = task.value.lowercase()
            val unguarded = !task.exception && task.condition.isBlank() && !task.denied
            if (unguarded && externalTask.matches(text) && !unsafe.containsMatchIn(text) &&
                !timerOnly.containsMatchIn(text) && !durable.containsMatchIn(text)) return null
            // A fully local instruction limits export, and cannot grant device access.
            if (task.condition.isEmpty() && !task.exception && PayloadScope.of(
                    if (task.denied) "jangan $text" else text).local &&
                !timerOnly.containsMatchIn(text) && !Regex("""\b(?:volume|senter|alarm|pengingat|penyimpanan|baterai|catat|hitung|aplikasi)\b""").containsMatchIn(text))
                return MethodScope(Choice.PRIVACY,text,false,index+1)
            val target = method.matchEntire(text)?.groupValues?.get(1)
            val choice = when {
                task.denied -> Choice.FORBIDDEN
                !unguarded -> Choice.UNRESOLVED
                permitted.matches(text) -> Choice.ALTERNATIVE
                target != null -> Choice.REQUIRED
                else -> Choice.UNRESOLVED
            }
            return MethodScope(choice,target ?: text,durable.containsMatchIn(text),index+1)
        }
    }
}
