package com.nextlayer.betweenly

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.coroutines.cancellation.CancellationException

/**
 * One person's bubble style: a style id plus an optional colour. [color] 0 means the
 * style's own default colour. Anything else is an opaque ARGB.
 */
data class BubbleChoice(val style: String, val color: Int) {
    companion object {
        val CLASSIC = BubbleChoice("classic", 0)
    }
}

/** Both people's choices. Each person only ever changes their own. */
class BubbleChoices(val mine: BubbleChoice, val theirs: BubbleChoice)

/**
 * Each person picks the style of THEIR OWN bubbles. Mine is stored here and sent to my
 * partner inside the same sealed "wall" message type that already carries the shared
 * background (kind "bubble"). Hers arrives the same way and is only ever read, never
 * edited from this phone. The newest timestamp from each side wins.
 *
 * DATA-FLOW: network happens only in [publish]. It sends the style id, one colour number
 * and a timestamp, padded and sealed like every other message. Both values also stay in
 * app-private storage on this phone.
 */
object BubbleStyleSync {
    val IDS = listOf("classic", "glass", "bubbles", "croc", "custom", "crab", "blossom", "froggy", "kitty", "bunny", "bear", "moo", "panda", "strawberry", "chick", "starry", "gradient", "outline", "pill", "cloud", "heart", "neon", "paper")

    private const val PREFS = "app"
    private const val MINE = "bs_mine"
    private const val MINE_TS = "bs_mine_ts"
    private const val THEIRS = "bs_theirs"
    private const val THEIRS_TS = "bs_theirs_ts"
    private const val PUBLISHED_TS = "bs_pub_ts"

    private val lock = Any()
    private var cache: BubbleChoices? = null
    private var mineTs = 0L
    private var theirsTs = 0L
    private var pending: Job? = null

    /** Compose reads this so a change redraws every bubble. Never written during composition. */
    private val rev = mutableIntStateOf(0)

    fun choices(context: Context): BubbleChoices {
        rev.intValue
        synchronized(lock) {
            cache?.let { return it }
            val loaded = load(context)
            cache = loaded
            return loaded
        }
    }

    /** My new style. Applied at once on this phone, then sent in the background. */
    fun setMine(context: Context, choice: BubbleChoice) {
        val app = context.applicationContext
        val clean = sanitize(choice) ?: return
        val ts: Long
        synchronized(lock) {
            val cur = cache ?: load(app).also { cache = it }
            if (cur.mine == clean && prefs(app).contains(MINE)) return
            ts = maxOf(System.currentTimeMillis(), mineTs + 1)
            mineTs = ts
            try {
                prefs(app).edit().putString(MINE, encode(clean)).putLong(MINE_TS, ts).apply()
            } catch (_: Exception) {
                // The in-memory choice still applies for this run.
            }
            cache = BubbleChoices(clean, cur.theirs)
        }
        rev.intValue += 1
        // A colour wheel drag changes this many times a second; only the last value is sent.
        pending?.cancel()
        pending = AppScope.scope.launch {
            delay(1200)
            publish(app, clean, ts)
        }
    }

    /** Partner's style, from a sealed wall message with kind "bubble". */
    fun onIncoming(context: Context, json: JSONObject) {
        try {
            val app = context.applicationContext
            val ts = json.optLong("ts", 0L)
            if (ts <= 0L) return
            val id = json.optString("bs")
            if (id !in IDS) return
            val raw = json.optInt("bc", 0)
            val color = if (raw == 0) 0 else raw or 0xFF000000.toInt()
            val choice = BubbleChoice(id, color)
            synchronized(lock) {
                val cur = cache ?: load(app).also { cache = it }
                if (ts <= theirsTs) return
                theirsTs = ts
                try {
                    prefs(app).edit().putString(THEIRS, encode(choice)).putLong(THEIRS_TS, ts).apply()
                } catch (_: Exception) {
                    // Kept in memory for this run.
                }
                cache = BubbleChoices(cur.mine, choice)
            }
            rev.intValue += 1
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A bad style message must not drop the rest of the mailbox.
        }
    }

    /**
     * Sends my style again if an earlier send never got through, or if my partner has not
     * seen it yet (for example she installed later). Cheap: one pref read when nothing is owed.
     */
    suspend fun ensurePublished(context: Context) {
        val app = context.applicationContext
        val (choice, ts) = synchronized(lock) {
            val cur = cache ?: load(app).also { cache = it }
            val owed = prefs(app).contains(MINE) && prefs(app).getLong(PUBLISHED_TS, 0L) != mineTs
            if (!owed) return
            cur.mine to mineTs
        }
        publish(app, choice, ts)
    }

    private suspend fun publish(app: Context, choice: BubbleChoice, ts: Long) {
        if (!Store.isPaired(app)) return
        val json = JSONObject()
            .put("t", "wall")
            .put("kind", "bubble")
            .put("bs", choice.style)
            .put("bc", choice.color)
            .put("ts", ts)
        if (Msg.pad(json) == null) return
        val sent = try {
            // DATA-FLOW: my bubble style (style id, one colour number, timestamp), padded and sealed, posted to my relay outbox. wake is off, so no FCM ping. The relay stores ciphertext only.
            Outbox.send(app, json, wake = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (!sent) return
        try {
            synchronized(lock) {
                if (ts == mineTs) prefs(app).edit().putLong(PUBLISHED_TS, ts).apply()
            }
        } catch (_: Exception) {
            // A repeat send on the next chat open is harmless.
        }
    }

    private fun load(context: Context): BubbleChoices {
        val p = prefs(context)
        val mine = decode(p.getString(MINE, null)) ?: legacyMine(context)
        val theirs = decode(p.getString(THEIRS, null)) ?: BubbleChoice.CLASSIC
        mineTs = p.getLong(MINE_TS, 0L)
        theirsTs = p.getLong(THEIRS_TS, 0L)
        return BubbleChoices(mine, theirs)
    }

    /** Before styles existed, my bubble colour was stored on its own. Keep what the user had. */
    private fun legacyMine(context: Context): BubbleChoice {
        val old = try {
            Store.chatBubbleMine(context)
        } catch (_: Exception) {
            0
        }
        return if (old != 0) BubbleChoice("custom", old or 0xFF000000.toInt()) else BubbleChoice.CLASSIC
    }

    private fun sanitize(choice: BubbleChoice): BubbleChoice? {
        if (choice.style !in IDS) return null
        return BubbleChoice(choice.style, if (choice.color == 0) 0 else choice.color or 0xFF000000.toInt())
    }

    private fun encode(choice: BubbleChoice) = "${choice.style}:${choice.color}"

    private fun decode(raw: String?): BubbleChoice? {
        if (raw.isNullOrEmpty()) return null
        val at = raw.indexOf(':')
        if (at <= 0) return null
        val id = raw.substring(0, at)
        val color = raw.substring(at + 1).toIntOrNull() ?: return null
        if (id !in IDS) return null
        return BubbleChoice(id, color)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
