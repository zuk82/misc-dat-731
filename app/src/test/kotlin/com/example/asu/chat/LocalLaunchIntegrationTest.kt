package com.example.asu.chat

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.MediaStore
import com.example.asu.accessibility.ASuAccessibilityService
import com.example.asu.core.ActionStatus
import com.example.asu.core.AsuMode
import com.example.asu.discovery.AndroidCatalog
import com.example.asu.executor.ActionExecutor
import com.example.asu.executor.LocalLaunch
import com.example.asu.memory.AppDatabase
import com.example.asu.monitor.ModeStore
import com.example.asu.observe.ScreenDigest
import com.example.asu.policy.Policy
import com.example.asu.prefs.UserPrefs
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
class LocalLaunchIntegrationTest {
    @get:Rule val scenario = org.junit.rules.TestName()
    private val app = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(app.packageManager)
    private val service by lazy { Robolectric.buildService(ASuAccessibilityService::class.java).create().get() }
    private val pkg = "sample.open"
    private var calls = 0
    private var permit = true
    private var screen = listOf("Beranda")
    private val executor = ActionExecutor(serviceProvider = { service }, policyChecker = { id, _ ->
        calls++
        check(id == pkg)
        if (permit) Policy.Decision.Allowed("fixture") else Policy.Decision.HardBlock(pkg, "fixture")
    }).apply { screenObserverOverride = { ScreenDigest("sample.home", screen) } }

    @Before fun setup() { service; check(ModeStore(app).set(AsuMode.ON)) }

