package com.nextlayer.betweenly

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import org.json.JSONObject

/**
 * Touch: you press and release in the rhythm you like (a heartbeat, a long hold) and your partner's
 * phone vibrates with the same rhythm.
 *
 * DATA-FLOW: `{"t":"touch","p":[ms,...]}` is up to 40 numbers (gaps and presses), encrypted, to the
 * partner via the relay with a wake ping. No text, no location.
 */
object Touch {
    private const val MAX_STEPS = 40
    private const val MAX_STEP_MS = 8_000L
    @Volatile private var lastIn = 0L
    @Volatile private var pending: List<Long>? = null
    @Volatile private var pendingAt = 0L

    /** Called when the app comes to the front: replays a heartbeat that arrived while it was away (within 10 minutes). */
    fun replayPending(context: Context) {
        val p = pending ?: return
        pending = null
        if (System.currentTimeMillis() - pendingAt > 10 * 60_000L) return
        vibrate(context, p)
    }

    fun message(timings: List<Long>): JSONObject {
        val arr = org.json.JSONArray()
        timings.take(MAX_STEPS).forEach { arr.put(it.coerceIn(0L, MAX_STEP_MS)) }
        return JSONObject().put("t", "touch").put("p", arr)
    }

    suspend fun send(context: Context, timings: List<Long>): Boolean {
        if (timings.isEmpty()) return false
        // DATA-FLOW: the rhythm of a touch (numbers only), encrypted, to my partner, plus an empty wake ping.
        return Outbox.send(context, message(timings), wake = true)
    }

    fun onIncoming(context: Context, json: JSONObject) {
        val now = System.currentTimeMillis()
        if (now - lastIn < 3_000L) return
        lastIn = now
        val arr = json.optJSONArray("p") ?: return
        val out = ArrayList<Long>()
        for (i in 0 until minOf(arr.length(), MAX_STEPS)) out.add(arr.optLong(i, 0L).coerceIn(0L, MAX_STEP_MS))
        if (out.isEmpty() || out.sum() > 12_000L) return
        // A waveform starts with a pause, so a pattern that opens with a press gets a zero first.
        // The phone buzzes at once even with the app in the background (alarm-type vibration is not
        // blocked for background apps). The pattern is also kept so tapping the notice replays it.
        // Alarm-type vibration would also cut through Do Not Disturb and silent mode, so it is only used
        // when the phone is not in either; otherwise the heartbeat waits and plays when the app opens.
        val quiet = try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            nm.currentInterruptionFilter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL ||
                am.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT
        } catch (_: Exception) {
            false
        }
        if (!quiet || AppState.foreground) vibrate(context, out)
        TouchFx.push(out)
        com.nextlayer.betweenly.ui.ThinkingWidget.markReceived(context)
        if (!AppState.foreground) {
            pending = out
            pendingAt = now
        }
        ChatNotifications.onActivity(context, NotifEvent.Touch, open = "touch")
    }

    @Volatile private var kissing = false
    @Volatile private var lastBuzz = 0L

    /**
     * A live kiss: [on] true while my partner holds the kiss button (repeated about every 1.5 seconds as a
     * keep-alive), false when they let go. Each "on" makes this phone buzz for a few seconds, so it stops by
     * itself if the signal stops. In silent mode or Do Not Disturb with the app in the background it is
     * not played, like a heartbeat.
     * DATA-FLOW: `{"t":"kiss","on":bool}`, encrypted, to my partner (the first one with a wake ping). No content.
     */
    fun onKiss(context: Context, json: JSONObject) {
        val on = json.optBoolean("on", false)
        if (!on) {
            kissing = false
            TouchFx.kissUntil.value = 0L
            TouchFx.kissPos.value = null
            hold(context, false)
            return
        }
        val now = System.currentTimeMillis()
        val first = !kissing
        kissing = true
        TouchFx.kissUntil.value = now + 3_500L
        val kx = json.optDouble("x", -1.0).toFloat()
        val ky = json.optDouble("y", -1.0).toFloat()
        TouchFx.kissPos.value = if (kx in 0f..1f && ky in 0f..1f) TouchFx.KissPos(kx, ky) else null
        val quiet = try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            nm.currentInterruptionFilter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL ||
                am.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT
        } catch (_: Exception) {
            false
        }
        // Position updates arrive many times a second. The buzz is a 3.5 s one-shot, so renew it only near its end.
        val buzzDue = first || now - lastBuzz > 2_500L
        if (buzzDue && (!quiet || AppState.foreground)) {
            lastBuzz = now
            kissBuzz(context)
        }
        if (first && !AppState.foreground) ChatNotifications.onActivity(context, NotifEvent.Touch, open = "touch")
    }

    /** [x] and [y] are where the kiss is, 0..1 of the touch area; leave both at -1 for no position. */
    suspend fun sendKiss(context: Context, on: Boolean, wake: Boolean, x: Float = -1f, y: Float = -1f): Boolean {
        val json = JSONObject().put("t", "kiss").put("on", on)
        if (on && x in 0f..1f && y in 0f..1f) {
            json.put("x", Math.round(x * 1000f) / 1000.0).put("y", Math.round(y * 1000f) / 1000.0)
        }
        return Outbox.send(context, json, wake = wake)
    }

    private fun kissBuzz(context: Context) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            val effect = VibrationEffect.createOneShot(3_500L, VibrationEffect.DEFAULT_AMPLITUDE)
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
            }
        } catch (_: Exception) {
        }
    }

    fun vibrate(context: Context, timings: List<Long>) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            val effect = VibrationEffect.createWaveform(timings.toLongArray(), -1)
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build())
            }
        } catch (_: Exception) {
        }
    }

    fun hold(context: Context, on: Boolean) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            if (on) v.vibrate(VibrationEffect.createOneShot(MAX_STEP_MS, VibrationEffect.DEFAULT_AMPLITUDE)) else v.cancel()
        } catch (_: Exception) {
        }
    }
}
