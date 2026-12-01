package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Temporary mute for notices, never permanent: at most [MAX_MINUTES] (6 hours) from now.
 *
 * Two timers. The chat one silences message and ping notices only. The all one silences every notice the app
 * posts (messages, pings, drawings, games, listen invites, the streak reminder). Neither touches the
 * call-ring alarm: that is a find-my-phone feature and must always get through.
 * Messages are still received and saved while muted; only the notice is skipped.
 *
 * DATA-FLOW: none. Two timestamps in a private preferences file on this phone.
 */
object NoticeMute {
    const val MAX_MINUTES = 360
    private const val PREFS = "notice_mute"
    private const val CHAT = "chat_until"
    private const val ALL = "all_until"

    private val chatMut = MutableStateFlow(0L)
    private val allMut = MutableStateFlow(0L)

    /** Epoch millis the chat mute ends; 0 or in the past means not muted. */
    val chatUntil: StateFlow<Long> = chatMut.asStateFlow()
    val allUntil: StateFlow<Long> = allMut.asStateFlow()

    @Volatile
    private var loaded = false

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            chatMut.value = p.getLong(CHAT, 0L)
            allMut.value = p.getLong(ALL, 0L)
            loaded = true
        }
    }

    /** Call once from a screen before it reads the flows. */
    fun init(context: Context) = load(context)

    fun chatMuted(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        load(context)
        return chatMut.value > now
    }

    fun allMuted(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        load(context)
        return allMut.value > now
    }

    fun muteChat(context: Context, minutes: Int) {
        load(context)
        val until = endFor(minutes)
        chatMut.value = until
        save(context, CHAT, until)
    }

    fun muteAll(context: Context, minutes: Int) {
        load(context)
        val until = endFor(minutes)
        allMut.value = until
        save(context, ALL, until)
    }

    fun clearChat(context: Context) {
        load(context)
        chatMut.value = 0L
        save(context, CHAT, 0L)
    }

    fun clearAll(context: Context) {
        load(context)
        allMut.value = 0L
        save(context, ALL, 0L)
    }

    private fun endFor(minutes: Int): Long =
        System.currentTimeMillis() + minutes.coerceIn(1, MAX_MINUTES) * 60_000L

    private fun save(context: Context, key: String, value: Long) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(key, value).apply()
    }
}
