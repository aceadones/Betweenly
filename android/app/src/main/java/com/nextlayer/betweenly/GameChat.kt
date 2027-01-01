package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The small chat of a game (X and O, Dots and Boxes, and the others). Each game has its own, kept on this
 * phone so it is still there when you come back, and shown only on that game's screen. A small
 * centred bubble marks where each new game began.
 *
 * Stored sealed with the Keystore key ([Secure]), at most 100 lines per game, and removed when the
 * pair is removed. It is not part of the main chat and not in backups.
 *
 * DATA-FLOW: `{"t":"gc","g":game,"x":text}` (up to 200 characters), encrypted, to the partner via the
 * relay, no wake ping. The "new game" bubbles are made on each phone by itself; nothing is sent for them.
 */
object GameChat {
    /** [kind] 0 = mine, 1 = my partner's, 2 = a centred note such as "New game". */
    class Line(val kind: Int, val text: String, val ts: Long) {
        val mine: Boolean get() = kind == 0
        val note: Boolean get() = kind == 2
    }

    private const val MAX_LINES = 100
    private val flows = HashMap<String, MutableStateFlow<List<Line>>>()

    /** The game whose screen is open, or null. Lets the screen keep up a faster refresh. */
    @Volatile var openKey: String? = null

    private fun load(context: Context, key: String): List<Line> {
        val raw = Secure.get(context, "gc_$key") ?: return emptyList()
        return try {
            val a = JSONArray(String(raw))
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                Line(o.optInt("k"), o.optString("t"), o.optLong("ts"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(context: Context, key: String, lines: List<Line>) {
        val a = JSONArray()
        for (l in lines) a.put(JSONObject().put("k", l.kind).put("t", l.text).put("ts", l.ts))
        Secure.put(context, "gc_$key", a.toString().toByteArray())
    }

    /** The lines of one game ("xo" or "dab"). Collect it. */
    fun lines(context: Context, key: String): StateFlow<List<Line>> {
        val app = context.applicationContext
        val created: MutableStateFlow<List<Line>>
        synchronized(flows) {
            flows[key]?.let { return it }
            created = MutableStateFlow(emptyList())
            flows[key] = created
        }
        // The saved lines are read in the background, so opening a game never waits on the Keystore.
        AppScope.scope.launch(Dispatchers.IO) {
            val saved = load(app, key)
            synchronized(created) {
                if (saved.isNotEmpty()) created.value = (saved + created.value).takeLast(MAX_LINES)
                loadedKeys.add(key)
            }
        }
        return created
    }

    private val loadedKeys = HashSet<String>()

    private fun add(context: Context, key: String, line: Line) {
        val app = context.applicationContext
        val flow = lines(app, key) as MutableStateFlow<List<Line>>
        // Make sure the saved history is in before saving again, or it would be overwritten.
        if (synchronized(flow) { key in loadedKeys }.not()) {
            val saved = load(app, key)
            synchronized(flow) {
                if (key !in loadedKeys) {
                    if (saved.isNotEmpty()) flow.value = (saved + flow.value).takeLast(MAX_LINES)
                    loadedKeys.add(key)
                }
            }
        }
        val next = synchronized(flow) { (flow.value + line).takeLast(MAX_LINES).also { flow.value = it } }
        save(app, key, next)
    }

    /** Shows my line at once, then sends it. */
    suspend fun send(context: Context, key: String, raw: String): Boolean {
        val text = raw.trim().take(200)
        if (text.isEmpty()) return false
        add(context, key, Line(0, text, System.currentTimeMillis()))
        return try {
            // DATA-FLOW: one short line of game chat, encrypted, to my partner.
            Outbox.send(context, JSONObject().put("t", "gc").put("g", key).put("x", text), wake = false)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    fun onIncoming(context: Context, json: JSONObject) {
        val text = json.optString("x").trim().take(200)
        if (text.isEmpty()) return
        val key = json.optString("g").let { if (it in KEYS) it else "xo" }
        val kind = reactionOf(text)
        if (kind != null) {
            // A reaction is not a chat line: it only floats up on the screen if that game is open.
            GameReactions.emit(key, kind, mine = false)
            return
        }
        add(context, key, Line(1, text, System.currentTimeMillis()))
    }

    /** The games that have a chat. Draw and Guess is "dg". */
    val KEYS = setOf("xo", "dab", "c4", "hang", "duel", "dg", "hangout") + ArcadeCore.IDS

    /** Reactions travel as a zero-width mark plus one emoji, so an older build shows just the emoji as a chat line. */
    private const val REACT_MARK = "\u200B"
    private val REACT_EMOJI = mapOf(
        "heart" to "\u2764\uFE0F", "laugh" to "\uD83D\uDE02", "cool" to "\uD83D\uDE0E", "steam" to "\uD83D\uDE24",
        "kiss" to "\uD83D\uDE18", "scared" to "\uD83D\uDE28", "cry" to "\uD83D\uDE2D", "shock" to "\uD83D\uDE31", "tease" to "\uD83D\uDE1C",
        "think" to "\uD83E\uDD14", "sleepy" to "\uD83D\uDE34", "party" to "\uD83E\uDD73", "dizzy" to "\uD83D\uDE35", "cold" to "\uD83E\uDD76",
        "boom" to "\uD83D\uDCA5", "crown" to "\uD83D\uDC51",
    )

    private fun reactionOf(text: String): String? {
        if (!text.startsWith(REACT_MARK)) return null
        val rest = text.removePrefix(REACT_MARK)
        return REACT_EMOJI.entries.firstOrNull { it.value == rest }?.key
    }

    /** Sends a reaction (a key of [REACT_EMOJI]) to my partner. It is not saved in the chat. */
    suspend fun sendReaction(context: Context, key: String, kind: String): Boolean {
        val emoji = REACT_EMOJI[kind] ?: return false
        return try {
            // DATA-FLOW: a tiny encrypted game-chat line (a mark and one emoji) to my partner. No wake ping.
            Outbox.send(context, JSONObject().put("t", "gc").put("g", key).put("x", REACT_MARK + emoji), wake = false)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Call with the saved game's id whenever it is known. The first time a new id is seen, a centred
     * "new game" bubble is added. [startedByMe] says who started it; [partnerName] is used otherwise.
     */
    fun noteGame(context: Context, key: String, gameId: String?, startedByMe: Boolean, partnerName: String) {
        if (gameId == null) return
        val app = context.applicationContext
        // Called from a screen. Reading and saving the game chat is Keystore work, so it runs in the background.
        AppScope.scope.launch(Dispatchers.IO) { noteGameNow(app, key, gameId, startedByMe, partnerName) }
    }

    @Synchronized
    private fun noteGameNow(app: Context, key: String, gameId: String, startedByMe: Boolean, partnerName: String) {
        val prefs = app.getSharedPreferences("game_chat", Context.MODE_PRIVATE)
        if (prefs.getString("last_$key", "") == gameId) return
        val first = prefs.getString("last_$key", null) == null && lines(app, key).value.isEmpty()
        prefs.edit().putString("last_$key", gameId).apply()
        if (first) return
        val text = if (startedByMe) app.getString(R.string.game_new_you) else app.getString(R.string.game_new_them, partnerName)
        add(app, key, Line(2, text, System.currentTimeMillis()))
    }

    /** Removes every game chat, when the pair is removed. */
    fun wipe(context: Context) {
        val app = context.applicationContext
        synchronized(flows) {
            for ((key, flow) in flows) flow.value = emptyList()
        }
        for (key in KEYS) Secure.remove(app, "gc_$key")
        app.getSharedPreferences("game_chat", Context.MODE_PRIVATE).edit().clear().apply()
    }
}

/**
 * Reactions between the two of you inside a game. A screen that is open collects [events] and floats the picture up;
 * nothing is stored and nothing is collected while no game is open.
 * DATA-FLOW: none here. The sending is [GameChat.sendReaction].
 */
object GameReactions {
    class Event(val key: String, val kind: String, val mine: Boolean)

    private val flow = kotlinx.coroutines.flow.MutableSharedFlow<Event>(
        extraBufferCapacity = 8,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val events: kotlinx.coroutines.flow.SharedFlow<Event> get() = flow

    fun emit(key: String, kind: String, mine: Boolean) {
        flow.tryEmit(Event(key, kind, mine))
    }
}
