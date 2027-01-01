package com.nextlayer.betweenly

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Debug builds only. A busy day squeezed into a minute: photos set, a full drawing on the shared page, live location
 * and message badges arriving several times a second. Logs how long the screen thread was kept waiting ("STALL").
 */
object DebugStress {
    fun start(app: Context) {
        val seed = java.util.Random(4)
        fun noise(w: Int, h: Int) = Bitmap.createBitmap(IntArray(w * h) { seed.nextInt() or (0xFF shl 24) }, w, h, Bitmap.Config.ARGB_8888)
        AppScope.scope.launch(Dispatchers.IO) {
            val jpeg = java.io.ByteArrayOutputStream().also { noise(200, 200).compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
            Store.setMyAvatar(app, jpeg)
            Store.setPartnerAvatar(app, jpeg)
            val dir = File(app.filesDir, "drawings/shared").apply { mkdirs() }
            File(dir, "mine.png").outputStream().use { noise(1100, 1500).compress(Bitmap.CompressFormat.PNG, 100, it) }
            var i = 0
            while (true) {
                i++
                Store.setPartnerLoc(app, PartnerLoc(48.8584 + i * 1e-6, 2.2945, 12f, 50 + i % 40, true, System.currentTimeMillis(), true, System.currentTimeMillis(), System.currentTimeMillis()))
                Store.setSelfBattery(app, i % 100, false, System.currentTimeMillis())
                ChatStore.noteIncoming(app)
                delay(250)
            }
        }
        val main = Handler(Looper.getMainLooper())
        Thread({
            Thread.sleep(6_000)
            val waits = ArrayList<Long>()
            val end = System.nanoTime() + 32_000_000_000L
            while (System.nanoTime() < end) {
                val t = System.nanoTime()
                val gate = java.util.concurrent.CountDownLatch(1)
                main.post { gate.countDown() }
                while (!gate.await(150, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    Log.i("STUCK", Looper.getMainLooper().thread.stackTrace.take(60).filterIndexed { i, f -> i < 7 || f.className.contains("betweenly") }.take(16).joinToString(" < ") { it.className.substringAfterLast('.') + "." + it.methodName + ":" + it.lineNumber })
                }
                waits.add((System.nanoTime() - t) / 1_000_000)
                Thread.sleep(15)
            }
            val s = waits.sorted()
            Log.i("STALL", "n=${s.size} p95=${s[(s.size * 95) / 100]}ms p99=${s[(s.size * 99) / 100]}ms max=${s.last()}ms over100=${s.count { it > 100 }} over250=${s.count { it > 250 }} waited=${s.filter { it > 32 }.sum()}ms")
        }, "stall").start()
    }
}
