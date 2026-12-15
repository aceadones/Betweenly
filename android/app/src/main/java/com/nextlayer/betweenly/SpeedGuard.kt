package com.nextlayer.betweenly

import android.content.Context
import android.location.Location
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Speed alert. Each person can set a speed limit for the other (in km/h). The limit travels to the
 * other phone as a tiny encrypted message. While that phone shares its live location it checks its
 * own speed on the phone itself, and only when it goes over the limit it tells the setter once
 * every 5 minutes. Speed readings are never sent otherwise, and nothing is checked without live sharing.
 *
 * DATA-FLOW: `{"t":"spdlim","kmh":N}` (the limit, 0 = off) and `{"t":"spd","kmh":N}` (current speed when
 * over the limit), both encrypted to the partner via the relay; the alert carries a wake ping.
 */
object SpeedGuard {
    private const val PREFS = "speed_guard"
    private const val COOLDOWN_MS = 5 * 60_000L
    val choices = listOf(0, 60, 80, 100, 120)

    private const val OVER_MS = 60_000L
    @Volatile private var lastAlertAt = 0L
    @Volatile private var overSince = 0L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The limit I set for my partner (km/h, 0 = off). Shown in the Track screen. */
    fun partnerLimit(context: Context): Int = prefs(context).getInt("for_partner", 0)

    private val revFlow = MutableStateFlow(0)

    /** Changes whenever a request, an answer or a limit changes, so screens redraw. */
    val changes: StateFlow<Int> = revFlow

    private fun bump() { revFlow.value = revFlow.value + 1 }

    /** The limit my partner set for me AND I allowed. Only this is ever checked or reported. */
    fun myLimit(context: Context): Int = prefs(context).getInt("for_me", 0)

    /** A limit my partner asked for that I have not answered yet (0 = none). */
    fun pendingLimit(context: Context): Int = prefs(context).getInt("pending", 0)

    /** What my partner answered to my request: 1 allowed, 0 declined, -1 no answer yet. */
    fun partnerAnswer(context: Context): Int = prefs(context).getInt("answer", -1)

    /** I allow the request. Speed is reported only after this. */
    fun allow(context: Context) {
        val app = context.applicationContext
        val v = pendingLimit(app)
        if (v <= 0) return
        prefs(app).edit().putInt("for_me", v).putInt("pending", 0).apply()
        bump()
        answer(app, true)
    }

    /** I decline, or I turn an allowed alert off. Nothing is reported afterwards. */
    fun turnOff(context: Context) {
        val app = context.applicationContext
        prefs(app).edit().putInt("for_me", 0).putInt("pending", 0).apply()
        overSince = 0L
        bump()
        answer(app, false)
    }

    private fun answer(app: Context, ok: Boolean) {
        AppScope.scope.launch {
            // DATA-FLOW: my yes or no to the speed request, encrypted, to my partner. No wake ping.
            Outbox.send(app, JSONObject().put("t", "spdans").put("ok", if (ok) 1 else 0), wake = false)
        }
    }

    fun onAnswer(context: Context, json: JSONObject) {
        prefs(context).edit().putInt("answer", json.optInt("ok", 0)).apply()
        bump()
    }

    /** True when the limit I chose has reached the relay. False means the chip should say "not sent". */
    fun synced(context: Context): Boolean = prefs(context).getBoolean("synced", true)

    suspend fun setPartnerLimit(context: Context, kmh: Int): Boolean {
        val v = kmh.coerceIn(0, 300)
        prefs(context).edit().putInt("for_partner", v).putBoolean("synced", false).putInt("answer", -1).apply()
        bump()
        return sendLimit(context, v)
    }

    private suspend fun sendLimit(context: Context, v: Int): Boolean {
        // DATA-FLOW: the speed limit number, encrypted, to my partner. No wake ping.
        val ok = Outbox.send(context.applicationContext, JSONObject().put("t", "spdlim").put("kmh", v), wake = false)
        if (ok) prefs(context).edit().putBoolean("synced", true).apply()
        return ok
    }

    /** Sends the limit again (app start, Track screen). Skipped when no limit is on. */
    fun resync(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        if (!Store.isPaired(app)) return
        val v = partnerLimit(app)
        if (v <= 0 || (!force && synced(app))) return
        AppScope.scope.launch { sendLimit(app, v) }
    }

    /** Forget both limits and the last speed (unpair). */
    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
        overSince = 0L
        lastAlertAt = 0L
    }

    /** The partner's live speed in km/h while a limit is on, else -1. */
    fun partnerSpeed(context: Context): Int = prefs(context).getInt("partner_kmh", -1)

    fun onPartnerSpeed(context: Context, kmh: Int) {
        prefs(context).edit().putInt("partner_kmh", kmh).apply()
    }

    /** A limit from my partner is only a request. Nothing is measured or sent until I allow it. */
    fun onLimit(context: Context, json: JSONObject) {
        val v = json.optInt("kmh", 0).coerceIn(0, 300)
        val p = prefs(context)
        if (v == 0) {
            p.edit().putInt("for_me", 0).putInt("pending", 0).apply()
            overSince = 0L
        } else if (v != p.getInt("for_me", 0)) {
            p.edit().putInt("pending", v).apply()
            ChatNotifications.onSpeedRequest(context)
        }
        bump()
    }

    /** Called with each live fix on the phone that is moving. */
    fun check(context: Context, loc: Location) {
        val limit = myLimit(context)
        if (limit <= 0 || !loc.hasSpeed() || (loc.hasAccuracy() && loc.accuracy > 50f)) {
            overSince = 0L
            return
        }
        val kmh = (loc.speed * 3.6f).toInt()
        val now = System.currentTimeMillis()
        if (kmh <= limit) {
            overSince = 0L
            return
        }
        // Only after a full minute over the limit, then once every 5 minutes while still over it.
        if (overSince == 0L) overSince = now
        if (now - overSince < OVER_MS || now - lastAlertAt < COOLDOWN_MS) return
        lastAlertAt = now
        val app = context.applicationContext
        AppScope.scope.launch {
            // DATA-FLOW: my current speed in km/h, encrypted, to my partner who set the limit, plus a wake ping.
            Outbox.send(app, JSONObject().put("t", "spd").put("kmh", kmh).put("lim", limit), wake = true)
        }
    }

    fun onAlert(context: Context, json: JSONObject) {
        val kmh = json.optInt("kmh", 0)
        if (kmh <= 0) return
        ChatNotifications.onSpeed(context, kmh)
    }
}
