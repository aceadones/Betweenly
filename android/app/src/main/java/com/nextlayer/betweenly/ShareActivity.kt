package com.nextlayer.betweenly

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import com.nextlayer.betweenly.ui.ChatController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The target of Android's Share button. Share an Instagram reel, a TikTok or any link or text to
 * Betweenly and it goes straight to your partner: no screen, no name to pick. A see-through window
 * stays up only while the link card is made and sent, then closes and you are back where you were.
 *
 * Reel links lose their tracking query first. Everything else is sent exactly as the chat composer
 * would send it (a link becomes a link card, other text a plain message).
 *
 * DATA-FLOW: the link or text, encrypted, to my partner, like a typed message. Building the card
 * fetches the page (or TikTok's oEmbed address) from this phone, see [LinkPreview].
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        val raw = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (intent?.action != Intent.ACTION_SEND || raw.isEmpty()) {
            finish()
            return
        }
        if (!Store.isPaired(app)) {
            Toast.makeText(app, R.string.share_not_paired, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val url = LinkPreview.firstHttpsUrl(raw)
        // A reel share often comes with a caption in front of the link. Send just the clean link.
        val text = if (url != null && Reels.kindOf(url) != null) Reels.clean(url) else raw.take(10_000)
        Toast.makeText(app, R.string.share_sending, Toast.LENGTH_SHORT).show()
        // Tell Android this share target was used, so it moves up in the Share sheet over time.
        try {
            androidx.core.content.pm.ShortcutManagerCompat.reportShortcutUsed(app, ConversationShortcut.ID)
        } catch (_: Exception) {
        }
        AppScope.scope.launch {
            val ok = try {
                ChatController.sendTextNow(app, text)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            withContext(Dispatchers.Main) {
                val name = Store.partnerName(app).ifBlank { app.getString(R.string.partner_fallback) }
                Toast.makeText(
                    app,
                    if (ok) app.getString(R.string.share_sent, name) else app.getString(R.string.share_failed),
                    Toast.LENGTH_SHORT,
                ).show()
                if (!isFinishing) finish()
            }
        }
    }
}
