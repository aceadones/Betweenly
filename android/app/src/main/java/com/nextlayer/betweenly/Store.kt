package com.nextlayer.betweenly

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/**
 * The partner's last known place and phone status, as we last decrypted it.
 *
 * [lat]/[lon]/[acc] are null when the partner has sent battery only (location
 * was off) so the previous point is kept. [ts] is their clock. [lastSeen] is
 * our clock at the moment we accepted a location. [batSeen] is our clock when
 * we accepted the battery value. [live] is true while they are in live sharing.
 */
data class PartnerLoc(
    val lat: Double?,
    val lon: Double?,
    val acc: Float?,
    val bat: Int,
    val chg: Boolean,
    val ts: Long,
    val live: Boolean,
    val lastSeen: Long,
    val batSeen: Long = 0L,
)

/** This phone's last battery sample that was actually sent to the partner. */
internal data class SelfBattery(
    val level: Int,
    val charging: Boolean,
    val at: Long,
    val known: Boolean,
)

/**
 * Local app state. The session blob is Keystore-wrapped via [Secure]; everything
 * else is private SharedPreferences ("app"), not backed up (see the manifest).
 *
 * Pair-related writes no-op once the session is gone, so an in-flight location
 * update cannot write the partner's place back after [unpair].
 *
 * UI: collect [changes], then read the getters again. The integer is only a
 * signal that something was written.
 *
 * DATA-FLOW: this object never talks to the network. Names, avatars and the
 * partner's last location sit in app-private storage on this phone.
 */
object Store {
    private const val PREFS = "app"
    private const val SESSION = "session"
    private const val MY_NAME = "my_name"
    private const val MY_AVATAR = "my_avatar"
    private const val PARTNER_NAME = "partner_name"
    private const val PARTNER_AVATAR = "partner_avatar"
    private const val PARTNER_PROFILE = "partner_profile"
    private const val HAS_LOC = "partner_has_loc"
    private const val LAT = "partner_lat"
    private const val LON = "partner_lon"
    private const val ACC = "partner_acc"
    private const val HAS_STATUS = "partner_has_status"
    private const val BAT = "partner_bat"
    private const val CHG = "partner_chg"
    private const val BAT_SEEN = "partner_bat_seen"
    private const val TS = "partner_ts"
    private const val LIVE = "partner_live"
    private const val SEEN = "partner_last_seen"
    private const val PARTNER_SHARING = "partner_sharing"
    private const val SHARE = "share_on"
    private const val LIVE_ON = "live_on"
    private const val UPDATE = "last_update_check"
    private const val UPDATE_OFFER = "update_offer"
    private const val UPDATE_DISMISS = "update_dismiss_id"
    private const val UPDATE_DISMISS_AT = "update_dismiss_at"
    private const val SELF_BAT = "self_bat"
    private const val SELF_CHG = "self_chg"
    private const val SELF_BAT_AT = "self_bat_at"
    private const val SELF_BAT_SET = "self_bat_set"
    private const val FCM = "fcm_token"
    private const val CHAT_WALLPAPER = "chat_wallpaper"
    private const val CHAT_AUTOSAVE = "chat_autosave"
    private const val CHAT_RECEIPTS = "chat_read_receipts"
    private const val CHAT_HIDE_ACTIVITY = "chat_hide_activity"
    private const val BUBBLE_MINE = "chat_bubble_mine"
    private const val BUBBLE_THEIRS = "chat_bubble_theirs"
    private const val BUBBLE_MINE_GLASS = "chat_bubble_mine_glass"
    private const val BUBBLE_THEIRS_GLASS = "chat_bubble_theirs_glass"
    private const val NOTIFY_MSG = "notify_msg"
    private const val NOTIFY_DRAW = "notify_draw"
    private const val NOTIFY_REELS = "notify_reels"
    private const val NOTIFY_SEEN = "notify_seen"
    private const val NOTIFY_TYPING = "notify_typing"
    private const val SEEN_SOUND = "notify_seen_sound"
    private const val TYPING_SOUND = "notify_typing_sound"
    private const val PARTNER_SN = "partner_wants_seen"
    private const val PARTNER_TN = "partner_wants_typing"
    private const val REELS_TAB = "reels_tab"
    private const val NOTIF_MODE = "notif_mode"
    private const val NOTIF_CUSTOM = "notif_custom"
    private const val NOTIF_ALARM = "notif_alarm"
    private const val RING_OUT_RID = "ring_out_rid"
    private const val RING_OUT_SINCE = "ring_out_since"
    private const val ANIM = "animations_enabled"

    /** Avatars larger than this are refused. The wire format cannot carry more. */
    const val MAX_AVATAR_BYTES = 48 * 1024

    private val lock = Any()

    /**
     * Held while the session is read or saved. Saving the session is a Keystore encrypt, a decrypt to
     * check it, and a disk commit, and it happens after every sent or received message. It has its own
     * lock so the main thread, which asks for [lock] all the time, never waits behind it.
     */
    private val sessionLock = Any()
    private val pairGeneration = AtomicInteger(0)
    private val written = MutableStateFlow(0)
    private val animationsState = MutableStateFlow(true)
    @Volatile private var animationsLoaded = false

    /**
     * Increments on every successful write. Collect it from Compose; do not write it.
     */
    val changes: StateFlow<Int> = written

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Something outside the store that screens show has changed. */
    fun poke() = bump()

    private fun bump() {
        written.update { it + 1 }
    }

