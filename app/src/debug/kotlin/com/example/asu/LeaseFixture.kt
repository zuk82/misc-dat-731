package com.example.asu

import android.app.Service
import android.content.Intent
import android.os.Binder
import com.example.asu.data.JobLease

/** A non-exported, debug-only lease owner. No command execution or access to a user job. */
class LeaseFixture : Service() {
    private var lease: java.io.Closeable? = null

    override fun onBind(intent: Intent): Binder {
        lease = checkNotNull(JobLease.acquire(this, TOKEN))
        return Binder().apply { attachInterface(null, "lease." + android.os.Process.myPid()) }
    }

    override fun onDestroy() {
        lease?.close()
        super.onDestroy()
    }

    companion object { const val TOKEN = "fixture-lease-014" }
}
