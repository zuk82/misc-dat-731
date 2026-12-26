package asu.sim
import java.util.UUID

internal data class RoutingState(val pinned: Component?, val excluded: String?,
                                 val failed: Offer?, val pending: Offer?)
internal data class SavedStep(val step: Step,val attempts: Int,val verified: Boolean,val routing: RoutingState)
internal data class FlowState(val paused: Boolean,val cancelled: Boolean,val steps: List<SavedStep>,
                              val requirements: Map<UUID, Validation> = emptyMap())
