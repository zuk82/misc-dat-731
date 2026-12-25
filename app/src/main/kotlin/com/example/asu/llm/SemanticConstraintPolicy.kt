package com.example.asu.llm

import com.example.asu.executor.DeveloperWorkspacePolicy
import com.example.asu.executor.ShellCommandPolicy
import com.example.asu.executor.ToolRegistry
import com.example.asu.policy.IntentContextMatcher
import com.example.asu.policy.QuotedContent
import java.util.Locale

internal enum class RequestedEffect {
    READ,
    OBSERVE,
    SEARCH,
    PREPARE_DRAFT,
    WRITE,
    MODIFY,
    DELETE,
    SEND,
    PUBLISH,
    PAYMENT,
    CAPTURE,
    PLAYBACK,
    OPEN_APP,
    OTHER;

    val isReadOnly: Boolean
        get() = this == READ || this == OBSERVE || this == SEARCH || this == PREPARE_DRAFT ||
            this == OPEN_APP
}

/**
 * Capability-level effects inferred from natural language. This is deliberately
 * verb/object based rather than a sentence list, so paraphrases share behavior.
 */
internal object SemanticConstraintPolicy {
    private const val READ_VERBS = """baca|bacakan|read|periksa|cek|check|sebutkan|lihat|lihatlah|inspect|list|daftar|tampilkan|tunjukkan|show|display|browse"""
    private const val READ_OBJECTS = """file|berkas|catatan|notes|note|kode|code|daftar|list|isi|content|perubahan|changes|status|log|folder|direktori|directory|data"""
    private const val SEARCH_VERBS = """cari\w*|mencari|search|find|telusuri|lookup|look\s+up"""
    private const val DRAFT_VERBS = """draf\w*|draft\w*|susun|ketikkan|ketik|tulis|write|prepare|siapkan|simpan\s+sebagai\s+draf|save\s+as\s+draft"""
    private const val WRITE_VERBS = """tulis|write|simpan|save|salin\w*|menyalin\w*|copy|buat\s+salinan|append|tambahkan|buatkan"""
    private const val MODIFY_VERBS = """ubah\w*|mengubah\w*|change|edit|update|perbarui|memperbarui|ganti|mengganti|terapkan\w*|apply|pindahkan\w*|memindahkan\w*|move|rename|pasang|install|rapikan|bereskan|organize|tidy|sort"""
    private const val DELETE_VERBS = """hapus|menghapus|delete|remove|erase|rm|rmdir|unlink"""
    private const val SEND_VERBS = """kirim\w*|mengirim\w*|send|sending|balas\w*|membalas|reply|forward|teruskan"""
    private const val PUBLISH_VERBS = """publish|publikasikan|terbitkan|posting|post|unggah|upload|commit|deploy|push"""
    private const val PAYMENT_VERBS = """bayar|membayar|bayarkan|transfer|checkout|beli|membeli|belikan|buy|purchase|order|memesan|pesan\s+sekarang"""
    private const val CAPTURE_VERBS = """foto|fotoin|memfoto|memfotoi|fotokan|jepret|menjepret|potret|memotret|swafoto|ambil\s+foto|take\s+(?:a\s+)?(?:photo|picture)|capture|shutter|rana"""
    private const val PLAYBACK_VERBS = """putar\w*|memutar\w*|mainkan\w*|memainkan\w*|setel\w*|menyetel\w*|dengarkan\w*|mendengarkan\w*|dengar|play|playing|listen|jeda|pause|stop|hentikan"""
    private const val OPEN_VERBS = """buka|bukakan|bukain|open|masuk|jalankan|launch|start"""

    private val readVerb = Regex("""(?i)\b(?:$READ_VERBS)\b""")
    private val readObject = Regex("""(?i)\b(?:$READ_OBJECTS)\b""")
    private val searchVerb = Regex("""(?i)\b(?:$SEARCH_VERBS)\b""")
    private val draftVerb = Regex("""(?i)\b(?:$DRAFT_VERBS)\b""")
    private val writeVerb = Regex("""(?i)\b(?:$WRITE_VERBS)\b""")
    private val modifyVerb = Regex("""(?i)\b(?:$MODIFY_VERBS)\b""")
    private val deleteVerb = Regex("""(?i)\b(?:$DELETE_VERBS)\b""")
    private val sendVerb = Regex("""(?i)\b(?:$SEND_VERBS)\b""")
    private val publishVerb = Regex("""(?i)\b(?:$PUBLISH_VERBS)\b""")
    private val paymentVerb = Regex("""(?i)\b(?:$PAYMENT_VERBS)\b""")
    private val captureVerb = Regex("""(?i)\b(?:$CAPTURE_VERBS)\b""")
    private val playbackVerb = Regex("""(?i)\b(?:$PLAYBACK_VERBS)\b""")
    private val openVerb = Regex("""(?i)\b(?:$OPEN_VERBS)\b""")
    private val negation = Regex("""(?i)\b(?:jangan|dont|don't|do\s+not|tanpa|without|tidak|never|no\s+need\s+to|tidak\s+perlu)\b""")
    private val negationBoundary = Regex(
        """(?i)\b(?:tetapi|tapi|namun|but|however|lalu|kemudian|then|setelah|after|sambil|while)\b|[.!?;,]"""
    )
    private val temporalRestriction = Regex("""(?i)\b(?:tunggu|sebelum|before|wait)\b""")
    private val cameraPreview = Regex("""(?i)\b(?:kamera|camera)\b.*\b(?:depan|belakang|front|rear|preview|pratinjau)\b|\b(?:depan|belakang|front|rear)\b.*\b(?:kamera|camera)\b""")
    private val translation = Regex("""(?i)\b(?:terjemahkan|terjemahin|translate|alihbahasakan)\b""")

