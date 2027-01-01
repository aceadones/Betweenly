package com.nextlayer.betweenly.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.GameReactions
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sin

/*
 * Comments and reactions inside a game: one line at the bottom with a comment button and a row of heart faces that
 * scrolls sideways. Writing a comment opens the lines above it, and the game shrinks to fit over the keyboard.
 *
 * DATA-FLOW: the same encrypted game-chat line as before ([GameChat]). A reaction is a tiny game-chat line that is
 * not saved. Pictures are bundled in the app, nothing is downloaded.
 */

/** The reactions of one game, the ones that suit it best first. */
internal fun reactionsFor(key: String): List<String> = when (key) {
    "hangout" -> listOf("heart", "kiss", "laugh", "sleepy", "cool", "tease", "party", "shock", "cry", "cold", "scared")
    "kart" -> listOf("laugh", "cool", "scared", "steam", "dizzy", "crown", "heart", "tease", "shock", "cry", "kiss")
    "hop" -> listOf("scared", "laugh", "crown", "cool", "dizzy", "heart", "tease", "cry", "steam", "shock", "kiss")
    "snow" -> listOf("cold", "laugh", "tease", "steam", "scared", "heart", "boom", "crown", "cry", "cool", "kiss")
    "tanks" -> listOf("boom", "laugh", "scared", "steam", "cool", "heart", "crown", "dizzy", "tease", "cry", "kiss")
    "tower" -> listOf("scared", "shock", "laugh", "dizzy", "heart", "party", "cry", "cool", "steam", "tease", "kiss")
    "sumo" -> listOf("laugh", "steam", "boom", "dizzy", "tease", "cold", "crown", "heart", "cry", "scared", "kiss")
    "puck" -> listOf("steam", "crown", "laugh", "shock", "cool", "tease", "boom", "heart", "cry", "party", "kiss")
    "treat" -> listOf("laugh", "heart", "party", "shock", "crown", "tease", "dizzy", "boom", "kiss", "cry", "cool")
    "hang" -> listOf("think", "scared", "laugh", "heart", "cry", "tease", "shock", "party", "sleepy", "cool", "kiss")
    "dg" -> listOf("laugh", "think", "shock", "heart", "dizzy", "party", "tease", "cry", "sleepy", "cool", "kiss")
    "duel" -> listOf("think", "shock", "crown", "laugh", "steam", "heart", "tease", "sleepy", "cry", "cool", "kiss")
    else -> listOf("heart", "laugh", "think", "tease", "crown", "steam", "shock", "cry", "sleepy", "cool", "kiss")
}

/** One reaction picture: the bundled image `react_<kind>`. */
@Composable
internal fun ReactionFace(kind: String, size: Dp, modifier: Modifier = Modifier) {
    val res = rememberDrawableId("react_$kind")
    if (res != 0) Image(painterResource(res), contentDescription = null, modifier = modifier.size(size))
}

private fun seenPrefs(context: Context) = context.getSharedPreferences("game_chat", Context.MODE_PRIVATE)

/** What the comment line of one game remembers while its screen is open. */
@Stable
internal class GameSocialState {
    /** True while the comments are open. */
    var open by mutableStateOf(false)
}

@Composable
internal fun rememberGameSocial(key: String): GameSocialState = remember(key) { GameSocialState() }

/** True while the phone's keyboard is on screen. Changes twice, not on every step of its animation. */
@Composable
internal fun rememberKeyboardUp(): Boolean {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val up by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    return up
}

/**
 * Lays [content] out once at its full height and, while [shrink] is on, scales the whole picture down to the room that
 * is left. Nothing is cut off and nothing is laid out again while the keyboard slides.
 */
@Composable
internal fun ShrinkToFit(shrink: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val full = remember { IntArray(2) }
    Layout(content, modifier) { parts, c ->
        // Forgotten when the width changes, such as when the phone is turned.
        if (!shrink || full[1] != c.maxWidth) {
            full[0] = c.maxHeight
            full[1] = c.maxWidth
        }
        val h = maxOf(full[0], c.maxHeight)
        val placed = parts.map { it.measure(Constraints.fixed(c.maxWidth, h)) }
        val k = if (h > 0) c.maxHeight.toFloat() / h else 1f
        layout(c.maxWidth, c.maxHeight) {
            for (p in placed) {
                p.placeWithLayer(((c.maxWidth - c.maxWidth * k) / 2f).toInt(), 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = k
                    scaleY = k
                }
            }
        }
    }
}

/**
 * The comment line of a game. Closed: a comment button (with a dot for a new comment) and the reactions. Open: the
 * last comments, the reactions and the writing field. [key] is the game chat key.
 */
