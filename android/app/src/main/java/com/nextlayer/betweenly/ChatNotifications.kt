package com.nextlayer.betweenly

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Local notices for chat, drawings, pings, and listen-together invites.
 * The words come from [notificationText]. Tapping a message opens Chat.
 * A drawing opens Activity. A listen-together invite opens Duet, or the
 * Duet releases page when Duet is not installed. A ping opens Location.
 *
 * DATA-FLOW: nothing leaves the phone. These are local notifications.
 * On mode may put the decrypted message, already stored on this phone, into the shade.
 * The lock screen uses a generic public version.
 */
object ChatNotifications {
    private const val CHANNEL = "messages"
    private const val NOTIFICATION_ID = 1003
    private const val DRAW_CHANNEL = "drawings"
    private const val DRAW_NOTIFICATION_ID = 1004
    internal const val MUSIC_NOTIFICATION_ID = 1005
    private const val PING_ID = 1006
    private const val ACTIVITY_CHANNEL = "activity"
    private const val REEL_CHANNEL = "reels"
    private const val REEL_NOTIFICATION_ID = 1007
    private const val SEEN_CHANNEL = "seen_quiet"
    private const val SEEN_SOUND_CHANNEL = "seen_sound"
    private const val SEEN_NOTIFICATION_ID = 1008
    private const val TYPING_CHANNEL = "typing_quiet"
    private const val TYPING_SOUND_CHANNEL = "typing_sound"
    private const val TYPING_NOTIFICATION_ID = 1009
    @Volatile private var lastSeenNotice = 0L
    @Volatile private var lastTypingNotice = 0L

    /**
     * [json] is the decrypted chat, attachment, or link message.
     * Null still posts a notice; On mode then has no message body to show.
     */
    fun onIncoming(context: Context, json: JSONObject? = null) {
        // A message ends the "typing" notice.
        cancelId(context, TYPING_NOTIFICATION_ID)
        val reel = json?.let { Reels.kindOf(it) }
        if (reel != null) {
            onReel(context, reel)
            return
        }
        // Only the open conversation stays quiet. On Activity, Moments, Location or Profile a new message still shows its notice.
        if (AppState.foreground && AppState.chatOpen) return
        if (NoticeMute.chatMuted(context)) return
        val copy = notificationText(
            context,
            event = eventOf(json),
            sender = Store.partnerName(context),
            detail = detailOf(json),
        )
        ConversationShortcut.publish(context)
        post(
            context = context,
            channelId = CHANNEL,
            channelName = R.string.channel_messages,
            channelDesc = R.string.notif_channel_messages_desc,
            notificationId = NOTIFICATION_ID,
            copy = copy,
            open = "chat",
            requestCode = 30,
            // Every new message should buzz or sound, not only the first one.
            alertEveryTime = true,
        )
        // A picture only in On mode (real name and text). Off and Custom never show media.
        val kind = json?.takeIf { it.optString("t") == "att" }?.optString("kind").orEmpty()
        val id = json?.let { ChatStore.normalizeId(it.optString("id")) }
        if (id != null && Store.notifMode(context) == NotifMode.On &&
            (kind == "photo" || kind == "sticker" || kind == "gif")
        ) {
            val app = context.applicationContext
            AppScope.scope.launch {
                try {
                    attachPicture(app, id, kind, copy)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The text notice stays as it is.
                } catch (_: OutOfMemoryError) {
                    // Same.
                }
            }
        }
    }

    private const val PIC_DIR = "notif-img"
    private const val PIC_MAX = 512

