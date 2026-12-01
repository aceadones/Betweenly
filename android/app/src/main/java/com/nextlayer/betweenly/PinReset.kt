package com.nextlayer.betweenly

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.SecureRandom

/**
 * "Forgot PIN": the person asks their partner to switch the app lock off on their phone.
 *
 * 1. The locked phone sends `{"t":"pinreq","rid":...}` (encrypted, like every message) and remembers the request id.
 * 2. The partner's phone shows a prompt. To approve, the partner must type a sentence that includes this person's
 *    name, so it cannot be done by accident. Or they decline.
 * 3. The answer `{"t":"pinres","rid":...,"ok":...}` comes back. The locked phone accepts it only if it has a
 *    request waiting with exactly that id, no older than one hour, and only once. Approval removes the PIN and
 *    switches the lock off; the person can turn it on again with a new PIN in Settings.
 *
 * Only the paired partner can answer, because only they hold the keys for this chat. The partner is asked to
 * check it is really the person (by calling them, say) before approving.
 *
 * DATA-FLOW: a request and an answer, each a few bytes (a random id and a yes or no), encrypted and sent to the
 * partner through the relay, with an empty wake ping. Nothing about the PIN is ever sent: the PIN is not
 * known to the partner and is simply deleted on approval.
 */
object PinReset {
    const val VALID_MS = 60 * 60_000L
    private const val PREFS = "pin_reset"

    sealed class State {
        data object None : State()
        data class Waiting(val since: Long) : State()
        data object Declined : State()
    }

    data class Incoming(val rid: String, val at: Long)

    private val stateMut = MutableStateFlow<State>(State.None)
    private val incomingMut = MutableStateFlow<Incoming?>(null)

    /** This phone's own request, for the lock screen. */
    val state: StateFlow<State> = stateMut.asStateFlow()

    /** A request from the partner, for the approve prompt. */
    val incoming: StateFlow<Incoming?> = incomingMut.asStateFlow()

    @Volatile private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = prefs(context)
            val now = System.currentTimeMillis()
            val rid = p.getString("req_rid", null)
            val at = p.getLong("req_at", 0L)
            if (rid != null && now - at < VALID_MS) stateMut.value = State.Waiting(at) else clearRequest(context)
            val inRid = p.getString("in_rid", null)
            val inAt = p.getLong("in_at", 0L)
            if (inRid != null && now - inAt < VALID_MS) incomingMut.value = Incoming(inRid, inAt) else clearIncoming(context)
            loaded = true
        }
    }

    // ---- the person who forgot ---------------------------------------------------------------

    /** Sends the request. False if there is no partner, one is already waiting, or it could not be sent. */
    suspend fun request(context: Context): Boolean {
        init(context)
        val app = context.applicationContext
        if (!Store.isPaired(app) || !AppLock.isEnabled(app)) return false
        if (stateMut.value is State.Waiting) return false
        val bytes = ByteArray(8).also { SecureRandom().nextBytes(it) }
        val rid = bytes.joinToString("") { "%02x".format(it) }
        val now = System.currentTimeMillis()
        prefs(app).edit().putString("req_rid", rid).putLong("req_at", now).apply()
        stateMut.value = State.Waiting(now)
        // DATA-FLOW: the request id, encrypted, to my partner, plus an empty wake ping.
        val ok = Outbox.send(app, JSONObject().put("t", "pinreq").put("rid", rid).put("ts", now), wake = true)
        if (!ok) {
            clearRequest(app)
            stateMut.value = State.None
        }
        return ok
    }

    fun cancel(context: Context) {
        init(context)
        clearRequest(context)
        stateMut.value = State.None
    }

    /** Back to the normal lock screen after "declined" has been read. */
    fun dismissDeclined() {
        if (stateMut.value is State.Declined) stateMut.value = State.None
    }

    /** The partner's answer arrived. */
    fun onResponse(context: Context, json: JSONObject) {
        init(context)
        val app = context.applicationContext
        val p = prefs(app)
        val rid = p.getString("req_rid", null) ?: return
        val at = p.getLong("req_at", 0L)
        if (json.optString("rid") != rid) return
        if (System.currentTimeMillis() - at >= VALID_MS) {
            clearRequest(app)
            stateMut.value = State.None
            return
        }
        // One answer per request: whatever it says, the request is used up.
        clearRequest(app)
        if (json.optBoolean("ok", false) && AppLock.isEnabled(app)) {
            AppLock.disable(app)
            stateMut.value = State.None
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, app.getString(R.string.lock_reset_done), Toast.LENGTH_LONG).show()
            }
        } else {
            stateMut.value = State.Declined
        }
    }

    private fun clearRequest(context: Context) {
        prefs(context).edit().remove("req_rid").remove("req_at").apply()
    }

    // ---- the partner who is asked ----------------------------------------------------------------

    /** A request arrived from the partner. Shows the prompt and a notice. */
    fun onRequest(context: Context, json: JSONObject) {
        init(context)
        val app = context.applicationContext
        val rid = json.optString("rid")
        if (rid.length != 16 || !rid.all { it in '0'..'9' || it in 'a'..'f' }) return
        if (incomingMut.value?.rid == rid) return
        val now = System.currentTimeMillis()
        prefs(app).edit().putString("in_rid", rid).putLong("in_at", now).apply()
        incomingMut.value = Incoming(rid, now)
        // The notice uses the normal message wording, so a disguise setting hides what this is.
        ChatNotifications.onIncoming(app, null)
    }

    /** Answers the partner. Approve sends yes, otherwise no. */
    suspend fun answer(context: Context, approve: Boolean): Boolean {
        init(context)
        val app = context.applicationContext
        val inc = incomingMut.value ?: return false
        clearIncoming(app)
        incomingMut.value = null
        // DATA-FLOW: the request id and yes or no, encrypted, to my partner, plus an empty wake ping.
        return Outbox.send(app, JSONObject().put("t", "pinres").put("rid", inc.rid).put("ok", approve), wake = true)
    }

    private fun clearIncoming(context: Context) {
        prefs(context).edit().remove("in_rid").remove("in_at").apply()
    }
}
