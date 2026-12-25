package com.example.asu.awareness

import java.time.ZonedDateTime
import java.util.concurrent.*
import java.io.IOException

enum class Topic { LOCAL_TIME, BATTERY, CHARGING, CONNECTIVITY, POWER_SAVE, LOCALE, ZONE }
enum class Evidence { PREDICTION, INFERENCE, FACT }
data class Reading(val value: String, val at: Long, val ttl: Long,
                   val kind: Evidence = Evidence.FACT, val confidence: Double = 1.0)
data class Provider(val id: String, val topic: Topic, val permitted: () -> Boolean,
                    val read: () -> Reading?) {
    var timeoutMs = 500L
        private set
    fun withTimeout(millis: Long): Provider {
        require(millis in 10L..2000L)
        return copy().also { it.timeoutMs = millis }
    }
}
data class Signal(val source: String, val reading: Reading, val ageMs: Long)
enum class SourceStatus { AVAILABLE, UNAVAILABLE, DENIED, EXPIRED, INVALID, TIMEOUT, IO_FAILURE, FAILED, CONFLICT }

data class Situation(val known: Map<Topic, Signal>, val refresh: Set<Topic>, val status: Map<String, SourceStatus> = emptyMap()) {
    // Advisory only. The caller still owns authorization and execution.
    fun suggestions(): List<String> = buildList {
        fun fact(topic: Topic) = known[topic]?.reading?.takeIf {
            it.kind == Evidence.FACT && it.confidence >= 0.8
        }?.value
        if (fact(Topic.CONNECTIVITY) == "offline") add("Tawarkan mode offline")
        if ((fact(Topic.BATTERY)?.toIntOrNull() ?: 100) < 15 &&
            fact(Topic.CHARGING) == "false") add("Tawarkan penundaan tugas berat")
    }
}

class SituationEngine(providers: List<Provider>, private val now: () -> Long = System::currentTimeMillis) {
    private val sources = providers.toList().also { list ->
        require(list.size <= 32 && list.all { it.id.isNotBlank() && it.id.length <= 48 })
    }

    init { require(sources.distinctBy { it.id }.size == sources.size) }

    private companion object {
        // No unbounded queue when a platform call ignores interruption.
        val workers = ThreadPoolExecutor(0, 4, 10, TimeUnit.SECONDS, SynchronousQueue(),
            ThreadFactory { task -> Thread(task, "asu-context").apply { isDaemon = true } })
    }

    fun snapshot(requested: Set<Topic>, allowed: Set<String>): Situation =
        collect(requested, { allowed.toSet() })

    internal fun collect(requested: Set<Topic>, allowed: () -> Set<String>): Situation {
        val initial = allowed().toSet()
        val status = mutableMapOf<String, SourceStatus>()
        val candidates = sources.filter { it.topic in requested && it.id in initial }.mapNotNull { p ->
            if (p.id !in allowed()) return@mapNotNull null
            val future = try {
                workers.submit<Reading?> {
                    if (!p.permitted()) throw SecurityException()
                    p.read()
                }
            } catch (_: RejectedExecutionException) {
                status[p.id] = SourceStatus.UNAVAILABLE
                return@mapNotNull null
            }
            try {
                val r = future.get(p.timeoutMs, TimeUnit.MILLISECONDS)
                if (r == null) status[p.id] = SourceStatus.UNAVAILABLE
                r?.let { p to it }
            } catch (ex: Exception) {
                future.cancel(true)
                val cause = if (ex is ExecutionException) ex.cause ?: ex else ex
                status[p.id] = failure(cause)
                null
            }
        }
        val time = now()
        val rank = compareBy<Signal>({ it.reading.kind }, { it.reading.confidence }, { it.reading.at })
        val known = mutableMapOf<Topic, Signal>()
        for (topic in requested) {
            val signals = candidates.filter { it.first.topic == topic }.mapNotNull { (p, r) ->
                val age = time - r.at
                status[p.id] = try {
                    when {
                        p.id !in allowed() || !p.permitted() -> SourceStatus.DENIED
                        r.at < 0 || r.ttl <= 0 || r.confidence !in 0.0..1.0 ||
                            r.value.isBlank() || r.value.length > 96 -> SourceStatus.INVALID
                        age !in 0 until r.ttl -> SourceStatus.EXPIRED
                        else -> SourceStatus.AVAILABLE
                    }
                } catch (e: Exception) { failure(e) }
                if (status[p.id] == SourceStatus.AVAILABLE) Signal(p.id, r, age) else null
            }
            val best = signals.maxWithOrNull(rank) ?: continue
            if (signals.none { rank.compare(it, best) == 0 && it.reading.value != best.reading.value }) {
                known[topic] = best
            } else {
                signals.filter { rank.compare(it, best) == 0 }.forEach { status[it.source] = SourceStatus.CONFLICT }
            }
        }
        val final = allowed().toSet()
        val safe = known.filterValues { it.source in final }
        return Situation(safe, requested - safe.keys, status.filterKeys { it in final })
    }

