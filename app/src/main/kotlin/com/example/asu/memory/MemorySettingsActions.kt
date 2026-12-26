package com.example.asu.memory

import com.example.asu.prefs.ChatHistoryScope
import java.security.MessageDigest

/**
 * Result of a destructive memory action. The UI reports exactly this, so a skipped or
 * failed deletion can never be shown as a success.
 */
sealed interface MemoryActionOutcome {
    /** The intended row(s) were removed; [rows] is the affected count. */
    data class Deleted(val rows: Int) : MemoryActionOutcome

    /** Nothing matched: the row is already gone. Not a success. */
    data object NotFound : MemoryActionOutcome

    /** The rendered owner is no longer current; nothing was touched. */
    data object ScopeChanged : MemoryActionOutcome

    /** The database rejected the operation; nothing was reported as removed. */
    data object Failed : MemoryActionOutcome
}

/** What the memory settings page is allowed to render. */
sealed interface MemorySettingsView {
    /** A snapshot owned by [scope]. Facts are already filtered to that owner. */
    data class Ready(val scope: ChatHistoryScope, val facts: List<FactEntity>) : MemorySettingsView

    /** No usable owner: show a stable placeholder, no facts, no destructive action. */
    data object Unavailable : MemorySettingsView

    /** The owner of the loaded snapshot is gone: the snapshot must not be shown or acted on. */
    data object Stale : MemorySettingsView
}

/**
 * Presentation/action coordinator for the memory settings surfaces.
 *
 * Both settings screens render a snapshot owned by one immutable [ChatHistoryScope] and must
 * act on that same owner. Re-resolving the profile at execution time would let a stale page
 * delete another profile's memory, so every action carries the rendered scope and the
 * manager rejects the operation if that scope is no longer current.
 */
class MemorySettingsActions(
    private val memory: ActiveMemoryManager,
    private val currentScope: () -> ChatHistoryScope?
) {
    /** Deterministic race seam between the Room read and the freshness recheck. */
    internal var afterFactsRead: suspend () -> Unit = {}

    /**
     * Loads the snapshot for the current owner. Without an owner the answer is
     * [MemorySettingsView.Unavailable] and no query is issued, so quarantine and other
     * profiles' rows can never appear on this page.
     */
    suspend fun loadFacts(limit: Int): MemorySettingsView {
        val scope = currentScope()?.takeIf { it.profileId.isNotBlank() }
            ?: return MemorySettingsView.Unavailable
        val facts = try {
            memory.getFactsForScope(scope.profileId, limit.coerceIn(1, MAX_FACTS))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return MemorySettingsView.Unavailable
        }
        afterFactsRead()
        if (currentScope() != scope) return MemorySettingsView.Stale
        val prefix = taskMemoryPrefix(scope)
        return MemorySettingsView.Ready(
            scope,
            facts.filter { fact ->
                fact.category != ActiveMemoryManager.Categories.TASK_MEMORY ||
                    (fact.source == ActiveMemoryManager.Provenance.D_ATTESTED_ACTION &&
                        fact.factKey.startsWith(prefix))
            }
        )
    }

    /** Deletes one key from the profile the page was rendered for. */
    suspend fun deleteFact(renderedScope: ChatHistoryScope, key: String): MemoryActionOutcome =
        runOutcome { memory.deleteMemoryForScope(renderedScope, key) }

    /** Clears the memory of the profile the page was rendered for. */
    suspend fun clearAll(renderedScope: ChatHistoryScope): MemoryActionOutcome =
        runOutcome { memory.clearMemoriesForScope(renderedScope) }

    suspend fun isStillCurrent(renderedScope: ChatHistoryScope): Boolean =
        currentScope() == renderedScope

    private suspend fun runOutcome(action: suspend () -> Int?): MemoryActionOutcome = try {
        when (val rows = action()) {
            null -> MemoryActionOutcome.ScopeChanged
            0 -> MemoryActionOutcome.NotFound
            else -> MemoryActionOutcome.Deleted(rows)
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        MemoryActionOutcome.Failed
    }

    private fun taskMemoryPrefix(scope: ChatHistoryScope): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((scope.profileId + ":" + scope.sessionId + ":" + scope.generation).toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }.take(24)
        return "verified_action_${digest}_"
    }

    private companion object {
        const val MAX_FACTS = 200
    }
}