    private fun install(label: String, id: String = pkg, uidNumber: Int = 15321): ComponentName {
        val owner = ApplicationInfo().apply {
            packageName = id
            uid = uidNumber
            enabled = true
            nonLocalizedLabel = label
        }
        packages.installPackage(PackageInfo().apply {
            packageName = id
            applicationInfo = owner
            firstInstallTime = 100
            lastUpdateTime = 101
            longVersionCode = 3
        })
        val info = ActivityInfo().apply {
            applicationInfo = owner
            packageName = id
            name = "$id.Home"
            nonLocalizedLabel = label
            exported = true
            enabled = true
        }
        val component = ComponentName(id, info.name)
        packages.addOrUpdateActivity(info)
        packages.addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        })
        return component
    }

    private fun checkChat(command: String, expect: ComponentName? = null) {
        val name = "open-${System.nanoTime()}.db"
        val db = AppDatabase.create(app, name, allowMainThreadQueries = true)
        val answers = mutableListOf<String>()
        try {
            val chat = AsuChatOrchestrator(db, UserPrefs(app), executor)
            val listener = object : ChatOrchestratorListener {
                override fun onUserMessageAdded(text: String) {}
                override fun onAiMessageAdded(text: String) { if (text.isNotBlank()) answers.add(text) }
                override fun onAiMessageUpdated(text: String) { answers.add(text) }
                override fun onSpeechRequested(text: String) {}
                override fun onProcessingStateChanged(isProcessing: Boolean) {}
            }
            val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
            try {
                val result = worker.submit<Unit> {
                    runBlocking { chat.handleMessage(command, app, listener) }
                }
                val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(60)
                while (!result.isDone && System.nanoTime() < deadline) {
                    shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(5)
                }
                result.get(1, java.util.concurrent.TimeUnit.SECONDS)
            } finally {
                worker.shutdownNow()
            }
            val sent = generateSequence { shadowOf(app).nextStartedActivity }.toList()
            println("CHAT|${scenario.methodName}|$command|policy=$calls|sent=${sent.map { it.component }}|feedback=$answers")
            check(answers.size == 1 && answers.none { it.contains("berhasil", true) || it.startsWith("Error:") })
            if (expect == null) check(sent.isEmpty()) else {
                check(calls == 2 && sent.single().component == expect)
                check(sent.single().action == Intent.ACTION_MAIN && sent.single().categories == setOf(Intent.CATEGORY_LAUNCHER))
                check(answers.single().contains("belum bisa memastikan"))
            }
        } finally { db.close(); app.deleteDatabase(name) }
    }

    @Test fun fallbackOnlyBeforeAnyAttempt() {
        val options = requireNotNull(LaunchPlan.alternatives(
            "Buka aplikasi sample.first, kalau belum terpasang gunakan sample.open"))
        assertNull(LaunchPlan.available(app, options))
        install("Second")
        assertEquals(pkg, LaunchPlan.available(app, options)?.pkg)
        install("First", "sample.first", 15325)
        assertEquals("sample.first", LaunchPlan.available(app, options)?.pkg)
        check(shadowOf(app).nextStartedActivity == null)
    }

    @Test fun explicit() = checkChat("Buka WhatsApp", install("WhatsApp"))
    @Test fun informal() = checkChat("Bukain WA dong", install("WhatsApp"))
    @Test fun english() = checkChat("Open Atlas", install("Atlas"))
    @Test fun music() = checkChat("Buka My Music", install("My Music"))
    @Test fun nusa() = checkChat("Buka My Nusa", install("My Nusa"))
    @Test fun quoted() = checkChat("Buka \"Lu\u0301a\"", install("Lúa"))
    @Test fun generic() {
        val camera = install("Lens")
        packages.addIntentFilterForActivity(camera, IntentFilter(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        })
        checkChat("Buka aplikasi kamera", camera)
    }
    @Test fun missing() = checkChat("Buka Atlas")
    @Test fun duplicate() { install("Atlas"); install("Atlas","sample.second",15444); checkChat("Buka Atlas") }
    @Test fun denied() { install("Atlas"); permit = false; checkChat("Buka Atlas"); check(calls == 1) }
    @Test fun off() { install("Atlas"); ModeStore(app).set(AsuMode.OFF); checkChat("Buka Atlas"); check(calls == 0) }
    @Test fun emptyScreen() { install("Atlas"); screen = emptyList(); checkChat("Buka Atlas"); check(calls == 1) }
    @Test fun nearQuoted() { install("Lua"); checkChat("Buka \"Lúa\"") }
    @Test fun ambiguousAlias() {
        install("Reader")
        executor.launchChoices.confirmAlias("Atlas", AndroidCatalog(app).visible().single { it.handler.component.pkg == pkg }.handler)
        install("Atlas","sample.second",15444)
        checkChat("Buka Atlas")
    }
    @Test fun alias() {
        val component = install("Reader")
        executor.launchChoices.confirmAlias("Atlas", AndroidCatalog(app).visible().single { it.handler.component.pkg == pkg }.handler)
        checkChat("Buka Atlas", component)
    }
    @Test fun cancelled() {
        install("Atlas")
        val r = executor.openLocal(app,"Buka Atlas","Atlas","") { false }
        check(!r.isSuccess && calls == 0 && shadowOf(app).nextStartedActivity == null)
    }
    @Test fun replaced() {
        install("Atlas")
        val r = LocalLaunch(app,service,executor.launchChoices).run("Buka Atlas","Atlas",{true}) {
            packages.removePackage(pkg); install("Atlas",pkg,19999); null
        }
        check(!r.isSuccess && shadowOf(app).nextStartedActivity == null)
    }
    @Test fun repeatedCallback() {
        val component = install("Atlas")
        val attempt = LocalLaunch(app,service,executor.launchChoices)
        val first = attempt.run("Buka Atlas","Atlas",{true}) { null }
        val second = attempt.run("Buka Atlas","Atlas",{true}) { null }
        check(first.status == ActionStatus.RESULT_UNKNOWN && second.status == ActionStatus.REJECTED)
        check(shadowOf(app).nextStartedActivity?.component == component && shadowOf(app).nextStartedActivity == null)
    }
    @Test fun monitorNoSession() {
        install("Atlas")
        ModeStore(app).set(AsuMode.MONITOR)
        com.example.asu.monitor.InteractionSession(app).clear()
        val r = executor.openLocal(app,"Buka Atlas","Atlas","") { true }
        check(!r.isSuccess && calls == 0 && shadowOf(app).nextStartedActivity == null)
    }
}
