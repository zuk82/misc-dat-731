package com.example.asu.chat

import com.example.asu.awareness.ConversationHistoryContextPolicy
import com.example.asu.memory.MessageEntity

/** Backward-compatible chat facade over the provider-neutral conversation policy. */
internal object ChatHistoryContextBuilder {
    fun resolveFollowUp(messages: List<MessageEntity>, currentText: String): String =
        ConversationHistoryContextPolicy.resolveFollowUp(messages, currentText)

    fun build(messages: List<MessageEntity>, currentText: String): String =
        ConversationHistoryContextPolicy.build(messages, currentText)
}
