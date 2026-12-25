package com.example.asu.discovery

import java.text.Normalizer
import java.util.Locale

enum class Capability { LAUNCH, MUSIC, CAMERA, BROWSER, MESSAGING }
enum class Purpose { OPEN, MESSAGE, PLAY, CAPTURE, SEARCH }
enum class ProofNeeded { APP_ACTIVE, MESSAGE_DELIVERED, AUDIO_PLAYING, PHOTO_SAVED, SEARCH_RESULTS }
data class Candidate(val handler: Handler, val labels: Set<String>, val capabilities: Set<Capability>)
fun interface Catalog { fun visible(): List<Candidate> }

/** Input boundary for local or trusted structured planning. A name never grants an action. */
data class Request(
    val original: String,
    val purpose: Purpose,
    val capability: Capability,
    val name: String? = null,
    val recipient: String? = null,
    val payload: String? = null,
    val query: String? = null,
    val quoted: Boolean = false,
    val conflictingSearchTarget: String? = null
) {
    init {
        require(original.isNotBlank() && (name == null || name.isNotBlank()))
        require(name != null || capability != Capability.LAUNCH)
        if (purpose == Purpose.MESSAGE) {
            require(!recipient.isNullOrBlank() && !payload.isNullOrBlank())
            require(capability == Capability.MESSAGING)
        } else require(recipient == null && payload == null)
        if (quoted) require(name!=null)
        if (conflictingSearchTarget!=null) require(purpose==Purpose.SEARCH && conflictingSearchTarget.isNotBlank())
        if (query!=null) require(query.isNotBlank() && purpose in setOf(Purpose.PLAY,Purpose.SEARCH))
        if (purpose==Purpose.SEARCH) require(name!=null && query!=null && capability==Capability.LAUNCH)
        if (purpose == Purpose.CAPTURE) require(capability == Capability.CAMERA)
        if (purpose == Purpose.PLAY) require(capability == Capability.MUSIC)
    }
    val proof get() = when (purpose) {
        Purpose.OPEN -> ProofNeeded.APP_ACTIVE
        Purpose.MESSAGE -> ProofNeeded.MESSAGE_DELIVERED
        Purpose.PLAY -> ProofNeeded.AUDIO_PLAYING
        Purpose.CAPTURE -> ProofNeeded.PHOTO_SAVED
        Purpose.SEARCH -> ProofNeeded.SEARCH_RESULTS
    }
}

