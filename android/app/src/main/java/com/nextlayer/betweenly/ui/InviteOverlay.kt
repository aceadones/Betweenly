package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.ArcadeCore
import com.nextlayer.betweenly.ArcadeLink
import com.nextlayer.betweenly.GameInvite
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val Tick = Color(0xFF3DBE78)

/**
 * The open game invite, floating over the app next to the pet: who is ready, a Ready button for the one who was asked,
 * and two green ticks before the game opens by itself on both phones. It can be dragged out of the way.
 * BATTERY: nothing moves while it waits. DATA-FLOW: see [GameInvite].
 */
@Composable
fun InviteOverlay() {
    val context = LocalContext.current
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { GameInvite.load(context) } }
    val open by GameInvite.now.collectAsState()
    val link by ArcadeLink.state.collectAsState()
    val o = open ?: return
    val game = ChatInvites.game(o.key) ?: return
    // Already in there, for example waiting in the Hangout for the one who was invited.
    val there = link != ArcadeLink.State.Off && ArcadeLink.kind == (if (o.key == "hangout") ArcadeCore.HANGOUT else ArcadeCore.IDS.indexOf(o.key))
    LaunchedEffect(o.ts, o.key, o.ready, there) {
        if (there) {
            if (o.ready || link == ArcadeLink.State.Playing) GameInvite.done(context)
            return@LaunchedEffect
        }
        if (o.ready) {
            // Long enough to see both ticks.
            delay(1_500L)
            GameInvite.enter(o.mine)
            ChatInvites.open(context, o.key)
            GameInvite.done(context)
        } else {
            delay((o.ts + GameInvite.LASTS - System.currentTimeMillis()).coerceAtLeast(0L))
            GameInvite.done(context)
        }
    }
    // In the middle of a game together, a question for another one waits.
    if (there || link == ArcadeLink.State.Playing && !o.ready) return

    val her = remember { Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) } }
    val rev by PetStore.changes.collectAsState()
    val look = remember(rev) { PetStore.look(context) }
    val side = with(LocalDensity.current) { 52.dp.roundToPx() }
    var pet by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(look.skin, look.outfit) { pet = withContext(Dispatchers.Default) { PetPics.pets(look.forCore(PetStage.ADULT, false), side, side).asImageBitmap() } }
    var at by remember { mutableStateOf(Offset.Zero) }
    var page by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var own by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val pop = remember(o.ts) { Animatable(if (Motion.enabled) 0.7f else 1f) }
    LaunchedEffect(o.ts) { pop.animateTo(1f, Motion.spring(0.5f, 420f)) }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).onSizeChanged { page = it }) {
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp, start = 12.dp, end = 12.dp)
                .offset { IntOffset(at.x.toInt(), at.y.toInt()) }
                .onSizeChanged { own = it }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val x = ((page.width - own.width) / 2f).coerceAtLeast(0f)
                        at = Offset((at.x + drag.x).coerceIn(-x, x), (at.y + drag.y).coerceIn(-60.dp.toPx(), (page.height - own.height - 90.dp.toPx()).coerceAtLeast(0f)))
                    }
                }
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                .widthIn(max = 400.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xF23A1024))
                .gamePanel(RoundedCornerShape(26.dp))
                .padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(52.dp)) { pet?.let { Image(it, null, Modifier.fillMaxSize()) } }
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("${game.emoji} ${stringResource(game.nameRes)}", color = GameInk, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(if (o.ready) R.string.together_both else if (o.mine) R.string.together_invited else if (o.key == "hangout") R.string.together_hangout else R.string.together_wants, her),
                    color = if (o.ready) Color(0xFF8DF0B8) else GameInkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // Whoever asked is ready by asking.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Who(stringResource(R.string.you), o.mine || o.ready)
                    Who(her, !o.mine || o.ready)
                }
            }
            if (!o.mine && !o.ready) GameButton(stringResource(R.string.together_ready), { GameInvite.accept(context) }, Modifier.width(92.dp), height = 48.dp, fontSize = 16.sp)
            if (!o.ready) GameIconButton(Lu.X, stringResource(R.string.together_take_back), { GameInvite.close(context) }, candy = CandyWine)
        }
    }
}

/** A name with a green tick, or an empty ring until they are ready. */
@Composable
private fun Who(name: String, ready: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(20.dp).background(Color(0x33FFFFFF), CircleShape), contentAlignment = Alignment.Center) {
            androidx.compose.animation.AnimatedVisibility(ready, enter = scaleIn(Motion.spring(0.45f, 500f)), exit = fadeOut()) {
                Box(Modifier.size(20.dp).background(Tick, CircleShape), contentAlignment = Alignment.Center) { LuIcon(Lu.Check, null, tint = Color.White, size = 13.dp) }
            }
        }
        Text(name, color = GameInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 84.dp))
    }
}
