package asu.sim

/** The trusted caller resolves one immutable target revision before routing. */
enum class Outcome { DOCUMENT_VISIBLE, AUDIO_PLAYING, VIDEO_PLAYING, MAP_VISIBLE,
    DRAFT_VISIBLE, PAGE_VISIBLE, RESULTS_VISIBLE, PANEL_VISIBLE, SENT_ONLY, APP_ACTIVE }
enum class Task(val expected: Outcome) {
    VIEW_PDF(Outcome.DOCUMENT_VISIBLE), PLAY_AUDIO(Outcome.AUDIO_PLAYING),
    PLAY_VIDEO(Outcome.VIDEO_PLAYING), SHOW_MAP(Outcome.MAP_VISIBLE),
    DRAFT_MESSAGE(Outcome.DRAFT_VISIBLE), OPEN_WEB(Outcome.PAGE_VISIBLE),
    SEARCH_WEB(Outcome.RESULTS_VISIBLE), SHOW_SETTINGS(Outcome.PANEL_VISIBLE), OPEN_APP(Outcome.APP_ACTIVE)
}
class Target(val task: Task, val format: String, val document: DocId? = null,
             val revision: java.util.UUID = java.util.UUID.randomUUID()) {
    init {
        require(when(task) {
            Task.VIEW_PDF -> format == "application/pdf" && document != null
            Task.PLAY_AUDIO -> format.matches(Regex("audio/[a-z0-9.+-]+"))
            Task.PLAY_VIDEO -> format.matches(Regex("video/[a-z0-9.+-]+"))
            Task.SHOW_MAP -> format == "place"
            Task.DRAFT_MESSAGE -> format == "draft"
            Task.OPEN_WEB -> format == "https"
            Task.SEARCH_WEB -> format == "query"
            Task.SHOW_SETTINGS -> format == "panel"
            Task.OPEN_APP -> format == "launcher"
        })
        require(task == Task.VIEW_PDF || document == null)
    }
}
enum class Boundary { LOCAL, OTHER_APP, NETWORK }
enum class ExtraEffect { NONE, WRITE_FILE, SEND_MESSAGE, CHANGE_SETTING, UNKNOWN }
// Live planning identity only. Checkpoints store receipts/failures, never an approval ticket.
data class InstallationStamp(val uid: Int, val version: Long, val updatedAt: Long,
                             val requiredPermission: String?, val firstInstalledAt: Long = 0L)

data class Offer(val id: Component, val task: Task, val format: String,
    val boundary: Boundary, val proof: Outcome = task.expected,
    val extra: ExtraEffect = ExtraEffect.NONE, val allowed: Boolean = true,
    val minApi: Int = 1, val maxApi: Int = Int.MAX_VALUE,
    val policyApproval: Boolean = false,
    val installation: InstallationStamp? = null) {
    fun matches(t: Target): Boolean = task == t.task && (format == t.format ||
        (format == "audio/*" && task == Task.PLAY_AUDIO) ||
        (format == "video/*" && task == Task.PLAY_VIDEO))
    fun compatible(t: Target, api: Int): Boolean {
        if (task != t.task || api !in minApi..maxApi || extra != ExtraEffect.NONE) return false
        if (proof != task.expected && proof != Outcome.SENT_ONLY) return false
        if (task == Task.SHOW_SETTINGS && boundary != Boundary.LOCAL) return false
        if (task == Task.DRAFT_MESSAGE && boundary == Boundary.NETWORK) return false
        if ((task == Task.SEARCH_WEB || task == Task.OPEN_WEB) && boundary != Boundary.NETWORK) return false
        return matches(t)
    }
    fun needsApproval() = policyApproval || boundary == Boundary.NETWORK ||
        (task == Task.DRAFT_MESSAGE && boundary == Boundary.OTHER_APP)
}

// A handler rescan and a revocable grant check are independent requirements.
// Keep only these bits across restarts, never a predicate or its last result.
internal enum class Validation {
    NONE, HANDLER, GRANT, BOTH;

