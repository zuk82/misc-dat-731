package com.example.asu.llm

import com.example.asu.policy.QuotedContent
import java.util.Locale

internal enum class RequestIntentType {
    ACTION_REQUEST,
    INFORMATION_REQUEST,
    STATE_QUERY,
    NEGATIVE_INSTRUCTION,
    CONDITIONAL_OR_HYPOTHETICAL,
    MIXED_REQUEST,
    AMBIGUOUS,
    GENERAL_CONVERSATION
}

internal enum class RequestedAction {
    NONE,
    OPEN_APP,
    PLAY_MEDIA,
    CAPTURE_PHOTO,
    SEND_MESSAGE,
    SEARCH,
    SHOW_DRAFT,
    OBSERVE,
    OTHER
}

/**
 * Structured interpretation of a user request. The type controls whether an
 * executable plan is allowed; the remaining fields preserve the objective and
 * explicit constraints for planning and final verification.
 */
internal data class RequestIntent(
    val type: RequestIntentType,
    val objective: String = "",
    val requestedAction: RequestedAction = RequestedAction.NONE,
    val targetApplication: String = "",
    val targetObject: String = "",
    val parameters: Map<String, String> = emptyMap(),
    val informationalComponent: String = "",
    val negativeConstraints: List<RequestedAction> = emptyList(),
    val conditionalRequirement: String = "",
    val dependencies: List<RequestedAction> = emptyList(),
    val ambiguity: String = "",
    val requiredOutcome: String = "",
    val permittedEffects: Set<RequestedEffect> = emptySet(),
    val negativeEffects: Set<RequestedEffect> = emptySet(),
    val quotedContent: List<String> = emptyList()
) {
    val requiresExecutablePlan: Boolean
        get() = type == RequestIntentType.ACTION_REQUEST || type == RequestIntentType.MIXED_REQUEST

    val blocksConsequentialAction: Boolean
        get() = type != RequestIntentType.ACTION_REQUEST && type != RequestIntentType.MIXED_REQUEST

    val readOnly: Boolean
        get() = requiresExecutablePlan && permittedEffects.isNotEmpty() && permittedEffects.all { it.isReadOnly }

    val allowsProviderMessage: Boolean
        get() = type == RequestIntentType.INFORMATION_REQUEST ||
            type == RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL ||
            type == RequestIntentType.GENERAL_CONVERSATION

    val safeMessage: String
        get() = when (type) {
            RequestIntentType.ACTION_REQUEST,
            RequestIntentType.MIXED_REQUEST ->
                "⚠️ Saya belum menjalankan tindakan itu karena belum ada rencana aksi yang dapat dieksekusi. Tidak ada klaim keberhasilan."
            RequestIntentType.INFORMATION_REQUEST ->
                "ℹ️ Ini pertanyaan informasi; saya tidak menjalankan tindakan eksternal. Ulangi sebagai perintah aksi jika ingin dijalankan."
            RequestIntentType.STATE_QUERY ->
                "ℹ️ Saya tidak dapat memastikan status tindakan sebelumnya tanpa bukti tersimpan. Saya tidak akan menjalankan ulang tindakan itu."
            RequestIntentType.NEGATIVE_INSTRUCTION ->
                "Baik, saya tidak akan menjalankan tindakan yang dilarang."
            RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL ->
                "ℹ️ Ini pertanyaan atau penjelasan kondisional; saya tidak menjalankan tindakan."
            RequestIntentType.AMBIGUOUS ->
                "❓ Maksud belum jelas. Sebutkan tindakan dan target secara spesifik; saya tidak akan mengarang hasil."
            RequestIntentType.GENERAL_CONVERSATION -> ""
        }
}

