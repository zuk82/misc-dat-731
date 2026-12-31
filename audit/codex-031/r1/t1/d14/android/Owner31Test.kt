package com.example.asu

import android.content.*
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.ExecutionControl.State
import com.example.asu.core.DeliveryAuthority
import com.example.asu.prefs.UserPrefs
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Test

class Owner31Test {
    @Test fun owner() {
        val args = InstrumentationRegistry.getArguments()
        check(args.getString("fixture") == "disposable31")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        check(ChatOwner.acquire(ctx))
        val phase = args.getString("phase")
        val before = ctx.getSharedPreferences("probe31", Context.MODE_PRIVATE)
        if (phase == "restart") {
            check(before.contains("old") && before.getInt("pid", -1) != Process.myPid())
            check(ExecutionControl.state(ctx) == State.STOPPED)
            check(!ExecutionControl.valid(ctx, ExecutionControl.Ticket(
                checkNotNull(before.getString("old", null)), before.getString("owner", null))))
            println("IPC31 restart stopped stale=0")
            return
        }
        check(phase == "live" && !before.contains("old"))
        check(ExecutionControl.state(ctx) == State.ACTIVE)
        checkNotNull(UserPrefs(ctx).currentChatHistoryScope())
        val queue = ArrayBlockingQueue<IBinder>(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) { check(queue.offer(service)) }
            override fun onServiceDisconnected(name: ComponentName) {}
        }
        check(ctx.bindService(Intent(ctx, ControlPeer31::class.java), connection, Context.BIND_AUTO_CREATE))
        try {
            val binder = checkNotNull(queue.poll(10, TimeUnit.SECONDS))
            fun request(code: Int): Int {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                try {
                    check(binder.transact(code, data, reply, 0))
                    reply.readException()
                    return reply.readInt().also { check(it != Process.myPid()) }
                } finally { data.recycle(); reply.recycle() }
            }
            val peer = request(31)
            for (code in listOf(31,32,34)) {
                val window = checkNotNull(DeliveryAuthority.window())
                val initial = ExecutionControl.ticket(ctx)
                check(ExecutionControl.valid(ctx, initial))
                val offered = checkNotNull(window.arm())
                check(request(code) == peer)
                check(offered.take() == (code == 31) && !offered.take())
                when (code) {
                    31 -> check(ExecutionControl.valid(ctx, initial))
                    32 -> {
                        check(ExecutionControl.state(ctx) == State.PAUSED)
                        check(request(33) == peer && ExecutionControl.state(ctx) == State.PAUSED)
                        ExecutionControl.change(ctx, State.PAUSED, State.ACTIVE)
                        check(ExecutionControl.state(ctx) == State.ACTIVE)
                        check(!ExecutionControl.valid(ctx, initial) && window.arm() == null)
                    }
                    34 -> {
                        check(ExecutionControl.state(ctx) == State.STOPPED && !ExecutionControl.valid(ctx, initial))
                        check(before.edit().putString("old", initial.revision).putString("owner", initial.owner)
                            .putInt("pid", Process.myPid()).commit())
                    }
                }
                println("IPC31 code=$code owner=${Process.myPid()} peer=$peer")
            }
        } finally { ctx.unbindService(connection) }
    }
}
