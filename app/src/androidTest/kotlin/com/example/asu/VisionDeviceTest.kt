package com.example.asu

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.example.asu.observe.ProgressVision
import java.io.ByteArrayOutputStream
import org.junit.Test

class VisionDeviceTest {
    @Test fun offlineCrop() {
        val bitmap = Bitmap.createBitmap(800,40,Bitmap.Config.ARGB_8888)
        val pixels = IntArray(800*40) { if (it%800 < 320) -1 else -16777216 }
        bitmap.setPixels(pixels,0,800,0,0,800,40)
        val png = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,png))
        bitmap.recycle()
        val bytes = png.toByteArray()
        val times = List(12) {
            val start = SystemClock.elapsedRealtimeNanos()
            val answer = ProgressVision.inspect(null,0,true) { bytes.inputStream() }
            check("40%" in answer && "Perkiraan" in answer)
            (SystemClock.elapsedRealtimeNanos()-start)/1000
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.openFileOutput("vision-us.txt",0).bufferedWriter().use { it.write(times.joinToString("\n")) }
    }
}