internal object RequestIntentClassifier {
    private const val ACTION_VERBS =
        """buka|bukakan|bukain|open|masuk|jalankan|ketuk|tekan|kirim\w*|kirimkan|mengirim|mengirimkan|send|sending|balas\w*|membalas|reply|telepon|hubungi|call|catat|tulis|write|baca|bacakan|read|cari\w*|search|ambil|mengambil|fotokan|fotoin|memfoto|memfotoi|foto|photo|capture|take|potret|memotret|memotretkan|swafoto|rekam|record|belanja|beli|belikan|pesan|pesankan|hapus|delete|remove|ubah|mengubah|ganti|edit|update|rapikan|bereskan|organize|tidy|sort|pasang|instal|install|deploy|buatkan|buat|create|simpan|save|pindahkan|move|putar|putarkan|putarin|memutar|memutarkan|mainkan|memainkan|setel|menyetel|dengarkan|mendengarkan|dengar|play|playing|listen|hentikan|stop|matikan|pause|jeda|lihat|amati|observe|tunjukkan|tampilkan|show|display|susun|draft|launch|start|diputar|diputarkan|dimainkan|disetel"""

    private val actionVerb = Regex("""(?i)\b(?:$ACTION_VERBS)\b""")
    private val infoStart = Regex(
        """(?i)^\s*(?:bagaimana|gimana|how\b|apa\s+itu|apa\s+yang|what\s+is|what's|what\b|mengapa|why\b|jelaskan|jelasin|explain|cara\b|tutorial|panduan)\b"""
    )
    private val infoPhrase = Regex(
        """(?i)\b(?:bagaimana\s+cara|gimana\s+cara|how\s+(?:to|do|can|should)\s+i|tell\s+me\s+how|explain\s+how|apa\s+itu|what\s+is|jelaskan|jelasin|explain|cara\s+(?:untuk|masuk|membuka|mengirim|mengambil|membuat|memakai|menggunakan)|(?:jelasin|jelaskan|gimana|bagaimana)\s+cara)\b"""
    )
    private val howTo = Regex(
        """(?i)\b(?:bagaimana\s+cara|gimana\s+cara|how\s+(?:to|do|can|should)|tell\s+me\s+how|explain\s+how|(?:jelasin|jelaskan|gimana|bagaimana)\s+cara|cara\s+(?:untuk|masuk|membuka|mengirim|mengambil|membuat|memakai|menggunakan)|tutorial|panduan)\b"""
    )
    private val translation = Regex(
        """(?i)\b(?:terjemahkan|terjemahin|translate|alihbahasakan)\b"""
    )
    private val stateStart = Regex(
        """(?i)^\s*(?:apakah|apa\b|is\b|are\b|was\b|were\b|sudahkah|has\b|have\b|did\b|does\b|do\b)\b"""
    )
    private val statePredicate = Regex(
        """(?i)\b(?:terkirim|terbuka|diputar|dimainkan|berhasil|selesai|aktif|terpasang|jalan|berjalan|playing|open|opened|sent|delivered|running|active|done|completed|connected|muted)\b"""
    )
    private val stateQueryPhrase = Regex(
        """(?i)\b(?:masih|sudah|apakah|apa)\b.*\b(?:jalan|berjalan|diputar|dimainkan|terkirim|terbuka|aktif|playing|running|sent|open)\b.*\?|\b(?:musik|musiknya|lagu|pesan|aplikasi)\b.*\b(?:masih|sudah)\b.*\b(?:jalan|terkirim|terbuka|diputar)\b|\b(?:periksa|cek|lihat|baca)\s+status\b"""
    )
    private val negative = Regex(
        """(?i)\b(?:jangan|don't|dont|do\s+not|never|tidak\s+perlu|tidak\s+usah|tanpa|without|no\s+need\s+to)\b(?!\s+(?:lupa|forget))"""
    )
    private val conditional = Regex(
        """(?i)^\s*(?:kalau|jika|if|seandainya|andaikan|when\s+i|what\s+if)\b|\b(?:apa\s+yang\s+terjadi|what\s+happens|what\s+would\s+happen)\b"""
    )
    private val polite = Regex(
        """(?i)\b(?:tolong|mohon|please|bisa|bisakah|can\s+you|could\s+you|would\s+you|will\s+you)\b"""
    )
    private val generalGreeting = Regex(
        """(?i)^\s*(?:halo|hai|hi|hello|selamat\s+(?:pagi|siang|sore|malam)|apa\s+kabar|how\s+are\s+you|good\s+(?:morning|afternoon|evening|night))\b"""
    )
    private val desire = Regex("""(?i)\b(?:pengen|ingin|mau|want|wish|need|would\s+like)\b""")
    private val clauseBoundary = Regex(
        """(?i)\s*(?:[.!?;]|,\s*|\b(?:lalu|kemudian|setelah\s+itu|tetapi|tapi|namun|but|however|then|and)\b)\s*"""
    )
    private val appMention = Regex(
        """(?i)\b(?:dari|di|lewat|melalui|pakai|gunakan|pada|in|on|via|using)\s+(whatsapp|wa|telegram|instagram|ig|musicolet|spotify|youtube|chrome|kamera|camera)\b"""
    )
    private val explicitOpenTarget = Regex(
        """(?i)\b(?:buka|bukakan|bukain|open|launch|start|masuk\s+ke)\s+([^,.;!?]+?)(?=\s+(?:lalu|kemudian|dan|tetapi|tapi|namun|but|then|and|setelah|after|tanpa|without|sambil|while)\b|[?!.,;]*$)"""
    )
    private val mediaObject = Regex("""(?i)\b(?:lagu|song|music|musik)\s+([^,.;!?]+?)(?:\s+(?:lalu|kemudian|dan|terus|after|then)\b.*)?$""")
    private val sendPayload = Regex(
        """(?i)\b(?:pesan|message|chat)\s+(?:berisi\s+|isi\s+)?["']?(.+?)["']?\s+(?:ke|kepada|to|for)\s+(.+?)(?:\s+(?:dari|from)\s+.*)?$"""
    )
    private val sendRecipient = Regex(
        """(?i)\b(?:ke|kepada|to|for)\s+([^,.;!?]+?)(?:\s+(?:dari|from|lewat|via|di|pakai|menggunakan|through|using|on|in|setelah|after|sebelum|before)\b.*)?[?!.,;]*$"""
    )

