package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The shared pet's streak. A day counts when BOTH of you sent at least one
 * chat message that day. Only whole day numbers are kept, never message text.
 *
 * DATA-FLOW: nothing leaves the phone. Two day numbers and a counter are
 * stored in app-private preferences. The partner's day is learned from the
 * messages that already arrive for chat.
 */
object PetStore {
    private const val FILE = "pet_v1"
    private const val MINE = "mine_day"
    private const val THEIRS = "theirs_day"
    private const val STREAK = "streak"
    private const val STREAK_DAY = "streak_day"
    private val lock = Any()
    private val rev = MutableStateFlow(0)

    /** Ticks when the streak changes so screens can reload. */
    val changes: StateFlow<Int> get() = rev

    data class State(
        val streak: Int,
        val mineToday: Boolean,
        val theirsToday: Boolean,
        /** The lost streak that can still be brought back, or 0. */
        val restorable: Int = 0,
    )

    private fun prefs(context: Context): android.content.SharedPreferences {
        val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (p.getInt("day_ver", 0) < 2) {
            // Older builds counted days on the phone's own clock. Start fresh on the shared IST day.
            p.edit().remove(MINE).remove(THEIRS).putInt("day_ver", 2).apply()
        }
        return p
    }

    /**
     * The streak day. Everyone uses Indian Standard Time and a day ends at 9:30 pm IST, so
     * both phones agree on the day wherever they are. 19_800_000 ms is IST (+5:30); the extra
     * 9_000_000 ms (2:30) moves the day boundary from midnight to 21:30.
     */
    private fun today(): Long = Math.floorDiv(System.currentTimeMillis() + 19_800_000L + 9_000_000L, 86_400_000L)

    /** The current streak day number, for [PetReminder]. */
    internal fun dayNow(): Long = today()

    /** Epoch millis when streak day [day] starts (9:30 pm IST the evening before). Inverse of [today]. */
    internal fun dayStartMillis(day: Long): Long = day * 86_400_000L - 28_800_000L

    /** The last streak day that was completed by both of you, or -1. A lost streak is announced on the day after the next one. */
    internal fun lastStreakDay(context: Context): Long = prefs(context).getLong(STREAK_DAY, -1L)

    /** Call once per stored chat message. [mine] is true for messages this phone sent. */
    fun record(context: Context, mine: Boolean) {
        var changed: Boolean
        synchronized(lock) {
            val p = prefs(context)
            val day = today()
            changed = mine && p.getLong(MINE, -1L) != day
            val e = p.edit()
            e.putLong(if (mine) MINE else THEIRS, day)
            val mineDay = if (mine) day else p.getLong(MINE, -1L)
            val theirsDay = if (mine) p.getLong(THEIRS, -1L) else day
            if (mineDay == day && theirsDay == day) {
                val last = p.getLong(STREAK_DAY, -1L)
                if (last != day) {
                    val next = if (last == day - 1) p.getInt(STREAK, 0) + 1 else 1
                    e.putInt(STREAK, next)
                    e.putLong(STREAK_DAY, day)
                    changed = true
                }
            }
            e.apply()
        }
        rev.value = rev.value + 1
        com.nextlayer.betweenly.ui.WidgetsRefresh.later(context)
        // Only re-plan the reminders when today's state really changed, not on every message.
        if (changed) PetReminder.schedule(context)
    }

    /** The streak as it stands now. A missed day resets it to 0. */
    fun state(context: Context): State {
        val p = prefs(context)
        val day = today()
        val last = p.getLong(STREAK_DAY, -1L)
        val alive = last >= day - 1
        val lost = if (!alive) p.getInt(STREAK, 0) else 0
        val canRestore = lost > 0 && p.getLong(RESTORE_DAY, -100L) <= day - 7
        return State(
            streak = if (alive) p.getInt(STREAK, 0) else 0,
            mineToday = p.getLong(MINE, -1L) == day,
            theirsToday = p.getLong(THEIRS, -1L) == day,
            restorable = if (canRestore) lost else 0,
        )
    }

    private const val RESTORE_DAY = "restore_day"

    /** Brings back a lost streak. Allowed once every 7 days. It then continues when you both message today. */
    fun restore(context: Context): Boolean {
        val st = state(context)
        if (st.restorable <= 0) return false
        val day = today()
        prefs(context).edit().putLong(STREAK_DAY, day - 1).putLong(RESTORE_DAY, day).apply()
        rev.value = rev.value + 1
        PetReminder.schedule(context)
        return true
    }

    private const val SIDE = "overlay_side"
    private const val Y_FRAC = "overlay_y"
    private const val SHOW = "overlay_show"

    /** Where the floating pet was left: side (0 left, 1 right) and height as a 0..1 fraction. */
    fun overlayPos(context: Context): Pair<Int, Float> {
        val p = prefs(context)
        return p.getInt(SIDE, 1) to p.getFloat(Y_FRAC, 0.55f)
    }

    fun saveOverlayPos(context: Context, side: Int, yFrac: Float) {
        prefs(context).edit().putInt(SIDE, side).putFloat(Y_FRAC, yFrac).apply()
    }

    fun overlayShown(context: Context): Boolean = prefs(context).getBoolean(SHOW, true)

    fun setOverlayShown(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(SHOW, on).apply()
        rev.value = rev.value + 1
    }

    private const val SKIN = "skin"
    private const val SKIN_TS = "skin_ts"
    private const val OUTFIT = "outfit"
    private const val PET_NAME = "pet_name"

    /** One pet's look: skin 0 bunny / 1 kitten, and one accessory id (or -1) per slot. */
    data class Look(val skin: Int, val outfit: List<Int>, val name: String = "")

