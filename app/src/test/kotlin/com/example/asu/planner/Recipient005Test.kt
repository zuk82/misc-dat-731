package com.example.asu.planner

import com.example.asu.identity.RecipientAddress
import com.example.asu.chat.*
import com.example.asu.llm.*
import com.example.asu.executor.ToolRegistry
import com.example.asu.observe.ScreenDigest
import com.example.asu.observe.UiElementSnapshot
import com.example.asu.accessibility.ScreenObservationStore
import org.junit.Assert.*
import org.junit.Test

class Recipient005Test {
    private val pkg = "com.whatsapp"
    private val target = "+12025550101"
    private val cmd = "Siapkan pesan WhatsApp untuk Budi, isinya halo."
    private fun draft() = DraftMandate(requireNotNull(LocalCapabilityAdapter.localDraft(cmd)), pkg)
    private fun row(id: String, number: String, name: String = "Budi") = ContactRow(id, name, number)
    private val budi = row("a", target)
    private val other = row("b", "+12025550102")

    @Test fun naturalReferences() {
        for ((q, name) in mapOf(cmd to "Budi", "Buatkan draf WA buat Mama." to "Mama",
            "Tolong tulis pesan untuk Budi Santoso lewat WA." to "Budi Santoso",
            "Buat pesan untuk saya sendiri." to "saya sendiri",
            "Siapkan pesan ke kontak yang tadi saya pilih." to "kontak yang tadi saya pilih")) {
            val d = requireNotNull(LocalCapabilityAdapter.localDraft(q)) { q }
            assertEquals(name, d.recipient)
            assertEquals(if (q == cmd) "halo." else "", d.payload)
            assertFalse(RequestedEffect.SEND in SemanticConstraintPolicy.positiveEffects(q))
        }
        assertFalse(WhatsAppDraft.parse("Buat pesan untuk saya sendiri.").explicitApp)
        assertTrue(WhatsAppDraft.parse("Tolong tulis pesan untuk Budi Santoso lewat WA.").explicitApp)
        assertNull(WhatsAppDraft.parse("Kirim pesan ke Budi."))
        assertEquals("Budi", WhatsAppDraft.incompleteSend("Kirim pesan ke Budi.").recipient)
        assertNull(WhatsAppDraft.incompleteSend("Kirim pesan ke Budi setelah saya setujui"))
    }

    @Test fun payloadIsOpaque() {
        val body = "  Halo & 😀\nkirim ke Sari!  "
        val d = WhatsAppDraft.parse("Buatkan draf WA buat Mama, isinya “$body”")
        assertEquals("Mama", d.recipient)
        assertEquals(body, d.payload)
        assertEquals(body, java.net.URLDecoder.decode(d.reviewUrl(target).substringAfter("?text="), "UTF-8"))
    }

    @Test fun uniqueMissingDuplicateAndMultipleNumbers() {
        val m = draft()
        assertTrue(m.candidates(listOf(row("x",target,"Budi Santoso")),false).isEmpty())
        assertEquals(1, m.candidates(listOf(budi,row("a","+1 (202) 555-0101")),false).size)
        assertEquals(2, m.candidates(listOf(budi,other),false).size)
        assertEquals(2, m.candidates(listOf(budi,row("a",other.number)),false).size)
        assertEquals(2, m.candidates(listOf(budi,row("b",target)),false).size)
        assertNull(m.selected)
        assertEquals("Sari",m.candidates(listOf(row("s",target,"Sari")),true).single().name)
    }

    @Test fun noPermissionAndManual() {
        val m = draft()
        assertEquals(WhatsAppDraft.Route.MANUAL, m.draft.destination(false))
        assertTrue(m.candidates(emptyList(),false).isEmpty())
        assertFalse(m.select(Destination("Budi","123",Origin.MANUAL)))
        assertTrue(m.select(Destination("Budi","6281234567890",Origin.MANUAL)))
        assertEquals("6281234567890",RecipientAddress.phone("0812 3456-7890"))
        for (invalid in listOf("+62081234567890", "++12025550101","1234","08123abc","1234567890123456","(12))3456789"))
            assertNull(invalid,RecipientAddress.phone(invalid))
    }