@Composable
internal fun GameSocialBar(key: String, state: GameSocialState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lines by GameChat.lines(context, key).collectAsState()
    var seen by remember(key) { mutableLongStateOf(Long.MAX_VALUE) }
    LaunchedEffect(key) { seen = withContext(Dispatchers.IO) { seenPrefs(context).getLong("seen_$key", 0L) } }
    val newest = lines.lastOrNull { it.kind == 1 }
    LaunchedEffect(state.open, newest?.ts) {
        val ts = newest?.ts ?: return@LaunchedEffect
        if (state.open && (seen == Long.MAX_VALUE || ts > seen)) {
            seen = ts
            withContext(Dispatchers.IO) { seenPrefs(context).edit().putLong("seen_$key", ts).apply() }
        }
    }
    val unread = !state.open && newest != null && newest.ts > seen
    if (state.open) {
        BackHandler { state.open = false }
        GameComments(key, lines.filter { !it.note }, modifier) { state.open = false }
    } else {
        Row((if (isWide()) modifier else modifier.fillMaxWidth()).padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                GameIconButton(Lu.MessageCircle, stringResource(R.string.game_comment_open), { state.open = true }, size = 48.dp, candy = CandyCrimson)
                if (unread) Box(Modifier.align(Alignment.TopEnd).size(14.dp).background(Color.White, CircleShape).padding(2.dp).background(Color(0xFFFFC857), CircleShape))
            }
            ReactionRow(key, 44.dp, Modifier.weight(1f))
        }
    }
}

/** One line of reactions that scrolls sideways. */
@Composable
internal fun ReactionRow(key: String, face: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val last = remember { LongArray(1) }
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        items(reactionsFor(key), key = { it }) { kind ->
            val interaction = remember { MutableInteractionSource() }
            val cd = stringResource(reactionName(kind))
            Box(
                Modifier.size(maxOf(face + 6.dp, 48.dp))
                    .semantics { contentDescription = cd }
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                        val now = System.currentTimeMillis()
                        if (now - last[0] < 350L) return@clickable
                        last[0] = now
                        GameReactions.emit(key, kind, mine = true)
                        AppScope.scope.launch { GameChat.sendReaction(context, key, kind) }
                    }
                    .pressScale(interaction),
                contentAlignment = Alignment.Center,
            ) { ReactionFace(kind, face) }
        }
    }
}

private fun reactionName(kind: String): Int = when (kind) {
    "heart" -> R.string.react_heart
    "kiss" -> R.string.react_kiss
    "laugh" -> R.string.react_laugh
    "scared" -> R.string.react_scared
    "cry" -> R.string.react_cry
    "steam" -> R.string.react_steam
    "cool" -> R.string.react_cool
    "shock" -> R.string.react_shock
    "tease" -> R.string.react_tease
    "think" -> R.string.react_think
    "sleepy" -> R.string.react_sleepy
    "party" -> R.string.react_party
    "dizzy" -> R.string.react_dizzy
    "cold" -> R.string.react_cold
    "boom" -> R.string.react_boom
    else -> R.string.react_crown
}

@Composable
private fun GameComments(key: String, lines: List<GameChat.Line>, modifier: Modifier, onClose: () -> Unit) {
    val context = LocalContext.current
    val typing = rememberKeyboardUp()
    var draft by rememberSaveable(key) { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val list = rememberLazyListState()
    val type = TextStyle(fontFamily = if (LdFont.letter) FontFamily.Serif else null, fontSize = 16.sp, lineHeight = 21.sp, color = GameInk)
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
    LaunchedEffect(lines.size, typing) { if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex) }
    fun send() {
        val t = draft.trim()
        if (t.isEmpty()) return
        draft = ""
        AppScope.scope.launch { GameChat.send(context, key, t) }
    }
    Column(
        // The colour goes on below the panel, behind the phone's own buttons.
        modifier.fillMaxWidth().drawBehind { drawRect(Color(0xF22A0A18), Offset(0f, size.height), Size(size.width, 120.dp.toPx())) }
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Color(0xF22A0A18)).padding(top = 8.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (lines.isEmpty()) {
            if (!typing) Text(stringResource(R.string.game_comment_empty), Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = type, color = GameInkMuted)
        } else {
            // While typing only the newest lines stay, so the game keeps as much room as it can.
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (typing) 84.dp else 240.dp), state = list, contentPadding = PaddingValues(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(lines.size) { i ->
                    val l = lines[i]
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (l.mine) Arrangement.End else Arrangement.Start) { CommentBubble(l.text, l.mine, type) }
                }
            }
        }
        ReactionRow(key, 40.dp, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GameIconButton(Lu.X, stringResource(R.string.game_close), { keyboard?.hide(); onClose() }, size = 48.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x26FFFFFF)).padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) Text(stringResource(R.string.game_comment_hint), style = type, color = GameInkMuted)
                BasicTextField(
                    draft,
                    { t ->
                        // Enter on a physical keyboard, and on some phone keyboards, arrives as a new line.
                        draft = t.replace("\n", "").take(200)
                        if ('\n' in t) send()
                    },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = type, maxLines = 3, cursorBrush = SolidColor(Color(0xFFFFC857)),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                )
            }
            GameIconButton(Lu.Send, stringResource(R.string.xo_chat_send), { send() }, size = 48.dp, candy = if (draft.isBlank()) CandyWine else CandyCrimson)
        }
    }
}

