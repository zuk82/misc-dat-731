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
        status.text = "Draf artikel Kenari"
        publish.text = "Terbitkan"
        publish.setOnClickListener {
            clicks++
            when (intent.getStringExtra("effect")) {
                "none" -> Unit
                "wrong" -> status.text = "Artikel Melati terbit"
                "delay" -> status.postDelayed({ status.text = "Artikel Kenari terbit" }, 100)
                else -> status.text = "Artikel Kenari terbit"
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