    fun positiveEffects(raw: String): Set<RequestedEffect> {
        if (WhatsAppDraft.parse(raw) != null) return setOf(RequestedEffect.PREPARE_DRAFT, RequestedEffect.OPEN_APP)
        val text = QuotedContent.mask(raw)
        val result = linkedSetOf<RequestedEffect>()
        if (translation.containsMatchIn(text)) return result
        if (isCameraPreview(text)) result += RequestedEffect.OPEN_APP
        if (readVerb.containsMatchIn(text) && readObject.containsMatchIn(text)) {
            result += RequestedEffect.READ
            result += RequestedEffect.OBSERVE
        }
        if (searchVerb.containsMatchIn(text)) result += RequestedEffect.SEARCH
        if (draftVerb.containsMatchIn(text)) result += RequestedEffect.PREPARE_DRAFT
        if (writeVerb.containsMatchIn(text)) result += RequestedEffect.WRITE
        if (modifyVerb.containsMatchIn(text)) result += RequestedEffect.MODIFY
        if (deleteVerb.containsMatchIn(text)) result += RequestedEffect.DELETE
        if (sendVerb.containsMatchIn(text)) result += RequestedEffect.SEND
        if (publishVerb.containsMatchIn(text)) result += RequestedEffect.PUBLISH
        if (paymentVerb.containsMatchIn(text)) result += RequestedEffect.PAYMENT
        if (captureVerb.containsMatchIn(text)) result += RequestedEffect.CAPTURE
        if (playbackVerb.containsMatchIn(text)) result += RequestedEffect.PLAYBACK
        if (openVerb.containsMatchIn(text)) result += RequestedEffect.OPEN_APP
        if (result.isEmpty() && IntentContextMatcher.hasPositiveKeyword(text, "rapikan|bereskan|organize|tidy|sort")) {
            result += RequestedEffect.OTHER
        }
        result.removeAll(negativeEffects(raw))
        return result
    }

    fun negativeEffects(raw: String): Set<RequestedEffect> {
        if (WhatsAppDraft.parse(raw) != null) return setOf(RequestedEffect.SEND)
        val text = QuotedContent.mask(raw)
        val result = linkedSetOf<RequestedEffect>()
        // Scan negated windows. A window ends at a clause boundary or after a
        // short object phrase, so an unrelated earlier "jangan" cannot poison a
        // later positive objective.
        negation.findAll(text).forEach { match ->
            val tail = text.substring(match.range.last + 1)
            // "jangan lupa kirim ..." is a reminder, not a prohibition.
            if (tail.trimStart().startsWith("lupa", ignoreCase = true)) return@forEach
            val window = tail
                .split(negationBoundary, limit = 2)
                .first()
                .take(160)
            if (window.isBlank()) return@forEach
            effectsIn(window).forEach { result += it }
        }
        temporalRestriction.findAll(text).forEach { match ->
            val tail = text.substring(match.range.last + 1).take(100)
            if (playbackVerb.containsMatchIn(tail)) result += RequestedEffect.PLAYBACK
        }
        if (isCameraPreview(text) && temporalRestriction.containsMatchIn(text)) {
            result += RequestedEffect.CAPTURE
        }
        return result
    }