    /** Captured by in-flight seal operations so they cannot save a session after [unpair]. */
    internal fun generation(): Int = pairGeneration.get()

    /**
     * The session, kept in memory once it has been read. Reading it from [Secure] is a Keystore
     * decrypt behind two locks, and [isPaired] is asked from composition, click handlers and the
     * poll loop on the main thread. A write that held the store lock for the Keystore round trip
     * and the disk commit made those calls stall, which is what showed up as "isn't responding".
     * Only a successfully read session is cached; "no session" is cheap to re-check.
     */
    @Volatile private var sessionMem: ByteArray? = null

    fun isPaired(context: Context): Boolean {
        if (sessionMem != null) return true
        return session(context) != null
    }

    fun session(context: Context): ByteArray? {
        val cached = sessionMem
        if (cached != null) return cached.copyOf()
        return synchronized(sessionLock) {
            sessionMem?.let { return@synchronized it.copyOf() }
            val read = readSession(context)
            if (read != null) sessionMem = read.copyOf()
            read
        }
    }

    fun setSession(context: Context, session: ByteArray) {
        synchronized(sessionLock) {
            if (session.size != Core.SESSION_LEN) return
            writeSession(context, session)
        }
    }

    /**
     * Writes [session] only if [unpair] has not run since [expectedGeneration]
     * was read. Returns false when the write did not stick.
     */
    internal fun setSessionIf(context: Context, session: ByteArray, expectedGeneration: Int): Boolean {
        synchronized(sessionLock) {
            if (pairGeneration.get() != expectedGeneration) return false
            if (session.size != Core.SESSION_LEN) return false
            return writeSession(context, session)
        }
    }

    private fun readSession(context: Context): ByteArray? {
        val raw = Secure.get(context, SESSION) ?: return null
        return if (raw.size == Core.SESSION_LEN) raw else null
    }

    private fun writeSession(context: Context, session: ByteArray): Boolean {
        Secure.put(context, SESSION, session.copyOf())
        val stored = Secure.get(context, SESSION)
        val ok = stored != null && stored.contentEquals(session)
        if (ok) {
            val wasPaired = sessionMem != null
            sessionMem = session.copyOf()
            // The session rotates with every message. Only the first one (pairing) changes what the
            // screens show, so only that one wakes every collector of [changes].
            if (!wasPaired) bump()
        } else {
            sessionMem = null
        }
        return ok
    }

    /** Safety number ("123 456") both people can compare aloud, or "" if unpaired. */
    fun safetyNumber(context: Context): String = info(context, 0)

    /** Relay mailbox I read from. 32 hex chars, or "". */
    fun inboxId(context: Context): String = info(context, 1)

    /** Relay mailbox I write to (my partner's inbox). 32 hex chars, or "". */
    fun outboxId(context: Context): String = info(context, 2)

    private fun info(context: Context, which: Long): String {
        val current = session(context) ?: return ""
        return try {
            Core.sessionInfo(current, which)
        } catch (_: Exception) {
            ""
        }
    }

    fun myName(context: Context): String = prefs(context).getString(MY_NAME, "") ?: ""

    fun setMyName(context: Context, name: String) {
        val clean = name.replace("\n", " ").replace("\r", " ").take(80)
        synchronized(lock) {
            if (clean == (prefs(context).getString(MY_NAME, "") ?: "")) return
            prefs(context).edit().putString(MY_NAME, clean).apply()
            bump()
        }
    }

    fun myAvatar(context: Context): ByteArray? = readAvatar(context, MY_AVATAR)

    fun setMyAvatar(context: Context, jpeg: ByteArray?) {
        writeAvatar(context, MY_AVATAR, jpeg, pairState = false)
    }

    /** When the partner last did something in the app (sent, read, typed). Automatic location and battery do not count. */
    fun partnerActive(context: Context): Long = prefs(context).getLong("partner_active", 0L)

    fun touchPartnerActive(context: Context) {
        prefs(context).edit().putLong("partner_active", System.currentTimeMillis()).apply()
    }

    fun partnerName(context: Context): String = prefs(context).getString(PARTNER_NAME, "") ?: ""

    /** True after at least one profile message has been decrypted. */
    fun partnerProfileKnown(context: Context): Boolean = prefs(context).getBoolean(PARTNER_PROFILE, false)

    fun setPartnerName(context: Context, name: String) {
        val clean = name.replace("\n", " ").replace("\r", " ").take(80)
        editPair(context) { putString(PARTNER_NAME, clean); putBoolean(PARTNER_PROFILE, true) }
    }

    /** Partner's UTC offset in minutes, or null until their profile with it arrives. */
    fun partnerTzMinutes(context: Context): Int? =
        prefs(context).takeIf { it.contains("partner_tz") }?.getInt("partner_tz", 0)

    fun partnerVersion(context: Context): String = prefs(context).getString("partner_ver", "") ?: ""

    fun setPartnerMeta(context: Context, tzMinutes: Int?, version: String) {
        editPair(context) {
            if (tzMinutes != null) putInt("partner_tz", tzMinutes.coerceIn(-14 * 60, 14 * 60))
            if (version.isNotBlank()) putString("partner_ver", version.take(20))
        }
    }

    fun partnerAvatar(context: Context): ByteArray? = readAvatar(context, PARTNER_AVATAR)

    fun setPartnerAvatar(context: Context, jpeg: ByteArray?) {
        writeAvatar(context, PARTNER_AVATAR, jpeg, pairState = true)
    }

