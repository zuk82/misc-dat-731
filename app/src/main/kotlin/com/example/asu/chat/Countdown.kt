package com.example.asu.chat

import android.os.SystemClock
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.asu.ExecutionControl
import com.example.asu.planner.LocalProjection
import com.example.asu.planner.LocalProjection.Identity
import com.example.asu.chat.GoalEvent.Phase
import com.example.asu.chat.GoalEvent.Hold
import com.example.asu.llm.LocalGoal
import com.example.asu.llm.GoalFrame
import com.example.asu.llm.GoalFrame.Op

/** One in-chat countdown. No alarm, notification or background polling. */
internal class Countdown(private val now: () -> Long = { SystemClock.elapsedRealtime() }) {
    private data class Clock(val owner: ExecutionControl.Ticket, val start: Long, val end: Long, val minutes: Int, val identity: Identity)
    val strategy = ReadStrategy(now)
    // An in-process adapter, never supplied by a planner or a provider.
    internal var draftAdapter: (LocalProjection.Input) -> LocalProjection.Input = { it }
    internal var observer: LocalObserver? = null
    @Volatile private var clock: Clock? = null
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
            if (note.missing.isNotBlank() || note.reference.isNotBlank()) return null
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
    fun reference(owner: ExecutionControl.Ticket): Identity? =
        referent?.takeIf { it === read(owner,now()) }?.identity

    internal enum class State { HELD, UNKNOWN, VERIFIED }
    internal data class Outcome(val state: State, val text: String, val attempted: Boolean = false, val value: String? = null,
                                val receipt: LocalProjection.Receipt? = null, val hold: Hold? = null,
                                val observation: com.example.asu.awareness.DeviceObservation<*>? = null,
                                val searchReady: Boolean = false)
    private fun held(text: String, reason: Hold = Hold.UNAVAILABLE) = Outcome(State.HELD,text,hold=reason)
    private fun unknown() = Outcome(State.UNKNOWN,"Hasil timer belum pasti. Cek timer sebelum mengulang.",true)

    /** All mutation and observation share one lock. A dependency consumes only the
     * result for the corresponding step in this invocation and ticket. */
    private val turns = Mutex()
    fun run(owner: ExecutionControl.Ticket, frame: GoalFrame, current: () -> Boolean) =
        kotlinx.coroutines.runBlocking { execute(owner,frame,current) { null } }

