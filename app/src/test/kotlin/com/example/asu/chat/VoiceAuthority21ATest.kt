package com.example.asu.chat

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.appcompat.app.AppCompatActivity
import com.example.asu.ExecutionControl
import com.example.asu.R
import com.example.asu.core.DeliveryAuthority
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class VoiceAuthority21ATest {
    @Test fun staleLaunchersAndDirectCallbacks() {
        val ctl = Robolectric.buildActivity(AppCompatActivity::class.java)
        val host = ctl.get()
        host.setTheme(R.style.Theme_Asu)
        ctl.setup()
        shadowOf(host.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val prefs = UserPrefs(host)
        val original = checkNotNull(prefs.currentChatHistoryScope())
        var uses = 0
        val c = VoiceCapture()
        val registry = host.activityResultRegistry
        fun launch(): VoiceCapture.Request {
            lateinit var request: VoiceCapture.Request
            c.begin(host, host, registry) { request = it }
            check(request.live())
            return request
        }
        val old = launch()
        val fresh = launch()
        old.result("stale") { uses++ }
        check(!old.live() && fresh.live())
        c.cancel()
        fresh.result("cancelled") { uses++ }
        for (kind in listOf("profile","session","aba","regrant","cancel","stop")) {
            val req = launch()
            req.dialog(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)) { uses++ }
            val code = checkNotNull(shadowOf(host).nextStartedActivityForResult).requestCode
            when (kind) {
                "profile" -> check(prefs.selectChatHistoryProfile(UUID.randomUUID().toString()))
                "session" -> check(prefs.rotateChatHistorySession())
                "aba" -> {
                    val a = prefs.recoveryScope()!!
                    check(prefs.selectChatHistoryProfile(original.profileId))
                    check(prefs.selectChatHistoryProfile(a.profileId))
                }
                "regrant" -> { prefs.remoteReasoning = false; prefs.remoteReasoning = true }
                "stop" -> ExecutionControl.change(host, ExecutionControl.State.ACTIVE, ExecutionControl.State.STOPPED)
                "cancel" -> c.cancel()
            }
            val data = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("stale"))
            repeat(2) { registry.dispatchResult(code,Activity.RESULT_OK,data) }
            check(uses == 0)
        }
        ctl.pause().stop().destroy()
    }

    @Test fun retiredActivityAndFragmentDoNotConsume() {
        val ctl = Robolectric.buildActivity(AppCompatActivity::class.java)
        val host = ctl.get()
        host.setTheme(R.style.Theme_Asu)
        ctl.setup()
        shadowOf(host.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val f = ChatFragment()
        host.supportFragmentManager.beginTransaction().replace(android.R.id.content,f).commitNow()
        val capture = VoiceCapture()
        lateinit var prior: VoiceCapture.Request
        capture.begin(host,f.viewLifecycleOwner,host.activityResultRegistry) { prior = it }
        host.supportFragmentManager.beginTransaction().remove(f).commitNow()
        check(!prior.live())
        prior.result("old") { error("retired view") }
        capture.begin(host,host,host.activityResultRegistry) { prior = it }
        ctl.pause().stop().destroy()
        check(!prior.live())
        prior.result("old") { error("retired activity") }
        capture.cancel()
    }

    @Test fun authorityBetweenCheckAndTake() {
        var uses = 0
        val listener = object : ChatOrchestratorListener by NoopChatListener {
            override fun readyForResult() = true
            override fun onSearchReady(speech: Boolean, take: () -> String?): Boolean {
                DeliveryAuthority.revoke()
                if (take()!=null) uses++
                return false
            }
        }
        runBlocking {
            val h = SearchHandoff { true }
            check(!h.send { h.offer(listener,false,"value",it) })
        }
        check(uses == 0)
    }
}
