package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One comment on a drawing. [mine] is true when this phone wrote it. */
class DrawNote(val id: String, val ts: Long, val mine: Boolean, val text: String)

/**
 * Comments on drawings. Each drawing has a key:
 * - `p<page>`: the shared page both of you draw on. Comments here go to your partner and arrive
 *   from them. They are removed on both phones when a new page starts or when a layer is cleared.
 * - `s<ts>`: a drawing saved on this phone. These are private notes on this phone only. They are
 *   removed when that saved drawing is deleted.
 * - `sep`: the private page in separate mode. Private notes, removed when that page is cleared.
 *
 * Kept in app-private preferences ("draw_notes"), at most 200 per drawing and 300 characters each.
 *
 * DATA-FLOW: a comment on the shared page is one small encrypted `dcom` message to the partner
 * (plus a wake ping), like a chat message. Private notes never leave the phone.
 */
object DrawNotes {
    private const val PREFS = "draw_notes"
    private const val MAX_PER = 200
    const val MAX_TEXT = 300
    private val lock = Any()
    private val revMut = MutableStateFlow(0)

    /** Ticks on every change so screens can read again. */
    val changes: StateFlow<Int> = revMut

    fun sharedKey(context: Context): String = "p" + DrawStore.page(context)

    fun isShared(key: String): Boolean = key.startsWith("p")

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun list(context: Context, key: String): List<DrawNote> = synchronized(lock) {
        val raw = prefs(context).getString(key, null) ?: return emptyList()
        try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                DrawNote(o.optString("id"), o.optLong("ts"), o.optBoolean("m"), o.optString("t"))
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun count(context: Context, key: String): Int = list(context, key).size

    private fun put(context: Context, key: String, note: DrawNote): Boolean = synchronized(lock) {
        val current = list(context, key).toMutableList()
        if (current.any { it.id == note.id }) return false
        current.add(note)
        while (current.size > MAX_PER) current.removeAt(0)
        val a = JSONArray()
        for (n in current) a.put(JSONObject().put("id", n.id).put("ts", n.ts).put("m", n.mine).put("t", n.text))
        prefs(context).edit().putString(key, a.toString()).commit()
        revMut.value = revMut.value + 1
        true
    }

    /** Writes a comment. A shared-page comment is also sent to the partner. Returns false if empty or too fast to send. */
    suspend fun add(context: Context, key: String, raw: String): Boolean {
        val app = context.applicationContext
        val text = raw.trim().take(MAX_TEXT)
        if (text.isEmpty()) return false
        val note = DrawNote(ChatStore.newId(), System.currentTimeMillis(), true, text)
        put(app, key, note)
        if (isShared(key) && Store.isPaired(app)) {
            // DATA-FLOW: the page number and the comment text, encrypted, to my partner, plus an empty wake ping.
            Outbox.send(
                app,
                JSONObject().put("t", "dcom").put("k", key).put("id", note.id).put("ts", note.ts).put("text", text),
                wake = true,
            )
        }
        return true
    }

    /** Removes one comment of mine (not sent: the partner keeps their copy until the page ends). */
    fun delete(context: Context, key: String, id: String) {
        synchronized(lock) {
            val keep = list(context, key).filter { it.id != id }
            val a = JSONArray()
            for (n in keep) a.put(JSONObject().put("id", n.id).put("ts", n.ts).put("m", n.mine).put("t", n.text))
            prefs(context).edit().putString(key, a.toString()).commit()
            revMut.value = revMut.value + 1
        }
    }

    /** Removes every comment on [key]. */
    fun clear(context: Context, key: String) {
        synchronized(lock) {
            prefs(context).edit().remove(key).commit()
            revMut.value = revMut.value + 1
        }
    }

    /** Clears the shared page's comments here and on my partner's phone (my layer was cleared). */
    suspend fun clearSharedEverywhere(context: Context) {
        val app = context.applicationContext
        val key = sharedKey(app)
        clear(app, key)
        if (Store.isPaired(app)) {
            // DATA-FLOW: the page number, encrypted, to my partner. No comment text.
            Outbox.send(app, JSONObject().put("t", "dcom").put("op", "clear").put("k", key), wake = false)
        }
    }

    /** A new page started: the old page's comments are gone. Local only; each phone does this itself. */
    fun clearShared(context: Context) {
        synchronized(lock) {
            val p = prefs(context)
            val editor = p.edit()
            for (key in p.all.keys) if (isShared(key)) editor.remove(key)
            editor.commit()
            revMut.value = revMut.value + 1
        }
    }

    /** Everything, when the pair is removed. */
    fun wipe(context: Context) {
        synchronized(lock) {
            prefs(context).edit().clear().commit()
            revMut.value = revMut.value + 1
        }
    }

    /** A `dcom` message from my partner. */
    fun onIncoming(context: Context, json: JSONObject) {
        val app = context.applicationContext
        val key = json.optString("k")
        if (!Regex("p\\d{1,6}").matches(key)) return
        if (json.optString("op") == "clear") {
            clear(app, key)
            return
        }
        val id = ChatStore.normalizeId(json.optString("id")) ?: return
        val text = json.optString("text").trim().take(MAX_TEXT)
        if (text.isEmpty()) return
        // A comment for a page that is not the current one is stale: ignore it.
        if (key != sharedKey(app)) return
        if (put(app, key, DrawNote(id, json.optLong("ts", System.currentTimeMillis()), false, text))) {
            ChatNotifications.onActivity(app, NotifEvent.DrawComment, text)
        }
    }
}