@Composable
private fun CommentBubble(text: String, mine: Boolean, type: TextStyle, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val shape = if (mine) RoundedCornerShape(18.dp, 18.dp, 5.dp, 18.dp) else RoundedCornerShape(18.dp, 18.dp, 18.dp, 5.dp)
    Text(
        text,
        modifier.widthIn(max = 290.dp).clip(shape).background(if (mine) Color(0xFFC22746) else Color(0xFF5B2A3E)).padding(horizontal = 13.dp, vertical = 7.dp),
        style = type, color = GameInk, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/** A comment that arrives while you play: it shows for a few seconds, and a tap opens the comments. */
@Composable
internal fun GameCommentToast(key: String, state: GameSocialState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lines by GameChat.lines(context, key).collectAsState()
    val since = remember(key) { System.currentTimeMillis() }
    val newest = lines.lastOrNull { it.kind == 1 && it.ts > since }
    var text by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(newest?.ts) {
        text = newest?.text ?: return@LaunchedEffect
        show = true
        delay(5_000L)
        show = false
    }
    AnimatedVisibility(show && !state.open, modifier, enter = fadeIn(Motion.tween(180)), exit = fadeOut(Motion.tween(180))) {
        CommentBubble(
            text, mine = false, maxLines = 3,
            type = TextStyle(fontFamily = if (LdFont.letter) FontFamily.Serif else null, fontSize = 16.sp, lineHeight = 21.sp),
            modifier = Modifier.clickable(role = Role.Button) { state.open = true },
        )
    }
}

private class Floater(val id: Int, val kind: String, val mine: Boolean, val drift: Float)

/**
 * The reactions floating up over the game: mine on the right, my partner's on the left, each with its own small move.
 * Draws nothing until one comes. With Reduce animations on, the picture just shows for a moment.
 */
@Composable
internal fun GameReactionLayer(key: String, modifier: Modifier = Modifier) {
    val floaters = remember { mutableStateListOf<Floater>() }
    LaunchedEffect(key) {
        var n = 0
        GameReactions.events.collect { e ->
            if (e.key != key) return@collect
            if (floaters.size >= 6) floaters.removeAt(0)
            n++
            floaters.add(Floater(n, e.kind, e.mine, ((n * 37) % 70) - 35f))
        }
    }
    Box(modifier) {
        for (f in floaters) androidx.compose.runtime.key(f.id) {
            val t = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                if (Motion.enabled) t.animateTo(1f, tween(2100, easing = LinearEasing)) else delay(1_500L)
                floaters.remove(f)
            }
            Box(
                Modifier.align(if (f.mine) Alignment.BottomEnd else Alignment.BottomStart).padding(horizontal = 46.dp, vertical = 96.dp).graphicsLayer {
                    val v = t.value
                    if (v == 0f) return@graphicsLayer
                    val rise = 1f - (1f - v) * (1f - v)
                    val pop = if (v < 0.10f) v / 0.10f * 1.2f else if (v < 0.18f) 1.2f - (v - 0.10f) / 0.08f * 0.2f else 1f
                    val beat = sin(v * 40f)
                    translationY = -rise * 330.dp.toPx()
                    translationX = f.drift.dp.toPx() * v + when (f.kind) {
                        "scared", "cold", "shock" -> sin(v * 150f) * 3.dp.toPx()
                        "dizzy" -> sin(v * 14f) * 16.dp.toPx()
                        else -> 0f
                    }
                    rotationZ = when (f.kind) {
                        "laugh", "party", "tease" -> beat * 12f
                        "dizzy" -> v * 360f
                        "steam" -> sin(v * 90f) * 5f
                        else -> f.drift * 0.15f
                    }
                    val size = pop * when (f.kind) {
                        "heart", "kiss" -> 1f + abs(beat) * 0.14f
                        "boom" -> 1f + v * 0.5f
                        else -> 1f
                    }
                    scaleX = size
                    scaleY = size
                    alpha = if (v > 0.75f) (1f - v) / 0.25f else 1f
                },
            ) { ReactionFace(f.kind, 92.dp) }
        }
    }
}
