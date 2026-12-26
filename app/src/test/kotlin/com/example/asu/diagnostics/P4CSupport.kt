package com.example.asu.diagnostics

import com.example.asu.chat.ChatOrchestratorListener
import com.example.asu.core.AsuMode
import com.example.asu.monitor.ModeStore
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal data class P4CMeasurement(
    val contracts: List<String>,
    val scenario: String,
    val expected: Map<String, Any?>,
    val actual: Map<String, Any?>,
    val status: String,
    val note: String = ""
)

internal object P4CResultStore {
    private val records = mutableListOf<P4CMeasurement>()

    @Synchronized
    fun record(measurement: P4CMeasurement) {
        records += measurement
    }

    @Synchronized
    fun write() {
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        val arr = JSONArray()
        records.forEach { m ->
            arr.put(JSONObject().apply {
                put("contracts", JSONArray(m.contracts))
                put("scenario", m.scenario)
                put("expected", JSONObject(m.expected as Map<*, *>))
                put("actual", JSONObject(m.actual as Map<*, *>))
                put("status", m.status)
                put("note", m.note)
            })
        }
        File(root, "P4C_RUNTIME_RESULTS.json").writeText(arr.toString(2))
    }

    @Synchronized
    fun count(): Int = records.size

    @Synchronized
    fun writeOracleSelfTest(observed: Map<String, String>) {
        val root = p4e1EvidenceRoot()
        root.mkdirs()
        val obj = JSONObject()
        observed.forEach { (name, status) -> obj.put(name, status) }
        File(root, "P4C_ORACLE_SELFTEST.json").writeText(obj.toString(2))
    }
}

internal object P4COracle {
    /** PASS/FAIL/NOT_MEASURED, with exception observations always failing closed. */
    fun evaluate(expected: Map<String, Any?>, actual: Map<String, Any?>): String {
        if (actual["exception"] != null) return "FAIL"
        val scope = actual["measurementScope"]?.toString().orEmpty()
        if (scope.isBlank() || scope == "NOT_MEASURED") return "NOT_MEASURED"
        if ((actual["callbackCount"] as? Number)?.toInt() == 0) return "NOT_MEASURED"
        expected.forEach { (key, expectedValue) ->
            if (key in setOf("exception", "measurementScope", "callbackCount")) return@forEach
            if (actual[key] != expectedValue) return "FAIL"
        }
        val chat = (actual["chatOutput"] as? List<*>)?.joinToString(" ").orEmpty()
        if (actual["goalVerified"] == false && chat.contains("✅")) return "FAIL"
        return "PASS"
    }
}

internal class P4CRecordingListener : ChatOrchestratorListener {
    val userMessages = mutableListOf<String>()
    val aiMessages = mutableListOf<String>()
    val aiUpdates = mutableListOf<String>()
    val speechRequests = mutableListOf<String>()
    val processingStates = mutableListOf<Boolean>()

    override fun onUserMessageAdded(text: String) { userMessages += text }
    override fun onAiMessageAdded(text: String) { aiMessages += text }
    override fun onAiMessageUpdated(text: String) { aiUpdates += text }
    override fun onSpeechRequested(text: String) { speechRequests += text }
    override fun onProcessingStateChanged(isProcessing: Boolean) { processingStates += isProcessing }

    fun allAi(): List<String> = aiMessages + aiUpdates
}

internal fun p4cEnableModeOn(context: android.content.Context) {
    check(ModeStore(context).set(AsuMode.ON))
}

internal fun p4cSetPrivateField(target: Any, name: String, value: Any?) {
    val field = target.javaClass.getDeclaredField(name)
    field.isAccessible = true
    field.set(target, value)
}

internal fun p4cGetPrivateField(target: Any, name: String): Any? {
    val field = target.javaClass.getDeclaredField(name)
    field.isAccessible = true
    return field.get(target)
}

internal fun p4cRunWithMainLooper(block: suspend () -> Unit) {
    val error = AtomicReference<Throwable?>()
    val done = CountDownLatch(1)
    Thread {
        try {
            runBlocking { block() }
        } catch (t: Throwable) {
            error.set(t)
        } finally {
            done.countDown()
        }
    }.start()
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
    while (done.count > 0L && System.nanoTime() < deadline) {
        ShadowLooper.idleMainLooper()
        done.await(10, TimeUnit.MILLISECONDS)
    }
    ShadowLooper.idleMainLooper()
    error.get()?.let { throw it }
    check(done.count == 0L) { "bounded P4C diagnostic timed out waiting for main-looper coroutine" }
}
