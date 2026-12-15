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
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * Streak reminders. Only the NEXT reminder is ever armed: one inexact alarm
 * (setAndAllowWhileIdle, no exact-alarm permission). It is re-armed when it fires,
 * when the app starts, after a reboot and whenever the streak changes.
 *
 * The streak day is the IST day that ends at 9:30 pm IST (see [PetStore]), so the
 * clock times below are IST wall-clock times of that day:
 *  - You have not done your part today: 06:00, 08:00, 12:00, 19:30 (2 h left),
 *    20:30 (1 h left) and 21:25 (5 min left).
 *  - A streak was just lost and can be restored: 09:00 and 20:00 on the day after it broke.
 * Nothing is armed once your part is done today. The pending alarm is replaced and the
 * posted reminder is removed.
 *
 * DATA-FLOW: none. Local alarm and local notification.
 */
object PetReminder {
    private const val CHANNEL = "streak_reminders"
    private const val ID = 1010
    private const val REQ_ALARM = 7001
    private const val REQ_OPEN = 7002

    private const val KIND_REMIND = 0
    private const val KIND_RESTORE = 1

    private val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    /** Reminder slots of one streak day as hour*60+minute of the IST date on which the day ends. */
    private val REMIND = intArrayOf(6 * 60, 8 * 60, 12 * 60, 19 * 60 + 30, 20 * 60 + 30, 21 * 60 + 25)
    private val RESTORE = intArrayOf(9 * 60, 20 * 60)

    /** Days after the last completed day during which "mine" reminders still come. */
    private const val QUIET_AFTER = 3

    private class Slot(val at: Long, val dayEnd: Long, val kind: Int, val index: Int)

    /** Plans and arms the next reminder off the caller's thread. Safe to call often. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        AppScope.scope.launch { scheduleNow(app) }
    }

    internal fun scheduleNow(app: Context) {
        try {
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val pi = alarmIntent(app, null)
            val st = PetStore.state(app)
            if (!Store.isPaired(app)) {
                am.cancel(pi)
                return
            }
            if (st.mineToday) {
                // Done for today: drop whatever is armed and any reminder still on screen.
                try {
                    app.getSystemService(NotificationManager::class.java)?.cancel(ID)
                } catch (_: Exception) {
                }
            }
            val next = nextSlot(app, st, System.currentTimeMillis())
            if (next == null) {
                am.cancel(pi)
                return
            }
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, alarmIntent(app, next))
        } catch (_: Exception) {
            // No alarm service. The streak card still shows the state.
        }
    }

    private fun nextSlot(app: Context, st: PetStore.State, now: Long): Slot? {
        val today = PetStore.dayNow()
        val last = PetStore.lastStreakDay(app)
        for (d in today..today + 3) {
            val dayEnd = PetStore.dayStartMillis(d + 1)
            val date = Instant.ofEpochMilli(dayEnd).atZone(IST).toLocalDate()
            val restoreDay = st.restorable > 0 && d == last + 2
            val remindDay = !restoreDay && (d != today || !st.mineToday) && last >= d - QUIET_AFTER && last >= 0
            if (!restoreDay && !remindDay) continue
            val slots = if (restoreDay) RESTORE else REMIND
            for (i in slots.indices) {
                val at = date.atStartOfDay(IST).plusMinutes(slots[i].toLong()).toInstant().toEpochMilli()
                if (at <= now || at >= dayEnd) continue
                return Slot(at, dayEnd, if (restoreDay) KIND_RESTORE else KIND_REMIND, i)
            }
        }
        return null
    }

    private fun alarmIntent(app: Context, slot: Slot?): PendingIntent {
        val intent = Intent(app, PetReminderReceiver::class.java)
        if (slot != null) {
            intent.putExtra("at", slot.at).putExtra("end", slot.dayEnd)
                .putExtra("kind", slot.kind).putExtra("idx", slot.index)
        }
        return PendingIntent.getBroadcast(
            app,
            REQ_ALARM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Posts the reminder the alarm was armed for, if it still applies. */
    fun fire(context: Context, intent: Intent?) {
        val app = context.applicationContext
        try {
            val kind = intent?.getIntExtra("kind", -1) ?: -1
            val idx = intent?.getIntExtra("idx", -1) ?: -1
            val end = intent?.getLongExtra("end", 0L) ?: 0L
            val at = intent?.getLongExtra("at", 0L) ?: 0L
            if (kind < 0 || idx < 0 || end <= 0L) return
            val now = System.currentTimeMillis()
            // A late alarm (phone was dozing) must not announce a day that is already over.
            if (now >= end || now > at + 3 * 3_600_000L) return
            if (!Store.isPaired(app) || NoticeMute.allMuted(app)) return
            val st = PetStore.state(app)
            val text = if (kind == KIND_RESTORE) {
                if (st.restorable <= 0) return
                app.getString(if (idx == 0) R.string.streak_restore0 else R.string.streak_restore1, st.restorable)
            } else {
                if (st.mineToday) return
                val n = st.streak
                val res = if (n > 0) REMIND_RES[idx.coerceIn(0, 5)] else REMIND_ZERO[idx.coerceIn(0, 5)]
                if (n > 0) app.getString(res, n) else app.getString(res)
            }
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled()) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, app.getString(R.string.streak_channel), NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val open = PendingIntent.getActivity(
                app,
                REQ_OPEN + kind,
                Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN, if (kind == KIND_RESTORE) "pet" else "chat"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_logo)
                .setColor(ContextCompat.getColor(app, R.color.notif_accent))
                .setContentTitle(app.getString(R.string.streak_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(open)
                .build()
            manager.notify(ID, notification)
        } catch (_: Exception) {
        }
    }

    private val REMIND_RES = intArrayOf(
        R.string.streak_r0, R.string.streak_r1, R.string.streak_r2,
        R.string.streak_r3, R.string.streak_r4, R.string.streak_r5,
    )
    private val REMIND_ZERO = intArrayOf(
        R.string.streak_z0, R.string.streak_z1, R.string.streak_z2,
        R.string.streak_z3, R.string.streak_z4, R.string.streak_z5,
    )
}

/** Posts the due reminder and arms the next one. Runs off the main thread. */
class PetReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val app = context.applicationContext
        AppScope.scope.launch {
            try {
                PetReminder.fire(app, intent)
                PetReminder.scheduleNow(app)
            } finally {
                pending.finish()
            }
        }
    }
}
