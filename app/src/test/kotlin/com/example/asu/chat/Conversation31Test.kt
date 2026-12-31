package com.example.asu.chat

import com.example.asu.core.AsuMode
import com.example.asu.executor.ActionExecutor
import com.example.asu.llm.AiBrain
import com.example.asu.llm.LlmProvider
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.planner.MultiStepPlanner
import com.example.asu.prefs.UserPrefs
import com.example.asu.web.WebSearchHit
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Extra controls outside CH31. Only external transports and observation of I/O are substituted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class Conversation31Test : ChatOrchestratorListener {
    private val ctx = RuntimeEnvironment.getApplication()
    private val prefs = object : UserPrefs(ctx) {
        override var geminiApiKey = "mock"
        override var groqApiKey = ""
    }
    private val name = "conversation-${System.nanoTime()}.db"
    private lateinit var db: AppDatabase
    private lateinit var chat: AsuChatOrchestrator
    private val prompts = CopyOnWriteArrayList<String>()
    private val requests = CopyOnWriteArrayList<String>()
    private val received = CopyOnWriteArrayList<String>()
    private val speech = CopyOnWriteArrayList<String>()
    private val updates = CopyOnWriteArrayList<String>()
    private var revokeBeforeSpeech = false
    private var proposal: String? = null

    override fun onUserMessageAdded(text: String) = Unit
    override fun onAiMessageAdded(text: String) { received += text }
    override fun onAiMessageUpdated(text: String) { updates += text }
    override fun onSpeechRequested(text: String) { speech += text }
    override fun onProcessingStateChanged(isProcessing: Boolean) = Unit
    override fun onSearchReady(speech: Boolean, take: () -> String?): Boolean {
        if (speech && revokeBeforeSpeech) prefs.remoteReasoning = false
        val text = take() ?: return false
        check(take() == null)
        if (speech) onSpeechRequested(text) else onAiMessageAdded(text)
        return true
    }

    @Before fun setup() {
        checkNotNull(prefs.currentChatHistoryScope())
        prefs.remoteReasoning = true
        check(ModeStore(ctx).set(AsuMode.ON))
        com.example.asu.policy.AttestationAuthority.resetForTest(ctx)
        StageChainStore.clearAllForTest()
        db = AppDatabase.create(ctx, name, true)
        AppDatabase.setInstanceForTest(db)
        val action = ActionExecutor()
        fun field(o: Any, key: String) = o.javaClass.getDeclaredField(key).apply { isAccessible = true }
        val web = (field(action, "webActionExecutor\$delegate").get(action) as Lazy<*>).value!!
        val lookup: (String) -> List<WebSearchHit> = { q ->
            requests += q
            listOf("a","b").map { WebSearchHit("title", "https://example.org/$it", "snippet") }
        }
        field(web, "searchWeb").set(web, lookup)
        val provider = object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?): String {
                prompts += prompt
                check("🔐" !in systemInstruction.orEmpty() && "41 kali" !in systemInstruction.orEmpty())
                return proposal ?: JSONObject().put("type","action").put("action","webSearch")
                    .put("target",prompt.substringAfter(" ")).put("details","").toString()
            }
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                emit(generateResponse(prompt,systemInstruction))
            }
        }
        chat = AsuChatOrchestrator(db,prefs,action)
        val brain = AiBrain(prefs,{ provider },{ provider },{ _,_ -> provider },{ provider })
        field(chat,"aiBrain").set(chat,brain)
        val planner = field(chat,"multiStepPlanner").get(chat) as MultiStepPlanner
        planner.actionDispatchOverride = { a,t,c,d,task,step,risk,cb ->
            check(a == "webSearch" && d.isBlank() && "🔐" !in risk)
            action.executeActionAfterScreenGuard(a,t,c,d,task,step,risk,cb)
        }
    }

    @After fun cleanup() {
        AppDatabase.setInstanceForTest(null)
        db.close()
        ctx.deleteDatabase(name)
        StageChainStore.clearAllForTest()
    }

    private suspend fun send(text: String) = chat.handleMessage(text,ctx,this)
    private val mixed = "Catat “🔐 Lili  serta  Madu”, hitung 41 kali 2 dan cari di web sungai dan danau"
    private val ambiguous = "Hitung 33 kurang 6 serta 5 ditambah 11 lalu catat hasilnya"

    @Test fun oneQueryTwoLinksAndResume() = runBlocking {
        send(mixed)
        chat.resumePendingWork(ctx,this@Conversation31Test)
        check(prompts == listOf("Cari sungai dan danau") && requests == listOf("sungai dan danau"))
        check(received.count { " = 82" in it } == 1 && received.count { "🔐 Lili  serta  Madu" in it } == 1)
        check(received.count { "sungai dan danau — https://example.org/a" in it } == 1 && updates.isEmpty())
        check(received.none { "Tujuan selesai" in it })
    }

    @Test fun profileCannotInheritChoice() = runBlocking {
        send(ambiguous)
        check(received.joinToString().count { it == '?' } == 1)
        check(prefs.selectChatHistoryProfile(UUID.randomUUID().toString()))
        send("yang pertama")
        check(received.none { "Draf di Chat" in it } && prompts.isEmpty())
    }

    @Test fun singleUseChoice() = runBlocking {
        send(ambiguous)
        send("yang pertama")
        send("yang pertama")
        check(received.count { "Draf di Chat saja • 27" in it } == 1)
        check(received.count { " = 16" in it } == 1 && prompts.isEmpty())
    }

    @Test fun revokeBetweenRecipients() = runBlocking {
        revokeBeforeSpeech = true
        send(mixed)
        check(received.count { "https://" in it } == 1 && speech.none { "https://" in it })
        check(db.chatDao().getRecentMessages().none { "https://" in it.content })
    }

    @Test fun unsolicitedPlanIsNotAuthority() = runBlocking {
        proposal = """{"type":"plan","steps":[{"stepId":"s1","action":"openApp","target":"Clock"}]}"""
        send(mixed)
        check(prompts.size == 1 && requests.isEmpty() && received.count { " = 82" in it } == 1)
        check(received.none { "https://" in it } && db.plannerDao().getTasksWithStageChainState().isEmpty())
    }

    @Test fun ambiguousMethodAndOrder() = runBlocking {
        send("Hitung 88 kali 3 dan cari di web tari Bali hanya jika disetujui")
        send("Hitung 78 bagi 0 kemudian cari di web burung air")
        check(received.none { " = 264" in it } && received.any { "nol" in it })
        check(prompts.isEmpty() && requests.isEmpty())
    }
}