    fun partnerLoc(context: Context): PartnerLoc? = synchronized(lock) {
        val p = prefs(context)
        if (!p.getBoolean(HAS_STATUS, false) && !p.getBoolean(HAS_LOC, false)) {
            null
        } else {
            val hasLoc = p.getBoolean(HAS_LOC, false)
            PartnerLoc(
                lat = if (hasLoc) Double.fromBits(p.getLong(LAT, 0L)) else null,
                lon = if (hasLoc) Double.fromBits(p.getLong(LON, 0L)) else null,
                acc = if (hasLoc) p.getFloat(ACC, 0f) else null,
                bat = p.getInt(BAT, -1),
                chg = p.getBoolean(CHG, false),
                ts = p.getLong(TS, 0L),
                live = p.getBoolean(LIVE, false),
                lastSeen = p.getLong(SEEN, 0L),
                batSeen = p.getLong(BAT_SEEN, 0L),
            )
        }
    }

    fun setPartnerLoc(context: Context, loc: PartnerLoc) {
        editPair(context) {
            if (loc.lat != null && loc.lon != null) {
                putBoolean(HAS_LOC, true)
                putLong(LAT, loc.lat.toRawBits())
                putLong(LON, loc.lon.toRawBits())
                putFloat(ACC, loc.acc ?: 0f)
            }
            putBoolean(HAS_STATUS, true)
            putInt(BAT, loc.bat)
            putBoolean(CHG, loc.chg)
            putLong(BAT_SEEN, loc.batSeen)
            putLong(TS, loc.ts)
            putBoolean(LIVE, loc.live)
            putLong(SEEN, loc.lastSeen)
        }
    }

    /** Partner's own sharing switch, from their last "share" message (and set true when a location arrives). */
    fun partnerSharing(context: Context): Boolean = prefs(context).getBoolean(PARTNER_SHARING, false)

    fun setPartnerSharing(context: Context, on: Boolean) {
        editPair(context) { putBoolean(PARTNER_SHARING, on) }
    }

    /** My partner shares, but the location switch of their phone itself is off, so no place can come. */
    fun partnerLocOff(context: Context): Boolean = prefs(context).getBoolean("partner_loc_off", false)

    fun setPartnerLocOff(context: Context, off: Boolean) {
        if (partnerLocOff(context) != off) editPair(context) { putBoolean("partner_loc_off", off) }
    }

    /** This phone's sharing switch. Off until the user turns it on. */
    fun shareOn(context: Context): Boolean = prefs(context).getBoolean(SHARE, false)

