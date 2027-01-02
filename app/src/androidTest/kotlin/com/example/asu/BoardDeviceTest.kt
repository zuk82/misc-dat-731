package com.example.asu

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Test

class BoardDeviceTest {
    @Test fun isolatedBoard() = runBlocking {
        val inst = InstrumentationRegistry.getInstrumentation()
        val app = inst.targetContext
        for (effect in listOf("success", "none", "wrong", "delay", "cancel", "missing", "denied", "disabled", "delete", "rotate")) {
            val board = inst.startActivitySync(Intent(app, BoardFixture::class.java)
                .putExtra("effect", effect).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as BoardFixture
            try {
                boardPipeline(app, effect, {
                    var lines = emptyList<String>()
                    inst.runOnMainSync { lines = board.read() }
                    lines
                }, { label ->
                    var ok = false
                    inst.runOnMainSync { ok = board.click(label) && board.clicks == 1 }
                    ok
                })
            } finally {
                inst.runOnMainSync { board.finish() }
                inst.waitForIdleSync()
            }
        }
    }
}
