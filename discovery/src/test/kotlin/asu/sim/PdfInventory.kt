package asu.sim

// Reuse the original read-only PDF inventory and retain exact document identity.
fun Reader.asOffer(): Offer? {
    if (Operation.VIEW !in operations || needsWrite || !mime.equals("application/pdf",true)) return null
    val scope = when(effect) {
        Effect.LOCAL_READ -> Boundary.LOCAL
        Effect.EXTERNAL_READ -> Boundary.OTHER_APP
        else -> return null
    }
    return Offer(id,Task.VIEW_PDF,"application/pdf",scope,
        if (proof == Proof.DOCUMENT_VISIBLE) Outcome.DOCUMENT_VISIBLE else Outcome.SENT_ONLY,
        allowed=authorized,minApi=minApi,maxApi=maxApi)
}
fun Download.pdfTarget(now: Long): Target? =
    if (complete && mime.equals("application/pdf",true) && now >= 0 && now < grantUntil)
        Target(Task.VIEW_PDF,"application/pdf",id) else null


// The existing PDF dialogue can pass its selected DocId and refreshed Frame here.
fun Frame.pdfInventory(target: Target, api: Int): Inventory {
    require(target.task == Task.VIEW_PDF)
    val current = rows.filter { it.id === target.document }.distinct().singleOrNull()
    val accessible = canRead && current?.pdfTarget(now) != null
    return Inventory(target,api,accessible,apps.mapNotNull { it.asOffer() })
}
