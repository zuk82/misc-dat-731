package com.example.asu.chat

import android.content.Context
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ActiveMemoryControlEntity
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs

/** Optional per-read instrumentation. No prompts, measurements or profile IDs. */
internal class ReadAudit(val boundary: (String) -> Unit = {}) {
    var filesRead = 0
    var filesWritten = 0
    var roomReads = 0
    var checks = 0
}

/** Short-lived session. This never chooses a task or expands the eligible method set. */
internal class AdaptiveReads @JvmOverloads constructor(
    private val context: Context, private val db: AppDatabase, private val prefs: UserPrefs,
    private val scope: ChatHistoryScope?, private val ticket: ExecutionControl.Ticket,
    private val audit: ReadAudit? = null
) {
    private companion object {
        // Missing boot identity means the memo cannot be reused across processes.
        val process = java.util.UUID.randomUUID().toString()
    }
    private val revision = prefs.remoteRevision
    private val mode = com.example.asu.monitor.ModeStore(context).get()
    private val authorization = com.example.asu.policy.AuthorizationGeneration.snapshot()
    private fun current(): Boolean {
        audit?.checks = (audit?.checks ?: 0)+1
        return authorization==com.example.asu.policy.AuthorizationGeneration.snapshot() && scope != null && prefs.currentChatHistoryScope()==scope &&
        ExecutionControl.valid(context,ticket) && ticket.owner!=null && revision==prefs.remoteRevision &&
        mode==com.example.asu.monitor.ModeStore(context).get()
    }
    private fun generationMatches(state: ActiveMemoryControlEntity): Boolean {
        audit?.roomReads = (audit?.roomReads ?: 0)+1
        return db.memoryControlDao().activeGeneration()==state.consentGeneration &&
            prefs.activeMemoryEnabled && current()
    }

    private fun guarded(state: ActiveMemoryControlEntity, action: () -> Unit) {
        // Serialize the last generation check and file publication with D/E1 clear.
        db.runInTransaction(Runnable { if (generationMatches(state)) action() })
    }

    private suspend fun consent() = withCancellationSafeFallback<ActiveMemoryControlEntity?>(null) {
        if (!current() || !prefs.activeMemoryEnabled) null else {
            audit?.roomReads = (audit?.roomReads ?: 0)+1
            db.memoryControlDao().strategyConsent()?.takeIf { it.enabled && it.consentGeneration>0 }
        }
    }
    private fun book(consent: ActiveMemoryControlEntity?): StrategyBook {
        val boot = Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,-1)
            .takeIf { it>=0 }?.toString() ?: process
        return StrategyBook(context.noBackupFilesDir,requireNotNull(scope).profileId,
            listOf(ticket.owner,ticket.revision,scope.sessionId,scope.generation,revision,consent?.consentGeneration,mode,boot).joinToString("|"),
            audit=audit)
    }

    suspend fun control(text: String): String {
        val action = text.trim().substringAfter(' ',"status").lowercase()
        val generation = consent()
        if (!current()) return "Periksa sesi aktif."
        if (generation==null && action !in setOf("hapus","cabut","nonaktif"))
            return "Memori aktif belum diizinkan atau tidak tersedia. Strategi dasar digunakan."
        return withCancellationSafeFallback("Memori strategi tidak tersedia.") {
            if (action in setOf("hapus","cabut","nonaktif")) book(generation).command(action,::current)
            else {
                var reply = "Sesi atau izin berubah."
                val grant = requireNotNull(generation)
                guarded(grant) { reply = book(grant).command(action) { current() && prefs.activeMemoryEnabled } }
                reply
            }
        }
    }

    suspend fun read(task: GoalFrame.Task, memory: Boolean, observer: LocalObserver?,
                     temporary: ReadStrategy = ReadStrategy(),
                     allowed: () -> Boolean): Countdown.Outcome? {
        val goal = if (task.op==GoalFrame.Op.POWER) ReadStrategy.Goal.BATTERY else ReadStrategy.Goal.STORAGE
        val strategy = ReadStrategy()
        val generation = if (memory && allowed()) consent() else null
        val book = generation?.let { withCancellationSafeFallback<StrategyBook?>(null) { book(it) } }
        val snapshot = book?.load()
        // The fresh-install seed supports the original per-Chat cooldown only.
        // A control change retires it, including delete before any learning.
        if (snapshot?.version==0L && !snapshot.enabled && current() && prefs.activeMemoryEnabled) {
            temporary.epoch = snapshot.owner
            return DeviceRoutes.perform(context,ticket,task,allowed,observer,temporary)
        }
        val state = snapshot?.takeIf { it.enabled }
        if (state!=null) strategy.select = {
            audit?.boundary?.invoke("read")
            try {
                book.preferred(state,goal) { allowed() && generationMatches(generation) }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }.also { strategy.preferred = it }
        }
        val outcome = DeviceRoutes.perform(context,ticket,task,allowed,observer,strategy)
        val probes = strategy.attempts
        val first = probes.firstOrNull()
        val failedHint = first!=null && first.first==strategy.preferred && first.second!=ReadStrategy.Status.VERIFIED
        val learned = outcome?.state==Countdown.State.VERIFIED && probes.size==2 &&
            probes.first().first.cost < probes.last().first.cost && probes.last().second==ReadStrategy.Status.VERIFIED
        if (state!=null && first!=null && (failedHint || learned) && allowed()) {
            audit?.boundary?.invoke("commit")
            withCancellationSafeFallback(Unit) {
                guarded(generation) {
                    fun valid() = allowed() && current() && prefs.activeMemoryEnabled
                    if (failedHint) book.invalidate(state,first.first,::valid)
                    else book.learn(state,probes.last().first,first.second,::valid)
                }
            }
        }
        return outcome
    }
}