private fun key(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")
// Quoted labels preserve case, punctuation, spacing and diacritics.
private fun literal(value: String) = Normalizer.normalize(value, Normalizer.Form.NFC)
private fun compact(value: String) = Normalizer.normalize(key(value), Normalizer.Form.NFD)
    .filterNot { it.category == CharCategory.NON_SPACING_MARK || it in " -_" }
private fun initials(label: String) = label.filterIndexed { i,c ->
    c.isLetterOrDigit() && (i == 0 || !label[i-1].isLetterOrDigit() ||
        (c.isUpperCase() && label[i-1].isLowerCase()))
}.lowercase(Locale.ROOT)

// One insertion, deletion, substitution or transposition only suggests a choice.
private fun near(a: String, b: String): Boolean {
    if (minOf(a.length,b.length)<4 || kotlin.math.abs(a.length-b.length)>1) return false
    if (a.length>b.length) return near(b,a)
    val n=a.commonPrefixWith(b).length
    if (a.length<b.length) return a.substring(n)==b.substring(n+1)
    return n<a.length && (a.substring(n+1)==b.substring(n+1) ||
        n+1<a.length && a[n]==b[n+1] && b[n]==a[n+1] && a.substring(n+2)==b.substring(n+2))
}

/** Small offline grammar. Capability terms are not application or package mappings. */
object LocalRequests {
    private val capabilities = mapOf(
        Capability.MUSIC to setOf("musik","music","pemutar musik","music player","pemutar audio"),
        Capability.CAMERA to setOf("kamera","camera"),
        Capability.BROWSER to setOf("browser","peramban","web browser"),
        Capability.MESSAGING to setOf("pesan","messages","messaging")
    )
    private val play = setOf("dengar","dengarkan","putar","putarin","mainkan","play","listen to")
    private val open = setOf("buka","bukain","bukakan","open","launch","start")
    private val prefix = setOf("silakan","silahkan","mohon","kindly","tolong","please","aku mau","saya ingin","saya mau","i want to","can you","could you")
    private fun strip(text: String, options: Set<String>): String? =
        options.firstOrNull { text.startsWith("$it ",true) }?.let { text.drop(it.length).trimStart() }
    // Zero-width boundaries also detect consecutive separators sharing one space.
    private val recipientWord = Regex("""(?i)(?<!\S)(ke|to)(?!\S)""")
    private val appWord = Regex("""(?i)(?<!\S)(lewat|via|dengan|using|with|on)(?!\S)""")
    // Hide quoted spans from the grammar without changing indices in the original.
    private fun masked(s:String):String {
        val chars=s.toCharArray()
        var closing:Char?=null
        for(i in s.indices) {
            val c=s[i]
            if(closing!=null) {
                chars[i]='x'
                if(c==closing) closing=null
            } else if(c=='"' || c=='“') {
                closing=if(c=='“') '”' else '"'
                chars[i]='x'
            }
        }
        return String(chars)
    }
    private fun via(s: String) = appWord.findAll(masked(s)).toList()
    private fun splitOutside(text:String,separator:Regex):List<String> {
        val parts=mutableListOf<String>()
        var from=0
        for(m in separator.findAll(masked(text))){
            parts.add(text.substring(from,m.range.first))
            from=m.range.last+1
        }
        parts.add(text.substring(from))
        return parts
    }
    private val articles = setOf("my","the","aplikasi","aplikasinya","app","a")
    internal fun forms(body: String): List<String> {
        val names = mutableListOf(body)
        // Only the same two optional grammar positions as in the original parser.
        repeat(2) {
            val next = strip(names.last(),articles) ?: return names
            if (next.isBlank()) return names
            names.add(next)
        }
        return names
    }

    private val wrappers=setOf("aplikasi","aplikasinya","app")
    private val search=setOf("cari","search for","search","find")
    private val sequence=Regex("""(?i)\s+(?:lalu|kemudian|then|and then)\s+""")
    private val location=Regex("""(?i)\s+(?:di|in)\s+""")
    private val songs=setOf("lagu","song","track")

    internal fun category(term:String):Capability? =
        capabilities.entries.firstOrNull { key(term) in it.value }?.key

    private fun unquote(s:String):String? = when {
        s.length<2 -> null
        s.first()=='"' && s.last()=='"' -> s.drop(1).dropLast(1).trim()
        s.first()=='“' && s.last()=='”' -> s.drop(1).dropLast(1).trim()
        else -> null
    }

    internal fun targetSpan(text:String):String {
        val tail=strip(text,wrappers) ?: return text
        // A title-cased English wrapper can itself be part of a product title.
        // Keep it for literal matching. A shorter label alone needs a choice.
        if(text.substringBefore(' ').equals("app",true) && text.first().isUpperCase() &&
            tail.firstOrNull()?.isUpperCase()==true) return text
        return tail
    }

    private fun target(text:String):Pair<String,Boolean>? {
        val span=targetSpan(text)
        val literal=unquote(span)
        if(literal!=null) return if(literal.isBlank()) null else literal to true
        if(span.isBlank() || span.startsWith('"') || span.startsWith('“')) return null
        return text to false
    }

    /** Scope operators outside explicit app names take precedence over catalog labels. */
    fun clarification(raw: String): String? {
        val words = masked(raw).lowercase(Locale.ROOT)
        if (!Regex("""\b(buka(?:in|kan)?|open|launch|start)\b""").containsMatchIn(words)) return null
        return when {
            Regex("""^\s*(?:tolong\s+)?(?:jangan|tidak usah|tak perlu|do not|don't)\b""").containsMatchIn(words) ->
                "Baik, aku tidak akan membuka aplikasi itu."
            Regex("""\b(jika|kalau|bila|apabila|asalkan|kecuali|if|unless|provided that)\b""").containsMatchIn(words) ->
                "Syaratnya belum pasti. Beri tahu aku saat aplikasi boleh dibuka."
            Regex("""\b(atau|or)\b""").containsMatchIn(words) ->
                "Aplikasi mana yang ingin kamu buka? Pilih satu nama."
            else -> null
        }
    }

    internal fun withoutSuffix(raw:String):String {
        var text=raw.trimEnd('?','!','.')
        // Only a prohibition on a distinct follow-up can leave OPEN intact.
        val limit = Regex("""(?i)\s+saja\s*,\s*jangan\s+(?:memotret|mengambil foto|merekam|mengirim pesan|memutar musik)\s*$""").find(masked(text))
        if (limit != null) text=text.take(limit.range.first).trimEnd()
        for (modifier in listOf(" sekarang"," now")) {
            if (text.endsWith(modifier,true)) text=text.dropLast(modifier.length).trimEnd()
        }
        if (text.endsWith(" ya",true)) text=text.dropLast(3).trimEnd()
        if (text.endsWith(" dong",true)) text=text.dropLast(5).trimEnd()
        if (text.endsWith(" please",true)) text=text.dropLast(7).trimEnd()
        return text
    }

    internal fun openPhrase(raw:String):String? {
        var text=raw.trim()
        repeat(2) { text=strip(text,prefix) ?: text }
        return strip(text,open)
    }

    private fun openRequest(raw:String, phrase:String, english:Boolean):Request? {
        val (name,quoted)=target(phrase) ?: return null
        if(quoted) return Request(raw,Purpose.OPEN,Capability.LAUNCH,name,quoted=true)
        val span=targetSpan(name)
        val short=forms(span).last()
        val role=category(short)
        // Keep the target span when the type only applies to a shorter interpretation.
        // A bare category and a conversational English determiner still admit role lookup.
        val generic=role!=null && (short==span || (english && span.first().isLowerCase()))
        return if(generic) Request(raw,Purpose.OPEN,requireNotNull(role))
            else Request(raw,Purpose.OPEN,Capability.LAUNCH,phrase)
    }

    private fun followUp(raw:String,first:String,next:String):Request? {
        val (app,quoted)=target(first) ?: return null
        strip(next,search)?.let { query ->
            val fields=splitOutside(query,location)
            if(fields.size>2 || fields.first().isBlank()) return null
            val repeated=if(fields.size==2) target(fields.last()) ?: return null else null
            val different=repeated?.takeUnless {
                literal(it.first)==literal(app) && it.second==quoted
            }?.first
            return Request(raw,Purpose.SEARCH,Capability.LAUNCH,app,query=fields.first(),
                quoted=quoted,conflictingSearchTarget=different)
        }
        val content=strip(next,play) ?: return null
        if(content.isBlank() || via(content).isNotEmpty()) return null
        val query=if(category(content)==Capability.MUSIC) null else strip(content,songs) ?: content
        return Request(raw,Purpose.PLAY,Capability.MUSIC,app,query=query,quoted=quoted)
    }

    fun parse(raw: String): Request? {
        var text = raw.trim()
        repeat(2) { text = strip(text,prefix) ?: text }
        // Parse message spans in the original casing and whitespace. Decline ambiguous splits.
        strip(text,setOf("kirim","send"))?.let { body ->
            val to = recipientWord.findAll(body).singleOrNull() ?: return null
            val content=body.substring(0,to.range.first).trim()
            val rest=body.substring(to.range.last+1).trim()
            val links=appWord.findAll(rest).toList()
            if (links.size>1 || content.isEmpty()) return null
            val link=links.firstOrNull()
            val who=rest.take(link?.range?.first ?: rest.length).trim()
            val app=link?.let { rest.substring(it.range.last+1).trim() }
            if (who.isBlank() || app?.isBlank()==true) return null
            return Request(raw,Purpose.MESSAGE,Capability.MESSAGING,app,who,content)
        }
        // Split only supported ordered commands. Never publish OPEN for a trailing task.
        val parts=splitOutside(text,sequence)
        if(parts.size>1) {
            if(parts.size!=2) return null
            return followUp(raw,strip(parts.first(),open) ?: return null,parts.last())
        }
        strip(text,search)?.let { body ->
            val pair=splitOutside(body,location)
            if(pair.size!=2 || pair[0].isBlank()) return null
            val (app,quoted)=target(pair[1]) ?: return null
            return Request(raw,Purpose.SEARCH,Capability.LAUNCH,app,query=pair[0],quoted=quoted)
        }
        text=withoutSuffix(text)
        strip(text,open)?.let { phrase ->
            if (clarification(raw) != null) return null
            if(phrase.isBlank()) return null
            return openRequest(raw,phrase,key(text.substringBefore(' ')) in setOf("open","launch","start"))
        }
        val playing=strip(text,play)
        val body=playing ?: strip(text,setOf("take","capture","ambil","jepret")) ?: return null
        val links=via(body)
        if(links.size>1) return null
        val item=body.take(links.firstOrNull()?.range?.first ?: body.length).trim()
        if(item.isBlank()) return null
        val name=links.firstOrNull()?.let { body.substring(it.range.last+1).trim() }
        if(name?.isBlank()==true) return null
        val literal=name?.let(::unquote)
        if(literal?.isBlank()==true) return null
        if(playing!=null) {
            val query=strip(item,songs)
            if(query==null && category(forms(item).last())!=Capability.MUSIC) return null
            return Request(raw,Purpose.PLAY,Capability.MUSIC,literal ?: name,query=query,quoted=literal!=null)
        }
        return if (key(forms(item).last()) in setOf("foto","photo","picture","gambar"))
            Request(raw,Purpose.CAPTURE,Capability.CAMERA,literal ?: name,quoted=literal!=null) else null
    }
}

enum class Match { PACKAGE, ALIAS, NAME, ABBREVIATION, CAPABILITY, SUGGESTION, PREFERENCE, STALE, MISSING, CONFLICT }
data class Resolution(val candidates: List<Candidate>, val selected: Candidate?, val match: Match)

/** Instance belongs to one user/profile. Host persists only explicit confirmations. */
class Choices {
    private val aliases = mutableMapOf<String,Handler>()
    private val preferences = mutableMapOf<Triple<Purpose,Capability,String?>,Handler>()
    private fun bucket(r: Request) = Triple(r.purpose,r.capability,r.name?.let(::key))
    @Synchronized fun confirmAlias(label:String,handler:Handler) {
        require(label.isNotBlank())
        aliases[key(label)]=handler
    }
    @Synchronized fun forgetAlias(label:String) { aliases.remove(key(label)) }
    @Synchronized fun confirmDefault(request:Request,handler:Handler) { preferences[bucket(request)]=handler }
    @Synchronized fun clearDefault(request:Request) { preferences.remove(bucket(request)) }
    @Synchronized internal fun lookup(r:Request, names:List<String>) =
        Triple(names.associateWith { aliases[key(it)] },
            names.associateWith { preferences[bucket(r.copy(name=it))] }, preferences[bucket(r)])
}

class AppResolver(private val catalog: Catalog, val choices: Choices = Choices()) {
    private val packageShape=Regex("""[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z][A-Za-z0-9_]*)+""")

    fun resolve(r: Request): Resolution {
        // An instruction with two destinations needs a new, unambiguous mandate.
        if(r.conflictingSearchTarget!=null) return Resolution(emptyList(),null,Match.CONFLICT)
        // Never discard a launcher merely because its label contains a capability word.
        val visible=catalog.visible().filter { Capability.LAUNCH in it.capabilities }
            .distinct().groupBy { it.handler.component }.values.mapNotNull { it.singleOrNull() }
            .sortedWith(compareBy({it.handler.component.pkg},{it.handler.component.activity}))
        val phrase=if(r.quoted || LocalRequests.parse(r.original)!=r) null else when(r.purpose) {
            Purpose.OPEN -> LocalRequests.openPhrase(r.original)
            Purpose.SEARCH, Purpose.PLAY -> r.name
            else -> null
        }
        val names=when {
            phrase==null -> listOfNotNull(r.name)
            // Preserve the complete title first. A polite suffix must not
            // hide the category alias recognized by the parser.
            r.name==null -> (LocalRequests.forms(phrase)+
                LocalRequests.forms(LocalRequests.withoutSuffix(phrase))).distinct()
            else -> (LocalRequests.forms(phrase)+LocalRequests.forms(r.name)).distinct()
        }
        val (aliases,defaults,pref)=choices.lookup(r,names)
        fun unresolved(pool:List<Candidate>,mode:Match)=Resolution(pool.distinct(),null,mode)
        fun result(pool:List<Candidate>,mode:Match,preferred:Handler?=null):Resolution {
            if (pool.isEmpty()) return unresolved(pool,Match.MISSING)
            if (preferred!=null) {
                val chosen=pool.singleOrNull { it.handler==preferred }
                return Resolution(pool,chosen,if(chosen==null) Match.STALE else Match.PREFERENCE)
            }
            return Resolution(pool,if(mode==Match.ABBREVIATION) null else pool.singleOrNull(),mode)
        }
        fun byRole(role:Capability)=visible.filter { role in it.capabilities }
        fun initialsFor(term:String)=visible.filter { c ->
            term.length>=2 && c.labels.any { initials(it)==term }
        }
        fun labels(term:String)=visible.filter { c -> c.labels.any { compact(it)==term } }
        val primary=r.name?.let { if(phrase==null) it else LocalRequests.targetSpan(it) }
        // A wrapper or politeness suffix must not mask a conflicting target in the
        // unwrapped span. Article-stripped guesses are suggestions only.
        val literalForms=setOfNotNull(primary,r.name,phrase,phrase?.let(LocalRequests::targetSpan))
        val primaryIds=if(primary==null || r.quoted) emptyList() else
            visible.filter { key(it.handler.component.pkg)==key(primary) }
        val alternatives=mutableListOf<Candidate>()
        for(name in names) {
            val needle=compact(name)
            if(needle.isBlank() && !r.quoted) continue
            val loose=if(needle.isBlank()) emptyList() else labels(needle)
            val full=if(r.quoted) {
                val requested=literal(name)
                visible.filter { c -> c.labels.any { literal(it)==requested } }
            } else loose
            // A wrapper or a polite suffix can be part of a different installed name.
            if(!r.quoted && primary!=null && name!=primary && name in literalForms && full.isNotEmpty()) {
                val inner=labels(compact(primary)) + visible.filter { it.handler==aliases[primary] }
                if(inner.isNotEmpty() && inner.toSet()!=full.toSet())
                    return unresolved(full+inner+primaryIds,Match.CONFLICT)
            }
            val exact=visible.filter { it.handler.component.pkg==name }
            // Folded IDs detect hazards only. Selection always uses the actual handler.
            val related=visible.filter { key(it.handler.component.pkg)==key(name) }
            val alias=aliases[name]
            // A bare OPEN role may also be a confirmed name. Keep the normal
            // role preference only when it cannot redirect a conflicting name.
            if(r.name==null && LocalRequests.category(name)==r.capability) {
                val role=byRole(r.capability)
                val live=visible.singleOrNull { it.handler==alias }
                val named=(full+listOfNotNull(live)).distinct()
                val pool=(named+role).distinct()
                if(alias!=null && live==null) return unresolved(pool,Match.STALE)
                if(named.any { it !in role } ||
                    (named.isNotEmpty() && pool.size>1 && (alias!=null || pref!=null)))
                    return unresolved(pool,Match.CONFLICT)
                return result(role,Match.CAPABILITY,pref)
            }
            val shortened=primary!=null && name !in literalForms
            if(shortened) {
                alternatives.addAll(if(packageShape.matches(name)) related else full)
                visible.filterTo(alternatives) { it.handler==alias }
                continue
            }
            if(alias!=null) {
                val live=visible.singleOrNull { it.handler==alias }
                val unwrapped=if(primary!=null && primary!=name) labels(compact(primary)) else emptyList()
                val other=(related+primaryIds+full+unwrapped).distinct()
                if(live==null) {
                    val options=if(r.quoted && full.isEmpty()) other+loose else other
                    return unresolved(options,Match.STALE)
                }
                if(other.any { it.handler!=alias }) return unresolved(other+live,Match.CONFLICT)
                if(r.name==null && r.capability !in live.capabilities)
                    return unresolved(listOf(live)+byRole(r.capability),Match.CONFLICT)
                return result(listOf(live),Match.ALIAS)
            }
            // Loose matches can be chosen explicitly, never auto-launched
            // from a quote, even when a default exists.
            if(r.quoted && full.isEmpty() && loose.isNotEmpty())
                return unresolved(loose,Match.SUGGESTION)
            if(exact.isNotEmpty() && !r.quoted) return result(exact,Match.PACKAGE)
            if(!r.quoted && packageShape.matches(name)) {
                return if(related.isEmpty()) unresolved(emptyList(),Match.MISSING)
                       else unresolved(related,Match.SUGGESTION)
            }
            if(full.isNotEmpty()) {
                val ids=(related+primaryIds).distinct()
                if(ids.any { it !in full } || (name!=primary && primaryIds.isNotEmpty()))
                    return unresolved(ids+full,Match.CONFLICT)
                if(r.name==null && full.any { r.capability !in it.capabilities })
                    return unresolved(full+byRole(r.capability),Match.CONFLICT)
                val pool=if(r.quoted) full else (full+initialsFor(needle)).distinct()
                return result(pool,Match.NAME,pref ?: defaults[name])
            }
        }
        if(r.name==null) return result(byRole(r.capability),Match.CAPABILITY,pref)
        if(!r.quoted) {
            val exactSpan=primary ?: r.name
            val variants=if(phrase==null) listOf(exactSpan) else LocalRequests.forms(exactSpan)
            if(variants.size>1) LocalRequests.category(variants.last())?.let { alternatives.addAll(byRole(it)) }
            if(alternatives.isNotEmpty()) return unresolved(alternatives,Match.SUGGESTION)
            val term=compact(exactSpan)
            val short=initialsFor(term)
            if(short.isNotEmpty()) return result(short,Match.ABBREVIATION,pref ?: defaults[exactSpan])
            val suggestions=visible.filter { c -> c.labels.any { near(term,compact(it)) } }
            if(suggestions.isNotEmpty()) return unresolved(suggestions,Match.SUGGESTION)
        }
        return unresolved(emptyList(),Match.MISSING)
    }
}
