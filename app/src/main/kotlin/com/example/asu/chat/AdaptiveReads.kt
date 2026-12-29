package com.example.asu.chat

import android.content.Context
import android.provider.Settings
import com.example.asu.ExecutionControl
import com.example.asu.llm.GoalFrame
import com.example.asu.memory.AppDatabase
import com.example.asu.memory.ActiveMemoryControlEntity
import com.example.asu.prefs.ChatHistoryScope
import com.example.asu.prefs.UserPrefs

/** Short-lived session. This never chooses a task or expands the eligible method set. */
internal class AdaptiveReads(
    private val context: Context, private val db: AppDatabase, private val prefs: UserPrefs,
    private val scope: ChatHistoryScope?, private val ticket: ExecutionControl.Ticket
) {
    private companion object {
        // Missing boot identity means the memo cannot be reused across processes.
        val process = java.util.UUID.randomUUID().toString()
    }
    private val revision = prefs.remoteRevision
    private val mode = com.example.asu.monitor.ModeStore(context).get()
    private fun current() = scope != null && prefs.currentChatHistoryScope()==scope &&
        ExecutionControl.valid(context,ticket) && ticket.owner!=null && revision==prefs.remoteRevision &&
        mode==com.example.asu.monitor.ModeStore(context).get()
    private suspend fun consent() = withCancellationSafeFallback<ActiveMemoryControlEntity?>(null) {
        if (!current() || !prefs.activeMemoryEnabled) null else
            db.memoryControlDao().strategyConsent()?.takeIf { it.enabled && it.consentGeneration>0 }
    }
    private fun book(consent: ActiveMemoryControlEntity?): StrategyBook {
        val boot = Settings.Global.getInt(context.contentResolver,Settings.Global.BOOT_COUNT,-1)
            .takeIf { it>=0 }?.toString() ?: process
        return StrategyBook(context.noBackupFilesDir,requireNotNull(scope).profileId,
            listOf(ticket.owner,ticket.revision,scope.sessionId,scope.generation,revision,consent?.consentGeneration,mode,boot).joinToString("|"),
            defaultEnabled=(consent?.updatedAt ?: 0L)>0)
    }

    suspend fun control(text: String): String {
        val action = text.trim().substringAfter(' ',"status").lowercase()
        val generation = consent()
        if (!current()) return "Periksa sesi aktif."
        if (generation==null && action !in setOf("hapus","cabut","nonaktif"))
            return "Memori aktif belum diizinkan atau tidak tersedia. Strategi dasar digunakan."
        return withCancellationSafeFallback("Memori strategi tidak tersedia.") {
            book(generation).command(action,::current)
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
        if (snapshot?.version==0L && !snapshot.enabled && current() && prefs.activeMemoryEnabled)
            return DeviceRoutes.perform(context,ticket,task,allowed,observer,temporary)
        val state = snapshot?.takeIf { it.enabled }
        if (state!=null && current() && prefs.activeMemoryEnabled) strategy.preferred = state.pick(goal)
        val outcome = DeviceRoutes.perform(context,ticket,task,allowed,observer,strategy)
        val probes = strategy.attempts
        val first = probes.firstOrNull()
        if (state!=null && first!=null && first.first==strategy.preferred &&
            first.second!=ReadStrategy.Status.VERIFIED && allowed() && consent()==generation) {
            book.invalidate(state,first.first) { allowed() && current() && prefs.activeMemoryEnabled }
        }
        if (state!=null && outcome?.state==Countdown.State.VERIFIED && probes.size==2 &&
            probes.first().first.cost < probes.last().first.cost && allowed() && consent()==generation) {
            book.learn(state,probes.last().first,probes.first().second) { allowed() && current() && prefs.activeMemoryEnabled }
        }
        return outcome
    }
}
