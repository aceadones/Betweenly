package com.nextlayer.betweenly.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.MainActivity
import com.nextlayer.betweenly.R
import org.json.JSONObject

/**
 * Game and Meet invites sent from the plus menu.
 *
 * Wire format: a normal "chat" message. "text" is readable on any version (older apps show it as
 * plain text). Game invite adds "inv":"<key>"; Meet invite adds "meet":"<https url>" and the url
 * is also appended to "text" so an older app still shows a link. Newer apps draw a card. No link
 * preview is ever fetched for either (the sender never uses the "link" kind here).
 *
 * DATA-FLOW: nothing leaves the phone except the sealed chat message. The Meet link is kept only
 * in this phone's "ui" preferences, never in the APK.
 */
object ChatInvites {
    class Game(val key: String, val nameRes: Int, val emoji: String)

    val games: List<Game> = listOf(
        Game("hangout", R.string.hangout_title, "🌅"),
        Game("kart", R.string.arc_kart, "🏎️"),
        Game("hop", R.string.arc_hop, "☁️"),
        Game("snow", R.string.arc_snow, "⛄"),
        Game("tanks", R.string.arc_tanks, "🎯"),
        Game("tower", R.string.arc_tower, "🧱"),
        Game("sumo", R.string.arc_sumo, "🐻"),
        Game("puck", R.string.arc_puck, "🏒"),
        Game("treat", R.string.arc_treat, "🍩"),
        Game("xo", R.string.invite_game_xo, "❌"),
        Game("dab", R.string.invite_game_dab, "🔲"),
        Game("c4", R.string.invite_game_c4, "🔴"),
        Game("hang", R.string.invite_game_hang, "🔤"),
        Game("duel", R.string.invite_game_duel, "⚔️"),
        Game("draw", R.string.invite_game_draw, "🎨"),
    )

    fun game(key: String): Game? = games.firstOrNull { it.key == key }

    private const val PREFS = "ui"
    private const val MEET = "meet_link"

    /** Reads preferences from disk once: call off the main thread. */
    fun meetLink(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MEET, "").orEmpty()

    /** Async write ([apply]); safe on any thread. */
    fun saveMeetLink(context: Context, link: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(MEET, link).apply()
    }

    fun validLink(raw: String): String? {
        val t = raw.trim()
        if (t.length > 300 || t.any { it.isWhitespace() }) return null
        if (!t.startsWith("https://", ignoreCase = true) || t.length <= 12) return null
        return t
    }

    fun sendGame(context: Context, game: Game): Boolean {
        val name = context.getString(game.nameRes)
        val text = if (game.key == "draw") context.getString(R.string.invite_text_draw) else context.getString(R.string.invite_text, name)
        return ChatController.sendInvite(context, text, "inv", game.key).also { if (it) com.nextlayer.betweenly.GameInvite.sent(context, game.key) }
    }

    fun sendMeet(context: Context, link: String): Boolean =
        ChatController.sendInvite(context, context.getString(R.string.meet_text) + "\n" + link, "meet", link)

    /** Opens the game screen for [key] ("xo", "c4", "draw"...) through the same routing as widgets. */
    fun open(context: Context, key: String) {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is MainActivity) {
                c.openRoute(key)
                return
            }
            c = c.baseContext
        }
    }
}

/** Bottom sheet listing the games. [onMore] opens the old saved-drawings list. */
@Composable
fun ChatGameSheet(onPick: (ChatInvites.Game) -> Unit, onMore: () -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .ldGlass(RoundedCornerShape(topStart = LdRadius.card, topEnd = LdRadius.card), solid = true)
                .padding(16.dp),
        ) {
            Text(stringResource(R.string.invite_title), color = LdColors.onGlass, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.padding(top = 8.dp))
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChatInvites.games.forEach { g ->
                    SheetRow(g.emoji, stringResource(g.nameRes)) { onPick(g) }
                }
                SheetRow("🖼️", stringResource(R.string.invite_more), onMore)
            }
        }
    }
}