    /** Accessories that were taken out, and the nearest one that stayed: necklace, Santa hat, star clips. */
    private val REPLACED = mapOf(17 to 26, 22 to 10, 12 to 14, 0 to -1, 16 to -1, 23 to -1, 25 to -1)

    private fun parseOutfit(text: String?): List<Int> {
        val parts = (text ?: "").split(",").map { it.trim().toIntOrNull() ?: -1 }
        return List(4) { i -> parts.getOrNull(i)?.takeIf { it in -1..40 }?.let { REPLACED[it] ?: it } ?: -1 }
    }

    fun look(context: Context): Look {
        val p = prefs(context)
        return Look(
            p.getInt(SKIN, 0).coerceIn(0, 1),
            parseOutfit(p.getString(OUTFIT, "")),
            p.getString(PET_NAME, "") ?: "",
        )
    }

    fun skin(context: Context): Int = look(context).skin

    /** Saves a new look and returns its timestamp for the partner message. */
    private fun save(context: Context, look: Look): Long {
        val ts = System.currentTimeMillis()
        prefs(context).edit()
            .putInt(SKIN, look.skin)
            .putString(OUTFIT, look.outfit.joinToString(","))
            .putString(PET_NAME, look.name)
            .putLong(SKIN_TS, ts)
            .apply()
        rev.value = rev.value + 1
        com.nextlayer.betweenly.ui.WidgetsRefresh.later(context)
        return ts
    }

    /** Picks bunny or kitten. Returns the timestamp to send, or -1 when unchanged. */
    fun chooseSkin(context: Context, skin: Int): Long {
        val cur = look(context)
        if (skin == cur.skin) return -1L
        return save(context, cur.copy(skin = skin.coerceIn(0, 1)))
    }

    /** Puts an accessory in its slot, or takes it off when it is already worn. Returns the timestamp to send. */
    fun toggleItem(context: Context, slot: Int, item: Int): Long {
        val cur = look(context)
        val next = cur.outfit.toMutableList()
        next[slot] = if (next[slot] == item) -1 else item
        return save(context, cur.copy(outfit = next))
    }

    /** Names the shared pet. Returns the timestamp to send. */
    fun rename(context: Context, name: String): Long {
        val cur = look(context)
        val clean = name.trim().filter { it >= ' ' }.take(20)
        if (clean == cur.name) return -1L
        return save(context, cur.copy(name = clean))
    }

    private const val P_SKIN = "p_skin"
    private const val P_TS = "p_ts"
    private const val P_OUTFIT = "p_outfit"
    private const val P_NAME = "p_name"

    /** The partner's own pet. Until they send it, it shows the other animal from mine. */
    fun partnerLook(context: Context): Look {
        val p = prefs(context)
        val fallback = 1 - look(context).skin
        return Look(
            p.getInt(P_SKIN, fallback).coerceIn(0, 1),
            parseOutfit(p.getString(P_OUTFIT, "")),
            p.getString(P_NAME, "") ?: "",
        )
    }

    /** The partner's look, applied when it is newer than the one I already have. Each of us keeps our own pet. */
    fun applyRemote(context: Context, skin: Int, outfit: String?, name: String?, ts: Long) {
        val p = prefs(context)
        if (ts <= p.getLong(P_TS, 0L)) return
        p.edit()
            .putInt(P_SKIN, skin.coerceIn(0, 1))
            .putString(P_OUTFIT, parseOutfit(outfit).joinToString(","))
            .putString(P_NAME, (name ?: "").trim().take(20))
            .putLong(P_TS, ts)
            .apply()
        rev.value = rev.value + 1
    }

    /** The current look as the encrypted partner message. */
    fun message(context: Context, ts: Long): org.json.JSONObject {
        val l = look(context)
        val stamp = if (ts > 0L) ts else maxOf(1L, prefs(context).getLong(SKIN_TS, 1L))
        return Msg.pet(l.skin, l.outfit.joinToString(","), l.name, stamp)
    }

    /** The pet's own preferences as JSON, for the backup. */
    fun exportAll(context: Context): org.json.JSONObject {
        val out = org.json.JSONObject()
        for ((key, v) in prefs(context).all) {
            val item = org.json.JSONObject()
            when (v) {
                is Boolean -> item.put("t", "b").put("v", v)
                is Int -> item.put("t", "i").put("v", v)
                is Long -> item.put("t", "l").put("v", v)
                is Float -> item.put("t", "f").put("v", v.toDouble())
                is String -> item.put("t", "s").put("v", v)
                else -> continue
            }
            out.put(key, item)
        }
        return out
    }

    /** Applies [exportAll] output. */
    fun importAll(context: Context, json: org.json.JSONObject) {
        val keepShow = overlayShown(context)
        val editor = prefs(context).edit().clear().putBoolean(SHOW, keepShow)
        for (key in json.keys()) {
            val item = json.optJSONObject(key) ?: continue
            try {
                when (item.optString("t")) {
                    "b" -> editor.putBoolean(key, item.getBoolean("v"))
                    "i" -> editor.putInt(key, item.getInt("v"))
                    "l" -> editor.putLong(key, item.getLong("v"))
                    "f" -> editor.putFloat(key, item.getDouble("v").toFloat())
                    "s" -> editor.putString(key, item.getString("v"))
                }
            } catch (_: Exception) {
            }
        }
        editor.commit()
        rev.value = rev.value + 1
    }

    /** Clears the pet when the pair is removed. */
    fun reset(context: Context) {
        val keepShow = overlayShown(context)
        prefs(context).edit().clear().putBoolean(SHOW, keepShow).apply()
        rev.value = rev.value + 1
    }
}
