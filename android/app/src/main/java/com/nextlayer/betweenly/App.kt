package com.nextlayer.betweenly

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Process-wide scope for work that must finish after a screen is gone:
 * sending, FCM token registration, and the location alarm.
 */
object AppScope {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

/**
 * Wires process start: FCM (if configured) and the sharing alarm. Also pulls
 * the inbox once so a cold start shows whatever the partner sent while the
 * app was dead.
 *
 * DATA-FLOW: the inbox pull is encrypted ciphertext from the relay. FCM init
 * may register with Google; see [Fcm].
 */
class App : Application() {
    companion object {
        /** A screen that was open when the app last died (crash or freeze). Never reopened on the next start. */
        @Volatile var suspectScreen: String? = null
        private const val GUARD = "screen_guard"

        /** Remembers the screen while it is open; cleared when the user leaves it. */
        fun guardScreen(context: android.content.Context, name: String?) {
            context.applicationContext.getSharedPreferences(GUARD, MODE_PRIVATE).edit().apply {
                if (name == null) remove("open") else putString("open", name)
            }.apply()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val guard = getSharedPreferences(GUARD, MODE_PRIVATE)
        suspectScreen = guard.getString("open", null)
        guard.edit().remove("open").apply()
        ProblemReport.install(this)
        Fcm.init(this)
        if (Store.isPaired(this) && Store.shareOn(this)) {
            if (Store.liveOn(this)) {
                LocationSharing.setLive(this, true)
            } else {
                SharingScheduler.schedule(this)
            }
        }
        BatteryUpdates.start(this)
        SpeedGuard.resync(this)
        BackupSchedule.schedule(this)
        if (Store.isPaired(this)) ConversationShortcut.publish(this)
        if (Store.isPaired(this)) {
            AppScope.scope.launch {
                Inbox.process(this@App)
                Backup.shareWithPartner(this@App)
                NoticePrefs.publishIfChanged(this@App)
                // DATA-FLOW: my name, photo, app version and time-zone offset, encrypted, to my partner. Only when the version or time zone changed.
                val key = BuildConfig.VERSION_NAME + "|" + java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
                val meta = getSharedPreferences("meta", MODE_PRIVATE)
                if (meta.getString("profile_key", "") != key) {
                    if (Outbox.sendProfile(this@App, wake = false)) meta.edit().putString("profile_key", key).apply()
                }
            }
        }
        // DATA-FLOW: none. Deletes leftover files from the old in-app player.
        AppScope.scope.launch { dropLegacyMusic() }
    }

    /** Older builds kept a music database and song copies. Duet has its own. */
    private fun dropLegacyMusic() {
        try {
            deleteDatabase("betweenly-music.db")
            java.io.File(filesDir, "music").deleteRecursively()
            java.io.File(cacheDir, "music").deleteRecursively()
        } catch (_: Exception) {
            // A locked file is tried again the next time the process starts.
        }
    }
}
