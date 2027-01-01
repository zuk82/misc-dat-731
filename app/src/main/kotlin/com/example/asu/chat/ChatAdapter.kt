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

/** Created at acceptance, never on bind. ControlWrite retires this epoch before
 * profile/session changes, revoke, STOP and permission changes, including ABA. */
class MessageBinding internal constructor() {
    private val window = com.example.asu.core.DeliveryAuthority.window()
    internal fun current() = window?.current() == true
    internal fun take() = window?.arm()?.take() == true
}

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val id: Long = System.nanoTime(),
    val binding: MessageBinding = MessageBinding(),
)

/**
 * Adapter Chat. Balasan aSu berupa teks (markdown sederhana dirapikan) dengan tombol
 * Suara, Salin, dan Bagikan di bawah tiap pesan, seperti aplikasi chat AI pada umumnya.
 */
class ChatAdapter(
    private val onSpeak: (String, MessageBinding) -> Unit = { _, _ -> },
    private val onCopy: (String, MessageBinding) -> Unit = { _, _ -> },
    private val onShare: (String, MessageBinding) -> Unit = { _, _ -> },
) : ListAdapter<ChatMessage, ChatAdapter.ViewHolder>(DiffCallback) {

    // AsyncListDiffer may still expose the previous row after edit or clear.
    private var requested: List<ChatMessage>? = null
    override fun submitList(list: List<ChatMessage>?) = submitList(list, null)
    override fun submitList(list: List<ChatMessage>?, commitCallback: Runnable?) {
        requested = list
        super.submitList(list, commitCallback)
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        internal var bound: ChatMessage? = null
        internal fun unbind() {
            bound = null
            tvMessage.text = ""
            tvMessage.setOnClickListener(null)
            rowActions?.visibility = View.GONE
            btnSpeak?.setOnClickListener(null)
            btnCopy?.setOnClickListener(null)
            btnShare?.setOnClickListener(null)
        }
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

    override fun onViewRecycled(holder: ViewHolder) {
        holder.unbind()
        super.onViewRecycled(holder)
    }

    override fun onViewAttachedToWindow(holder: ViewHolder) {
        if (holder.bound?.binding?.current() != true) holder.unbind()
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.unbind()
        val item = getItem(position)
        if (!item.binding.current()) return
        holder.bound = item
        fun valid(): Boolean {
            val index = holder.bindingAdapterPosition
            return holder.bound === item && holder.itemView.isAttachedToWindow &&
                requested?.getOrNull(index) === item && item.binding.current()
        }
        fun dispatch(callback: (String, MessageBinding) -> Unit) {
            if (valid()) callback(item.text, item.binding)
            else if (holder.bound === item) holder.unbind()
        }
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
            if (!valid()) return@setOnClickListener holder.unbind()
            val actions = holder.rowActions ?: return@setOnClickListener
            actions.visibility = if (actions.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        holder.btnSpeak?.setOnClickListener { dispatch(onSpeak) }
        holder.btnCopy?.setOnClickListener { dispatch(onCopy) }
        holder.btnShare?.setOnClickListener { dispatch(onShare) }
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