    @Test fun offlineEditAndSelectionAreBoundAndOneShot() {
        val m = draft()
        val (a,b) = m.candidates(listOf(budi,other),false)
        val actions = mutableListOf<String>()
        val launcher = WhatsAppDraft.Launcher { action, app, url ->
            actions.add(action)
            assertEquals(pkg, app)
            assertEquals("https://wa.me/12025550102?text=baru%20%26%20%F0%9F%98%80", url)
        }
        assertTrue(m.select(a))
        assertTrue(m.select(b))
        assertFalse(m.open(a,"halo.",pkg,launcher))
        m.edit("baru & 😀")
        assertFalse(m.open(b,"halo.",pkg,launcher))
        assertFalse(m.open(b,m.draft.payload,"com.whatsapp.w4b",launcher))
        assertTrue(actions.isEmpty())
        assertTrue(m.open(b,m.draft.payload,pkg,launcher))
        assertFalse(m.open(b,m.draft.payload,pkg,launcher))
        assertEquals(listOf("android.intent.action.VIEW"),actions)
        assertEquals(0,actions.count { it.endsWith("SEND") })
        val recent = RecentDraft()
        recent.remember(m,100)
        assertSame(b,recent.get(101)?.selected)
        assertNull(recent.get(120101))
        println("WO005 confirmedViews=${actions.size} send=0")
    }

    @Test fun cancelledPickerAndExplicitRecipientCannotSwitch() {
        var calls = 0
        val launcher = WhatsAppDraft.Launcher { _,_,_ -> calls++ }
        val m = draft()
        val selection = m.candidates(listOf(budi),true).single()
        m.cancel()
        assertFalse(m.select(selection))
        assertFalse(m.open(selection,"halo.",pkg,launcher))
        val e = DraftMandate(WhatsAppDraft.parse(cmd.replace("Budi",target)),pkg)
        assertFalse(e.select(Destination("Sari","12025550102",Origin.CONTACT)))
        assertFalse(e.draft.openReviewed(pkg,other.number,launcher))
        assertEquals(0,calls)
    }

    @Test fun addressEquivalenceAndConflicts() {
        fun valid(expected:String, a:String, b:String, complete:Boolean=true) =
            ConversationProof(expected).apply { header(a,b,complete) }.matches("ok","ok",true)
        for (same in listOf("Profil kontak", "Nomor: +1 (202) 555-0101 (kantor)", "+1\u00a0202\u202f555‑0101",
            "Rumah +１ ２０２ ５５５ ０１０１", "\u200e+1 202 555 0101\u200f"))
            assertTrue(same,valid(target,target,same))
        for (diff in listOf("Nomor: +1 202-555-0102", "+1 (202) 555-0102 seluler",
            "Rumah +1 202 555 0101, kantor +1 202 555 0102", "nomor +1\u202f202‐555‐0102",
            "Profil @sari","Nomor +1 202…","[PHONE]","x@example.org"))
            assertFalse(diff,valid(target,target,diff))
        assertTrue(valid("081234567890","+62 (812) 3456-7890","Nomor: 0812 3456 7890"))
        assertFalse(valid("081234567890","+6281234567890","Nomor: 0812 3456 7891"))
        assertFalse(valid(target,target,"",false))
        assertFalse(valid("Budi","Budi",""))
        assertFalse(valid(target,"Budi","Nomor lama +1 202-555-0101"))
        assertFalse(valid(target,target,"[EMAIL]"))
    }

    @Test fun conversationIsCurrent() {
        val title = UiElementSnapshot("a",pkg,"TEXT","View",text=target,resourceId="chat_title",
            left=0,top=0,right=10,bottom=10)
        fun screen(raw:String) = ScreenDigest(pkg,listOf("chat"),listOf(title,
            ScreenObservationStore.boundContent(title.copy(id="b",resourceId="message_input",editable=true,text=raw))))
        fun match(body:String,s:ScreenDigest) = MessageContinuation.matches(pkg,target,body,s)
        for (body in listOf("a".repeat(159),"a".repeat(160),"a".repeat(158)+"😀")) {
            val s=screen(body)
            assertTrue(match(body,s))
            assertFalse(match(body,screen(body+"X")))
            assertFalse(match(body,s.copy(packageName="other")))
            assertFalse(match(body,s.copy(elements=listOf(title))))
            assertFalse(match(body,s.copy(elements=s.elements+title.copy(contentDescription="HP +1 (202) 555-0102"))))
        }
    }

