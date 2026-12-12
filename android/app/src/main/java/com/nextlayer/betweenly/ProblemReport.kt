package com.nextlayer.betweenly

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.launch

/**
 * Keeps the last crash or "not responding" report on this phone, so it can be copied from Settings
 * and pasted to the developer. Nothing is sent anywhere by the app.
 *
 * DATA-FLOW: this phone only. A stack trace (code names, no messages, no names, no locations).
 */
object ProblemReport {
    private const val PREFS = "problem_report"

    fun install(app: Context) {
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = "CRASH v${BuildConfig.VERSION_NAME} on ${thread.name}\n" + error.stackTraceToString().take(6000)
                save(app, text)
            } catch (_: Throwable) {
            }
            old?.uncaughtException(thread, error)
        }
        AppScope.scope.launch { readExitInfo(app) }
    }

    private fun readExitInfo(app: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val seen = prefs(app).getLong("anr_seen", 0L)
            val anr = am.getHistoricalProcessExitReasons(app.packageName, 0, 5)
                .firstOrNull { it.reason == ApplicationExitInfo.REASON_ANR && it.timestamp > seen } ?: return
            val trace = try {
                anr.traceInputStream?.bufferedReader()?.use { r ->
                    val all = r.readText()
                    val at = all.indexOf("\"main\"")
                    if (at >= 0) all.substring(at, minOf(all.length, at + 5000)) else all.take(5000)
                }.orEmpty()
            } catch (_: Exception) {
                ""
            }
            prefs(app).edit().putLong("anr_seen", anr.timestamp).apply()
            save(app, "NOT RESPONDING v${BuildConfig.VERSION_NAME}\n${anr.description.orEmpty()}\n$trace")
        } catch (_: Exception) {
        }
    }

    @Volatile private var watching = false
    @Volatile private var lastAck = 0L

    /**
     * While the app is on screen, notes where the main thread was stuck whenever it stops answering
     * for more than 1.5 seconds, so a freeze that ends on its own still leaves a report. It wakes twice
     * a second, only in the foreground.
     */
    fun startWatch(app: Context) {
        if (watching) return
        watching = true
        val main = Handler(Looper.getMainLooper())
        lastAck = System.nanoTime()
        Thread({
            var reported = false
            while (watching) {
                val ping = System.nanoTime()
                main.post { lastAck = System.nanoTime() }
                try { Thread.sleep(500) } catch (_: InterruptedException) { return@Thread }
                val stuckMs = (System.nanoTime() - lastAck) / 1_000_000
                if (stuckMs > 1_500 && ping > 0) {
                    if (!reported) {
                        reported = true
                        try {
                            val frames = Looper.getMainLooper().thread.stackTrace.take(40).joinToString("\n") { "  at $it" }
                            save(app, "SLOW v${BuildConfig.VERSION_NAME}: main thread blocked ${stuckMs} ms\n$frames")
                        } catch (_: Throwable) {
                        }
                    }
                } else {
                    reported = false
                }
            }
        }, "slow-watch").apply { isDaemon = true; start() }
    }

    fun stopWatch() {
        watching = false
    }

    private fun prefs(app: Context) = app.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save(app: Context, text: String) {
        prefs(app).edit().putString("last", text).commit()
    }

    fun last(app: Context): String = prefs(app).getString("last", "") ?: ""

    fun clear(app: Context) {
        prefs(app).edit().remove("last").apply()
    }
}
