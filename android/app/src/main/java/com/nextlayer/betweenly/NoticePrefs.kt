package com.nextlayer.betweenly

import android.content.Context
import org.json.JSONObject

/**
 * Tells my partner's phone which optional notices I want, so it knows whether to wake my phone for a
 * "seen" or a "typing" signal. Without this my phone would have to be woken for every signal, which
 * costs battery for nothing. Both switches are off by default, so nothing extra is sent unless I turn
 * one on.
 *
 * DATA-FLOW: `{"t":"nprefs","sn":bool,"tn":bool}`, encrypted like any message, to my partner. It carries
 * two yes/no values and no message content. It never wakes the other phone.
 */
object NoticePrefs {
    /** Sends my two choices if they changed since the last time (or this pairing is new). */
    suspend fun publishIfChanged(context: Context) {
        val app = context.applicationContext
        if (!Store.isPaired(app)) return
        val key = "" + Store.notifySeen(app) + Store.notifyTyping(app) + Store.inboxId(app)
        val meta = app.getSharedPreferences("meta", Context.MODE_PRIVATE)
        if (meta.getString("nprefs_key", "") == key) return
        // Off and never sent: nothing to tell a partner who assumes "off".
        if (!Store.notifySeen(app) && !Store.notifyTyping(app) && meta.getString("nprefs_key", "").isNullOrEmpty()) {
            meta.edit().putString("nprefs_key", key).apply()
            return
        }
        val ok = Outbox.send(
            app,
            JSONObject().put("t", "nprefs").put("sn", Store.notifySeen(app)).put("tn", Store.notifyTyping(app)),
            wake = false,
        )
        if (ok) meta.edit().putString("nprefs_key", key).apply()
    }

    fun onIncoming(context: Context, json: JSONObject) {
        Store.setPartnerNoticePrefs(context, json.optBoolean("sn", false), json.optBoolean("tn", false))
    }
}