    @Test fun sendApprovalAndEvidenceUseSameAddress() {
        val goal = "Kirim pesan halo ke +1 (202) 555-0101 dari WA"
        val send = PlanStep("s","Kirim pesan",ToolRegistry.CLICK_TEXT,"Kirim",verifyText="Pesan terkirim")
        assertEquals(target, SemanticMessageParser.parse(goal).address)
        assertTrue(GoalCoveragePolicy.approvalDetailsFor(goal,send,pkg).contains(target))
        fun proof(line:String) = OutcomeEvidencePolicy.assess(taskId="test",goal=goal,step=send,
            priorSteps=listOf(PlanStep("t","Ketik",ToolRegistry.TYPE_TEXT,"halo")),preActionLines=listOf("chat"),
            postActionLines=listOf(line),actionMessage="klik",actionStartedAt=100L,observedAt=150L)!!
        assertFalse(proof("Klik").valid)
        assertFalse(proof("Pesan terkirim halo $target, juga +1 202-555-0102").valid)
        val ok=proof("Pesan terkirim halo +1 202 555 0101")
        assertTrue(ok.reason,ok.valid)
        assertFalse(ok.detail.contains(target))
        assertFalse(ok.goalFingerprint.contains(target))
    }

    @Test fun historicalCommandsAndConstraints() {
        for (q in listOf("Buka WhatsApp","Bukain WA dong")) assertEquals("WhatsApp",LocalAppCommandParser.parseTarget(q))
        for (q in listOf("Cari Budi tanpa mengirim pesan","Jangan kirim tetapi cari Budi","Jangan kirim dulu, tunjukkan drafnya")) {
            val i=RequestIntentClassifier.classify(q)
            assertTrue(q,RequestedEffect.SEND in i.negativeEffects)
            assertFalse(q,RequestedEffect.SEND in i.permittedEffects)
        }
        assertEquals(RequestedAction.SEND_MESSAGE,RequestIntentClassifier.classify("Jangan lupa kirim pesan ke Budi").requestedAction)
        for (q in listOf("Bagaimana cara mengirim pesan?", "Kalau saya minta, siapkan pesan WhatsApp untuk Budi, isinya halo.",
            "Jangan buat pesan WA untuk Budi", "Buka WhatsApp lalu cari Budi", "Buat pesan untuk Budi lalu buka kamera")) {
            assertNull(q,LocalCapabilityAdapter.localDraft(q))
            assertNull(q,WhatsAppDraft.incompleteSend(q))
        }
        assertEquals(RequestedAction.PLAY_MEDIA, RequestIntentClassifier.classify("Putarkan lagu Bunga di Musicolet").requestedAction)
        assertEquals(RequestedAction.OPEN_APP, RequestIntentClassifier.classify("Buka kamera tanpa mengambil foto").requestedAction)
    }

    @Test fun editingAfterSendExclusionDoesNotExtendTimeOrCarryAuthority() {
        val previous = draft()
        assertTrue(previous.select(previous.candidates(listOf(budi), true).single()))
        val recent = RecentDraft()
        val ticket = com.example.asu.ExecutionControl.Ticket("initial", "test")
        recent.remember(previous, 50, ticket)
        assertTrue(RecentDraft.localEdit("Batalkan bagian pengiriman, lanjutkan penyusunan draf dan ringkas pekerjaan yang tersisa."))
        assertFalse(RecentDraft.localEdit("Jangan kirim, edit draf dan kirim ke Budi"))
        val edit = DraftMandate(previous.draft.edit("revisi"), previous.pkg)
        recent.replace(previous, edit)
        assertEquals("revisi", recent.get(119999, ticket)?.draft?.payload)
        assertNull(edit.selected)
        assertNull(recent.get(120051, ticket))
        recent.remember(edit, 55, ticket)
        assertNull(recent.get(60, ticket.copy(revision = "next")))
        assertNull(recent.get(61, ticket))
    }
}