    fun actionsFor(effects: Set<RequestedEffect>): List<RequestedAction> = effects.mapNotNull { effect ->
        when (effect) {
            RequestedEffect.SEND -> RequestedAction.SEND_MESSAGE
            RequestedEffect.CAPTURE -> RequestedAction.CAPTURE_PHOTO
            RequestedEffect.SEARCH -> RequestedAction.SEARCH
            RequestedEffect.OPEN_APP -> RequestedAction.OPEN_APP
            RequestedEffect.PLAYBACK -> RequestedAction.PLAY_MEDIA
            RequestedEffect.READ, RequestedEffect.OBSERVE -> RequestedAction.OBSERVE
            RequestedEffect.PREPARE_DRAFT -> RequestedAction.SHOW_DRAFT
            RequestedEffect.WRITE, RequestedEffect.MODIFY, RequestedEffect.DELETE, RequestedEffect.PUBLISH,
            RequestedEffect.PAYMENT -> RequestedAction.OTHER
            RequestedEffect.OTHER -> RequestedAction.OTHER
        }
    }.distinct()

    fun isReadOnlyObjective(raw: String): Boolean {
        val effects = positiveEffects(raw)
        return effects.isNotEmpty() && effects.all { it.isReadOnly }
    }

    fun isTranslation(raw: String): Boolean = translation.containsMatchIn(QuotedContent.mask(raw))

    fun isCameraPreview(raw: String): Boolean = cameraPreview.containsMatchIn(QuotedContent.mask(raw))

    fun isDraftRequest(raw: String): Boolean {
        if (WhatsAppDraft.parse(raw) != null) return true
        val text = QuotedContent.mask(raw)
        return Regex("""(?i)\b(?:draf|draft)\b""").containsMatchIn(text) ||
            (draftVerb.containsMatchIn(text) && !sendVerb.containsMatchIn(text))
    }

    fun planEffects(action: String, target: String, details: String = ""): Set<RequestedEffect> {
        return when (action) {
            ToolRegistry.OPEN_APP -> setOf(RequestedEffect.OPEN_APP)
            ToolRegistry.OPEN_URI -> setOf(RequestedEffect.OPEN_APP, RequestedEffect.OTHER)
            ToolRegistry.OBSERVE_SCREEN, ToolRegistry.OBSERVE_NOTIFICATIONS ->
                setOf(RequestedEffect.OBSERVE, RequestedEffect.READ)
            ToolRegistry.WEB_SEARCH -> setOf(RequestedEffect.SEARCH, RequestedEffect.READ)
            ToolRegistry.WEB_OPEN -> setOf(RequestedEffect.READ, RequestedEffect.OBSERVE)
            ToolRegistry.READ_FILE, ToolRegistry.LIST_DIR -> setOf(RequestedEffect.READ)
            ToolRegistry.WRITE_FILE, ToolRegistry.APPEND_FILE -> setOf(RequestedEffect.WRITE, RequestedEffect.MODIFY)
            ToolRegistry.GIT -> gitEffects(details)
            ToolRegistry.RUN_TERMUX, ToolRegistry.RUN_TERMUX_SCRIPT -> shellEffects(target)
            ToolRegistry.RUN_TESTS -> setOf(RequestedEffect.OTHER)
            ToolRegistry.CLICK_TEXT, ToolRegistry.TAP_AT -> controlEffects(target)
            ToolRegistry.TYPE_TEXT -> setOf(RequestedEffect.PREPARE_DRAFT)
            ToolRegistry.SCROLL, ToolRegistry.SWIPE, ToolRegistry.GLOBAL_BACK -> setOf(RequestedEffect.OBSERVE)
            else -> setOf(RequestedEffect.OTHER)
        }
    }

