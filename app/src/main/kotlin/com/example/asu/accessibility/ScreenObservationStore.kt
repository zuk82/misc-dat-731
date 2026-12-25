package com.example.asu.accessibility

import android.os.SystemClock
import com.example.asu.observe.BoundedContent
import com.example.asu.policy.Redactor
import com.example.asu.observe.UiElementSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Observasi layar sesaat untuk closed-loop UI automation.
 *
 * Snapshot hanya disimpan di RAM, dibatasi ukuran dan umur, dan hanya dikumpulkan setelah
 * planner secara eksplisit membuka jendela observasi. Isi layar tidak pernah ditulis ke log
 * atau database dari komponen ini.
 */
internal data class ScreenSnapshot(
    val sequence: Long,
    val capturedAtElapsedMs: Long,
    val packageName: String,
    val lines: List<String>,
    val elements: List<UiElementSnapshot> = emptyList(),
    val correlation: ScreenObservationStore.Correlation? = null
)

object ScreenObservationStore {
    /** Bounds of a coordinate tap whose effect is not yet known. Kept only in RAM. */
    private data class UncertainCoordinateTap(
        val packageName: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val resourceId: String,
        val role: String,
        val className: String,
        val text: String,
        val contentDescription: String,
        val enabled: Boolean,
        val checked: Boolean,
        val selected: Boolean,
        val taskId: String,
        val markedAtElapsedMs: Long
    )

    private var uncertainCoordinateTap: UncertainCoordinateTap? = null
    const val UNCERTAIN_TAP_GUARD_TTL_MS = 600_000L
    private const val UNCERTAIN_TAP_GUARD_PADDING_PX = 8

