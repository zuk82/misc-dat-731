package com.example.asu.chat

import android.os.SystemClock
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.asu.ExecutionControl
import com.example.asu.llm.LocalGoal
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op

/** One in-chat countdown. No alarm, notification or background polling. */
internal class Countdown(private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    private data class Clock(val owner: ExecutionControl.Ticket, val start: Long, val end: Long, val minutes: Int)
    val strategy = ReadStrategy(now)
    internal var observer: LocalObserver? = null
    private var clock: Clock? = null
        set(value) {
            field = value
            observer?.timer(value?.minutes ?: 0)
        }

    // Compatibility view for callers expecting one closed local slot.
    fun match(text: String): LocalGoal? {
        val plan = GoalFrame.parse(text)
        if (plan.planOnly || plan.tasks.any { it.denied || it.condition.isNotEmpty() || it.exception }) return null
        if (plan.tasks.size == 2) {
            val timer = plan.tasks.singleOrNull { it.op == Op.START } ?: return null
            val note = plan.tasks.singleOrNull { it.op == Op.NOTE } ?: return null
            return LocalGoal("mixed",timer.value,qualifier=note.value)
        }
        val step = plan.tasks.singleOrNull() ?: return null
        return when (step.op) {
            Op.READ -> LocalGoal("remaining","")
            Op.START -> LocalGoal("timer",step.value,qualifier=step.qualifier)
            Op.EXTEND -> LocalGoal("extend",step.value,qualifier=step.qualifier)
            Op.STOP -> if (step.reference == "timer") LocalGoal("stopClock",step.value) else null
            else -> null
        }
    }

    private fun read(owner: ExecutionControl.Ticket, time: Long) =
        clock?.takeIf { it.owner == owner && time >= it.start && time < it.end }

    @Volatile private var referent: Clock? = null
    @Synchronized fun clearReference() { referent = null }

    internal enum class State { HELD, UNKNOWN, VERIFIED }
    internal data class Outcome(val state: State, val text: String, val attempted: Boolean = false, val value: String? = null)
    private fun held(text: String) = Outcome(State.HELD,text)
    private fun unknown() = Outcome(State.UNKNOWN,"Hasil timer belum pasti. Cek timer sebelum mengulang.",true)

    /** All mutation and observation share one lock. A dependency consumes only the
     * result for the corresponding step in this invocation and ticket. */
    private val turns = Mutex()
    fun run(owner: ExecutionControl.Ticket, frame: GoalFrame, current: () -> Boolean) =
        kotlinx.coroutines.runBlocking { execute(owner,frame,current) { null } }

    suspend fun execute(owner: ExecutionControl.Ticket, frame: GoalFrame, current: () -> Boolean,
                        route: suspend (GoalFrame.Task) -> Outcome?): List<Outcome> = turns.withLock {
        val dispatched = mutableSetOf<Pair<Op,Boolean>>()
        val results = mutableListOf<Outcome>()
        val priorReference = referent
        referent = null
        // Only an all-read frame can run out of order. Bound fan-out to two
        // distinct sensors and keep presentation in the original order.
        if (owner.owner != null && !frame.planOnly && frame.tasks.size == 2 &&
            frame.tasks.map { it.op }.toSet() == setOf(Op.POWER,Op.MEDIA_LEVEL) &&
            frame.graph.all { it.independent && !it.task.denied && !it.task.exception && it.task.condition.isEmpty() }) {
            return@withLock coroutineScope {
                frame.tasks.map { task ->
                    async {
                        if (!current()) held("Periksa sesi dan mode ON.")
                        else route(task) ?: held("Pembacaan perangkat belum tersedia.")
                    }
                }.map { it.await() }
            }
        }
        val replacement = frame.tasks.filter { it.op == Op.REPLACE && !it.denied }
        val starts = frame.tasks.filter { it.op == Op.START && !it.denied }
        val correction = replacement.singleOrNull()?.takeIf {
            starts.size == 1 && it.condition.isEmpty() && it.dependency == null &&
                frame.tasks.indexOf(it) == frame.tasks.indexOf(starts.first()) + 1
        }
        val revising = replacement.singleOrNull()?.takeIf {
            starts.isEmpty() && it.dependency == null && priorReference != null &&
                priorReference === read(owner,now()) && frame.tasks.none { step ->
                    step.op in setOf(Op.EXTEND,Op.STOP,Op.CANCEL_REMINDER,Op.RESCHEDULE,Op.REMIND,Op.AT)
                }
        }
        val timeConflict = replacement.isNotEmpty() && correction == null && revising == null || starts.size > 1
        val preview = frame.planOnly
        for (node in frame.graph) {
            val index = node.id - 1
            val original = node.task
            val task = if (original.op == Op.START && !original.denied && correction != null)
                original.copy(value=correction.value) else original
            val label = when (task.op) {
                Op.START -> "mulai timer"
                Op.EXTEND -> "tambah waktu"
                Op.STOP -> "hentikan timer"
                Op.READ -> "cek timer"
                Op.REPLACE -> "ralat durasi"
                Op.NOTE -> "draf"
                Op.OPEN -> "buka"
                Op.SEND -> if (task.recipient.isBlank()) "kirim" else "kirim ke ${task.recipient}"
                Op.TORCH -> "senter"
                Op.VOLUME -> "volume"
                Op.WIFI -> "Wi-Fi"
                Op.ONLINE -> "akses daring"
                Op.ALARM -> "alarm jam"
                Op.SYSTEM_TIMER -> "timer Android"
                Op.CHECK_SCHEDULE -> "cek jadwal"
                Op.AT,Op.REMIND -> "jadwalkan"
                Op.CANCEL_REMINDER -> "batalkan jadwal"
                Op.RESCHEDULE -> "ubah jadwal"
                Op.CALC -> "hitung"
                Op.POWER -> "cek baterai"
                Op.MEDIA_LEVEL -> "cek volume media"
                else -> ""
            } + " " + task.value + when (task.qualifier) {
                "minutes" -> " menit"
                "" -> ""
                else -> " " + task.qualifier
            }
            // A bare stop and a stop qualified by duration can refer to the
            // same clock. Resolve under the clock lock, before conflict checks.
            val resolved = if (task.op == Op.STOP && task.value.isEmpty()) {
                val minutes = read(owner,now())?.minutes
                if (minutes == null) task else task.copy(value=minutes.toString(),qualifier="minutes")
            } else task
            val key = task.op to (task.qualifier == "persistent")
            val dependency = node.dataSource ?: node.effectSource
            val step = "${index+1}. ${label.trim()}" + (dependency?.let { " setelah langkah $it" } ?: "")
            results += when {
                !current() -> held("Periksa sesi, kontrol dan mode ON.")
                task.op == Op.OTHER -> held("Langkah ${node.id} ditahan. Tindakan atau sasaran belum jelas.")
                task.op == Op.CHOICE -> held("Yang ingin dihentikan ${task.value.replace("/"," atau ")}?")
                task.denied -> held("Larangan dipertahankan • ${label.trim()}.")
                task.condition.isNotEmpty() -> held("$step menunggu syarat “${task.condition}”. Belum dijalankan.")
                task.exception || frame.tasks.any(resolved::conflicts) -> held("$step ditahan karena larangan.")
                preview || timeConflict && task.op in setOf(Op.START,Op.REPLACE,Op.EXTEND,Op.STOP) -> held("Rencana • $step. Belum dijalankan. Kriteria • ${task.op.completion}.")
                dependency != null && results.getOrNull(dependency-1)?.state != State.VERIFIED ->
                    held("$step ditahan sampai langkah $dependency terverifikasi.")
                node.constraints.isNotEmpty() -> {
                    val source = node.constraints.first().origin
                    held("Langkah ${node.id} ditahan. Alat atau syarat di langkah $source belum terpenuhi. " +
                        if (task.op == Op.START) "Boleh memakai timer Chat tanpa notifikasi dan tanpa penyimpanan?"
                        else "Bisa perjelas alat dan syaratnya?")
                }
                task.op == Op.SEND && task.missing.isNotEmpty() ->
                    held("Pesan belum dikirim. Bisa sebutkan ${task.missing}?")
                task.op == Op.CALC -> calculate(task.value)
                task.op == Op.NOTE -> {
                    val source = node.dataSource
                    val body = if (source == null) task.value else results[source-1].value
                    if (body == null) held("Draf ditahan. Langkah $source belum memberikan nilai yang dapat dicatat.")
                    else Outcome(State.VERIFIED,"Draf di Chat saja • $body\nBelum disimpan ke aplikasi catatan atau dikirim.")
                }
                task === revising -> change(owner,task,current)
                task.op == Op.REPLACE && results.getOrNull(index-1)?.state != State.VERIFIED ->
                    held("Ralat ditahan karena timer belum terverifikasi.")
                task.op == Op.REPLACE -> results[index-1].copy(text="Durasi yang diminta direvisi ke ${task.value} menit.",attempted=false)
                task.reference == "previous" && (priorReference == null || priorReference !== read(owner,now())) ->
                    held("Objek mana yang ingin dihentikan, timer Chat atau tugas lain?")
                task.op in setOf(Op.START,Op.STOP,Op.EXTEND) && results.indices.any {
                    frame.tasks[it].op in setOf(Op.START,Op.STOP,Op.EXTEND) && results[it].state == State.UNKNOWN
                } ->
                    held("Hasil timer sebelumnya belum pasti. Periksa timer sebelum perubahan berikutnya.")
                task.op in setOf(Op.START,Op.STOP,Op.READ,Op.EXTEND) ->
                    change(owner,resolved,current)
                owner.owner == null -> held("Sesi tidak tersedia.")
                key in dispatched -> held("Operasi perangkat berulang ditahan. Periksa hasil pertama.")
                else -> {
                    if (task.op != Op.POWER) dispatched.add(key)
                    route(task) ?: held("Rencana • $step. Belum dijalankan di perangkat. Perlu bukti • ${task.op.completion}.")
                }
            }
        }
        if (current() && frame.tasks.withIndex().any { (i,task) ->
                task.op in setOf(Op.START,Op.EXTEND,Op.REPLACE,Op.READ) && results[i].state == State.VERIFIED
            })
            referent = read(owner,now())
        return results
    }

    private fun calculate(expression: String): Outcome {
        val (left,op,right) = expression.split(" ")
        val a = left.toBigDecimal()
        val b = right.toBigDecimal()
        val value = when (op) {
            "+","tambah" -> a + b
            "-","kurang" -> a - b
            "*","kali" -> a * b
            else -> {
                if (b.signum() == 0) return held("Tidak bisa membagi dengan nol.")
                a.divide(b,java.math.MathContext.DECIMAL128)
            }
        }
        val rounded = op in setOf("/","bagi") && (value*b).compareTo(a) != 0
        val result = value.stripTrailingZeros().toPlainString()
        return Outcome(State.VERIFIED,expression + (if (rounded) " ≈ " else " = ") + result,
            true,if (rounded) "≈ $result" else result)
    }

    private fun change(owner: ExecutionControl.Ticket, task: GoalFrame.Task, current: () -> Boolean): Outcome {
        if (owner.owner == null || !current()) return held("Hitung mundur Chat perlu sesi aktif dan mode ON.")
        val time = now()
        val prior = read(owner,time)
        if (task.op == Op.START && prior != null)
            return held("Timer Chat masih aktif. Cek timer, tambah menit, atau batalkan timer Chat terlebih dahulu.")
        if (task.op != Op.START && prior == null)
            return held("Tidak ada timer Chat aktif di sesi ini. Sebutkan durasi untuk timer baru.")
        val expected = when (task.op) {
            Op.STOP -> {
                if (task.value.isNotBlank() && task.value.toIntOrNull() != prior?.minutes)
                    return held("Durasi tidak cocok dengan timer aktif. Timer tidak berubah.")
                null
            }
            Op.START,Op.EXTEND,Op.REPLACE -> {
                val minutes = task.value.toIntOrNull()?.takeIf { it in 1..99 } ?: return held("Durasi tidak valid.")
                val previous = prior.takeIf { task.op == Op.EXTEND }
                val deadline = (previous?.end ?: time) + minutes * 60_000L
                if (deadline - time > 86400000L) return held("Batas timer Chat 24 jam. Durasi tidak berubah.")
                Clock(owner,time,deadline,(previous?.minutes ?: 0)+minutes)
            }
            Op.READ -> prior
            else -> return held("Operasi timer tidak dikenal.")
        }
        if (!current() || read(owner,now()) !== prior) return held("Status berubah. Periksa timer.")
        val attempted = task.op != Op.READ
        if (attempted) clock = expected
        val observedAt = now()
        val observed = read(owner,observedAt)
        if (!current() || observed !== expected || clock !== expected)
            return if (attempted) unknown() else held("Periksa kembali timer Chat.")
        if (observed == null) return Outcome(State.VERIFIED,"Timer Chat dihentikan. Alarm perangkat tidak berubah.",true)
        val seconds = (observed.end - observedAt + 999) / 1000
        return Outcome(State.VERIFIED,"Timer Chat · sisa " + (seconds / 60) + " menit " + (seconds % 60) +
            " detik. Ketik “cek timer”. Tanpa bunyi atau notifikasi. Berakhir saat proses ditutup.",attempted)
    }

    @Synchronized fun answer(owner: ExecutionControl.Ticket, goal: LocalGoal, enabled: Boolean): String {
        val op = when (goal.capability) {
            "timer","mixed" -> Op.START
            "stopClock" -> Op.STOP
            "extend" -> Op.EXTEND
            else -> Op.READ
        }
        if (goal.excluded.isNotEmpty()) return "Periksa larangan sebelum mengubah timer."
        val result = change(owner,GoalFrame.Task(op,goal.value)) { enabled }.text
        return if (goal.capability != "mixed") result else result + "\nDraf di Chat saja • " + goal.qualifier +
            "\nBelum disimpan ke aplikasi catatan atau dikirim."
    }
}
