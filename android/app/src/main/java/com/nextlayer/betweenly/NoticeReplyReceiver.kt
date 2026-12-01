package com.nextlayer.betweenly

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.nextlayer.betweenly.ui.ChatController
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The Reply button on a message notice. The typed text is sent as a normal chat message through the same
 * path as the chat screen, encrypted end to end, and the notice is updated to show it.
 *
 * DATA-FLOW: the reply leaves the phone exactly as a typed chat message does ([ChatController]).
 * Nothing else is sent. The receiver is not exported; only this app's own notice can reach it.
 */
class NoticeReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString()?.trim().orEmpty()
        val app = context.applicationContext
        if (text.isEmpty() || !Store.isPaired(app)) {
            ChatNotifications.afterReply(app, null)
            return
        }
        val pending = goAsync()
        AppScope.scope.launch {
            var ok = false
            try {
                ok = withTimeoutOrNull(9_000L) { ChatController.sendTextNow(app, text) } == true
            } catch (_: Exception) {
                ok = false
            } finally {
                ChatNotifications.afterReply(app, if (ok) text else null)
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION = "com.nextlayer.betweenly.NOTICE_REPLY"
        const val KEY_TEXT = "reply_text"
    }
}
