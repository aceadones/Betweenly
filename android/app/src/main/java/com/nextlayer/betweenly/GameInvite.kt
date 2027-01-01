package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The one game invite that is open between us: who asked, for which game, and whether the other one is ready. It
 * floats over the app until both are in the game, one of us closes it, or ten minutes have passed.
 *
 * The invite itself is the chat message it always was. DATA-FLOW: `{"t":"inv","g":game,"a":1}` when I tap Ready (with
 * a wake ping, so a closed app can say so) and `"a":0` when I take my invite back, encrypted, to the partner via the
 * relay. The open invite is kept sealed on this phone so that it survives a restart of the app.
 */
object GameInvite {
    class Open(val key: String, val mine: Boolean, val ts: Long, val ready: Boolean)

    const val LASTS = 10 * 60_000L
    private const val FILE = "game_invite"
    private val flow = MutableStateFlow<Open?>(null)
    val now: StateFlow<Open?> get() = flow

    /** Set while an accepted invite opens its game, so the game starts together at once. */
    @Volatile private var entering = false

    private fun set(context: Context, o: Open?) {
        flow.value = o
        val app = context.applicationContext
        AppScope.scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            synchronized(this@GameInvite) {
                val v = flow.value
                if (v == null) Secure.remove(app, FILE)
                else Secure.put(app, FILE, JSONObject().put("g", v.key).put("m", v.mine).put("ts", v.ts).put("r", v.ready).toString().toByteArray())
            }
        }
    }

    /** After a restart. Reads the disk, so call it in the background. */
    fun load(context: Context) {
        if (flow.value != null) return
        val o = try {
            JSONObject(String(Secure.get(context, FILE) ?: return))
        } catch (_: Exception) {
            return
        }
        val open = Open(o.optString("g"), o.optBoolean("m"), o.optLong("ts"), o.optBoolean("r"))
        if (fresh(open)) flow.compareAndSet(null, open)
    }

    fun fresh(o: Open): Boolean = System.currentTimeMillis() - o.ts in -60_000L..LASTS

    fun sent(context: Context, key: String) = set(context, Open(key, true, System.currentTimeMillis(), false))

    /** An invite arrived as a chat message. Old ones, such as from a night offline, stay in the chat only. */
    fun received(context: Context, key: String, ts: Long) {
        val o = Open(key, false, ts, false)
        if (fresh(o)) set(context, o)
    }

    /** I tapped Ready. */
    fun accept(context: Context) {
        val o = flow.value ?: return
        if (o.mine || o.ready) return
        set(context, Open(o.key, false, o.ts, true))
        say(context, o.key, 1, wake = true)
    }

    /** The cross: my own invite is taken back on both phones, a partner's only disappears here. */
    fun close(context: Context) {
        val o = flow.value ?: return
        set(context, null)
        if (o.mine && !o.ready) say(context, o.key, 0, wake = false)
    }

    /** Both are in, or it is too old. */
    fun done(context: Context) = set(context, null)

    /** I said yes to the other one's invite, so in the Hangout I go to the place they are in. */
    @Volatile private var following = false

    fun enter(mine: Boolean) {
        entering = true
        following = !mine
    }

    fun follow(): Boolean = following.also { following = false }

    fun take(): Boolean = entering.also { entering = false }

    private fun say(context: Context, key: String, a: Int, wake: Boolean) {
        val app = context.applicationContext
        AppScope.scope.launch {
            try {
                // DATA-FLOW: which game and ready or not, encrypted, to my partner.
                Outbox.send(app, JSONObject().put("t", "inv").put("g", key).put("a", a), wake)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                // The invite in the chat still works.
            }
        }
    }

    fun onIncoming(context: Context, json: JSONObject) {
        val o = flow.value ?: return
        if (o.key != json.optString("g") || !fresh(o)) return
        if (json.optInt("a") == 1) {
            if (!o.mine || o.ready) return
            set(context, Open(o.key, true, o.ts, true))
            ChatNotifications.onActivity(context, NotifEvent.GameReady)
        } else if (!o.mine && !o.ready) {
            set(context, null)
        }
    }
}