    private fun failure(error: Throwable): SourceStatus = when (error) {
        is CancellationException -> throw error
        is InterruptedException -> {
            Thread.currentThread().interrupt()
            throw CancellationException("Interrupted")
        }
        is SecurityException -> SourceStatus.DENIED
        is TimeoutException -> SourceStatus.TIMEOUT
        is IOException -> SourceStatus.IO_FAILURE
        is Exception -> SourceStatus.FAILED
        else -> throw error
    }
}

fun localTimeProvider() = Provider("clock", Topic.LOCAL_TIME, { true }) {
    val time = ZonedDateTime.now()
    Reading(time.toString(), time.toInstant().toEpochMilli(), 60_000)
}

data class PlannerContext(val situation: Situation, val memories: List<Entry>, val storageAvailable: Boolean)

class ContextReader(
    private val engine: SituationEngine,
    private val memory: MemoryReader,
    private val allowed: () -> Set<String>,
    private val authorizationEpoch: () -> Long = { 0L }
) {
    fun forRequest(query: String, topics: Set<Topic>, limit: Int = 4): PlannerContext {
        val epoch = authorizationEpoch()
        val initial = allowed().toSet()
        val memories = try {
            if (authorizationEpoch() != epoch || allowed() != initial) null
            else memory.search(query.take(512), limit.coerceIn(0, 4)).take(limit.coerceIn(0, 4))
        } catch (_: IOException) { null } catch (_: SecurityException) { null }

        // A late memory result is discarded after any revoke/regrant or provider change.
        // Callers with a monotonic grant counter must pass it as authorizationEpoch.
        fun stillAuthorized() = authorizationEpoch() == epoch && allowed() == initial
        val situation = engine.collect(topics.toSet()) {
            if (stillAuthorized()) initial intersect allowed() else emptySet()
        }
        if (!stillAuthorized()) {
            return PlannerContext(Situation(emptyMap(), topics.toSet()), emptyList(), false)
        }
        return PlannerContext(situation, memories.orEmpty(), memories != null)
    }
}

/** Use one policy instance per agent session. Every update invalidates in-flight results. */
class SourcePolicy(ids: Set<String> = emptySet()) {
    private var current = ids.toSet()
    private var revision = 0L

    @Synchronized fun replace(ids: Set<String>) {
        revision++
        current = ids.toSet()
    }

    fun read(engine: SituationEngine, requested: Set<Topic>): Situation {
        val generation = synchronized(this) { revision }
        val topics = requested.toSet()
        val result = engine.collect(topics) {
            synchronized(this) { if (revision == generation) current else emptySet() }
        }
        return synchronized(this) {
            if (revision == generation) result else Situation(emptyMap(), topics)
        }
    }
}