    /**
     * Record the exact actionable element grounded by the pre-action snapshot.
     * A tap result that becomes RESULT_UNKNOWN blocks this element's full bounds,
     * not just the original center coordinate.
     */
    internal fun markUncertainCoordinateTap(
        snapshot: ScreenSnapshot?,
        foregroundPackage: String,
        x: Int,
        y: Int,
        taskId: String,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean = synchronized(stateLock) {
        if (snapshot == null || foregroundPackage.isBlank() ||
            !snapshot.packageName.equals(foregroundPackage, ignoreCase = true)
        ) return@synchronized false
        val age = nowElapsedMs - snapshot.capturedAtElapsedMs
        if (age !in 0L..5_000L) return@synchronized false
        val element = snapshot.elements.firstOrNull {
            it.packageName.equals(foregroundPackage, ignoreCase = true) &&
                it.actionable && it.right > it.left && it.bottom > it.top &&
                it.centerX == x && it.centerY == y
        } ?: return@synchronized false
        uncertainCoordinateTap = UncertainCoordinateTap(
            packageName = foregroundPackage,
            left = element.left,
            top = element.top,
            right = element.right,
            bottom = element.bottom,
            resourceId = element.resourceId,
            role = element.role,
            className = element.className,
            text = element.text,
            contentDescription = element.contentDescription,
            enabled = element.enabled,
            checked = element.checked,
            selected = element.selected,
            taskId = taskId,
            markedAtElapsedMs = nowElapsedMs
        )
        true
    }

    /** Reject coordinate taps anywhere inside (or just around) the unresolved element bounds. */
    internal fun isInsideUncertainCoordinateTap(
        foregroundPackage: String,
        x: Int,
        y: Int,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean = synchronized(stateLock) {
        val guard = uncertainCoordinateTap ?: return@synchronized false
        val age = nowElapsedMs - guard.markedAtElapsedMs
        if (age !in 0L..UNCERTAIN_TAP_GUARD_TTL_MS) {
            uncertainCoordinateTap = null
            return@synchronized false
        }
        // A query from another foreground package must not erase the unresolved guard.
        if (!guard.packageName.equals(foregroundPackage, ignoreCase = true)) {
            return@synchronized false
        }
        x in (guard.left - UNCERTAIN_TAP_GUARD_PADDING_PX)..(guard.right + UNCERTAIN_TAP_GUARD_PADDING_PX) &&
            y in (guard.top - UNCERTAIN_TAP_GUARD_PADDING_PX)..(guard.bottom + UNCERTAIN_TAP_GUARD_PADDING_PX)
    }

    /**
     * Reconcile only when fresh inspection proves the original control disappeared,
     * changed identity/state, or the foreground package transitioned. Merely obtaining
     * another snapshot is not enough to authorize a repeat of an unresolved action.
     */
    internal fun reconcileUncertainCoordinateTap(
        snapshot: ScreenSnapshot?,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean = synchronized(stateLock) {
            val guard = uncertainCoordinateTap ?: return@synchronized true
            if (snapshot == null) return@synchronized false
            val snapshotAge = nowElapsedMs - snapshot.capturedAtElapsedMs
            if (snapshotAge !in 0L..5_000L) return@synchronized false
            if (!snapshot.packageName.equals(guard.packageName, ignoreCase = true)) {
                uncertainCoordinateTap = null
                return@synchronized true
            }
            val originalStillPresent = snapshot.elements.any { element ->
                if (!element.packageName.equals(guard.packageName, ignoreCase = true)) return@any false
                val sameIdentity = if (guard.resourceId.isNotBlank()) {
                    element.resourceId == guard.resourceId
                } else {
                    element.role == guard.role &&
                        element.className == guard.className &&
                        element.left == guard.left && element.top == guard.top &&
                        element.right == guard.right && element.bottom == guard.bottom &&
                        element.text == guard.text &&
                        element.contentDescription == guard.contentDescription
                }
                sameIdentity && element.actionable && element.enabled == guard.enabled &&
                    element.checked == guard.checked && element.selected == guard.selected
            }
            if (!originalStillPresent) uncertainCoordinateTap = null
            !originalStillPresent
        }

    internal fun clearUncertainCoordinateTap() {
        synchronized(stateLock) { uncertainCoordinateTap = null }
    }

    const val REQUEST_WINDOW_MS = 10_000L
    const val SNAPSHOT_TTL_MS = 12_000L
    const val MAX_LINES = 48
    const val MAX_LINE_CHARS = 160
    const val MAX_ELEMENTS = 160
    const val MAX_ELEMENT_TEXT_CHARS = BoundedContent.LIMIT
    const val DEFAULT_AWAIT_TIMEOUT_MS = 8_000L

    private val stateLock = Any()
    private var sequence = 0L
    private var generation = 0L
    private var requestUntilElapsedMs = 0L
    private var latestSnapshot: ScreenSnapshot? = null
    private val snapshotUpdates = MutableStateFlow<ScreenSnapshot?>(null)

    // Negative tokens identify requests. Positive values identify published snapshots.
    private var requestedAt = 0L
    private var lastEvent = -1L
    private val eventKeys = mutableSetOf<Triple<Int, Int, String>>()
    private var correlation: Correlation? = null
    internal data class Correlation(val task: String, val step: String, val operation: java.util.UUID, val attempt: Int)

    internal fun requestFor(task: String, step: String, operation: java.util.UUID, attempt: Int): Long =
        synchronized(stateLock) {
            requestObservation().also {
                correlation = Correlation(task, step, operation, attempt)
            }
        }

    internal fun current(token: Long) = synchronized(stateLock) {
        token == -generation && requestUntilElapsedMs != 0L
    }

    internal fun event(at: Long, now: Long, type: Int, window: Int, pkg: String): Long? =
        synchronized(stateLock) {
            if (at < 0 || currentObservationGeneration(now) == null || at < requestedAt || at < lastEvent ||
                now - at !in 0L until SNAPSHOT_TTL_MS) return@synchronized null
            if (at != lastEvent) eventKeys.clear()
            lastEvent = at
            if (eventKeys.size >= 64 || !eventKeys.add(Triple(type, window, pkg.take(160)))) return@synchronized null
            latestSnapshot = null
            snapshotUpdates.value = null
            generation
        }

    /** Membuka jendela baru tanpa menggunakan bukti dari request sebelumnya. */
    fun requestObservation(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long =
        synchronized(stateLock) {
            generation += 1L
            latestSnapshot = null
            snapshotUpdates.value = null
            requestUntilElapsedMs = nowElapsedMs + REQUEST_WINDOW_MS
            requestedAt = nowElapsedMs
            lastEvent = -1L
            eventKeys.clear()
            correlation = null
            -generation
        }

    /**
     * Capture generation saat event Accessibility diterima, bukan saat traversal selesai.
     * Event lama yang tertahan debounce/traversal tidak boleh dipublikasikan untuk request baru.
     */
    internal fun currentObservationGeneration(
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Long? = synchronized(stateLock) {
        generation.takeIf { nowElapsedMs in requestedAt..requestUntilElapsedMs && requestUntilElapsedMs != 0L }
    }

    fun isObservationRequested(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        synchronized(stateLock) {
            requestUntilElapsedMs != 0L && nowElapsedMs <= requestUntilElapsedMs
        }

    /** Preserve loss of evidence even if a snapshot is bounded more than once. */
    internal fun boundContent(node: UiElementSnapshot): UiElementSnapshot {
        val bounded = BoundedContent(node.text, node.contentDescription, node.contentComplete)
        return node.copy(text = bounded.text, contentDescription = bounded.description,
            contentComplete = bounded.complete)
    }

    internal fun publish(
        packageName: String,
        rawLines: Collection<String>,
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        expectedGeneration: Long? = null,
        rawElements: Collection<UiElementSnapshot> = emptyList()
    ): Long? {
        val publishingGeneration = synchronized(stateLock) {
            val requested = expectedGeneration ?: generation
            if (requested != generation || requestUntilElapsedMs == 0L ||
                nowElapsedMs !in requestedAt..requestUntilElapsedMs || packageName.isBlank()
            ) return null
            requested
        }

        val safeLines = rawLines.asSequence()
            // Neutralize control characters AND Unicode line separators (U+0085 NEL,
            // U+2028 LS, U+2029 PS). Java multiline regex treats these as line boundaries,
            // so leaving them in screen text would let a single UI string forge multiple
            // "lines" (e.g. a fake MUSIC_SESSION_STATE token) inside the observation.
            .map { it.replace(Regex("[\\u0000-\\u001F\\u0085\\u2028\\u2029]"), " ").replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotBlank() }
            .map { Redactor.redactLarge(it).take(MAX_LINE_CHARS) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_LINES)
            .toList()

        val safeElements = rawElements.asSequence()
            .filter { it.visible && it.packageName.isNotBlank() }
            .take(MAX_ELEMENTS)
            .map { raw ->
                val element = boundContent(raw)
                val text = Redactor.redactLarge(element.text).take(MAX_ELEMENT_TEXT_CHARS)
                val description = Redactor.redactLarge(element.contentDescription).take(MAX_ELEMENT_TEXT_CHARS)
                element.copy(
                    id = Redactor.redact(element.id).take(40),
                    packageName = Redactor.redact(element.packageName).take(120),
                    role = element.role.take(40),
                    className = element.className.take(160),
                    text = text,
                    contentDescription = description,
                    contentComplete = rawElements.size < MAX_ELEMENTS && element.contentComplete && text == element.text &&
                        description == element.contentDescription,
                    resourceId = Redactor.redact(element.resourceId).take(180)
                )
            }
            .toList()

        return synchronized(stateLock) {
            // Re-check after sanitization: requestObservation()/clear() may have run meanwhile.
            if (publishingGeneration != generation || requestUntilElapsedMs == 0L ||
                nowElapsedMs !in requestedAt..requestUntilElapsedMs
            ) return null

            val nextSequence = ++sequence
            latestSnapshot = ScreenSnapshot(
                sequence = nextSequence,
                capturedAtElapsedMs = nowElapsedMs,
                packageName = Redactor.redact(packageName).take(120),
                lines = safeLines,
                elements = safeElements,
                correlation = correlation
            )
            snapshotUpdates.value = latestSnapshot
            nextSequence
        }
    }

    internal fun latest(nowElapsedMs: Long = SystemClock.elapsedRealtime()): ScreenSnapshot? =
        synchronized(stateLock) {
            val snapshot = latestSnapshot ?: return@synchronized null
            val age = nowElapsedMs - snapshot.capturedAtElapsedMs
            snapshot.takeIf { age >= 0L && age < SNAPSHOT_TTL_MS }
        }

    internal fun latestAfter(
        previousSequence: Long,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): ScreenSnapshot? = synchronized(stateLock) {
        if (previousSequence < 0 && !current(previousSequence)) null
        else latest(nowElapsedMs)?.takeIf { it.sequence > previousSequence }
    }

    /**
     * Event-driven wait: publish() completes the waiter as soon as the Accessibility service
     * has captured a quiet-period snapshot. No polling loop or fixed sleep is used here.
     */
    internal suspend fun awaitNewerThan(
        previousSequence: Long,
        timeoutMs: Long = DEFAULT_AWAIT_TIMEOUT_MS,
        clock: () -> Long = SystemClock::elapsedRealtime
    ): ScreenSnapshot? {
        val timeout = timeoutMs.coerceIn(1L, REQUEST_WINDOW_MS)
        if (previousSequence < 0 && !current(previousSequence)) return null
        val found = withTimeoutOrNull(timeout) {
            snapshotUpdates.first { snapshot ->
                snapshot != null && snapshot.sequence > previousSequence
            }
        }
        return synchronized(stateLock) {
            found?.takeIf {
                it === latestSnapshot && (previousSequence >= 0 || current(previousSequence)) &&
                    clock() - it.capturedAtElapsedMs in 0L until SNAPSHOT_TTL_MS
            }
        }
    }

    /** Menutup jendela, invalider generation tertunda, dan membuang teks layar sementara. */
    fun clear() = invalidate(true)

    internal fun invalidate(resetGuard: Boolean = false) {
        synchronized(stateLock) {
            generation += 1L
            requestUntilElapsedMs = 0L
            latestSnapshot = null
            if (resetGuard) uncertainCoordinateTap = null
            correlation = null
            eventKeys.clear()
            snapshotUpdates.value = null
        }
    }

    internal fun clearForTest() {
        synchronized(stateLock) {
            invalidate(true)
            sequence = 0L
        }
    }
}