    suspend fun execute(owner: ExecutionControl.Ticket, frame: GoalFrame, current: () -> Boolean,
                        expected: Identity? = reference(owner),
                        permitted: (GoalFrame.Task) -> Boolean = { true },
                        route: suspend (GoalFrame.Task) -> Outcome?): List<Outcome> = turns.withLock {
        val plan = LocalProjection(frame)
        val dispatched = mutableSetOf<Triple<String,String,String>>()
        val uncertain = mutableSetOf<String>()
        fun identity(entry: LocalProjection.Entry): Identity {
            val step = entry.step
            if (entry.resource == "clock" && entry.node.task.op != Op.START)
                read(owner,now())?.let { return it.identity }
            val target = when (entry.resource) {
                "media","POWER","WORK","SHELL_STATUS","persistent","reminder" -> entry.resource
                else -> "object/${step.stepId}"
            }
            return Identity(frame.turn.id,step.stepId,target,1)
        }
        fun trace(entry: LocalProjection.Entry, id: Identity, phase: Phase, result: Outcome? = null) {
            observer?.event(GoalEvent(phase,frame.schema,id,entry.node.id,entry.node.task.op,entry.node.edges,
                result?.state,when(result?.state) {
                    State.UNKNOWN -> Hold.UNKNOWN
                    State.HELD -> result.hold ?: Hold.UNAVAILABLE
                    else -> null
                },if (result?.receipt?.effect != null) 1 else 0))
        }
        fun complete(entry: LocalProjection.Entry, id: Identity, value: Outcome): Outcome {
            val actual = if (entry.resource=="clock" && value.state==State.VERIFIED)
                clock?.identity ?: id.copy(version=id.version+1) else id
            val receipt = plan.record(entry,actual,value.state==State.VERIFIED,value.attempted)
            if (value.value!=null && receipt.verified) {
                val sample=value.observation
                val raw=sample?.forUse(com.example.asu.awareness.DeviceObservation.Use.DECISION)
                val observed=when(raw) {
                    is com.example.asu.awareness.DeviceFacts.Battery -> "${raw.percent}%".takeIf { entry.node.task.op==Op.POWER }
                    is com.example.asu.awareness.DeviceFacts.Media -> "${raw.level}/${raw.maximum}".takeIf {
                        entry.node.task.op in setOf(Op.MEDIA_LEVEL,Op.VOLUME)
                    }
                    else -> value.value.takeIf { sample==null && when(entry.node.task.op) {
                        Op.CALC -> true // computed in this invocation, never routed
                        Op.STORAGE -> value.text=="Ruang internal tersedia $it."
                        Op.POWER,Op.MEDIA_LEVEL -> value.text==it
                        else -> false
                    } }
                }
                if (observed==value.value) plan.publish(entry,receipt,observed,now())
            }
            if (value.state==State.UNKNOWN) uncertain += entry.resource
            return value.copy(receipt=receipt).also { trace(entry,actual,Phase.EVIDENCE,it) }
        }
        if (observer != null) for (entry in plan.entries) {
            val id = identity(entry)
            trace(entry,id,Phase.PARSER)
            trace(entry,id,Phase.GOAL)
            trace(entry,id,Phase.PLANNER)
        }
        val results = mutableListOf<Outcome>()
        val priorReference = referent
        // Only an all-read frame can run out of order. Bound fan-out to two
        // distinct sensors and keep presentation in the original order.
        if (owner.owner != null && !frame.planOnly && frame.tasks.size == 2 &&
            frame.tasks.map { it.op }.toSet() == setOf(Op.POWER,Op.MEDIA_LEVEL) &&
            frame.graph.all { it.independent && !it.task.denied && !it.task.exception && it.task.condition.isEmpty() }) {
            return@withLock coroutineScope {
                plan.entries.map { entry ->
                    async {
                        if (!current() || !permitted(entry.node.task)) held("Periksa sesi dan mode ON.",Hold.AUTHORITY)
                        else {
                            trace(entry,identity(entry),Phase.ADAPTER)
                            route(entry.node.task) ?: held("Pembacaan perangkat belum tersedia.")
                        }
                    }
                }.mapIndexed { index, deferred ->
                    val entry = plan.entries[index]
                    complete(entry,identity(entry),deferred.await())
                }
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
                priorReference.identity == expected && priorReference === read(owner,now()) && frame.tasks.none { step ->
                    step.op in setOf(Op.EXTEND,Op.STOP,Op.CANCEL_REMINDER,Op.RESCHEDULE,Op.REMIND,Op.AT)
                }
        }
        val timeConflict = replacement.isNotEmpty() && correction == null && revising == null || starts.size > 1
        val preview = frame.planOnly
        var clarified = false
        for (entry in plan.entries) {
            val node = entry.node
            val id = identity(entry)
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
                Op.WEB -> "pencarian web"
                Op.CALC -> "hitung"
                Op.SHELL_STATUS -> "periksa status Termux"
                Op.WORK -> "periksa pekerjaan"
                Op.POWER -> "cek baterai"
                Op.STORAGE -> "cek penyimpanan internal"
                Op.MEDIA_LEVEL -> "cek volume media"
                else -> ""
            } + " " + (if (task.op == Op.WEB) "" else task.value) + when (task.qualifier) {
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
            val key = Triple(entry.resource,entry.step.action,entry.step.target)
            val blocked = plan.blockedBy(entry)
            val dependency = node.dataSource ?: node.effectSource
            val step = "${index+1}. ${label.trim()}" + (dependency?.let { " setelah langkah $it" } ?: "")
            var admitted = false
            fun admit(): Boolean {
                admitted = frame.turn.claim(node.id,entry.resource)
                return admitted
            }
            val outcome = when {
                !current() || !permitted(task) -> held("Periksa sesi, kontrol dan mode ON.",Hold.AUTHORITY)
                task.op == Op.OTHER && frame.tasks.any { it.op==Op.CALC } &&
                    Regex("""(?i)\bcari(?:kan)?\b""").containsMatchIn(task.value) ->
                    held("Pencarian pada langkah ${node.id} ditahan karena hitungan lokal tidak mencakup pencarian. Minta pencarian secara terpisah.",Hold.MISSING)
                task.op == Op.OTHER -> held("Langkah ${node.id} ditahan. Tindakan atau sasaran belum jelas.",Hold.MISSING)
                task.op == Op.CHOICE -> held("Yang ingin dihentikan ${task.value.replace("/"," atau ")}?")
                task.denied -> held("Larangan dipertahankan • ${label.trim()}.",Hold.CONSTRAINT)
                task.condition.isNotEmpty() -> held("$step menunggu syarat “${task.condition}”. Belum dijalankan.",Hold.CONSTRAINT)
                task.exception || frame.tasks.any(resolved::conflicts) -> held("$step ditahan karena larangan.",Hold.CONSTRAINT)
                !preview && timeConflict && task.op in setOf(Op.START,Op.REPLACE,Op.EXTEND,Op.STOP) ->
                    if (clarified) held("Perubahan timer ditahan.",Hold.MISSING) else {
                        clarified = true
                        held("Durasi mana yang dimaksud untuk timer Chat?",Hold.MISSING)
                    }
                preview -> held("Rencana • $step. Belum dijalankan. Kriteria • ${task.op.completion}.",Hold.PREVIEW)
                task.op == Op.DEPENDENT ->
                    held("Hitungan bagian ${node.id} menunggu nilai harga terverifikasi. Tautan saja tidak menentukan angka.",Hold.DEPENDENCY)
                blocked != null ->
                    held("$step ditahan sampai langkah $blocked terverifikasi.",Hold.DEPENDENCY)
                node.constraints.isNotEmpty() -> {
                    val source = node.constraints.first().origin
                    held("Langkah ${node.id} ditahan. Alat atau syarat di langkah $source belum terpenuhi. " +
                        if (task.op == Op.START) "Boleh memakai timer Chat tanpa notifikasi dan tanpa penyimpanan?"
                        else "Bisa perjelas alat dan syaratnya?",Hold.METHOD)
                }
                // A local receipt can never verify a web result. Only signal that
                // all local prerequisites for the managed search are satisfied.
                task.op == Op.WEB && task.missing == "izin ekspor" ->
                    held("Boleh mengirim hasil hitungan ke mesin pencari?",Hold.CONSTRAINT)
                task.op == Op.WEB && task.missing.isNotEmpty() ->
                    held("Kueri web ditahan. Topik publik apa yang boleh dicari?",Hold.MISSING)
                task.op == Op.WEB -> Outcome(State.HELD,"",searchReady=true)
                task.op == Op.SEND && task.missing.isNotEmpty() ->
                    held("Pesan belum dikirim. Bisa sebutkan ${task.missing}?")
                task.op == Op.NOTE && task.missing.isNotEmpty() ->
                    held("Hasil langkah mana yang ingin dicatat?",Hold.MISSING)
                entry.writes && (entry.resource in uncertain || entry.resource != "clock" && !admit()) ->
                    held("Efek sebelumnya belum aman diulang. Periksa hasilnya.",Hold.DUPLICATE)
                task.op == Op.CALC -> {
                    trace(entry,id,Phase.ADAPTER)
                    val result = calculate(task.value)
                    if (task.qualifier == "rupiah" && result.state == State.VERIFIED)
                        result.copy(text=result.text + " rupiah") else result
                }
                task.op == Op.NOTE -> {
                    trace(entry,id,Phase.ADAPTER)
                    val expected = plan.input(entry)
                    val input = expected?.let(draftAdapter)
                    // The sensor owns its acquisition clock. Measure projection latency
                    // separately on this invocation's clock, never subtract unlike epochs.
                    val reading = node.dataSource?.let { results[it-1].observation }
                    val fresh = reading==null ||
                        reading.forUse(com.example.asu.awareness.DeviceObservation.Use.DECISION)!=null
                    val body = if (node.dataSource==null) task.value else input?.body
                    when {
                        body.isNullOrBlank() || !fresh || !current() || !permitted(task) ||
                            node.dataSource!=null && (input==null || !plan.accept(entry,input,now())) ->
                            held("Draf ditahan. Nilai atau sumber belum terverifikasi.",Hold.DEPENDENCY)
                        else -> draft(body)
                    }
                }
                task === revising -> {
                    trace(entry,id,Phase.ADAPTER)
                    change(owner,task,{ current() && permitted(task) },id) { admit() }
                }
                task.op == Op.REPLACE && results.getOrNull(index-1)?.state != State.VERIFIED ->
                    held("Ralat ditahan karena timer belum terverifikasi.")
                task.op == Op.REPLACE -> results[index-1].copy(text="Durasi yang diminta direvisi ke ${task.value} menit.",attempted=false)
                task.op in setOf(Op.STOP,Op.EXTEND) &&
                    frame.tasks.take(index).none { it.op in setOf(Op.START,Op.STOP,Op.EXTEND,Op.REPLACE) } &&
                    expected != read(owner,now())?.identity ->
                    held("Versi timer berubah. Cek timer terlebih dahulu.",Hold.DEPENDENCY)
                task.reference == "previous" && (priorReference == null || priorReference !== read(owner,now())) ->
                    held("Objek mana yang ingin dihentikan, timer Chat atau tugas lain?")
                task.op in setOf(Op.START,Op.STOP,Op.READ,Op.EXTEND) -> {
                    trace(entry,id,Phase.ADAPTER)
                    change(owner,resolved,{ current() && permitted(resolved) },id) { admit() }
                }
                owner.owner == null -> held("Sesi tidak tersedia.",Hold.AUTHORITY)
                entry.writes && !dispatched.add(key) ->
                    held("Operasi perangkat berulang ditahan. Periksa hasil pertama.",Hold.DUPLICATE)
                else -> {
                    trace(entry,id,Phase.ADAPTER)
                    route(task) ?: held("Rencana • $step. Belum dijalankan di perangkat. Perlu bukti • ${task.op.completion}.")
                }
            }
            results += complete(entry,id,outcome)
            if (admitted && outcome.state != State.UNKNOWN) frame.turn.settled(entry.resource)
        }
        if (current() && frame.tasks.withIndex().any { (i,task) ->
                task.op in setOf(Op.START,Op.EXTEND,Op.REPLACE,Op.READ) && results[i].state == State.VERIFIED
            })
            referent = read(owner,now())
        return results
    }

    private fun draft(body: String) =
        Outcome(State.VERIFIED,"Draf di Chat saja • $body\nBelum disimpan ke aplikasi catatan atau dikirim.")

    suspend fun resumeDraft(source: LocalProjection.Input?, current: () -> Boolean): Outcome = turns.withLock {
        if (source == null || source.kind != Op.CALC || !current() || draftAdapter(source) != source || !current())
            held("Draf ditahan. Pilihan atau sumber hitungan tidak lagi sah.",Hold.DEPENDENCY)
        else draft(source.body)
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

    private fun change(owner: ExecutionControl.Ticket, task: GoalFrame.Task, current: () -> Boolean,
                       id: Identity, claim: () -> Boolean = { true }): Outcome {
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
                val identity = if (prior == null) id else prior.identity.copy(version=prior.identity.version+1)
                Clock(owner,time,deadline,(previous?.minutes ?: 0)+minutes,identity)
            }
            Op.READ -> prior
            else -> return held("Operasi timer tidak dikenal.")
        }
        if (!current() || read(owner,now()) !== prior) return held("Status berubah. Periksa timer.")
        val attempted = task.op != Op.READ
        if (attempted && !claim()) return held("Perubahan ini sudah diajukan. Cek timer.",Hold.DUPLICATE)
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

    fun answer(owner: ExecutionControl.Ticket, goal: LocalGoal, enabled: Boolean): String = kotlinx.coroutines.runBlocking {
        turns.withLock { legacyAnswer(owner,goal,enabled) }
    }

    private fun legacyAnswer(owner: ExecutionControl.Ticket, goal: LocalGoal, enabled: Boolean): String {
        val op = when (goal.capability) {
            "timer","mixed" -> Op.START
            "stopClock" -> Op.STOP
            "extend" -> Op.EXTEND
            else -> Op.READ
        }
        if (goal.excluded.isNotEmpty()) return "Periksa larangan sebelum mengubah timer."
        val key = java.util.UUID.randomUUID().toString()
        val result = change(owner,GoalFrame.Task(op,goal.value),{ enabled },Identity(key,key,key,1)).text
        return if (goal.capability != "mixed") result else result + "\nDraf di Chat saja • " + goal.qualifier +
            "\nBelum disimpan ke aplikasi catatan atau dikirim."
    }
}
