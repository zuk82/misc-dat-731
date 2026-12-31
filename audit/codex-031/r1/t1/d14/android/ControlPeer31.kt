package com.example.asu

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Parcel
import android.os.Process
import com.example.asu.ExecutionControl.State
import com.example.asu.core.ProcessLease

/** Installed only on a disposable, private test tree. No input payload, no grant. */
class ControlPeer31 : Service() {
    override fun onBind(intent: Intent) = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code !in 31..34) return super.onTransact(code, data, reply, flags)
            check(reply != null && Binder.getCallingUid() == Process.myUid())
            check(Binder.getCallingPid() != Process.myPid())
            val ctx = this@ControlPeer31
            check(!ChatOwner.primary(ctx) && !ChatOwner.acquire(ctx))
            check(!ProcessLease.acquire(ctx.noBackupFilesDir))
            check(ExecutionControl.state(ctx) == State.STOPPED)
            when (code) {
                32 -> ExecutionControl.change(ctx, State.ACTIVE, State.PAUSED)
                33 -> {
                    // Ask the provider directly to verify server-side refusal too.
                    val uri = android.net.Uri.parse("content://${ctx.packageName}.chat.control")
                    check(ctx.contentResolver.call(uri, "ACTIVE", "PAUSED", null) == null)
                }
                34 -> ExecutionControl.change(ctx, State.ACTIVE, State.STOPPED)
            }
            reply.writeNoException()
            reply.writeInt(Process.myPid())
            return true
        }
    }
}
