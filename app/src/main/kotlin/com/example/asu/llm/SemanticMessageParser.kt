package com.example.asu.llm

import com.example.asu.policy.QuotedContent
import java.util.Locale
import com.example.asu.identity.RecipientAddress

internal data class SemanticMessage(
    val payload: String = "",
    val recipient: String = "",
    val draft: Boolean = false
) {
    // A display name stays a reference, never an authorization to dispatch.
    val address: String? get() = RecipientAddress.key(recipient)
    val identity: String get() = address ?: recipient.trim()
}

/**
 * Extracts message data without letting the payload become an instruction or
 * part of the recipient. Quoted content is preserved byte-for-byte as user data.
 */
internal object SemanticMessageParser {
    private val phoneAfterPreposition = Regex(
        """(?i)\b(?:ke|kepada|to|for|untuk)\s+([+＋(（\p{Nd}][\p{Nd}\p{Z}\p{Pd}\p{Cf}()（）.\t +＋]*)(?=\s*(?:[,;:!?]|dari\b|via\b|lewat\b|di\b|$))"""
    )
    private val addressedRecipient = Regex(
        """(?i)\b(?:ke|kepada|to|for|untuk)\s+(@[\p{L}\p{N}_.-]+|[\w.+-]+@[\w.-]+\.[\p{L}]{2,}|\+?[0-9]{7,15})(?=\s|[,;:!?]|$)"""
    )
    private val recipientAfterPreposition = Regex(
        """(?i)\b(?:ke|kepada|to|for|untuk)\s+([\p{L}][\p{L}\p{N} ._'-]{0,40}?)(?=\s+(?:pesan|message|text|the\b|dengan|bahwa|dari|from|lewat|via|di|pakai|menggunakan|through|using|on|in|setelah|after|sebelum|before)\b|[,.;:!?]|$)"""
    )
    private val recipientAfterSend = Regex(
        """(?i)\b(?:kirim(?:kan)?|send)\s+(?:ke\s+|kepada\s+|to\s+)([\p{L}][\p{L}\p{N} ._'-]{0,40}?)(?=\s+(?:the\s+)?(?:text|message|pesan)\b|[,.;!?]|$)"""
    )
    private val recipientBeforeMessage = Regex(
        """(?i)\b(?:kirim(?:kan)?|send)\s+([\p{L}][\p{L}\p{N} ._'-]{0,40}?)\s+(?:the\s+)?(?:text|message|pesan)\b"""
    )
    private val payloadWithoutQuotes = Regex(
        """(?i)\b(?:pesan|message|text)\s+(?:berisi\s+|isi\s+)?(.+?)\s+(?:ke|kepada|to|for|untuk)\s+(.+?)(?:\s+(?:dari|from)\s+.*)?$"""
    )
    private val payloadAfterRecipient = Regex(
        """(?i)\b(?:kirim(?:kan)?|send)\s+[\p{L}][\p{L}\p{N} ._'-]{0,40}?\s+(?:the\s+)?(?:text|message|pesan)\s+(.+)$"""
    )

    fun parse(raw: String): SemanticMessage {
        WhatsAppDraft.parse(raw)?.let { return SemanticMessage(it.payload, it.recipient, true) }
        val quoted = QuotedContent.segments(raw).firstOrNull()
        val masked = QuotedContent.mask(raw)
        val payload = quoted?.content?.trim().orEmpty().ifEmpty {
            payloadWithoutQuotes.find(masked)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }.ifEmpty {
            payloadAfterRecipient.find(masked)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }
        val phone = phoneAfterPreposition.find(masked)?.groupValues?.get(1)?.trim()?.trimEnd('.')
        val recipient = phone?.takeIf { RecipientAddress.phone(it) != null }.orEmpty()
            .ifEmpty { if (phone == null) addressedRecipient.find(masked)?.groupValues?.getOrNull(1).orEmpty() else "" }
            .ifEmpty { recipientAfterPreposition.find(masked)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            .ifEmpty { recipientAfterSend.find(masked)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            .ifEmpty { recipientBeforeMessage.find(masked)?.groupValues?.getOrNull(1)?.trim().orEmpty() }
            .trimEnd('?', '.', '!', ',', ';')
        val draft = SemanticConstraintPolicy.isDraftRequest(raw)
        return SemanticMessage(payload, recipient, draft)
    }

    fun isMessageCommand(raw: String): Boolean {
        if (WhatsAppDraft.parse(raw) != null) return true
        val text = QuotedContent.mask(raw).lowercase(Locale.ROOT)
        return Regex("""\b(?:kirim|kirimkan|send|balas|reply|ketikkan|tulis|write)\b""").containsMatchIn(text) &&
            (QuotedContent.segments(raw).isNotEmpty() ||
                Regex("""\b(?:pesan|message|text|draf|draft)\b""").containsMatchIn(text))
    }
}
