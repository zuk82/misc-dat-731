package com.example.asu.specialist

import android.content.Context
import com.example.asu.executor.ActionExecutor
import com.example.asu.core.LlmProvider
import com.example.asu.core.SpecialistAnswer
import kotlinx.coroutines.flow.flow
import java.util.UUID

/** Explicit local text review through F's registered agents and production entry point. */
internal class LocalTextReview(
    context: Context,
    executor: ActionExecutor,
    taskId: String,
    profileId: () -> String?
) : SpecialistCommandPort {
    private val registry = AgentRegistry()
    private val engine = ConsultationEngine(registry, Limits(steps = 2, timeoutMs = 1500, deadlineMs = 3000, networkCalls = 0))
    private val runtime = DBackedSpecialistRuntime(
        context = context,
        registry = registry,
        engine = engine,
        executor = executor,
        taskId = taskId,
        profileId = profileId
    )

    init {
        Agenda.install(registry)
        register("kata") { text -> text.split(Regex("\\s+")).count { it.isNotBlank() } }
        register("baris") { text -> text.lineSequence().count { it.isNotBlank() } }
    }

    private fun register(skill: String, count: (String) -> Int) {
        val agent = Agent(skill, skill, "Hitung $skill", "local-text-v1", Location.LOCAL, inputChars = 16500)
        registry.register(agent, object : LlmProvider {
            override suspend fun generateResponse(prompt: String, systemInstruction: String?) = count(prompt).toString()
            override fun streamResponse(prompt: String, systemInstruction: String?) = flow {
                emit(generateResponse(prompt, systemInstruction))
            }
        }, false, providerVersion = 1L, trust = Trust.ON_DEVICE)
        registry.configure(skill, true, Health.READY)
    }

    override suspend fun respond(message: String): String? = assess(message)?.text

    override suspend fun assess(message: String): SpecialistAnswer? {
        if (message.startsWith("/agenda", true)) {
            return Agenda.evaluate(message) { tasks ->
                val operation = OperationScope("agenda-${UUID.randomUUID()}")
                runtime.consultBatch(operation, tasks).map { it.advice }
            }
        }
        if (!message.startsWith("/cek-teks", ignoreCase = true)) return null
        val payload = message.drop(9)
        if (payload.firstOrNull()?.isWhitespace() != true || payload.isBlank())
            return SpecialistAnswer("Gunakan /cek-teks diikuti teks yang ingin dihitung.", false)
        val text = payload.trim()
        if (text.length > 16384) return SpecialistAnswer("Teks melebihi batas 16.384 karakter.", false)
        val operation = OperationScope("local-text-${UUID.randomUUID()}")
        val results = runtime.consultBatch(
            operation,
            listOf(Consultation("kata", "kata", text), Consultation("baris", "baris", text))
        )
        if (results.any { it.advice.status != Status.ANSWERED }) return SpecialistAnswer("Penghitungan lokal belum selesai.", false)
        return SpecialistAnswer("${results[0].advice.text} kata dan ${results[1].advice.text} baris berisi teks.", true)
    }

    override fun close() = runtime.close()
}
