package com.example.asu.core

import android.content.Context

/** Runtime bridge for launching the user-facing voice interaction without a package cycle. */
fun interface VoiceInteractionLauncher {
    fun launch(context: Context): Boolean
}

object VoiceInteractionLauncherRegistry {
    @Volatile
    var launcher: VoiceInteractionLauncher? = null

    fun launch(context: Context): Boolean = launcher?.launch(context) == true
}
