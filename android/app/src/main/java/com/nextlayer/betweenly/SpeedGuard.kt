package com.nextlayer.betweenly

import android.content.Context
import android.location.Location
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

    /** The limit my partner set for me. Checked on this phone. */
    fun myLimit(context: Context): Int = prefs(context).getInt("for_me", 0)

    suspend fun setPartnerLimit(context: Context, kmh: Int): Boolean {
        val v = kmh.coerceIn(0, 300)
        prefs(context).edit().putInt("for_partner", v).apply()
        // DATA-FLOW: the speed limit number, encrypted, to my partner. No wake ping.
        return Outbox.send(context.applicationContext, JSONObject().put("t", "spdlim").put("kmh", v), wake = false)
    }

    fun onLimit(context: Context, json: JSONObject) {
        prefs(context).edit().putInt("for_me", json.optInt("kmh", 0).coerceIn(0, 300)).apply()
    }

    /** Called with each live fix on the phone that is moving. */
    fun check(context: Context, loc: Location) {
        val limit = myLimit(context)
        if (limit <= 0 || !loc.hasSpeed()) {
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
        ChatNotifications.onActivity(context, NotifEvent.Speed, detail = kmh.toString(), open = "track")
    }
}