    /**
     * Adds the picture to the message notice once the app's own receive-time download (started in
     * [ChatInbound]) has stored it. Waits on [ChatStore.changes], so nothing polls and nothing extra is
     * downloaded: if that download failed or never lands within 30 seconds, the notice stays text only.
     * DATA-FLOW: nothing leaves the phone. The attachment is decrypted from app storage, shrunk to 512 px
     * and written to the app's private cache, shared only through the non-exported FileProvider.
     */
    private suspend fun attachPicture(app: Context, id: String, kind: String, copy: NotifCopy) {
        if (!ChatStore.hasAttachment(app, id)) {
            val got = withTimeoutOrNull(30_000L) {
                ChatStore.changes.first { ChatStore.hasAttachment(app, id) || id in ChatStore.failedDownloads.value }
            }
            if (got == null || !ChatStore.hasAttachment(app, id)) return
        }
        // Still wanted: same notice on screen, content still allowed, chat not open.
        if (Store.notifMode(app) != NotifMode.On || NoticeMute.chatMuted(app)) return
        if (AppState.foreground && AppState.chatOpen) return
        val manager = app.getSystemService(NotificationManager::class.java) ?: return
        if (manager.activeNotifications.none { it.id == NOTIFICATION_ID }) return
        val plain = ChatStore.readAttachment(app, id) ?: return
        if (plain.size > 12_000_000) return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(plain, 0, plain.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= PIC_MAX) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(plain, 0, plain.size, opts) ?: return
        val dir = File(app.cacheDir, PIC_DIR)
        clearPictures(app)
        if (!dir.exists() && !dir.mkdirs()) return
        val png = kind == "sticker" || bmp.hasAlpha()
        val file = File(dir, "m${id.take(12)}.${if (png) "png" else "jpg"}")
        try {
            file.outputStream().use {
                bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 82, it)
            }
        } finally {
            bmp.recycle()
        }
        val uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", file)
        try {
            app.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // The system also grants the URI of a notification message itself.
        }
        post(
            context = app,
            channelId = CHANNEL,
            channelName = R.string.channel_messages,
            channelDesc = R.string.notif_channel_messages_desc,
            notificationId = NOTIFICATION_ID,
            copy = copy,
            open = "chat",
            requestCode = 30,
            alertEveryTime = false,
            skipIncoming = true,
            pictureUri = uri,
            pictureMime = if (png) "image/png" else "image/jpeg",
        )
    }

    /** Removes every picture written for a notice. Called before a new one and when the notice goes. */
    private fun clearPictures(app: Context) {
        try {
            File(app.cacheDir, PIC_DIR).listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
            // Nothing to remove.
        }
    }

    /**
     * "Your partner has seen your messages." Only when the "Seen notifications" switch is on, only while
     * the chat is not open, and at most one a minute, so three messages read together give one notice.
     * DATA-FLOW: nothing leaves the phone.
     */
    fun onSeen(context: Context) {
        if (!Store.notifySeen(context)) return
        if (AppState.foreground && AppState.chatOpen) return
        if (NoticeMute.chatMuted(context)) return
        val now = System.currentTimeMillis()
        if (now - lastSeenNotice < 60_000L) return
        lastSeenNotice = now
        post(
            context = context,
            channelId = if (Store.seenSound(context)) SEEN_SOUND_CHANNEL else SEEN_CHANNEL,
            channelName = R.string.channel_seen,
            channelDesc = R.string.notif_channel_seen_desc,
            notificationId = SEEN_NOTIFICATION_ID,
            copy = notificationText(context, event = NotifEvent.Seen, sender = Store.partnerName(context)),
            open = "chat",
            requestCode = 36,
            alertEveryTime = false,
            importance = if (Store.seenSound(context)) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW,
        )
    }

    /**
     * "Typing..." while my partner types, like Snapchat: quiet, one at a time, gone by itself after 15
     * seconds or as soon as they stop or send. Only when the "Typing notifications" switch is on and the
     * app is not on screen. At most one every 30 seconds.
     * DATA-FLOW: nothing leaves the phone.
     */
    fun onTyping(context: Context, on: Boolean) {
        if (!on) {
            cancelId(context, TYPING_NOTIFICATION_ID)
            return
        }
        if (!Store.notifyTyping(context) || AppState.foreground) return
        if (NoticeMute.chatMuted(context)) return
        val now = System.currentTimeMillis()
        if (now - lastTypingNotice < 30_000L) return
        lastTypingNotice = now
        post(
            context = context,
            channelId = if (Store.typingSound(context)) TYPING_SOUND_CHANNEL else TYPING_CHANNEL,
            channelName = R.string.channel_typing,
            channelDesc = R.string.notif_channel_typing_desc,
            notificationId = TYPING_NOTIFICATION_ID,
            copy = notificationText(context, event = NotifEvent.Typing, sender = Store.partnerName(context)),
            open = "chat",
            requestCode = 37,
            alertEveryTime = false,
            importance = if (Store.typingSound(context)) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW,
            timeoutMs = 15_000L,
        )
    }

    /**
     * A shared Instagram reel or TikTok. Its own notice with its own channel (so its sound can be set
     * on its own) and its own switch in Settings. The words still follow the message setting. With the
     * Reels tab on, it opens that tab and only an open Reels tab keeps it quiet; otherwise it behaves
     * like a chat message.
     * DATA-FLOW: nothing leaves the phone.
     */
    private fun onReel(context: Context, kind: ReelKind) {
        val tab = Store.reelsTab(context)
        if (AppState.foreground && (if (tab) AppState.reelsOpen else AppState.chatOpen)) return
        if (NoticeMute.chatMuted(context)) return
        if (!Store.notifyReels(context)) return
        val copy = notificationText(
            context,
            event = if (kind == ReelKind.Instagram) NotifEvent.ReelInstagram else NotifEvent.ReelTikTok,
            sender = Store.partnerName(context),
        )
        ConversationShortcut.publish(context)
        post(
            context = context,
            channelId = REEL_CHANNEL,
            channelName = R.string.channel_reels,
            channelDesc = R.string.notif_channel_reels_desc,
            notificationId = REEL_NOTIFICATION_ID,
            copy = copy,
            open = if (tab) "reels" else "chat",
            requestCode = 34,
            alertEveryTime = true,
        )
    }

    /**
     * Notice for a shared feature: countdown, X and O, a letter, or a photo-frame post or comment.
     * Opens the Activity tab. Skipped while the app is on screen.
     * DATA-FLOW: nothing leaves the phone. [detail] is a decrypted frame comment already stored here.
     */
    /**
     * Silent speed alert: shown even while the app is open, no sound and no vibration.
     * DATA-FLOW: nothing leaves the phone.
     */
    fun onSpeed(context: Context, kmh: Int) {
        val copy = notificationText(context, event = NotifEvent.Speed, sender = Store.partnerName(context), detail = kmh.toString())
        post(
            context = context,
            channelId = "speed",
            channelName = R.string.channel_speed,
            channelDesc = R.string.notif_channel_speed_desc,
            notificationId = 1010 + NotifEvent.Speed.ordinal,
            copy = copy,
            open = "track",
            requestCode = 40 + NotifEvent.Speed.ordinal,
            alertEveryTime = false,
            importance = NotificationManager.IMPORTANCE_LOW,
        )
    }

    /** Silent notice that my partner asked for a speed alert. Nothing is reported until I allow it. */
    fun onSpeedRequest(context: Context) {
        val copy = notificationText(context, event = NotifEvent.SpeedAsk, sender = Store.partnerName(context), detail = "")
        post(
            context = context,
            channelId = "speed",
            channelName = R.string.channel_speed,
            channelDesc = R.string.notif_channel_speed_desc,
            notificationId = 1010 + NotifEvent.SpeedAsk.ordinal,
            copy = copy,
            open = "track",
            requestCode = 40 + NotifEvent.SpeedAsk.ordinal,
            alertEveryTime = false,
            importance = NotificationManager.IMPORTANCE_LOW,
        )
    }

    fun onActivity(context: Context, event: NotifEvent, detail: String = "", open: String = "activity") {
        if (AppState.foreground) return
        val copy = notificationText(context, event = event, sender = Store.partnerName(context), detail = detail)
        post(
            context = context,
            channelId = ACTIVITY_CHANNEL,
            channelName = R.string.channel_activity,
            channelDesc = R.string.notif_channel_activity_desc,
            notificationId = 1010 + event.ordinal,
            copy = copy,
            open = open,
            requestCode = 40 + event.ordinal,
            alertEveryTime = true,
        )
    }

    /**
     * Drawing notice. [DrawInbound] calls this after a drawing is saved, and
     * only the drawing switch can suppress it. The words still follow the
     * message setting. The picture is not attached.
     * DATA-FLOW: nothing leaves the phone.
     */
    fun onDrawing(context: Context) {
        if (AppState.foreground) return
        if (!Store.notifyDrawings(context)) return
        val copy = notificationText(
            context,
            event = NotifEvent.Drawing,
            sender = Store.partnerName(context),
        )
        post(
            context = context,
            channelId = DRAW_CHANNEL,
            channelName = R.string.channel_drawings,
            channelDesc = R.string.notif_channel_drawings_desc,
            notificationId = DRAW_NOTIFICATION_ID,
            copy = copy,
            open = "activity",
            requestCode = 31,
            alertEveryTime = false,
        )
    }

    /**
     * One short notice for `{"t":"ping"}`. Uses the message channel's sound
     * and vibration, does not loop, and goes away when tapped.
     * Shown even while the app is open, so the nudge is audible.
     * DATA-FLOW: nothing leaves the phone.
     */
    fun onPing(context: Context) {
        if (NoticeMute.chatMuted(context)) return
        val copy = notificationText(
            context,
            event = NotifEvent.Ping,
            sender = Store.partnerName(context),
        )
        post(
            context = context,
            channelId = CHANNEL,
            channelName = R.string.channel_messages,
            channelDesc = R.string.notif_channel_messages_desc,
            notificationId = PING_ID,
            copy = copy,
            open = null,
            requestCode = 33,
            alertEveryTime = true,
        )
    }

    /**
     * Listen-together invite. Same wording rules as a message. No song title.
     * The notice and its button open Duet, or the releases page when Duet is absent.
     * DATA-FLOW: nothing leaves this process. The button is an activity intent.
     */
    fun onMusicInvite(context: Context) {
        val app = context.applicationContext
        val copy = notificationText(
            context,
            event = NotifEvent.MusicInvite,
            sender = Store.partnerName(context),
        )
        val installed = DuetBridge.installed(app)
        val label = app.getString(if (installed) R.string.duet_open else R.string.duet_install)
        post(
            context = context,
            channelId = CHANNEL,
            channelName = R.string.channel_messages,
            channelDesc = R.string.notif_channel_messages_desc,
            notificationId = MUSIC_NOTIFICATION_ID,
            copy = copy,
            open = null,
            requestCode = 32,
            alertEveryTime = false,
            target = DuetBridge.viewIntent(app),
            actionLabel = label,
        )
    }

    /** A test notice from Profile, so the person can check that notices reach this phone. DATA-FLOW: none. */
    fun onTest(context: Context) {
        post(
            context = context,
            channelId = CHANNEL,
            channelName = R.string.channel_messages,
            channelDesc = R.string.notif_channel_messages_desc,
            notificationId = 1099,
            copy = NotifCopy(context.getString(R.string.app_name), context.getString(R.string.notif_check_test_text)),
            open = null,
            requestCode = 34,
            alertEveryTime = true,
            bypassMute = true,
        )
    }

    /**
     * After the Reply button: show the sent text in the notice and stop its spinner. [text] null means it
     * could not be sent, and the notice just goes back to normal.
     */
    fun afterReply(context: Context, text: String?) {
        val app = context.applicationContext
        try {
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            val active = manager.activeNotifications.firstOrNull { it.id == NOTIFICATION_ID } ?: return
            val extras = active.notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val body = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().ifEmpty { text.orEmpty() }
            if (body.isEmpty()) return
            // Same notice again, quietly, with the sent text added. This also stops the reply spinner.
            post(
                context = app,
                channelId = CHANNEL,
                channelName = R.string.channel_messages,
                channelDesc = R.string.notif_channel_messages_desc,
                notificationId = NOTIFICATION_ID,
                copy = NotifCopy(title, body),
                open = "chat",
                requestCode = 30,
                alertEveryTime = false,
                replyText = text,
                skipIncoming = true,
                bypassMute = true,
            )
        } catch (_: Exception) {
            // The notice is gone or the permission was revoked. Nothing to update.
        }
    }

    fun cancelMusic(context: Context) {
        cancelId(context, MUSIC_NOTIFICATION_ID)
    }

    fun cancel(context: Context) {
        cancelId(context, NOTIFICATION_ID)
        clearPictures(context.applicationContext)
        // With reels in the chat, a reel notice is part of the same conversation.
        if (!Store.reelsTab(context)) cancelId(context, REEL_NOTIFICATION_ID)
    }

    fun cancelReels(context: Context) {
        cancelId(context, REEL_NOTIFICATION_ID)
    }

    private fun cancelId(context: Context, id: Int) {
        try {
            context.applicationContext
                .getSystemService(NotificationManager::class.java)
                ?.cancel(id)
        } catch (_: Exception) {
            // Already gone.
        }
    }

    private fun post(
        context: Context,
        channelId: String,
        channelName: Int,
        channelDesc: Int,
        notificationId: Int,
        copy: NotifCopy,
        open: String?,
        requestCode: Int,
        alertEveryTime: Boolean,
        target: Intent? = null,
        actionLabel: String? = null,
        bypassMute: Boolean = false,
        replyText: String? = null,
        skipIncoming: Boolean = false,
        importance: Int = NotificationManager.IMPORTANCE_HIGH,
        timeoutMs: Long = 0L,
        pictureUri: Uri? = null,
        pictureMime: String = "image/jpeg",
    ) {
        val app = context.applicationContext
        if (!bypassMute && NoticeMute.allMuted(app)) return
        try {
            val manager = app.getSystemService(NotificationManager::class.java) ?: return
            if (!canPost(app, manager)) return
            ensureChannel(manager, app, channelId, channelName, channelDesc, importance)
            val intent = target ?: Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (target == null && open != null) intent.putExtra(MainActivity.EXTRA_OPEN, open)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pending = PendingIntent.getActivity(
                app,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = NotificationCompat.Builder(app, channelId)
                .setSmallIcon(R.drawable.ic_stat_logo)
                .setColor(ContextCompat.getColor(app, R.color.notif_accent))
                .setContentTitle(copy.title.ifBlank { app.getString(R.string.app_name) })
                .setPriority(if (importance >= NotificationManager.IMPORTANCE_HIGH) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(discreetPublicNotification(app, channelId))
                .setLocalOnly(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(!alertEveryTime)
                .setContentIntent(pending)
            if (timeoutMs > 0L) builder.setTimeoutAfter(timeoutMs)
            if (copy.text.isNotEmpty()) {
                builder.setContentText(copy.text)
                if (open == "chat") {
                    // Conversation notice: the system can offer Priority on long-press.
                    val partner = ConversationShortcut.person(app)
                    val me = Person.Builder().setName(app.getString(R.string.you)).build()
                    val existing = manager.activeNotifications
                        .firstOrNull { it.id == notificationId }
                        ?.notification
                        ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
                    var style = existing ?: NotificationCompat.MessagingStyle(me)
                    if (pictureUri != null && existing != null && existing.messages.isNotEmpty()) {
                        // Same message again, now with its picture: rebuild without the last line, then add it back with the image.
                        val old = existing.messages
                        val last = old.last()
                        style = NotificationCompat.MessagingStyle(existing.user)
                        old.dropLast(1).forEach { style.addMessage(it) }
                        style.addMessage(
                            NotificationCompat.MessagingStyle.Message(last.text ?: copy.text, last.timestamp, last.person ?: partner)
                                .setData(pictureMime, pictureUri),
                        )
                    }
                    if (!skipIncoming) style.addMessage(copy.text, System.currentTimeMillis(), partner)
                    if (replyText != null) style.addMessage(replyText, System.currentTimeMillis(), null as Person?)
                    builder.setStyle(style)
                    builder.setShortcutId(ConversationShortcut.ID)
                    builder.setLocusId(androidx.core.content.LocusIdCompat(ConversationShortcut.ID))
                    ConversationShortcut.roundAvatar(app)?.let { builder.setLargeIcon(it) }
                } else {
                    builder.setStyle(NotificationCompat.BigTextStyle().bigText(copy.text))
                }
            }
            if (!actionLabel.isNullOrBlank()) {
                builder.addAction(R.drawable.ic_stat_logo, actionLabel, pending)
            }
            if (open == "chat" && copy.text.isNotEmpty() && Store.isPaired(app)) {
                // Reply from the shade. The receiver is ours and not exported; RemoteInput needs a mutable intent.
                val input = RemoteInput.Builder(NoticeReplyReceiver.KEY_TEXT)
                    .setLabel(app.getString(R.string.notif_reply))
                    .build()
                val replyIntent = Intent(app, NoticeReplyReceiver::class.java).setAction(NoticeReplyReceiver.ACTION)
                val replyPending = PendingIntent.getBroadcast(
                    app,
                    35,
                    replyIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
                )
                val reply = NotificationCompat.Action.Builder(R.drawable.ic_stat_logo, app.getString(R.string.notif_reply), replyPending)
                    .addRemoteInput(input)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .setShowsUserInterface(false)
                    .setAllowGeneratedReplies(false)
                    .build()
                builder.addAction(reply)
            }
            manager.notify(notificationId, builder.build())
        } catch (_: Exception) {
            // Permission revoked or a missing channel. The message is still saved.
        }
    }

    private fun ensureChannel(
        manager: NotificationManager,
        app: Context,
        channelId: String,
        nameRes: Int,
        descRes: Int,
        importance: Int = NotificationManager.IMPORTANCE_HIGH,
    ) {
        val desc = app.getString(descRes)
        val existing = manager.getNotificationChannel(channelId)
        if (existing == null) {
            val channel = NotificationChannel(
                channelId,
                app.getString(nameRes),
                importance,
            )
            channel.description = desc
            channel.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            manager.createNotificationChannel(channel)
            return
        }
        if (existing.description != desc) {
            existing.description = desc
            manager.createNotificationChannel(existing)
        }
    }

    private fun canPost(context: Context, manager: NotificationManager): Boolean {
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun eventOf(json: JSONObject?): NotifEvent {
        if (json == null) return NotifEvent.Message
        return when (json.optString("t")) {
            "att" -> when (json.optString("kind")) {
                "photo" -> NotifEvent.Photo
                "video" -> NotifEvent.Video
                "sticker" -> NotifEvent.Sticker
                "gif" -> NotifEvent.Gif
                "voice" -> NotifEvent.Voice
                else -> NotifEvent.File
            }
            "link" -> NotifEvent.Link
            else -> NotifEvent.Message
        }
    }

    /** Decrypted text already on this phone. Attachments use a label instead. */
    private fun detailOf(json: JSONObject?): String {
        if (json == null) return ""
        return when (json.optString("t")) {
            "chat" -> json.optString("text")
            "link" -> json.optString("text").ifBlank {
                json.optString("title")
            }.ifBlank {
                json.optString("url")
            }
            else -> ""
        }
    }
}
