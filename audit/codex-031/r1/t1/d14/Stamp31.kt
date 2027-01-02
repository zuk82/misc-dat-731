package com.example.asu.chat

import android.app.Application
import com.example.asu.ExecutionControl
import com.example.asu.ExecutionControl.State
import com.example.asu.core.DeliveryAuthority
import com.example.asu.prefs.UserPrefs
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class Stamp31 {
    @Test fun durableSnapshot() {
        val app = RuntimeEnvironment.getApplication()
        UserPrefs(app).currentChatHistoryScope()
        val stamp = File(app.noBackupFilesDir, "dispatch-revision")
        val marker = File(app.noBackupFilesDir, "dispatch-changing")
        fun rotate() {
            ExecutionControl.change(app, State.ACTIVE, State.PAUSED)
            check(ExecutionControl.state(app) == State.PAUSED)
            ExecutionControl.change(app, State.PAUSED, State.ACTIVE)
            check(ExecutionControl.state(app) == State.ACTIVE)
        }
        rotate()
        val ticket = ExecutionControl.ticket(app)
        val good = stamp.readBytes()
        check(good.size == 36)
        val altered = good.clone().also { it[0] = (it[0].toInt() xor 1).toByte() }
        val badUtf8 = good.clone().also { it[0] = -1 }
        val variants = listOf("different" to altered, "malformed" to badUtf8,
            "truncated" to good.copyOf(35), "extra" to (good + 0.toByte()),
            "missing" to null, "marker" to good)
        for ((kind, bytes) in variants) {
            val window = checkNotNull(DeliveryAuthority.window())
            check(ExecutionControl.valid(app, ticket))
            val pending = checkNotNull(window.arm())
            try {
                if (bytes == null) check(stamp.delete()) else stamp.writeBytes(bytes)
                if (kind == "marker") check(marker.createNewFile())
                check(ExecutionControl.state(app) == State.STOPPED)
                check(!ExecutionControl.valid(app, ticket))
                check(!pending.take() && window.arm() == null)
            } finally {
                if (kind == "marker") check(marker.delete())
                stamp.writeBytes(good)
            }
            check(!pending.take() && window.arm() == null)
            println("STAMP $kind STOPPED stale=0")
        }
        val old = checkNotNull(DeliveryAuthority.window()?.arm())
        rotate()
        check(!ExecutionControl.valid(app, ticket) && !old.take())
        val next = checkNotNull(DeliveryAuthority.window())
        check(ExecutionControl.valid(app, ExecutionControl.ticket(app)))
        checkNotNull(next.arm()).let { check(it.take() && !it.take()) }
        println("STAMP rotate stale=0 fresh=1 replay=0")
    }
}
