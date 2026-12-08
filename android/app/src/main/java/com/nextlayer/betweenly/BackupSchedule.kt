package com.nextlayer.betweenly

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

/**
 * When backups happen and when to nag.
 *
 * Automatic mode: one inexact alarm around 2:30 am local time. If the phone is charging (or the
 * battery is above 40%) and the last backup is more than 20 hours old, the backup is written to
 * the folder the person chose. Nothing runs in between, so it costs no battery.
 *
 * Reminders: one inexact alarm around 6:30 pm. If the last good backup is 2, 5 or 7 days old,
 * and then every 7 days after that, a quiet notification asks for a backup. A new backup resets
 * the count.
 *
 * DATA-FLOW: none. Local alarms and a local notification. The automatic backup writes only to
 * the folder the person picked.
 */
object BackupSchedule {
    private const val CHANNEL = "backup"
    private const val ID = 1020
    private const val REQ_AUTO = 7011
    private const val REQ_REMIND = 7012
    const val KIND = "kind"
    const val AUTO = "auto"
    const val REMIND = "remind"

    /** Books both alarms. Safe to call often. */
    fun schedule(context: Context) {
        val app = context.applicationContext
        if (!Store.isPaired(app)) {
            cancel(app)
            return
        }
        book(app, REQ_AUTO, AUTO, 2, 30)
        book(app, REQ_REMIND, REMIND, 18, 30)
    }

    fun cancel(context: Context) {
        val app = context.applicationContext
        try {
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(pending(app, REQ_AUTO, AUTO))
            am.cancel(pending(app, REQ_REMIND, REMIND))
        } catch (_: Exception) {
        }
    }

    private fun pending(app: Context, req: Int, kind: String): PendingIntent =
        PendingIntent.getBroadcast(
            app,
            req,
            Intent(app, BackupAlarmReceiver::class.java).putExtra(KIND, kind),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun book(app: Context, req: Int, kind: String, hour: Int, minute: Int) {
        try {
            val am = app.getSystemService(AlarmManager::class.java) ?: return
            val now = ZonedDateTime.now()
            var at = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
            if (!at.isAfter(now)) at = at.plusDays(1)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending(app, req, kind))
        } catch (_: Exception) {
            // No alarm service. The Backup screen still shows the state.
        }
    }

    /** The reminder day for [days] since the last backup: 2, 5, 7, then every 7. 0 means not yet. */
    internal fun stage(days: Int): Int = when {
        days < 2 -> 0
        days < 5 -> 2
        days < 7 -> 5
        days < 14 -> 7
        else -> (days / 7) * 7
    }

    private fun charging(app: Context): Boolean {
        val i = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val plugged = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return plugged || level * 100 / scale >= 40
    }

    /** Writes the automatic backup if it is due. */
    suspend fun runAuto(context: Context) {
        val app = context.applicationContext
        if (!Store.isPaired(app) || Backup.mode(app) != Backup.MODE_AUTO) return
        if (Backup.folder(app) == null || !Backup.hasKey(app)) return
        if (System.currentTimeMillis() - Backup.lastBackupAt(app) < 20L * 3_600_000L) return
        if (!charging(app)) return
        Backup.backupToFolder(app)
    }

    /** Posts the nag if the last backup is old enough and this stage was not shown yet. */
    fun remind(context: Context) {
        val app = context.applicationContext
        try {
            if (!Store.isPaired(app) || !Backup.remindersOn(app) || NoticeMute.allMuted(app)) return
            val days = ((System.currentTimeMillis() - Backup.clockStart(app)) / 86_400_000L).toInt()
            val stage = stage(days)
            if (stage == 0 || stage <= Backup.remindedAt(app)) return
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            if (!manager.areNotificationsEnabled()) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return
            if (manager.getNotificationChannel(CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL, app.getString(R.string.backup_channel), NotificationManager.IMPORTANCE_LOW),
                )
            }
            val open = PendingIntent.getActivity(
                app,
                7013,
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val text = if (Backup.lastBackupAt(app) > 0L) {
                app.getString(R.string.backup_remind_days, days)
            } else {
                app.getString(R.string.backup_remind_never)
            }
            val notification = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_logo)
                .setColor(ContextCompat.getColor(app, R.color.notif_accent))
                .setContentTitle(app.getString(R.string.backup_remind_title))
                .setContentText(text)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setLocalOnly(true)
                .setContentIntent(open)
                .build()
            manager.notify(ID, notification)
            Backup.setRemindedAt(app, stage)
        } catch (_: Exception) {
        }
    }
}

/** Fires the 2:30 am automatic backup (as a charging-only job) or the 6:30 pm reminder check, then books the next one. */
class BackupAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val kind = intent?.getStringExtra(BackupSchedule.KIND) ?: BackupSchedule.REMIND
        try {
            if (kind == BackupSchedule.AUTO) {
                if (Backup.mode(app) == Backup.MODE_AUTO) {
                    // A job, not this receiver: a backup can take longer than a broadcast is allowed to run.
                    // It waits for a charger, so it never drains the battery.
                    val scheduler = app.getSystemService(JobScheduler::class.java)
                    scheduler?.schedule(
                        JobInfo.Builder(BackupJobService.JOB_ID, ComponentName(app, BackupJobService::class.java))
                            .setRequiresCharging(true)
                            .setRequiresBatteryNotLow(true)
                            .build(),
                    )
                }
            } else {
                BackupSchedule.remind(app)
            }
        } catch (_: Exception) {
        } finally {
            BackupSchedule.schedule(app)
        }
    }
}

/** Runs the automatic backup while the phone is charging. Android gives a job up to ten minutes. */
class BackupJobService : JobService() {
    private var job: kotlinx.coroutines.Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = AppScope.scope.launch {
            try {
                BackupSchedule.runAuto(applicationContext)
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }

    companion object {
        const val JOB_ID = 7014
    }
}
