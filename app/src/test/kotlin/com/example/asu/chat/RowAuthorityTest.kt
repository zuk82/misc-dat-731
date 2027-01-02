package com.example.asu.chat

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.R
import com.example.asu.prefs.UserPrefs
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RowAuthorityTest {
    @Test fun currentOwner() = exercise("active")
    @Test fun switched() = exercise("switch")
    @Test fun rotated() = exercise("session")
    @Test fun revokedAndGranted() = exercise("aba")
    @Test fun recycled() = exercise("recycle")
    @Test fun editedWhileDiffPending() = exercise("edit")

    private fun exercise(change: String) {
        val ctl = Robolectric.buildActivity(AppCompatActivity::class.java)
        val host = ctl.get()
        val prefs = UserPrefs(host)
        requireNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        host.setTheme(R.style.Theme_Asu)
        ctl.setup()
        try {
            val f = ChatFragment()
            host.supportFragmentManager.beginTransaction().replace(android.R.id.content, f).commitNow()
            val rv = f.requireView().findViewById<RecyclerView>(R.id.chatRecyclerView)
            val adapter = rv.adapter as ChatAdapter
            val item = ChatMessage("SYNTHETIC_ROW", false)
            adapter.submitList(listOf(item))
            rv.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
            rv.layout(0, 0, 900, 1200)
            val row = rv.findViewHolderForAdapterPosition(0) as ChatAdapter.ViewHolder
            val clip = host.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val previous = clip.primaryClip
            check(row.tvMessage.performClick())
            check(row.rowActions!!.visibility == View.VISIBLE)
            when (change) {
                "switch" -> check(prefs.selectChatHistoryProfile(UUID.randomUUID().toString()))
                "session" -> check(prefs.rotateChatHistorySession())
                "aba" -> { prefs.remoteReasoning = false; prefs.remoteReasoning = true }
                "recycle" -> adapter.onViewRecycled(row)
                "edit" -> adapter.submitList(listOf(item.copy(text = "edited")))
            }
            row.btnCopy!!.performClick()
            row.btnShare!!.performClick()
            val chooser = shadowOf(host).nextStartedActivity
            if (change == "active") {
                check(clip.primaryClip!!.getItemAt(0).text == item.text)
                check(chooser.action == Intent.ACTION_CHOOSER)
                @Suppress("DEPRECATION")
                val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                check(inner.action == Intent.ACTION_SEND && inner.getStringExtra(Intent.EXTRA_TEXT) == item.text)
                check(shadowOf(host).nextStartedActivity == null)
            } else {
                check(clip.primaryClip == previous && chooser == null)
            }
        } finally {
            ctl.pause().stop().destroy()
        }
    }
}
