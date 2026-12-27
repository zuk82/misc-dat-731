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
        val vertical = Bitmap.createBitmap(12,200,Bitmap.Config.ARGB_8888)
        vertical.setPixels(IntArray(2400) { if (it / 12 >= 140) -1 else -16777216 },0,12,0,0,12,200)
        val output = ByteArrayOutputStream()
        check(vertical.compress(Bitmap.CompressFormat.PNG,100,output))
        vertical.recycle()
        val reading = ProgressVision.inspect(null,0,true) { output.toByteArray().inputStream() }
        check("30%" in reading && "bawah" in reading && "70%" in reading && "atas" in reading)
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        ctx.openFileOutput("vision-us.txt",0).bufferedWriter().use { it.write(times.joinToString("\n")) }
    }
}
