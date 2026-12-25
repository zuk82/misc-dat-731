package com.example.asu.core

import android.content.Context

/** Narrow battery/situation read contract for local deterministic capabilities. */
interface DeviceAwarenessPort {
    suspend fun batteryReply(): String
}

/** The application composition root supplies the awareness implementation. */
object DeviceAwarenessRegistry {
    @Volatile
    private var factory: ((Context) -> DeviceAwarenessPort)? = null

    fun register(factory: (Context) -> DeviceAwarenessPort) {
        this.factory = factory
    }

    fun create(context: Context): DeviceAwarenessPort? =
        factory?.invoke(context.applicationContext)

    fun unregister() {
        factory = null
    }
}
