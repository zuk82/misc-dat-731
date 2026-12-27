package com.example.asu

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BoardPipelineTest {
    private fun runCase(effect: String) = runBlocking {
        var status = "Draf artikel Kenari"
        boardPipeline(RuntimeEnvironment.getApplication(), effect, { listOf(status, "Terbitkan") }) {
            status = when (effect) {
                "none" -> status
                "wrong" -> "Artikel Melati terbit"
                else -> "Artikel Kenari terbit"
            }
            it == "Terbitkan"
        }
    }
    @Test fun pauseAtLastObserver() = runCase("pause")
    @Test fun emergencyAtLastObserver() = runCase("stop")
    @Test fun confirmed() = runCase("success")
    @Test fun noEffect() = runCase("none")
    @Test fun wrongArticle() = runCase("wrong")
    @Test fun cancelled() = runCase("cancel")
    @Test fun unavailable() = runCase("missing")
    @Test fun refused() = runCase("denied")
    @Test fun noMemory() = runCase("disabled")
    @Test fun deletion() = runCase("delete")
    @Test fun sessionChanged() = runCase("rotate")
}