    fun union(other: Validation): Validation = when {
        this == other || other == NONE -> this
        this == NONE -> other
        else -> BOTH
    }
}

/** Per-turn snapshot. The caller rechecks permissions and target revision each time. */
class Inventory internal constructor(
    val target: Target, val api: Int, val accessible: Boolean, offers: List<Offer>,
    internal val validation: Validation, internal val confirmLive: (() -> Boolean)?
) {
    constructor(target: Target, api: Int, accessible: Boolean, offers: List<Offer>) :
        this(target, api, accessible, offers, Validation.NONE, null)
    internal constructor(target: Target, api: Int, accessible: Boolean, offers: List<Offer>,
                         confirmLive: (() -> Boolean)?) :
        this(target, api, accessible, offers,
            if (confirmLive == null) Validation.NONE else Validation.GRANT, confirmLive)
    internal val entries = offers.distinct()
    internal fun filtered(keep: (Offer) -> Boolean) =
        Inventory(target, api, accessible, entries.filter(keep), validation, confirmLive)
}
enum class Gate { READY, APPROVAL, CHOOSE, ASK_ALTERNATIVE, PERMISSION, UNAVAILABLE,
    CONFLICT, STALE, CHECK_RESULT, OBSERVED, CANCELLED }
class Route internal constructor(val gate: Gate, val target: Target, val options: List<Offer> = emptyList(),
                                 val reason: Reason? = null) {
    val simulation get() = true
}
class Receipt internal constructor(val target: Target, val offer: Offer) {
    val simulation get() = true
}
class Observation(val receipt: Receipt, val target: Target, val component: Component, val outcome: Outcome)

