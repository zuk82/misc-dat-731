package asu.sim

enum class Operation { VIEW, EDIT }
enum class Effect { LOCAL_READ, EXTERNAL_READ, WRITE, UPLOAD, UNKNOWN }
enum class Proof { SENT_ONLY, DOCUMENT_VISIBLE }
data class Reader(
    val id: Component, val effect: Effect, val proof: Proof,
    val operations: Set<Operation> = setOf(Operation.VIEW),
    val mime: String = "application/pdf", val minApi: Int = 1,
    val maxApi: Int = Int.MAX_VALUE, val needsWrite: Boolean = false,
    val authorized: Boolean = true
)
data class Request(
    val selected: Boolean, val readable: Boolean, val api: Int,
    val mime: String = "application/pdf", val explicit: Component? = null,
    val preferred: Component? = null, val operation: Operation = Operation.VIEW
)
enum class Status {
    SELECT_DOCUMENT, UNSUPPORTED, NEED_READ, NEED_PERMISSION, ASK_ALTERNATIVE,
    UNAVAILABLE, PRIVACY_CHOICE, CONFLICT, PLANNED, CHECK_RESULT, OBSERVED
}
data class Decision(val status: Status, val options: List<Component> = emptyList(),
                    val reason: Reason? = null) {
    val simulation get() = true
}
fun plan(q: Request, inventory: List<Reader>): Decision {
    if (q.operation != Operation.VIEW || !q.mime.equals("application/pdf", true) || q.api < 1)
        return Decision(Status.UNSUPPORTED)
    if (!q.selected) return Decision(Status.SELECT_DOCUMENT)
    if (!q.readable) return Decision(Status.NEED_READ)
    val scope = inventory.distinct().filter { q.explicit == null || it.id == q.explicit }
    if (scope.groupBy { it.id }.any { it.value.size > 1 }) return Decision(Status.CONFLICT)
    val compatible = scope.filter {
        q.operation in it.operations && it.mime.equals(q.mime, true) &&
            q.api in it.minApi..it.maxApi && !it.needsWrite &&
            it.effect in setOf(Effect.LOCAL_READ, Effect.EXTERNAL_READ)
    }
    val valid = compatible.filter { it.authorized }
    if (valid.isEmpty()) return Decision(when {
        compatible.isNotEmpty() -> Status.NEED_PERMISSION
        q.explicit != null -> Status.ASK_ALTERNATIVE
        else -> Status.UNAVAILABLE
    })
    val ranked = valid.sortedWith(compareBy<Reader> { it.effect != Effect.LOCAL_READ }
        .thenBy { it.proof != Proof.DOCUMENT_VISIBLE }.thenBy { it.id != q.preferred }
        .thenBy { it.id.pkg }.thenBy { it.id.activity })
    val best = ranked.first()
    val peers = ranked.filter { it.effect == best.effect && it.proof == best.proof }
    if (best.effect == Effect.EXTERNAL_READ && peers.size > 1 && best.id != q.preferred)
        return Decision(Status.PRIVACY_CHOICE, peers.map { it.id })
    return Decision(Status.PLANNED, listOf(best.id), when {
        q.explicit != null -> Reason.EXPLICIT
        best.id == q.preferred -> Reason.PREFERENCE
        else -> Reason.RANK
    })
}

// One serial simulation per selected document. Identity binds a receipt to this attempt.
class Attempt internal constructor(val target: Component, val proof: Proof)
class Simulation(private val request: Request) {
    private var pending: Attempt? = null
    private var observed = false
    fun evaluate(current: List<Reader>, readable: Boolean = request.readable): Decision {
        val sent = pending ?: return plan(request.copy(readable = readable), current)
        return Decision(if (observed) Status.OBSERVED else Status.CHECK_RESULT, listOf(sent.target))
    }
    fun simulateSend(current: List<Reader>, readable: Boolean): Attempt? {
        val decision = evaluate(current, readable)
        if (decision.status != Status.PLANNED) return null
        val target = decision.options.single()
        return Attempt(target, current.first { it.id == target }.proof).also { pending = it }
    }
    fun observe(receipt: Attempt, component: Component, selectedDocumentVisible: Boolean): Boolean {
        if (receipt !== pending || receipt.target != component ||
            receipt.proof != Proof.DOCUMENT_VISIBLE || !selectedDocumentVisible) return false
        observed = true
        return true
    }
}