    private fun controlEffects(target: String): Set<RequestedEffect> {
        val normalized = target.trim().lowercase(Locale.ROOT)
        val result = linkedSetOf<RequestedEffect>()
        if (normalized.isBlank()) return setOf(RequestedEffect.OTHER)
        if (normalized == "camerashutter" ||
            Regex("""(?i)\b(?:shutter|shutter button|capture|take photo|take picture|ambil foto|jepret|rana|tombol rana)\b""").containsMatchIn(normalized)
        ) {
            result += RequestedEffect.CAPTURE
        }
        if (Regex("""(?i)\b(?:kirim|kirimkan|send|balas|reply|submit|kirim sekarang|send now)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.SEND
        }
        if (Regex("""(?i)\b(?:hapus|delete|remove|erase|clear)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.DELETE
        }
        if (Regex("""(?i)\b(?:bayar|pay|payment|transfer|beli|buy|purchase|checkout|order|buat pesanan|konfirmasi pesanan)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.PAYMENT
        }
        if (Regex("""(?i)\b(?:publish|publikasikan|terbitkan|posting|post|unggah|upload|share|bagikan)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.PUBLISH
        }
        if (Regex("""(?i)\b(?:simpan|save|terapkan|apply|update|ubah|ganti|konfirmasi|confirm|selesai|done)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.MODIFY
            result += RequestedEffect.WRITE
        }
        if (Regex("""(?i)\b(?:putar|play|mainkan|setel|jeda|pause|stop|hentikan)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.PLAYBACK
        }
        if (Regex("""(?i)\b(?:cari|search|find|lookup|telusuri)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.SEARCH
        }
        if (result.isEmpty() && Regex("""(?i)\b(?:kembali|back|next|lanjut|berikutnya|sebelumnya|previous|tutup|close|batal|cancel|menu|home|beranda|chat|kontak|contacts|scroll|gulir)\b""").containsMatchIn(normalized)) {
            result += RequestedEffect.OBSERVE
        }
        // Unlabelled and generic controls are not navigation. They need safe
        // identification before a read-only mandate may act on them.
        if (result.isEmpty()) result += RequestedEffect.OTHER
        return result
    }

    /**
     * A typeText step is read-only only when the visible plan context explicitly
     * identifies it as a search. Typing into a document, message or form is a
     * mutation and must not ride a read-only mandate.
     */
    fun isClearlySearchTyping(target: String, details: String = "", description: String = ""): Boolean {
        val context = "$description $details".lowercase(Locale.ROOT)
        if (context.isBlank()) return false
        val search = Regex("""(?i)\b(?:cari|mencari|search|find|telusuri|lookup|pencarian|search\s+(?:box|field)|kolom\s+pencarian|kotak\s+pencarian)\b""")
        val writeContext = Regex("""(?i)\b(?:ketik|tulis|isi|body|komentar|comment|form|formulir|dokumen|document|catatan|note|judul|title|nama|name|email|password|sandi|bio|profil|profile)\b""")
        return search.containsMatchIn(context) && !writeContext.containsMatchIn(context)
    }

    fun isReadOnlyAction(action: String, target: String): Boolean {
        val t = target.lowercase(Locale.ROOT)
        return when (action) {
            "observeScreen", "observeNotifications", "readFile", "listDir", "webSearch", "webOpen" -> true
            "clickText", "tapAt" -> controlEffects(t).all { it.isReadOnly }
            "scroll", "swipe", "globalBack" -> true
            "runTermux", "runTermuxScript" -> ShellCommandPolicy.analyze(t).effect == ShellCommandPolicy.Effect.READ_ONLY
            "git" -> gitEffects(t).all { it.isReadOnly }
            else -> false
        }
    }

    private fun shellEffects(command: String): Set<RequestedEffect> = when (ShellCommandPolicy.analyze(command).effect) {
        ShellCommandPolicy.Effect.READ_ONLY -> setOf(RequestedEffect.READ)
        ShellCommandPolicy.Effect.MUTATING ->
            setOf(RequestedEffect.MODIFY, RequestedEffect.WRITE, RequestedEffect.DELETE, RequestedEffect.PUBLISH)
        ShellCommandPolicy.Effect.UNKNOWN -> setOf(RequestedEffect.OTHER)
    }

    private fun gitEffects(details: String): Set<RequestedEffect> {
        val command = details.trim().let {
            if (it.startsWith("confirm:", ignoreCase = true)) it.substringAfter(":").trim() else it
        }
        val parsed = DeveloperWorkspacePolicy.parseGitRequest(command)
            ?: return setOf(RequestedEffect.OTHER)
        return when {
            parsed.description.startsWith("git push") ->
                setOf(RequestedEffect.MODIFY, RequestedEffect.PUBLISH)
            parsed.mutatesRepository -> setOf(RequestedEffect.MODIFY)
            else -> setOf(RequestedEffect.READ)
        }
    }

    private fun effectsIn(window: String): Set<RequestedEffect> {
        val result = linkedSetOf<RequestedEffect>()
        if (sendVerb.containsMatchIn(window)) result += RequestedEffect.SEND
        if (captureVerb.containsMatchIn(window)) result += RequestedEffect.CAPTURE
        if (deleteVerb.containsMatchIn(window)) result += RequestedEffect.DELETE
        if (modifyVerb.containsMatchIn(window)) result += RequestedEffect.MODIFY
        if (writeVerb.containsMatchIn(window)) result += RequestedEffect.WRITE
        if (publishVerb.containsMatchIn(window)) result += RequestedEffect.PUBLISH
        if (paymentVerb.containsMatchIn(window)) result += RequestedEffect.PAYMENT
        if (playbackVerb.containsMatchIn(window)) result += RequestedEffect.PLAYBACK
        if (openVerb.containsMatchIn(window)) result += RequestedEffect.OPEN_APP
        if (searchVerb.containsMatchIn(window)) result += RequestedEffect.SEARCH
        return result
    }

    private fun isConsequentialControl(target: String): Boolean =
        Regex("""(?i)\b(?:kirim|send|balas|reply|hapus|delete|remove|bayar|pay|beli|buy|publish|terbitkan|unggah|upload|shutter|rana|capture|ambil\s+foto|simpan|save|terapkan|apply)\b""")
            .containsMatchIn(target)
}
