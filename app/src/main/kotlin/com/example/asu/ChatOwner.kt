package com.example.asu

import android.app.Application
import android.content.Context
import com.example.asu.core.ProcessLease

/** Android starts one default process per package and user. In particular
 * the secondary debug lease service must never start a second Chat owner. */
internal object ChatOwner {
    fun primary(context: Context): Boolean {
        val app = context.applicationContext
        return app !is Application || Application.getProcessName() == app.packageName
    }

    // Worker only. Never release or steal the OS lease after a timeout.
    fun acquire(context: Context): Boolean = primary(context) && runCatching {
        context.applicationContext !is Application || ProcessLease.acquire(context.noBackupFilesDir)
    }.getOrDefault(false)
}
