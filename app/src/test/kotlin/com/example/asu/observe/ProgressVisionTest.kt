package com.example.asu.observe

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class ProgressVisionTest {
    private val bar = UiElementSnapshot("e1","safe","PROGRESS","android.widget.ProgressBar",
        left=0,top=0,right=160,bottom=10,progressPercent=65)
    private val screen = ScreenDigest("safe",emptyList(),listOf(bar))

    @Test fun overlappingTargetsAndFullBarsRequireIndependentChecks() {
        val button = bar.copy(role="BUTTON",clickable=true,text="personal",progressPercent=null)
        val digest = screen.copy(elements=listOf(button,button.copy(id="b",left=3),bar.copy(progressPercent=100)))
        val hints = ProgressVision.structureHints(digest)
        check("bertumpuk" in hints && "belum membuktikan" in hints && "personal" !in hints)
        check("bertumpuk" !in ProgressVision.structureHints(screen.copy(elements=listOf(button,button.copy(id="c",visible=false)))))
    }

    @Test fun ambiguousVisibleControlsAreNotProofOfCompletion() {
        val toggle = bar.copy(role="CHECKBOX", text="Pilih", clickable=true, checkable=true, checked=true)
        val both = screen.copy(elements=listOf(toggle, toggle.copy(id="e2", checked=false, top=20, bottom=30)))
        check("berulang" in both.render() && "1 dari 2" in both.render())
        check("Pilih" !in ProgressVision.structureHints(both))
        check("nonaktif" in screen.copy(elements=listOf(toggle.copy(enabled=false))).render())
        check("jendela" in ProgressVision.structureHints(both.copy(elements=both.elements+bar.copy(packageName="overlay"))))
        check(ProgressVision.structureHints(screen.copy(elements=listOf(toggle.copy(editable=true)))).isEmpty())
    }
    @Test fun structureWinsAndIsReportedToPlanner() {
        check(ProgressVision.percent(10f,110f,75f) == 65)
        check(ProgressVision.percent(0f,0f,0f) == null)
        check(ProgressVision.percent(0f,5f,6f) == null)
        check(ProgressVision.inspect(screen,0,true) { error("image opened") }.contains("65%"))
        check(screen.render().contains("progressPercent"))
        check(ProgressVision.structured(screen.copy(elements = listOf(bar,bar))) == null)
    }

    @Test fun staleOrSensitiveObservationsNeverReadBytes() {
        fun forbidden(): Nothing = error("opened")
        ProgressVision.inspect(null,0,false,::forbidden)
        ProgressVision.inspect(null,120001,true,::forbidden)
        ProgressVision.inspect(screen,1501,true,::forbidden)
        ProgressVision.inspect(screen.copy(elements=listOf(bar.copy(editable=true))),50,true,::forbidden)
        ProgressVision.inspect(screen.copy(packageName="android"),50,true,::forbidden)
        ProgressVision.inspect(screen.copy(elements=listOf(bar.copy(packageName="foreign"))),50,true,::forbidden)
        check(!ProgressVision.inspect(null,0,true) { ByteArray(ProgressVision.LIMIT+1).inputStream() }.contains("%"))
    }

    @Test fun inconsistentCutsAndRepeatedStripesHaveNoEstimate() {
        check(ProgressVision.infer(160,12) { x,y -> if(x<30+y*3) -1 else -16777216 } == null)
        check(ProgressVision.infer(160,12) { x,_ -> if(x%2==0) -1 else -16777216 } == null)
        check(ProgressVision.infer(160,12) { _,_ -> -1 } == null)
        check(ProgressVision.infer(160,12) { x,_ -> if (x<64) -1 else -16777216 } == 40)
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun partialPixelsRemainAdvisory() {
        val bmp = Bitmap.createBitmap(200,16,Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        for (x in 0 until 200) for (y in 0 until 16) bmp.setPixel(x,y,if (x<80) -1 else -16777216)
        check(bmp.compress(Bitmap.CompressFormat.PNG,100,output))
        bmp.recycle()
        val result = ProgressVision.inspect(screen.copy(elements=emptyList()),5,true) { output.toByteArray().inputStream() }
        check("40%" in result && "Perkiraan" in result) { result }
    }
}
