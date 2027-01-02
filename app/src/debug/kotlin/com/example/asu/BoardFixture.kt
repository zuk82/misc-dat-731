package com.example.asu

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Disposable in-memory board. Never posts to a service or to another application. */
class BoardFixture : Activity() {
    private val status by lazy { TextView(this) }
    private val publish by lazy { Button(this) }
    var clicks = 0
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status.text = getString(R.string.board_draft)
        publish.text = getString(R.string.board_publish)
        publish.setOnClickListener {
            clicks++
            when (intent.getStringExtra("effect")) {
                "none" -> Unit
                "wrong" -> status.text = getString(R.string.board_wrong)
                "delay" -> status.postDelayed({ status.text = getString(R.string.board_done) }, 100)
                else -> status.text = getString(R.string.board_done)
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(status)
            addView(publish)
        })
    }
    fun click(label: String) = publish.text == label && publish.performClick()
    fun read() = listOf(status.text.toString(), publish.text.toString())
}