    fun classify(prompt: String): RequestIntent {
        val clean = prompt.trim()
        if (clean.isEmpty()) return RequestIntent(RequestIntentType.AMBIGUOUS, ambiguity = "empty request")
        val structural = QuotedContent.mask(clean)
        val normalized = normalize(structural)
        val clauses = splitClauses(structural)
        val quoted = QuotedContent.quotedTexts(clean)
        val permittedEffects = SemanticConstraintPolicy.positiveEffects(clean)
        val negativeEffects = SemanticConstraintPolicy.negativeEffects(clean)
        if (QuotedContent.segments(clean).any { !it.closed }) {
            return base(
                RequestIntentType.AMBIGUOUS, clean, structural, normalized, clauses,
                emptyList(), emptySet(), emptySet(), quoted
            ).copy(ambiguity = "unmatched quotation")
        }

        LocalGoal.parse(clean)?.let { goal ->
            if (goal.capability != "open" || goal.excluded.isNotBlank() || clean.contains("lihat aplikasi",true) || clean.contains("bukain aplikasi",true)) return goal.intent(clean)
        }
        if (OpeningContext.information(clean) || ReplyEvidence.information(clean)) return RequestIntent(RequestIntentType.INFORMATION_REQUEST,
            objective = clean, informationalComponent = clean, quotedContent = quoted)

        val hasConditional = conditional.containsMatchIn(normalized)
        val hasNegative = negative.containsMatchIn(normalized)
        val hasStateStart = stateStart.containsMatchIn(normalized)
        val hasStatePredicate = statePredicate.containsMatchIn(normalized)
        val hasStateQuery = (hasStateStart && hasStatePredicate) || stateQueryPhrase.containsMatchIn(normalized)
        val hasInfo = infoStart.containsMatchIn(normalized) || infoPhrase.containsMatchIn(normalized)
        val readOnlyObjective = SemanticConstraintPolicy.isReadOnlyObjective(clean)

        val positiveActionClauses = clauses.filter { clause ->
            actionVerb.containsMatchIn(clause) &&
                !isHowTo(clause) &&
                !isInfoClause(clause) &&
                hasUnnegatedAction(clause)
        }
        val infoClauses = clauses.filter { clause -> infoStart.containsMatchIn(clause) || infoPhrase.containsMatchIn(clause) }
        val negativeActions = (
            clauses.flatMap { clause -> negatedActions(clause) } +
                SemanticConstraintPolicy.actionsFor(negativeEffects)
            ).distinct()

        if (hasConditional) {
            return base(
                RequestIntentType.CONDITIONAL_OR_HYPOTHETICAL, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(conditionalRequirement = clauses.firstOrNull { conditional.containsMatchIn(it) }.orEmpty())
        }
        if (translation.containsMatchIn(normalized)) {
            return base(
                RequestIntentType.INFORMATION_REQUEST, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(informationalComponent = clean)
        }
        if (hasNegative && positiveActionClauses.isEmpty() && !readOnlyObjective) {
            return base(
                RequestIntentType.NEGATIVE_INSTRUCTION, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            )
        }
        if (hasStateQuery) {
            return base(
                RequestIntentType.STATE_QUERY, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            )
        }

        val mixed = hasInfo && positiveActionClauses.isNotEmpty() &&
            !(positiveActionClauses.all { isHowTo(it) } && infoClauses.all { isHowTo(it) })
        if (mixed) {
            val primary = authorizedAction(primaryAction(positiveActionClauses), permittedEffects, negativeEffects)
            return base(
                RequestIntentType.MIXED_REQUEST, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(
                requestedAction = primary ?: requestedActionFor(clean),
                informationalComponent = infoClauses.joinToString("; ")
            )
        }
        if (hasInfo && positiveActionClauses.isEmpty()) {
            return base(
                RequestIntentType.INFORMATION_REQUEST, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(informationalComponent = clean)
        }
        if (positiveActionClauses.isNotEmpty() || readOnlyObjective ||
            (desire.containsMatchIn(normalized) && actionVerb.containsMatchIn(normalized))
        ) {
            val primary = authorizedAction(primaryAction(positiveActionClauses), permittedEffects, negativeEffects)
            return base(
                RequestIntentType.ACTION_REQUEST, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(
                requestedAction = primary ?: requestedActionFor(clean)
            )
        }
        if (generalGreeting.containsMatchIn(normalized)) {
            return base(
                RequestIntentType.GENERAL_CONVERSATION, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            )
        }
        if (clean.endsWith("?") || polite.containsMatchIn(normalized)) {
            return base(
                RequestIntentType.AMBIGUOUS, clean, structural, normalized, clauses,
                negativeActions, permittedEffects, negativeEffects, quoted
            ).copy(ambiguity = "no executable action or informational subject")
        }
        return base(
            RequestIntentType.GENERAL_CONVERSATION, clean, structural, normalized, clauses,
            negativeActions, permittedEffects, negativeEffects, quoted
        )
    }

    internal fun hasActionVerb(prompt: String): Boolean =
        actionVerb.containsMatchIn(normalize(prompt))

    private fun base(
        type: RequestIntentType,
        clean: String,
        structural: String,
        normalized: String,
        clauses: List<String>,
        negativeConstraints: List<RequestedAction>,
        permittedEffects: Set<RequestedEffect>,
        negativeEffects: Set<RequestedEffect>,
        quotedContent: List<String>
    ): RequestIntent {
        val executable = type == RequestIntentType.ACTION_REQUEST || type == RequestIntentType.MIXED_REQUEST
        // Informational, conditional, state-query and negative requests discuss effects;
        // they do not authorize them. Keep negative constraints, but never expose a
        // positive capability set that a provider could mistake for permission.
        val effectivePermittedEffects = if (executable) permittedEffects else emptySet()
        val action = if (executable) authorizedAction(requestedActionFor(structural), permittedEffects, negativeEffects)
            ?: RequestedAction.NONE else RequestedAction.NONE
        val openTarget = clauses.asSequence()
            .mapNotNull { LocalAppCommandParser.parseTarget(it) }
            .firstOrNull()
        val explicitTarget = explicitOpenTarget.find(structural)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.let(TargetNormalizer::normalize)
        val appMentionTarget = appMention.find(normalized)?.groupValues?.getOrNull(1)
            ?.let(TargetNormalizer::normalize)
        val negativeOpenTarget = if (type == RequestIntentType.NEGATIVE_INSTRUCTION &&
            (action == RequestedAction.OPEN_APP || negativeConstraints.contains(RequestedAction.OPEN_APP))
        ) {
            Regex("""(?i)\b(?:buka|bukakan|bukain|open)\s+(.+)$""")
                .find(structural)?.groupValues?.getOrNull(1)?.trim()
                ?.let(TargetNormalizer::normalize)
        } else null
        // A full Android package is one target. Clause splitting would truncate
        // its identity at the first dot. Never extend this to a compound command.
        val exactPackage = LocalAppCommandParser.parseTarget(structural)?.takeIf {
            it.matches(Regex("""[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+""")) &&
                structural.endsWith(it,ignoreCase=true)
        }
        val application = exactPackage ?: openTarget ?: explicitTarget ?: appMentionTarget ?: negativeOpenTarget.orEmpty()
        val parameters = mutableMapOf<String, String>()
        var targetObject = ""
        if (executable) when (action) {
            RequestedAction.PLAY_MEDIA -> {
                mediaObject.find(structural)?.groupValues?.getOrNull(1)?.trim()
                    ?.substringBefore(" di ")?.substringBefore(" on ")?.trim()
                    ?.takeIf { it.isNotEmpty() }?.let {
                        targetObject = it
                        parameters["song"] = it
                    }
            }
            RequestedAction.SEND_MESSAGE, RequestedAction.SHOW_DRAFT -> {
                if (action == RequestedAction.SEND_MESSAGE && negativeConstraints.contains(RequestedAction.SEND_MESSAGE)) {
                    // A negated send must not populate message parameters for a different permitted objective.
                } else {
                val parsed = SemanticMessageParser.parse(clean)
                val legacy = sendPayload.find(structural)
                val payload = parsed.payload.ifEmpty { legacy?.groupValues?.getOrNull(1)?.trim().orEmpty() }
                val recipient = parsed.recipient.ifEmpty {
                    legacy?.groupValues?.getOrNull(2)?.trim().orEmpty()
                        .ifEmpty {
                            sendRecipient.find(structural)?.groupValues?.getOrNull(1)
                                ?.trim()?.trimEnd('?', '.', '!', ',', ';').orEmpty()
                        }
                }
                if (payload.isNotEmpty()) parameters["payload"] = payload
                if (recipient.isNotEmpty()) parameters["recipient"] = recipient
                targetObject = payload.ifEmpty { recipient }
                }
            }
            RequestedAction.CAPTURE_PHOTO -> {
                targetObject = Regex("""(?i)\b(?:fotoin|memfoto|memfotoi|fotokan|potret|memotret|memotretkan|swafoto|foto|photo|capture|ambil|jepret)\s+(.+)$""")
                    .find(structural)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            }
            else -> Unit
        }
        if (application.isNotEmpty()) parameters["application"] = application
        val requiredOutcome = if (executable) {
            when (action) {
                RequestedAction.SEND_MESSAGE -> "MESSAGE_SEND"
                RequestedAction.CAPTURE_PHOTO -> "PHOTO_CAPTURE"
                else -> ""
            }
        } else ""
        val dependencies = clauses.mapNotNull { clause ->
            requestedActionFor(clause).takeIf { it != RequestedAction.NONE }
        }.distinct()
        return RequestIntent(
            type = type,
            objective = clean,
            requestedAction = action,
            targetApplication = application,
            targetObject = targetObject,
            parameters = parameters,
            negativeConstraints = negativeConstraints,
            dependencies = dependencies,
            requiredOutcome = requiredOutcome,
            permittedEffects = effectivePermittedEffects,
            negativeEffects = negativeEffects,
            quotedContent = quotedContent
        )
    }

    private fun authorizedAction(candidate: RequestedAction?, allowed: Set<RequestedEffect>,
                                 denied: Set<RequestedEffect>): RequestedAction? {
        if (candidate !in SemanticConstraintPolicy.actionsFor(denied)) return candidate
        return SemanticConstraintPolicy.actionsFor(allowed).firstOrNull() ?: RequestedAction.NONE
    }

    private fun primaryAction(clauses: List<String>): RequestedAction? {
        val actions = clauses.map(::requestedActionFor).filter { it != RequestedAction.NONE }
        return actions.firstOrNull { it != RequestedAction.OTHER } ?: actions.firstOrNull()
    }

    private fun requestedActionFor(text: String): RequestedAction {
        val structural = QuotedContent.mask(text)
        val normalized = normalize(structural)
        return when {
            SemanticConstraintPolicy.isDraftRequest(text) -> RequestedAction.SHOW_DRAFT
            SemanticConstraintPolicy.isCameraPreview(text) -> RequestedAction.OPEN_APP
            LocalAppCommandParser.parseTarget(structural) != null -> RequestedAction.OPEN_APP
            Regex("""(?i)\b(?:kirim|kirimkan|mengirim|mengirimkan|send|sending|balas\w*|membalas|reply)\b""").containsMatchIn(normalized) ->
                RequestedAction.SEND_MESSAGE
            PhotoIntentPolicy.isPhotoCaptureRequest(normalized) ->
                RequestedAction.CAPTURE_PHOTO
            Regex("""(?i)\b(?:putar|putarkan|putarin|memutar|memutarkan|mainkan|memainkan|setel|menyetel|dengarkan|mendengarkan|dengar|play|playing|listen|diputar|diputarkan|dimainkan|disetel)\b""").containsMatchIn(normalized) ->
                RequestedAction.PLAY_MEDIA
            Regex("""(?i)\b(?:cari\w*|search)\b""").containsMatchIn(normalized) -> RequestedAction.SEARCH
            Regex("""(?i)\b(?:tunjukkan|tampilkan|show|display|susun|draft)\b""").containsMatchIn(normalized) &&
                !SemanticConstraintPolicy.isReadOnlyObjective(text) -> RequestedAction.SHOW_DRAFT
            Regex("""(?i)\b(?:buka|bukakan|bukain|open|masuk|jalankan|launch|start)\b""").containsMatchIn(normalized) ->
                RequestedAction.OPEN_APP
            SemanticConstraintPolicy.isReadOnlyObjective(text) -> RequestedAction.OBSERVE
            Regex("""(?i)\b(?:lihat|amati|observe|jelaskan|explain)\b""").containsMatchIn(normalized) ->
                RequestedAction.OBSERVE
            actionVerb.containsMatchIn(normalized) -> RequestedAction.OTHER
            else -> RequestedAction.NONE
        }
    }

    private fun negatedActions(clause: String): List<RequestedAction> {
        val result = mutableListOf<RequestedAction>()
        actionVerb.findAll(clause).forEach { match ->
            val prefix = clause.substring(0, match.range.first)
            val lastNegative = negative.find(prefix)?.range?.last ?: return@forEach
            val between = prefix.substring(lastNegative + 1).trim()
            if (between.split(Regex("""\s+""")).size <= 4) {
                val action = requestedActionFor(match.value + " " + clause.substring(match.range.last + 1))
                if (action != RequestedAction.NONE && action != RequestedAction.OTHER) result += action
            }
        }
        return result
    }

    private fun hasUnnegatedAction(clause: String): Boolean {
        val negated = negatedActions(clause)
        if (negated.isEmpty()) return actionVerb.containsMatchIn(clause)
        // A clause can contain both a permitted action and a negated action
        // ("buka kamera tanpa mengambil foto"). Check the verbs individually.
        return actionVerb.findAll(clause).any { match ->
            val prefix = clause.substring(0, match.range.first)
            val lastNegative = negative.find(prefix)?.range?.last ?: return@any true
            val between = prefix.substring(lastNegative + 1).trim()
            between.split(Regex("""\s+""")).size > 4
        }
    }

    private fun isHowTo(clause: String): Boolean = howTo.containsMatchIn(clause)

    private fun isInfoClause(clause: String): Boolean =
        infoStart.containsMatchIn(clause) || infoPhrase.containsMatchIn(clause)

    private fun splitClauses(normalized: String): List<String> =
        normalized.split(clauseBoundary).map { it.trim() }.filter { it.isNotEmpty() }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace("don't", "dont")
            .replace("can't", "cant")
            .replace("won't", "wont")
            .replace(Regex("[^\\p{L}\\p{N}.!?;,]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