@Composable
private fun SheetRow(emoji: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emoji, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(12.dp))
        Text(label, color = LdColors.onGlass, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Asks for the user's own Meet link. [onSave] gets a validated https link. */
@Composable
fun MeetLinkDialog(initial: String, onSave: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var bad by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.meet_dialog_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(300); bad = false },
                    singleLine = true,
                    isError = bad,
                    placeholder = { Text(stringResource(R.string.meet_dialog_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = {
                        Text(stringResource(if (bad) R.string.meet_dialog_invalid else R.string.meet_dialog_help))
                    },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ok = ChatInvites.validLink(text)
                if (ok == null) bad = true else onSave(ok)
            }) { Text(stringResource(R.string.meet_dialog_save)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.meet_dialog_cancel)) } },
    )
}

/** True when this chat message is a game or Meet invite card on this version. */
fun inviteKind(json: JSONObject): String? {
    if (json.optString("t") != "chat") return null
    val inv = json.optString("inv")
    if (inv.isNotEmpty() && ChatInvites.game(inv) != null) return "inv"
    val meet = json.optString("meet")
    if (meet.startsWith("https://")) return "meet"
    return null
}

/** The card inside a chat bubble. [onOpenLink] is the chat's normal safe link opener. */
@Composable
fun InviteBody(message: ChatMessage, onLongPress: () -> Unit, onOpenLink: (String) -> Unit) {
    val context = LocalContext.current
    val json = message.json
    val ink = if (message.outgoing) ChatTheme.onMine() else ChatTheme.onTheirs()
    val isMeet = inviteKind(json) == "meet"
    val game = if (isMeet) null else ChatInvites.game(json.optString("inv"))
    val link = json.optString("meet")
    val emoji = if (isMeet) "📹" else game?.emoji.orEmpty()
    val title = if (isMeet) stringResource(R.string.meet_card_title) else game?.let { stringResource(it.nameRes) }.orEmpty()
    val line = json.optString("text").lineSequence().firstOrNull().orEmpty()
    val action = stringResource(if (isMeet) R.string.meet_join else R.string.invite_play)
    val go = {
        val asked = com.nextlayer.betweenly.GameInvite.now.value
        // The card of the invite that is open now is a Ready button too.
        if (isMeet) onOpenLink(link)
        else if (game != null && asked != null && asked.key == game.key && !asked.mine && !message.outgoing) com.nextlayer.betweenly.GameInvite.accept(context)
        else game?.let { ChatInvites.open(context, it.key) }
        Unit
    }
    Column(
        Modifier
            .width(220.dp)
            .combinedClickable(onClick = go, onLongClick = onLongPress),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = ink, style = MaterialTheme.typography.titleMedium)
                if (line.isNotBlank()) Text(line, color = ink.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.padding(top = 8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ink.copy(alpha = 0.16f))
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(action, color = ink, style = MaterialTheme.typography.titleSmall)
        }
    }
}

/**
 * Settings: the Google Meet link the "Meet" sticker opens. Saved only on this phone. The sticker you
 * send carries this link, so your partner's tap opens your meeting.
 */
@Composable
fun MeetLinkSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var link by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        link = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ChatInvites.meetLink(context) }
    }
    SettingsSection(stringResource(R.string.meet_settings_section), modifier) {
        SettingsRow(
            title = stringResource(R.string.meet_settings_title),
            icon = com.nextlayer.betweenly.ui.icons.Lu.Video,
            subtitle = link?.ifBlank { null } ?: stringResource(R.string.meet_settings_none),
            help = stringResource(R.string.meet_settings_help),
            onClick = { editing = true },
            trailing = { SettingsChevron() },
        )
    }
    if (editing) {
        MeetLinkDialog(
            initial = link.orEmpty(),
            onSave = {
                ChatInvites.saveMeetLink(context, it)
                link = it
                editing = false
            },
            onClose = { editing = false },
        )
    }
}
