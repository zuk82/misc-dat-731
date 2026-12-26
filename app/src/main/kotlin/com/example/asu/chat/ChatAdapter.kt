package com.example.asu.chat

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.asu.R

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val id: Long = System.nanoTime(),
)

/**
 * Adapter Chat. Balasan aSu berupa teks (markdown sederhana dirapikan) dengan tombol
 * Suara, Salin, dan Bagikan di bawah tiap pesan, seperti aplikasi chat AI pada umumnya.
 */
class ChatAdapter(
    private val onSpeak: (String) -> Unit = {},
    private val onCopy: (String) -> Unit = {},
    private val onShare: (String) -> Unit = {},
) : ListAdapter<ChatMessage, ChatAdapter.ViewHolder>(DiffCallback) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvMessage: TextView = view.findViewById(R.id.tvMessage)
        val rowActions: View? = view.findViewById(R.id.rowMsgActions)
        val btnSpeak: View? = view.findViewById(R.id.btnMsgSpeak)
        val btnCopy: View? = view.findViewById(R.id.btnMsgCopy)
        val btnShare: View? = view.findViewById(R.id.btnMsgShare)
    }

    override fun getItemViewType(position: Int): Int {
        return if (getItem(position).isUser) 1 else 0
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val layoutId = if (viewType == 1) R.layout.item_chat_user else R.layout.item_chat_ai
        val view = LayoutInflater.from(parent.context).inflate(layoutId, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        holder.rowActions?.visibility = View.GONE
        holder.tvMessage.setOnClickListener(null)
        holder.tvMessage.isClickable = false
        holder.tvMessage.setTextIsSelectable(false)

        if (item.isUser) {
            holder.tvMessage.text = item.text
            return
        }

        holder.tvMessage.text = MarkdownText.render(item.text)
        val hasText = item.text.isNotBlank()
        holder.tvMessage.isClickable = hasText
        holder.tvMessage.contentDescription = if (hasText) {
            "Pesan aSu. Ketuk untuk menampilkan tindakan."
        } else {
            "Pesan aSu"
        }
        holder.tvMessage.setOnClickListener {
            val actions = holder.rowActions ?: return@setOnClickListener
            actions.visibility = if (actions.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        holder.btnSpeak?.setOnClickListener { onSpeak(item.text) }
        holder.btnCopy?.setOnClickListener { onCopy(item.text) }
        holder.btnShare?.setOnClickListener { onShare(item.text) }
    }

    companion object {
        val DiffCallback = object : DiffUtil.ItemCallback<ChatMessage>() {
            override fun areItemsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: ChatMessage, newItem: ChatMessage): Boolean {
                return oldItem == newItem
            }
        }
    }
}

/** Perapi markdown sederhana: judul, **tebal**, `kode`, blok kode, dan butir daftar. */
object MarkdownText {
    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^\\s*[-*]\\s+(.*)$")
    private const val FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(source: String): CharSequence {
        val out = SpannableStringBuilder()
        var inCode = false
        val lines = source.split("\n")
        for ((index, line) in lines.withIndex()) {
            if (line.trimStart().startsWith("```")) {
                inCode = !inCode
                continue
            }
            val start = out.length
            if (inCode) {
                out.append(line)
                out.setSpan(TypefaceSpan("monospace"), start, out.length, FLAGS)
                out.setSpan(BackgroundColorSpan(0x22808080), start, out.length, FLAGS)
            } else {
                val heading = HEADING.matchEntire(line)
                val bullet = BULLET.matchEntire(line)
                if (heading != null) {
                    appendInline(out, heading.groupValues[2])
                    val level = heading.groupValues[1].length
                    out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, FLAGS)
                    val size = when (level) {
                        1 -> 1.3f
                        2 -> 1.2f
                        else -> 1.1f
                    }
                    out.setSpan(RelativeSizeSpan(size), start, out.length, FLAGS)
                } else if (bullet != null) {
                    out.append("• ")
                    appendInline(out, bullet.groupValues[1])
                } else {
                    appendInline(out, line)
                }
            }
            if (index < lines.lastIndex) out.append("\n")
        }
        return out
    }

    private fun appendInline(out: SpannableStringBuilder, text: String) {
        var i = 0
        while (i < text.length) {
            if (text.startsWith("**", i)) {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val s = out.length
                    appendInline(out, text.substring(i + 2, end))
                    out.setSpan(StyleSpan(Typeface.BOLD), s, out.length, FLAGS)
                    i = end + 2
                    continue
                }
            }
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val s = out.length
                    out.append(text.substring(i + 1, end))
                    out.setSpan(TypefaceSpan("monospace"), s, out.length, FLAGS)
                    out.setSpan(BackgroundColorSpan(0x22808080), s, out.length, FLAGS)
                    i = end + 1
                    continue
                }
            }
            out.append(text[i])
            i++
        }
    }
}
