package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Our little one in the Hangout. It arrives once both of us said yes to the same name: each phone keeps the name its
 * owner says yes to and the one the partner says yes to. A new name works the same way, and the old one stays until then.
 *
 * DATA-FLOW: `{"t":"kid","n":name,"ts":time}` (up to 16 characters), encrypted, to the partner via the relay, only when
 * somebody suggests a name or agrees. Kept with the pet on this phone, and removed with it.
 */
object Kid {
    data class State(val name: String = "", val mine: String = "", val theirs: String = "") {
        val born: Boolean get() = name.isNotEmpty()
        /** My partner suggested a name I have not answered. */
        val asked: Boolean get() = theirs.isNotEmpty() && theirs != name && theirs != mine
        /** I suggested one and wait for the answer. */
        val waiting: Boolean get() = mine.isNotEmpty() && mine != name && !asked
    }

    private const val NAME = "kid_name"
    private const val MINE = "kid_mine"
    private const val THEIRS = "kid_theirs"
    private const val THEIRS_TS = "kid_theirs_ts"
    private const val UNSENT = "kid_unsent"
    private val flow = MutableStateFlow(State())
    val state: StateFlow<State> get() = flow

    private fun prefs(context: Context) = context.getSharedPreferences("pet_v1", Context.MODE_PRIVATE)

    fun clean(name: String): String = name.filter { it >= ' ' }.trim().take(16)

    /** Reads what is saved, and sends my yes again if it could not leave last time. */
    fun load(context: Context) {
        val app = context.applicationContext
        read(app)
        if (prefs(app).getBoolean(UNSENT, false)) send(app)
    }

    private fun read(app: Context) {
        val p = prefs(app)
        flow.value = State(p.getString(NAME, "") ?: "", p.getString(MINE, "") ?: "", p.getString(THEIRS, "") ?: "")
    }

    /** I suggest a name, or say yes to my partner's. */
    fun suggest(context: Context, name: String) {
        val n = clean(name)
        if (n.isEmpty()) return
        val app = context.applicationContext
        synchronized(this) {
            prefs(app).edit().putString(MINE, n).putBoolean(UNSENT, true).apply()
            settle(app)
        }
        send(app)
    }

    private fun settle(app: Context) {
        val p = prefs(app)
        val mine = p.getString(MINE, "") ?: ""
        if (mine.isNotEmpty() && mine == p.getString(THEIRS, "")) p.edit().putString(NAME, mine).apply()
        read(app)
    }

    private fun send(app: Context) {
        AppScope.scope.launch(Dispatchers.IO) {
            val n = prefs(app).getString(MINE, "") ?: ""
            if (n.isEmpty()) return@launch
            val ok = Outbox.send(app, JSONObject().put("t", "kid").put("n", n).put("ts", System.currentTimeMillis()))
            if (ok && prefs(app).getString(MINE, "") == n) prefs(app).edit().putBoolean(UNSENT, false).apply()
        }
    }

    fun onIncoming(context: Context, json: JSONObject) {
        val app = context.applicationContext
        val n = clean(json.optString("n"))
        val ts = json.optLong("ts", 0L)
        if (n.isEmpty()) return
        synchronized(this) {
            if (ts <= prefs(app).getLong(THEIRS_TS, 0L)) return
            prefs(app).edit().putString(THEIRS, n).putLong(THEIRS_TS, ts).apply()
            settle(app)
        }
    }
}