    fun setShareOn(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(SHARE, on).commit()
            bump()
        }
    }

    /** This phone's live-sharing switch. The foreground service is the thing that actually runs. */
    fun liveOn(context: Context): Boolean = prefs(context).getBoolean(LIVE_ON, false)

    fun setLiveOn(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(LIVE_ON, on).commit()
            bump()
        }
    }

    fun lastUpdateCheck(context: Context): Long = prefs(context).getLong(UPDATE, 0L)

    fun setLastUpdateCheck(context: Context, epochMillis: Long) {
        synchronized(lock) {
            prefs(context).edit().putLong(UPDATE, epochMillis).apply()
            bump()
        }
    }

    /** Saved update offer from the last check that found a build. Not pair data. */
    fun updateOffer(context: Context): String? = prefs(context).getString(UPDATE_OFFER, null)

    fun setUpdateOffer(context: Context, raw: String?) {
        synchronized(lock) {
            val editor = prefs(context).edit()
            if (raw.isNullOrEmpty()) editor.remove(UPDATE_OFFER) else editor.putString(UPDATE_OFFER, raw.take(8_000))
            editor.apply()
        }
    }

    fun updateDismissedId(context: Context): String = prefs(context).getString(UPDATE_DISMISS, "") ?: ""

    fun updateDismissedAt(context: Context): Long = prefs(context).getLong(UPDATE_DISMISS_AT, 0L)

    fun dismissUpdateDialog(context: Context, identity: String) {
        synchronized(lock) {
            prefs(context).edit()
                .putString(UPDATE_DISMISS, identity.take(80))
                .putLong(UPDATE_DISMISS_AT, System.currentTimeMillis())
                .apply()
        }
    }

    internal fun selfBattery(context: Context): SelfBattery {
        val p = prefs(context)
        val known = p.getBoolean(SELF_BAT_SET, false)
        return SelfBattery(
            level = p.getInt(SELF_BAT, -1),
            charging = p.getBoolean(SELF_CHG, false),
            at = p.getLong(SELF_BAT_AT, 0L),
            known = known,
        )
    }

    /** Does not refresh the UI. This is our own last send, not the partner's. */
    fun setSelfBattery(context: Context, level: Int, charging: Boolean, at: Long) {
        synchronized(lock) {
            prefs(context).edit()
                .putBoolean(SELF_BAT_SET, true)
                .putInt(SELF_BAT, level)
                .putBoolean(SELF_CHG, charging)
                .putLong(SELF_BAT_AT, at)
                .apply()
        }
    }

    fun fcmToken(context: Context): String = prefs(context).getString(FCM, "") ?: ""

    fun setFcmToken(context: Context, token: String) {
        val clean = token.trim()
        synchronized(lock) {
            if (clean == (prefs(context).getString(FCM, "") ?: "")) return
            prefs(context).edit().putString(FCM, clean).apply()
            bump()
        }
    }

    /**
     * Chat wallpaper. "default", "image" (file from [ChatStore.saveWallpaper]),
     * or "color:0" … "color:5". Anything else reads back as "default".
     */
    fun chatWallpaper(context: Context): String {
        val value = prefs(context).getString(CHAT_WALLPAPER, "default") ?: "default"
        return if (wallpaperOk(value)) value else "default"
    }

    fun setChatWallpaper(context: Context, value: String) {
        if (!wallpaperOk(value)) return
        synchronized(lock) {
            if (value == chatWallpaper(context)) return
            prefs(context).edit().putString(CHAT_WALLPAPER, value).apply()
            bump()
        }
    }

    /**
     * Legacy mute for message notices. Profile no longer reads this.
     * Wording is [notifMode]. Kept so an older build's value still survives unpair.
     */
    fun notifyMessages(context: Context): Boolean = prefs(context).getBoolean(NOTIFY_MSG, true)

    fun setNotifyMessages(context: Context, on: Boolean) {
        synchronized(lock) {
            if (on == prefs(context).getBoolean(NOTIFY_MSG, true)) return
            prefs(context).edit().putBoolean(NOTIFY_MSG, on).apply()
            bump()
        }
    }

    /** New-drawing notices. Default on. The words follow [notifMode]. The picture is not included. */
    /** One notice (at most a minute apart) when my partner has seen my messages. Off by default. */
    fun notifySeen(context: Context): Boolean = prefs(context).getBoolean(NOTIFY_SEEN, false)

    fun setNotifySeen(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(NOTIFY_SEEN, on).apply()
            bump()
        }
    }

    /** A "typing..." notice while my partner types, even with the app closed. Off by default. */
    fun notifyTyping(context: Context): Boolean = prefs(context).getBoolean(NOTIFY_TYPING, false)

    fun setNotifyTyping(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(NOTIFY_TYPING, on).apply()
            bump()
        }
    }

    /** Sound for the seen notice. Off by default: the notice is shown quietly. */
    fun seenSound(context: Context): Boolean = prefs(context).getBoolean(SEEN_SOUND, false)

    fun setSeenSound(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(SEEN_SOUND, on).apply()
            bump()
        }
    }

    /** Sound for the typing notice. Off by default. */
    fun typingSound(context: Context): Boolean = prefs(context).getBoolean(TYPING_SOUND, false)

    fun setTypingSound(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(TYPING_SOUND, on).apply()
            bump()
        }
    }

    /** What my partner asked for: a notice when I have seen their messages / when I type. Cleared on unpair. */
    fun partnerWantsSeen(context: Context): Boolean = prefs(context).getBoolean(PARTNER_SN, false)

    fun partnerWantsTyping(context: Context): Boolean = prefs(context).getBoolean(PARTNER_TN, false)

    fun setPartnerNoticePrefs(context: Context, seen: Boolean, typing: Boolean) {
        synchronized(lock) {
            if (readSession(context) == null) return
            prefs(context).edit().putBoolean(PARTNER_SN, seen).putBoolean(PARTNER_TN, typing).apply()
        }
    }

    /** Notices for shared Instagram and TikTok reels. On by default. Muting them leaves other messages alone. */
    fun notifyReels(context: Context): Boolean = prefs(context).getBoolean(NOTIFY_REELS, true)

    fun setNotifyReels(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(NOTIFY_REELS, on).apply()
            bump()
        }
    }

    /** True when shared reels go to their own Reels tab instead of the chat. Off by default. */
    fun reelsTab(context: Context): Boolean = prefs(context).getBoolean(REELS_TAB, false)

    fun setReelsTab(context: Context, on: Boolean) {
        synchronized(lock) {
            prefs(context).edit().putBoolean(REELS_TAB, on).apply()
            bump()
        }
    }

    fun notifyDrawings(context: Context): Boolean = prefs(context).getBoolean(NOTIFY_DRAW, true)

    fun setNotifyDrawings(context: Context, on: Boolean) {
        synchronized(lock) {
            if (on == prefs(context).getBoolean(NOTIFY_DRAW, true)) return
            prefs(context).edit().putBoolean(NOTIFY_DRAW, on).apply()
            bump()
        }
    }

    /**
     * Wording for message-like notices. Default [NotifMode.Off] (generic).
     * DATA-FLOW: this phone only. Never sent.
     */
    fun notifMode(context: Context): NotifMode = when (prefs(context).getString(NOTIF_MODE, "off")) {
        "on" -> NotifMode.On
        "custom" -> NotifMode.Custom
        else -> NotifMode.Off
    }

    fun setNotifMode(context: Context, mode: NotifMode) {
        val value = when (mode) {
            NotifMode.On -> "on"
            NotifMode.Off -> "off"
            NotifMode.Custom -> "custom"
        }
        synchronized(lock) {
            if (value == (prefs(context).getString(NOTIF_MODE, "off") ?: "off")) return
            prefs(context).edit().putString(NOTIF_MODE, value).apply()
            bump()
        }
    }

    /** Saved custom notice text. Blank means the generic notice is used instead. */
    fun notifCustom(context: Context): String = prefs(context).getString(NOTIF_CUSTOM, "") ?: ""

    fun setNotifCustom(context: Context, text: String) {
        val clean = clipNotifDraft(text).trim()
        synchronized(lock) {
            if (clean == (prefs(context).getString(NOTIF_CUSTOM, "") ?: "")) return
            prefs(context).edit().putString(NOTIF_CUSTOM, clean).apply()
            bump()
        }
    }

    /**
     * Alarm notice title. Blank keeps "Alarm".
     * DATA-FLOW: this phone only. Never sent.
     */
    fun notifAlarmText(context: Context): String = prefs(context).getString(NOTIF_ALARM, "") ?: ""

    fun setNotifAlarmText(context: Context, text: String) {
        val clean = clipNotifDraft(text).trim()
        synchronized(lock) {
            if (clean == (prefs(context).getString(NOTIF_ALARM, "") ?: "")) return
            prefs(context).edit().putString(NOTIF_ALARM, clean).apply()
            bump()
        }
    }

    /** Id of the call ring this phone sent, or "". */
    fun outgoingRingRid(context: Context): String = prefs(context).getString(RING_OUT_RID, "") ?: ""

    /** This phone's clock when that call ring was sent, or 0. */
    fun outgoingRingSince(context: Context): Long = prefs(context).getLong(RING_OUT_SINCE, 0L)

    /**
     * Remembers an outgoing call ring. False when unpaired, so a late send
     * cannot revive one. DATA-FLOW: this phone only.
     */
    fun setOutgoingRing(context: Context, rid: String, since: Long): Boolean {
        val clean = canonicalRid(rid) ?: return false
        synchronized(lock) {
            if (readSession(context) == null) return false
            val editor = prefs(context).edit()
                .putString(RING_OUT_RID, clean)
                .putLong(RING_OUT_SINCE, since)
            if (readSession(context) == null) return false
            editor.apply()
            if (readSession(context) == null) {
                prefs(context).edit().remove(RING_OUT_RID).remove(RING_OUT_SINCE).apply()
                return false
            }
            bump()
            return true
        }
    }

    fun clearOutgoingRing(context: Context) {
        synchronized(lock) {
            val p = prefs(context)
            val rid = p.getString(RING_OUT_RID, "") ?: ""
            val since = p.getLong(RING_OUT_SINCE, 0L)
            if (rid.isEmpty() && since == 0L) return
            p.edit().remove(RING_OUT_RID).remove(RING_OUT_SINCE).apply()
            bump()
        }
    }

    /**
     * Motion on this phone. Default on. Profile's "Reduce animations" switch
     * stores the opposite. Survives unpair, like the notification switches.
     * DATA-FLOW: this phone only. Never sent.
     */
    fun animationsFlow(context: Context): StateFlow<Boolean> {
        if (!animationsLoaded) {
            synchronized(lock) {
                if (!animationsLoaded) {
                    animationsState.value = prefs(context).getBoolean(ANIM, true)
                    animationsLoaded = true
                }
            }
        }
        return animationsState
    }

    private val surfaceState = kotlinx.coroutines.flow.MutableStateFlow("")

    /** "off", "blur" or "glass" (default). Looks only; nothing leaves the phone. */
    fun surfaceStyleFlow(context: Context): kotlinx.coroutines.flow.StateFlow<String> {
        if (surfaceState.value.isEmpty()) surfaceState.value = prefs(context).getString("surface_style", "off") ?: "off"
        return surfaceState
    }

    fun setSurfaceStyle(context: Context, style: String) {
        val clean = if (style == "blur" || style == "glass") style else "off"
        prefs(context).edit().putString("surface_style", clean).apply()
        surfaceState.value = clean
    }

    private val fontState = kotlinx.coroutines.flow.MutableStateFlow("")

    /** "modern" (default) or "letter", the serif of the New Year letter. Both are fonts Android already has. Looks only. */
    fun appFontFlow(context: Context): kotlinx.coroutines.flow.StateFlow<String> {
        if (fontState.value.isEmpty()) fontState.value = prefs(context).getString("app_font", "modern") ?: "modern"
        return fontState
    }

    fun setAppFont(context: Context, font: String) {
        val clean = if (font == "letter") "letter" else "modern"
        prefs(context).edit().putString("app_font", clean).apply()
        fontState.value = clean
    }

    private val saverState = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)

    /** Turn the glass effect off while Android battery saver is on. Default on. Looks only. */
    fun glassSaverFlow(context: Context): kotlinx.coroutines.flow.StateFlow<Boolean?> {
        if (saverState.value == null) saverState.value = prefs(context).getBoolean("glass_saver", true)
        return saverState
    }

    fun setGlassSaver(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("glass_saver", on).apply()
        saverState.value = on
    }

    private val LOOK_KEYS = listOf("surface_style", "glass_saver", "app_bg_rev", "app_bg_blur", "app_bg_dim", "card_color", "app_bg_color")

    private val cardColorState = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
    private val bgColorState = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)

    /** Solid card colour used when Card style is Off. 0 = the default. Looks only; stays on this phone. */
    fun cardColorFlow(context: Context): StateFlow<Int> {
        if (cardColorState.value == null) cardColorState.value = prefs(context).getInt("card_color", 0)
        @Suppress("UNCHECKED_CAST")
        return cardColorState as StateFlow<Int>
    }

    fun setCardColor(context: Context, argb: Int) {
        val v = if (argb == 0) 0 else argb or 0xFF000000.toInt()
        prefs(context).edit().putInt("card_color", v).apply()
        cardColorState.value = v
    }

    /** Plain colour behind the app when there is no photo. 0 = the default. */
    fun bgColorFlow(context: Context): StateFlow<Int> {
        if (bgColorState.value == null) bgColorState.value = prefs(context).getInt("app_bg_color", 0)
        @Suppress("UNCHECKED_CAST")
        return bgColorState as StateFlow<Int>
    }

    fun setBgColor(context: Context, argb: Int) {
        val v = if (argb == 0) 0 else argb or 0xFF000000.toInt()
        prefs(context).edit().putInt("app_bg_color", v).apply()
        bgColorState.value = v
    }

    /** The app-wide background photo setting. [rev] is 0 when there is no photo. */
    data class AppBg(val rev: Int = 0, val blur: Int = 0, val dim: Int = 25)

    private val appBgState = kotlinx.coroutines.flow.MutableStateFlow<AppBg?>(null)

    /**
     * Photo behind the whole app: [AppBg.blur] 0..100, [AppBg.dim] 0..80. The photo itself is a
     * downscaled JPEG in the app's private files folder ([appBgFile]). Looks only. DATA-FLOW: this
     * phone only. Never sent.
     */
    fun appBgFlow(context: Context): StateFlow<AppBg> {
        if (appBgState.value == null) {
            val p = prefs(context)
            appBgState.value = AppBg(
                rev = if (appBgFile(context).isFile) p.getInt("app_bg_rev", 1).coerceAtLeast(1) else 0,
                blur = p.getInt("app_bg_blur", 0).coerceIn(0, 100),
                dim = p.getInt("app_bg_dim", 25).coerceIn(0, 80),
            )
        }
        @Suppress("UNCHECKED_CAST")
        return appBgState as StateFlow<AppBg>
    }

    fun appBgFile(context: Context): java.io.File = java.io.File(context.applicationContext.filesDir, "app_bg.jpg")

    /** Saves the (already downscaled) [jpeg] as the app background. Call off the main thread. */
    fun setAppBgPhoto(context: Context, jpeg: ByteArray): Boolean {
        val file = appBgFile(context)
        val part = java.io.File(file.parentFile, "app_bg.jpg.part")
        return try {
            part.writeBytes(jpeg)
            if (!part.renameTo(file)) {
                part.copyTo(file, overwrite = true)
                part.delete()
            }
            val rev = (prefs(context).getInt("app_bg_rev", 0) + 1).coerceAtLeast(1)
            prefs(context).edit().putInt("app_bg_rev", rev).apply()
            val cur = appBgFlow(context).value
            appBgState.value = cur.copy(rev = rev)
            true
        } catch (_: Exception) {
            part.delete()
            false
        }
    }

    fun setAppBgBlurDim(context: Context, blur: Int, dim: Int) {
        val b = blur.coerceIn(0, 100)
        val d = dim.coerceIn(0, 80)
        prefs(context).edit().putInt("app_bg_blur", b).putInt("app_bg_dim", d).apply()
        appBgState.value = appBgFlow(context).value.copy(blur = b, dim = d)
    }

    /** Back to the default background. Deletes the photo. */
    fun clearAppBg(context: Context) {
        try {
            appBgFile(context).delete()
        } catch (_: Exception) {
        }
        prefs(context).edit().remove("app_bg_rev").remove("app_bg_blur").remove("app_bg_dim").apply()
        appBgState.value = AppBg()
    }

    fun animationsEnabled(context: Context): Boolean = animationsFlow(context).value

    fun setAnimationsEnabled(context: Context, on: Boolean) {
        synchronized(lock) {
            animationsLoaded = true
            if (on == prefs(context).getBoolean(ANIM, true)) {
                animationsState.value = on
                return
            }
            prefs(context).edit().putBoolean(ANIM, on).apply()
            animationsState.value = on
            bump()
        }
    }

    /** When true, photos and videos (not stickers, GIFs, or files) are copied to the gallery. Default off. */
    fun chatAutoSaveMedia(context: Context): Boolean = prefs(context).getBoolean(CHAT_AUTOSAVE, false)

    fun setChatAutoSaveMedia(context: Context, on: Boolean) {
        synchronized(lock) {
            if (on == prefs(context).getBoolean(CHAT_AUTOSAVE, false)) return
            prefs(context).edit().putBoolean(CHAT_AUTOSAVE, on).apply()
            bump()
        }
    }

    /**
     * When true, opening a message on screen tells the partner it was read.
     * Default on. This phone only. DATA-FLOW: the preference never leaves the phone.
     * The seen receipt itself is sent by the chat screen, and only while this is on.
     */
    fun chatReadReceipts(context: Context): Boolean = prefs(context).getBoolean(CHAT_RECEIPTS, true)

    fun setChatReadReceipts(context: Context, on: Boolean) {
        synchronized(lock) {
            if (on == prefs(context).getBoolean(CHAT_RECEIPTS, true)) return
            prefs(context).edit().putBoolean(CHAT_RECEIPTS, on).apply()
            bump()
        }
    }

    /** When true, the chat header hides online and last seen. This phone only. */
    fun chatHideActivity(context: Context): Boolean = prefs(context).getBoolean(CHAT_HIDE_ACTIVITY, false)

    fun setChatHideActivity(context: Context, on: Boolean) {
        synchronized(lock) {
            if (on == prefs(context).getBoolean(CHAT_HIDE_ACTIVITY, false)) return
            prefs(context).edit().putBoolean(CHAT_HIDE_ACTIVITY, on).apply()
            bump()
        }
    }

    /** 0 means the built-in bubble color. Any other value is an opaque ARGB. This phone only. */
    fun chatBubbleMine(context: Context): Int = prefs(context).getInt(BUBBLE_MINE, 0)

    fun chatBubbleTheirs(context: Context): Int = prefs(context).getInt(BUBBLE_THEIRS, 0)

    /** Mine starts solid. Theirs starts as dark glass. */
    fun chatBubbleMineGlass(context: Context): Boolean = prefs(context).getBoolean(BUBBLE_MINE_GLASS, false)

    fun chatBubbleTheirsGlass(context: Context): Boolean = prefs(context).getBoolean(BUBBLE_THEIRS_GLASS, true)

    fun setChatBubbleMine(context: Context, argb: Int) {
        synchronized(lock) {
            if (argb == prefs(context).getInt(BUBBLE_MINE, 0)) return
            prefs(context).edit().putInt(BUBBLE_MINE, argb).apply()
            bump()
        }
    }

    fun setChatBubbleTheirs(context: Context, argb: Int) {
        synchronized(lock) {
            if (argb == prefs(context).getInt(BUBBLE_THEIRS, 0)) return
            prefs(context).edit().putInt(BUBBLE_THEIRS, argb).apply()
            bump()
        }
    }

    fun setChatBubbleMineGlass(context: Context, glass: Boolean) {
        synchronized(lock) {
            if (glass == prefs(context).getBoolean(BUBBLE_MINE_GLASS, false)) return
            prefs(context).edit().putBoolean(BUBBLE_MINE_GLASS, glass).apply()
            bump()
        }
    }

    fun setChatBubbleTheirsGlass(context: Context, glass: Boolean) {
        synchronized(lock) {
            if (glass == prefs(context).getBoolean(BUBBLE_THEIRS_GLASS, true)) return
            prefs(context).edit().putBoolean(BUBBLE_THEIRS_GLASS, glass).apply()
            bump()
        }
    }

    private fun wallpaperOk(value: String): Boolean {
        if (value == "default" || value == "image") return true
        if (!value.startsWith("color:")) return false
        val index = value.removePrefix("color:").toIntOrNull() ?: return false
        return index in 0..ChatWallpaperSync.LAST_COLOR
    }

    /**
     * Ends the pair. Deletes the session, the chat history, attachment files,
     * and everything learned about the partner, stops sharing and ringing, and
     * cancels the location alarm and the battery alarm.
     *
     * With [keepHistory] the chat, attachments, drawings and pet are left on the phone. That is
     * for linking a new phone: the old session is dropped, the shared past stays.
     *
     * Kept on purpose: this phone's own name, avatar, FCM token, the last
     * update-check time, the saved update offer, the notification wording,
     * the animations preference, and the chat bubble colors. Those are not the relationship. The FCM token is also still
     * registered with Google; wiping the local copy would not revoke it.
     */
    fun unpair(context: Context, keepHistory: Boolean = false) {
        SpeedGuard.reset(context)
        val app = context.applicationContext
        ConversationShortcut.remove(app)
        if (!keepHistory) PetStore.reset(app)
        synchronized(sessionLock) { synchronized(lock) {
            pairGeneration.incrementAndGet()
            SharingScheduler.cancel(app)
            BatteryUpdates.cancel(app)
            val name = prefs(app).getString(MY_NAME, "") ?: ""
            val avatar = readAvatarLocked(prefs(app), MY_AVATAR)
            val token = prefs(app).getString(FCM, "") ?: ""
            val checked = prefs(app).getLong(UPDATE, 0L)
            val offer = prefs(app).getString(UPDATE_OFFER, null)
            val dismissId = prefs(app).getString(UPDATE_DISMISS, "") ?: ""
            val dismissAt = prefs(app).getLong(UPDATE_DISMISS_AT, 0L)
            val notifyMsg = prefs(app).getBoolean(NOTIFY_MSG, true)
            val notifyDraw = prefs(app).getBoolean(NOTIFY_DRAW, true)
            val notifyReels = prefs(app).getBoolean(NOTIFY_REELS, true)
            val notifySeen = prefs(app).getBoolean(NOTIFY_SEEN, false)
            val notifyTyping = prefs(app).getBoolean(NOTIFY_TYPING, false)
            val seenSound = prefs(app).getBoolean(SEEN_SOUND, false)
            val typingSound = prefs(app).getBoolean(TYPING_SOUND, false)
            val reelsTab = prefs(app).getBoolean(REELS_TAB, false)
            val notifMode = prefs(app).getString(NOTIF_MODE, "off") ?: "off"
            val notifCustom = prefs(app).getString(NOTIF_CUSTOM, "") ?: ""
            val notifAlarm = prefs(app).getString(NOTIF_ALARM, "") ?: ""
            val animations = prefs(app).getBoolean(ANIM, true)
            val bubbleMine = prefs(app).getInt(BUBBLE_MINE, 0)
            val bubbleTheirs = prefs(app).getInt(BUBBLE_THEIRS, 0)
            val bubbleMineGlass = prefs(app).getBoolean(BUBBLE_MINE_GLASS, false)
            val bubbleTheirsGlass = prefs(app).getBoolean(BUBBLE_THEIRS_GLASS, true)
            // Looks (card style, battery saver option, app background sliders) survive unpair, like the other switches.
            val looks = LOOK_KEYS.mapNotNull { key -> prefs(app).all[key]?.let { key to it } }
            Secure.remove(app, SESSION)
            sessionMem = null
            prefs(app).edit().clear().commit()
            val editor = prefs(app).edit()
            editor.putString(MY_NAME, name)
            editor.putString(FCM, token)
            editor.putLong(UPDATE, checked)
            if (!offer.isNullOrEmpty()) editor.putString(UPDATE_OFFER, offer)
            editor.putString(UPDATE_DISMISS, dismissId)
            editor.putLong(UPDATE_DISMISS_AT, dismissAt)
            editor.putBoolean(NOTIFY_MSG, notifyMsg)
            editor.putBoolean(NOTIFY_DRAW, notifyDraw)
            editor.putBoolean(NOTIFY_REELS, notifyReels)
            editor.putBoolean(NOTIFY_SEEN, notifySeen)
            editor.putBoolean(NOTIFY_TYPING, notifyTyping)
            editor.putBoolean(SEEN_SOUND, seenSound)
            editor.putBoolean(TYPING_SOUND, typingSound)
            editor.putBoolean(REELS_TAB, reelsTab)
            editor.putString(NOTIF_MODE, notifMode)
            editor.putString(NOTIF_CUSTOM, notifCustom)
            editor.putString(NOTIF_ALARM, notifAlarm)
            editor.putBoolean(ANIM, animations)
            editor.putInt(BUBBLE_MINE, bubbleMine)
            editor.putInt(BUBBLE_THEIRS, bubbleTheirs)
            editor.putBoolean(BUBBLE_MINE_GLASS, bubbleMineGlass)
            editor.putBoolean(BUBBLE_THEIRS_GLASS, bubbleTheirsGlass)
            for ((key, value) in looks) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is String -> editor.putString(key, value)
                }
            }
            if (avatar != null) {
                editor.putString(MY_AVATAR, Base64.encodeToString(avatar, Base64.NO_WRAP))
            }
            editor.commit()
            if (!keepHistory) {
                GameChat.wipe(app)
                GameInvite.done(app)
                GameStats.wipe(app)
                // Chat database, encrypted attachments, wallpaper file, and the open-file cache.
                ChatStore.wipe(app)
                // Partner drawings and saved drawings. DrawStore does not take this lock.
                DrawStore.wipe(app)
            }
            bump()
        } }
        LiveLocationService.stop(app, sendFinal = false)
        RingService.stop(app)
        RingController.onUnpaired()
    }

    /** Settings that belong to this person, not to the pair. Used by the backup. */
    private val SETTING_KEYS = listOf(
        MY_NAME, MY_AVATAR, CHAT_WALLPAPER, CHAT_AUTOSAVE, CHAT_RECEIPTS, CHAT_HIDE_ACTIVITY,
        BUBBLE_MINE, BUBBLE_THEIRS, BUBBLE_MINE_GLASS, BUBBLE_THEIRS_GLASS,
        NOTIFY_MSG, NOTIFY_DRAW, NOTIFY_REELS, NOTIFY_SEEN, NOTIFY_TYPING, SEEN_SOUND, TYPING_SOUND, REELS_TAB, NOTIF_MODE, NOTIF_CUSTOM, NOTIF_ALARM, ANIM,
    ) + LOOK_KEYS

    /** The person's own settings as JSON: name, photo, looks, bubble colors, notice wording. Never the session. */
    fun exportSettings(context: Context): org.json.JSONObject {
        val all = prefs(context).all
        val out = org.json.JSONObject()
        for (key in SETTING_KEYS) {
            val v = all[key] ?: continue
            val item = org.json.JSONObject()
            when (v) {
                is Boolean -> item.put("t", "b").put("v", v)
                is Int -> item.put("t", "i").put("v", v)
                is Long -> item.put("t", "l").put("v", v)
                is String -> item.put("t", "s").put("v", v)
                else -> continue
            }
            out.put(key, item)
        }
        return out
    }

    /** Applies [exportSettings] output. Unknown keys are ignored. */
    fun importSettings(context: Context, json: org.json.JSONObject) {
        synchronized(lock) {
            val editor = prefs(context).edit()
            for (key in SETTING_KEYS) {
                val item = json.optJSONObject(key) ?: continue
                try {
                    when (item.optString("t")) {
                        "b" -> editor.putBoolean(key, item.getBoolean("v"))
                        "i" -> editor.putInt(key, item.getInt("v"))
                        "l" -> editor.putLong(key, item.getLong("v"))
                        "s" -> editor.putString(key, item.getString("v"))
                    }
                } catch (_: Exception) {
                    // A bad value is skipped; the rest still apply.
                }
            }
            editor.commit()
            bump()
        }
    }

    // Written to memory at once and to disk in the background. A forced disk write here made the screens wait,
    // because they read under the same lock. Turning sharing off, unpairing and the session still force it.
    private fun editPair(context: Context, block: SharedPreferences.Editor.() -> Unit) {
        synchronized(lock) {
            if (readSession(context) == null) return
            val editor = prefs(context).edit()
            editor.block()
            if (readSession(context) == null) return
            editor.apply()
            bump()
        }
    }

    private fun readAvatar(context: Context, key: String): ByteArray? =
        readAvatarLocked(prefs(context), key)

    private fun readAvatarLocked(p: SharedPreferences, key: String): ByteArray? {
        val encoded = p.getString(key, null) ?: return null
        return try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            if (bytes.isEmpty() || bytes.size > MAX_AVATAR_BYTES) null else bytes
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun writeAvatar(context: Context, key: String, jpeg: ByteArray?, pairState: Boolean) {
        if (jpeg != null && jpeg.size > MAX_AVATAR_BYTES) return
        val write = {
            val editor = prefs(context).edit()
            if (jpeg == null || jpeg.isEmpty()) editor.remove(key) else {
                editor.putString(key, Base64.encodeToString(jpeg, Base64.NO_WRAP))
            }
            editor.apply()
            bump()
        }
        synchronized(lock) {
            if (pairState && readSession(context) == null) return
            write()
        }
    }
}
