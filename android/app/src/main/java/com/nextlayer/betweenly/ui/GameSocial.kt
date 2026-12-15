package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.GameReactions
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.launch

/**
 * Comments and reactions inside a game. [GameSocialFab] is the small round comment button (with a dot when a
 * line from your partner has not been read) that opens a lightbox: the game chat and four reactions. A reaction
 * is a tiny game-chat line; the picture floats up on both phones, only while that game is open.
 *
 * DATA-FLOW: the same encrypted game-chat line as the chat ([GameChat]). Pictures are bundled in the app,
 * nothing is downloaded.
 */
internal val ReactionKinds = listOf("heart", "laugh", "cool", "steam")

private fun reactionEmoji(kind: String): String = when (kind) {
    "heart" -> "❤️"
    "laugh" -> "😂"
    "cool" -> "😎"
    else -> "😤"
}

/** One reaction picture: the bundled image `react_<kind>` when it is in the app, else its emoji. */
@Composable
internal fun ReactionFace(kind: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val res = rememberDrawableId("react_$kind")
    if (res != 0) {
        Image(painterResource(res), contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(reactionEmoji(kind), fontSize = (size.value * 0.78f).sp)
        }
    }
}

/**
 * The comment button for a game. [key] is the game chat key ("xo", "dab", "c4", "hang", "duel", "dg").
 * With [floatIcons] the reaction pictures also float up from this button; GameShell passes false and floats
 * them over the whole screen instead.
 */
@Composable
fun GameSocialFab(key: String, modifier: Modifier = Modifier, floatIcons: Boolean = true) {
    val context = LocalContext.current
    val lines by GameChat.lines(context, key).collectAsState()
    var open by remember { mutableStateOf(false) }
    val since = remember { System.currentTimeMillis() }
    var seen by remember { mutableLongStateOf(since) }
    LaunchedEffect(open, lines.size) { if (open) seen = System.currentTimeMillis() }
    val unread = !open && lines.any { it.kind == 1 && it.ts > seen }
    val cd = stringResource(R.string.game_comments)
    Box(modifier.size(46.dp)) {
        GameIconButton(Lu.MessageCircle, cd, { open = true }, size = 46.dp)
        if (unread) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(14.dp)
                    .background(Color.White, CircleShape)
                    .padding(2.dp)
                    .background(Color(0xFFFFC857), CircleShape),
            )
        }
        if (floatIcons) ReactionFloaters(key, Modifier.matchParentSize(), riseDp = 240, centred = false)
    }
    androidx.compose.runtime.DisposableEffect(open) {
        SocialState.open = open
        onDispose { SocialState.open = false }
    }
    if (open) GameSocialDialog(key, onClose = { open = false })
}

@Composable
private fun GameSocialDialog(key: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var lastSent by remember { mutableLongStateOf(0L) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize()) {
        ReactionFloaters(key, Modifier.fillMaxSize(), riseDp = 420, centred = true, inDialog = true)
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(horizontal = 14.dp),
        ) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF2A0A18), RoundedCornerShape(26.dp)).gamePanel(RoundedCornerShape(26.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.game_comments),
                        modifier = Modifier.weight(1f),
                        color = GameInk,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    GameIconButton(Lu.X, stringResource(R.string.game_close), onClose, size = 40.dp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    for (kind in ReactionKinds) {
                        val interaction = remember { MutableInteractionSource() }
                        Box(
                            Modifier
                                .size(62.dp)
                                .gamePanel(RoundedCornerShape(18.dp))
                                .semantics { contentDescription = reactionEmoji(kind) }
                                .clickable(interactionSource = interaction, indication = null) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastSent < 600L) return@clickable
                                    lastSent = now
                                    GameReactions.emit(key, kind, mine = true)
                                    AppScope.scope.launch { GameChat.sendReaction(context, key, kind) }
                                }
                                .pressScale(interaction),
                            contentAlignment = Alignment.Center,
                        ) { ReactionFace(kind, 44.dp) }
                    }
                }
                GameChatBox(key, Modifier, listHeight = 230.dp, plain = true)
            }
        }
        }
    }
}

/** The floating pictures of a whole game screen. Draws nothing until a reaction comes, and nothing at all with Reduce animations on. */
@Composable
internal fun GameReactionLayer(key: String, modifier: Modifier = Modifier) {
    ReactionFloaters(key, modifier, riseDp = 420, centred = true, inDialog = false)
}

/** True while a comment lightbox is open, so the game screen behind it does not also float the pictures. */
private object SocialState {
    var open by androidx.compose.runtime.mutableStateOf(false)
}

private class Floater(val id: Int, val kind: String, val dx: Int)

@Composable
private fun ReactionFloaters(key: String, modifier: Modifier, riseDp: Int, centred: Boolean, inDialog: Boolean = false) {
    val floaters = remember { mutableStateListOf<Floater>() }
    LaunchedEffect(key) {
        var n = 0
        GameReactions.events.collect { e ->
            if (e.key != key || !Motion.enabled) return@collect
            if (SocialState.open != inDialog) return@collect
            if (floaters.size >= 6) floaters.removeAt(0)
            floaters.add(Floater(n++, e.kind, ((n * 37) % 90) - 45))
        }
    }
    Box(modifier, contentAlignment = if (centred) Alignment.BottomCenter else Alignment.Center) {
        for (f in floaters) {
            androidx.compose.runtime.key(f.id) {
                val t = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    t.animateTo(1f, tween(1700, easing = FastOutSlowInEasing))
                    floaters.remove(f)
                }
                val v = t.value
                // Pops in with a small overshoot, rises, and fades over the last third.
                val pop = if (v < 0.18f) v / 0.18f * 1.25f else if (v < 0.3f) 1.25f - (v - 0.18f) / 0.12f * 0.25f else 1f
                Box(
                    Modifier
                        .offset(x = f.dx.dp, y = (if (centred) -90 else -20).dp - (riseDp * v).dp)
                        .graphicsLayer { scaleX = pop; scaleY = pop; rotationZ = f.dx * 0.25f * (1f - v) }
                        .alpha(if (v > 0.7f) (1f - v) / 0.3f else 1f),
                ) { ReactionFace(f.kind, if (centred) 84.dp else 56.dp) }
            }
        }
    }
}