class Registry(private val target: Target, explicit: Component? = null,
               private val preferred: Component? = null) {
    private var pinned = explicit
    private var excludedPackage: String? = null
    private var failed: Offer? = null
    private var ticket: Route? = null
    private var approved: Route? = null
    internal var required = Validation.NONE
        private set

    internal fun requireChecks(checks: Validation) {
        required = required.union(checks)
    }

    // A later inventory may strengthen a contract, but cannot erase one.
    private fun accepts(env: Inventory): Boolean {
        if (env.target !== target || env.api < 1) return false
        requireChecks(env.validation)
        return env.accessible && required == env.validation &&
            (required == Validation.NONE || env.confirmLive != null)
    }

    internal fun validInput(env: Inventory) = accepts(env) && env.confirmLive?.invoke() != false
    private var pending: Receipt? = null
    private var terminal: Gate? = null

    internal fun memory() = RoutingState(pinned,excludedPackage,failed,pending?.offer)
    internal fun restore(state: RoutingState): Receipt? {
        pinned = state.pinned
        excludedPackage = state.excluded
        failed = state.failed
        pending = state.pending?.let { Receipt(target,it) }
        return pending
    }

    private fun select(env: Inventory): Route {
        terminal?.let { return Route(it,target) }
        pending?.let { return Route(Gate.CHECK_RESULT,target,listOf(it.offer)) }
        if (env.target !== target || env.api < 1) return Route(Gate.STALE,target)
        if (!accepts(env)) return Route(Gate.PERMISSION,target)
        val candidates = env.entries.filter { o ->
            o.matches(target) && (pinned == null || pinned == o.id) && o.id.pkg != excludedPackage
        }
        val groups = candidates.groupBy { it.id }
        // Exact and wildcard records may coexist only if their policies agree.
        val conflicts = groups.filterValues { rows ->
            rows.map { it.copy(format=target.format) }.distinct().size > 1
        }
        val usable = groups.filterKeys { it !in conflicts }.values.map { rows ->
            rows.firstOrNull { it.format == target.format } ?: rows.first()
        }.filter { it.compatible(target,env.api) }
        val eligible = usable.filter { it.allowed }
        if (eligible.isEmpty()) return Route(when {
            conflicts.isNotEmpty() -> Gate.CONFLICT
            usable.isNotEmpty() -> Gate.PERMISSION
            pinned != null -> Gate.ASK_ALTERNATIVE
            else -> Gate.UNAVAILABLE
        },target)
        val pool = eligible.filterNot { it.id == failed?.id }.ifEmpty { eligible }
        val ranked = pool.sortedWith(compareBy<Offer> { it.boundary.ordinal }
            .thenBy { it.proof == Outcome.SENT_ONLY }.thenBy { it.id != preferred }
            .thenBy { it.id.pkg }.thenBy { it.id.activity })
        val best = ranked.first()
        val peers = ranked.filter { it.boundary == best.boundary && it.proof == best.proof }
        if (best.boundary != Boundary.LOCAL && peers.size > 1 && best.id != preferred)
            return Route(Gate.CHOOSE,target,peers)
        val reason = when(best.id) {
            pinned -> Reason.EXPLICIT
            preferred -> Reason.PREFERENCE
            else -> Reason.RANK
        }
        val widerFallback = failed?.let { old ->
            best.id != old.id && best.boundary != Boundary.LOCAL && pinned == null
        } ?: false
        return Route(if (best.needsApproval() || widerFallback) Gate.APPROVAL else Gate.READY,
            target,listOf(best),reason)
    }
    private fun invalidate() { ticket = null; approved = null }
    fun plan(env: Inventory): Route {
        invalidate()
        return select(env).also { ticket = it }
    }
    fun choose(route: Route, id: Component, env: Inventory): Route? {
        if (ticket !== route || route.gate != Gate.CHOOSE || route.options.none { it.id == id }) return null
        pinned = id
        return plan(env)
    }
    // Only on explicit user intent to switch apps. Exclude the entire package.
    fun anotherApp(env: Inventory): Route {
        if (pending != null || terminal != null) return select(env)
        val prior = pinned ?: ticket?.options?.singleOrNull()?.id ?: failed?.id
        if (prior != null) {
            excludedPackage = prior.pkg
            pinned = null
        }
        return plan(env)
    }
    fun approve(route: Route): Boolean {
        if (ticket !== route || route.gate != Gate.APPROVAL) return false
        approved = route
        return true
    }
    internal fun canPrepare(route: Route, approving: Boolean): Boolean {
        if (route !== ticket || pending != null || terminal != null) return false
        return if (approving) route.gate == Gate.APPROVAL
        else route.gate == Gate.READY || approved === route
    }
    fun simulate(route: Route, env: Inventory): Receipt? {
        if (!canPrepare(route, false)) return null
        val live = select(env)
        val old = route.options.single()
        invalidate()
        val current = live.options.singleOrNull() ?: return null
        if (live.gate != route.gate) return null
        // Never transfer a live ticket to another installation, including a missing stamp.
        if (old.installation != current.installation) return null
        // A vanished local handler may be replaced only by an equivalent local one.
        if (old != current && !(pinned == null && route.gate == Gate.READY &&
            old.boundary == Boundary.LOCAL && current.boundary == Boundary.LOCAL &&
            old.proof == current.proof && env.entries.none { it.id == old.id && it.task == target.task }))
            return null
        if (env.confirmLive?.invoke() == false) return null
        return Receipt(target,current).also { pending = it }
    }
    fun observe(e: Observation): Boolean {
        if (terminal != null) return false
        val r = pending ?: return false
        if (e.receipt !== r || e.target !== target || e.component != r.offer.id ||
            e.outcome != target.task.expected || r.offer.proof != e.outcome) return false
        pending = null
        terminal = Gate.OBSERVED
        invalidate()
        return true
    }
    // A timeout is not evidence of non-dispatch. Only a trusted fixture supplies this event.
    fun confirmedNotSent(r: Receipt): Boolean {
        if (terminal != null || pending !== r) return false
        failed = r.offer
        pending = null
        invalidate()
        return true
    }
    fun cancel() {
        if (terminal == null) terminal = Gate.CANCELLED
        invalidate()
    }
}
