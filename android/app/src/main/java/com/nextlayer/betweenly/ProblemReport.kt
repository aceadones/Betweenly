package com.nextlayer.betweenly

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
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

    private fun prefs(app: Context) = app.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save(app: Context, text: String) {
        prefs(app).edit().putString("last", text).commit()
    }

    fun last(app: Context): String = prefs(app).getString("last", "") ?: ""

    fun clear(app: Context) {
        prefs(app).edit().remove("last").apply()
    }
}
