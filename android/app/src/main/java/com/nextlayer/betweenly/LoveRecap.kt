package com.nextlayer.betweenly

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The weekly love recap: every Sunday at 8:30 pm India time (6 pm in the Gulf), a card with what the
 * two of you shared that week.
 *
 * Each phone counts on its own, on the phone only: messages, touches and heartbeats, kisses, drawings,
 * game moves and letters, both the ones I send and the ones I get. Both phones see about the same
 * numbers without sending anything.
 *
 * BATTERY: one inexact alarm a week (setAndAllowWhileIdle). Counting is one small preference write per
 * message, written in the background.
 * DATA-FLOW: none. Nothing here leaves the phone.
 */
object LoveRecap {
    private const val PREFS = "love_recap"
    private const val CHANNEL = "love_recap"
    private const val NOTIF_ID = 1020
    private const val REQ_ALARM = 7101
    private const val REQ_OPEN = 7102

    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY
    /** Sunday 4 Jan 1970, 15:00 UTC = 20:30 IST. Weeks run from one Sunday 20:30 IST to the next. */
    private const val ANCHOR = 3 * DAY + 15 * HOUR

    const val MSG = "msg"
    const val TOUCH = "touch"
    const val KISS = "kiss"
    const val DRAW = "draw"
    const val GAME = "game"
    const val LETTER = "letter"
    private val CATS = listOf(MSG, TOUCH, KISS, DRAW, GAME, LETTER)
    private val GAMES = setOf("xo", "dab", "c4", "hang", "duel", "dg", "wd") + ArcadeCore.IDS

    /** The week to show in the lightbox, or -1. Set when the recap is due and the app is open. */
    val show = MutableStateFlow(-1L)

    fun week(now: Long = System.currentTimeMillis()): Long = Math.floorDiv(now - ANCHOR, WEEK)
    fun weekStart(week: Long): Long = ANCHOR + week * WEEK

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile private var lastKissIn = 0L
    @Volatile private var lastKissOut = 0L

    /** Counts one message I sent ([outgoing]) or got. Cheap: no reading of the message beyond its kind. */
    fun count(context: Context, json: JSONObject, outgoing: Boolean) {
        val cat = when (json.optString("t")) {
            "chat", "att" -> MSG
            "touch" -> TOUCH
            "kiss" -> {
                // A held kiss repeats every second or so: count one kiss per 10 seconds each way.
                if (!json.optBoolean("on", false)) return
                val now = System.currentTimeMillis()
                if (outgoing) {
                    if (now - lastKissOut < 10_000L) return
                    lastKissOut = now
                } else {
                    if (now - lastKissIn < 10_000L) return
                    lastKissIn = now
                }
                KISS
            }
            "draw" -> if (json.has("fid")) DRAW else return
            "sd" -> when {
                json.optInt("del") == 1 -> return
                json.optString("f") in GAMES -> GAME
                json.optString("f") == "letter" -> LETTER
                else -> return
            }
            else -> return
        }
        try {
            val p = prefs(context.applicationContext)
            val key = "w${week()}_$cat"
            p.edit().putInt(key, p.getInt(key, 0) + 1).apply()
        } catch (_: Exception) {
        }
    }

    class Summary(val week: Long, val counts: Map<String, Int>, val streak: Int) {
        val total: Int get() = counts.values.sum()
        operator fun get(cat: String): Int = counts[cat] ?: 0
    }

    fun summary(context: Context, week: Long): Summary {
        val p = prefs(context)
        return Summary(week, CATS.associateWith { p.getInt("w${week}_$it", 0) }, PetStore.state(context).streak)
    }

    /** Arms the alarm for the next Sunday 20:30 IST. Safe to call often. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        AppScope.scope.launch { scheduleNow(app) }
    }

    internal fun scheduleNow(app: Context) {
        try {
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(
                app,
                REQ_ALARM,
                Intent(app, LoveRecapReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            if (!Store.isPaired(app)) {
                am.cancel(pi)
                return
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, weekStart(week() + 1) + 30_000L, pi)
            prune(app)
        } catch (_: Exception) {
        }
    }

    /** Keeps the last few weeks only. */
    private fun prune(app: Context) {
        val p = prefs(app)
        val keep = week() - 3
        val old = p.all.keys.filter { k -> k.startsWith("w") && (k.substringAfter("w").substringBefore("_").toLongOrNull() ?: keep) < keep }
        if (old.isNotEmpty()) p.edit().apply { old.forEach { remove(it) } }.apply()
    }

    /** The alarm went off: the week that just ended is ready. */
    fun fire(app: Context) {
        try {
            if (!Store.isPaired(app)) return
            val now = System.currentTimeMillis()
            val w = week(now) - 1
            // A very late alarm (phone off all evening) skips the notice; the app still shows the card.
            val late = now - weekStart(w + 1) > 6 * HOUR
            prefs(app).edit().putLong("due", w).apply()
            if (AppState.foreground) {
                show.value = w
                return
            }
            if (late || NoticeMute.allMuted(app)) return
            val s = summary(app, w)
            if (s.total == 0 && s.streak == 0) return
            notify(app, s)
        } catch (_: Exception) {
        }
    }

    /** The app came to the front: show this week's card once, within 3 days of Sunday evening. */
    fun checkDue(context: Context) {
        val p = prefs(context)
        val due = p.getLong("due", -1L)
        if (due < 0 || p.getLong("seen", -1L) >= due) return
        if (System.currentTimeMillis() - weekStart(due + 1) > 3 * DAY) return
        if (summary(context, due).let { it.total == 0 && it.streak == 0 }) return
        show.value = due
    }

    /** Opened from the notification. */
    fun openFromNotice(context: Context) {
        val due = prefs(context).getLong("due", -1L)
        if (due >= 0) show.value = due
    }

    fun dismiss(context: Context) {
        val w = show.value
        show.value = -1L
        if (w >= 0) prefs(context).edit().putLong("seen", maxOf(w, prefs(context).getLong("seen", -1L))).apply()
        try {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        } catch (_: Exception) {
        }
    }

    private fun notify(app: Context, s: Summary) {
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, app.getString(R.string.recap_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val parts = ArrayList<String>()
        if (s[MSG] > 0) parts.add(app.resources.getQuantityString(R.plurals.recap_n_msg, s[MSG], s[MSG]))
        val touches = s[TOUCH] + s[KISS]
        if (touches > 0) parts.add(app.resources.getQuantityString(R.plurals.recap_n_touch, touches, touches))
        if (s.streak > 0) parts.add(app.resources.getQuantityString(R.plurals.recap_n_streak, s.streak, s.streak))
        val text = if (parts.isEmpty()) app.getString(R.string.recap_notice_empty) else parts.joinToString(" · ")
        val open = PendingIntent.getActivity(
            app,
            REQ_OPEN,
            Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_OPEN, "recap"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_logo)
            .setColor(ContextCompat.getColor(app, R.color.notif_accent))
            .setContentTitle(app.getString(R.string.recap_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + app.getString(R.string.recap_notice_tap)))
            .setAutoCancel(true)
            .setLocalOnly(true)
            .setContentIntent(open)
            .build()
        manager.notify(NOTIF_ID, n)
    }
}

/** Sunday evening: posts the recap (or shows it in the app) and arms next week's. */
class LoveRecapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext
        AppScope.scope.launch {
            try {
                LoveRecap.fire(app)
                LoveRecap.scheduleNow(app)
            } finally {
                pending.finish()
            }
        }
    }
}
