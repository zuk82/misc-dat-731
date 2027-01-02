package com.example.asu.core

/** Keep the existing search invalidation interval. Local receivers also
 * have to abandon any still-unconsumed offer before a control can change. */
internal object ControlWrite {
    inline fun <T> changing(write: () -> T): T =
        DeliveryAuthority.changing { SearchPublication.changing(write) }
}
