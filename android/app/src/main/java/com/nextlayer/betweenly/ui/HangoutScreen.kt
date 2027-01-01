package com.nextlayer.betweenly.ui

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.ArcadeCore
import com.nextlayer.betweenly.ArcadeLink
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.hypot


/** What the Hangout tells the screen. The name tag's place changes every frame, so only its layer reads it. */
private class Around {
    var here by mutableStateOf(false)
    var near by mutableStateOf(false)
    var action by mutableIntStateOf(0)
    var sky by mutableIntStateOf(0)
    val tagX = mutableFloatStateOf(9f)
    val tagY = mutableFloatStateOf(9f)
}

/**
 * Hangout: a small house by the sea where both pets can walk, sit, swing, swim and hug. It opens at once, alone or
 * together; there is nothing to win. The place, the moves and the picture are made in the Rust core.
 *
 * DATA-FLOW: while this screen is in front, [ArcadeLink] carries where my pet stands and what it does (about 20 bytes,
 * 15 times a second, sealed for my partner only) and nothing else. Nothing is saved, and nothing runs afterwards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HangoutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val link by ArcadeLink.state.collectAsState()
    val her = remember { Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) } }
    val around = remember { Around() }
    val surface = remember { arrayOfNulls<ArcadeSurface>(1) }
    val social = rememberGameSocial("hangout")
    var ready by remember { mutableStateOf(false) }
    var drawn by remember { mutableStateOf(false) }
    var invited by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var skyName by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf(false) }
    var swingHint by remember { mutableStateOf(false) }
    var dock by remember { mutableIntStateOf(0) }
    val keys = WindowInsets.imeAnimationTarget.getBottom(density)
    val room = with(density) { (if (social.open) dock + maxOf(keys, WindowInsets.navigationBars.getBottom(density)) else 0).toDp() }

    LaunchedEffect(Unit) {
        ArcadeLink.open(context, ArcadeCore.HANGOUT, scope)
        // Building the place takes a moment, so it never happens on the screen's own thread.
        hint = withContext(Dispatchers.Default) {
            ArcadeCore.hangout(PetStore.look(context).forCore(PetStage.ADULT, false))
            val p = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
            !p.getBoolean("hangout_seen", false).also { p.edit().putBoolean("hangout_seen", true).apply() }
        }
        ready = true
        if (hint) {
            delay(7_000L)
            hint = false
        }
    }
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> { surface[0]?.onResume(); ArcadeLink.resume(scope) }
                Lifecycle.Event.ON_PAUSE -> { surface[0]?.onPause(); ArcadeLink.pause() }
                else -> Unit
            }
        }
        lifecycle.addObserver(watch)
        view.keepScreenOn = true
        onDispose {
            lifecycle.removeObserver(watch)
            view.keepScreenOn = false
            ArcadeLink.close()
        }
    }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val h = FloatArray(12)
        while (true) {
            withFrameNanos { }
            if (!ArcadeCore.hud(h)) continue
            around.tagX.floatValue = h[2]
            around.tagY.floatValue = h[3]
            around.action = h[4].toInt()
            around.here = h[5].toInt() and 1 != 0
            around.near = h[5].toInt() and 2 != 0
            around.sky = h[6].toInt()
            val fx = h[8].toInt()
            when {
                fx and 8 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                fx and 5 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }
    LaunchedEffect(around.here) { if (!around.here) menu = false }
    LaunchedEffect(menu) {
        if (menu) {
            delay(5_000L)
            menu = false
        }
    }
    // Sitting down on a swing (the button said Swing, now it says Get up) explains the stick for a moment.
    val last = remember { IntArray(1) }
    LaunchedEffect(around.action) {
        val swing = last[0] == 2 && around.action == 3
        last[0] = around.action
        swingHint = swing
        if (swing) {
            delay(5_000L)
            swingHint = false
        }
    }
    LaunchedEffect(skyName) {
        if (skyName > 0) {
            delay(1_600L)
            skyName = 0
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF2A3A66))) {
        if (ready) AndroidView(factory = { c -> ArcadeSurface(c, 3) { view.post { drawn = true } }.also { surface[0] = it } }, modifier = Modifier.fillMaxSize().padding(bottom = room))
        // A picture of the place until the real one is ready.
        AnimatedVisibility(!drawn, Modifier.fillMaxSize(), enter = EnterTransition.None, exit = fadeOut(Motion.tween(500))) {
            Image(painterResource(R.drawable.hangout_wait), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (social.open) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { social.open = false })
        } else if (ready) {
            HangoutPads(around, onTap = { x, y ->
                val hit = ArcadeCore.ask(2, x, y) == 1
                if (hit) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                menu = hit
            })
        }
        // My partner's name over their pet, or the hug menu in its place.
        if (around.here && !social.open) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer {
                    val (x, y) = around.tagX.floatValue to around.tagY.floatValue
                    alpha = if (x in -1.1f..1.1f && y in -1.1f..1.1f) 1f else 0f
                    val edge = ((view.width - size.width) / 2f - 10.dp.toPx()).coerceAtLeast(0f)
                    translationX = (x * view.width / 2f).coerceIn(-edge, edge)
                    translationY = -y * view.height / 2f - size.height / 2f
                }) {
                    if (menu) {
                        Row(Modifier.gamePanel(RoundedCornerShape(26.dp)).background(Color(0x99280A18)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GameButton(stringResource(R.string.hangout_hug), { ArcadeCore.ask(3, 0f, 0f); menu = false }, Modifier.width(96.dp), candy = CandyCrimson, height = 50.dp, fontSize = 17.sp)
                            GameButton(stringResource(R.string.hangout_wave), { ArcadeCore.ask(5, 0f, 0f); menu = false }, Modifier.width(96.dp), candy = CandyWine, height = 50.dp, fontSize = 17.sp)
                        }
                    } else {
                        Text(her, Modifier.background(Color(0x66140810), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameIconButton(Lu.ArrowLeft, stringResource(R.string.back), onBack)
                Row(
                    Modifier.weight(1f).gamePanel(RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 6.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(9.dp).background(if (around.here) Color(0xFF7BE0A0) else Color(0xFFFFC857), CircleShape))
                    Text(
                        when {
                            skyName > 0 -> stringResource(listOf(R.string.hangout_sky_0, R.string.hangout_sky_1, R.string.hangout_sky_2, R.string.hangout_sky_3)[(skyName - 1) and 3])
                            around.here -> stringResource(R.string.hangout_here, her)
                            link == ArcadeLink.State.Connecting -> stringResource(R.string.hangout_offline)
                            link == ArcadeLink.State.Unavailable -> stringResource(R.string.hangout_solo)
                            else -> stringResource(R.string.hangout_alone, her)
                        },
                        Modifier.weight(1f), color = GameInk, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (!around.here && link != ArcadeLink.State.Unavailable) {
                        GameButton(
                            stringResource(if (invited) R.string.hangout_invited else R.string.hangout_invite),
                            { ChatInvites.game("hangout")?.let { if (ChatInvites.sendGame(context, it)) invited = true } },
                            Modifier.width(92.dp), candy = CandyRose, enabled = !invited, height = 40.dp, fontSize = 14.sp,
                        )
                    }
                }
                GameIconButton(listOf(Lu.Sun, Lu.Sun, Lu.Sun, Lu.Moon)[around.sky and 3], stringResource(R.string.hangout_sky), { skyName = ArcadeCore.ask(4, 0f, 0f) + 1 })
            }
            if (!social.open) GameSocialBar("hangout", social, Modifier.padding(top = 2.dp))
            GameCommentToast("hangout", social, Modifier.padding(top = 6.dp))
        }
        AnimatedVisibility(
            (hint || swingHint) && !social.open,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 236.dp, start = 24.dp, end = 24.dp),
            enter = fadeIn(Motion.tween(200)), exit = fadeOut(Motion.tween(300)),
        ) {
            Text(
                if (swingHint) stringResource(R.string.hangout_hint_swing) else stringResource(R.string.hangout_hint, her),
                Modifier.widthIn(max = 380.dp).background(Color(0x99140810), RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                color = Color.White, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
            )
        }
        GameReactionLayer("hangout", Modifier.fillMaxSize())
        if (social.open) {
            GameSocialBar(
                "hangout", social,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).onSizeChanged { dock = it.height },
            )
        }
    }
}

/** Left thumb: a stick that appears where it lands. Right thumb: look around. A short tap asks what was tapped. */
@Composable
private fun HangoutPads(around: Around, onTap: (Float, Float) -> Unit) {
    var base by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    var down by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { ArcadeCore.input(0f, 0f, 0) } }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            val reach = 58.dp.toPx()
            val slop = 10.dp.toPx()
            val turn = 2.6f / 360.dp.toPx()
            var stick: PointerId? = null
            var eye: PointerId? = null
            var button: PointerId? = null
            // Where and when each finger came down, and whether it has moved since.
            val start = HashMap<PointerId, Pair<Offset, Long>>()
            val moved = HashSet<PointerId>()
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    for (c in e.changes) {
                        if (c.pressed && !c.previousPressed && !c.isConsumed) {
                            start[c.id] = c.position to c.uptimeMillis
                            val onButton = (c.position - Offset(size.width - 80.dp.toPx(), size.height - 108.dp.toPx())).getDistance() < 62.dp.toPx()
                            when {
                                onButton && button == null -> { button = c.id; moved += c.id }
                                c.position.x < size.width * 0.45f && c.position.y > size.height * 0.35f && stick == null -> { stick = c.id; base = c.position; knob = Offset.Zero }
                                eye == null -> eye = c.id
                            }
                        } else if (!c.pressed) {
                            val s = start.remove(c.id)
                            if (s != null && !moved.remove(c.id) && c.uptimeMillis - s.second < 260L) {
                                onTap(c.position.x / size.width * 2f - 1f, 1f - c.position.y / size.height * 2f)
                            }
                            if (c.id == stick) { stick = null; base = null; knob = Offset.Zero }
                            if (c.id == eye) eye = null
                            if (c.id == button) button = null
                        } else {
                            start[c.id]?.let { if ((c.position - it.first).getDistance() > slop) moved += c.id }
                            if (c.id == stick) {
                                val d = c.position - (base ?: c.position)
                                val l = hypot(d.x, d.y)
                                if (l > reach) base = c.position - d * (reach / l)
                                knob = if (l > reach) d * (reach / l) else d
                            } else if (c.id == eye) {
                                val d = c.position - c.previousPosition
                                ArcadeCore.ask(1, d.x * turn, d.y * turn * 0.8f)
                            }
                        }
                        c.consume()
                    }
                    down = if (button != null) ArcadeCore.STICK_BUTTON_A else 0
                    ArcadeCore.input(knob.x / reach, -knob.y / reach, down)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val b = base ?: Offset(92.dp.toPx(), size.height - 120.dp.toPx())
            drawCircle(Color(0x26FFFFFF), 58.dp.toPx(), b)
            drawCircle(Color(0x59FFFFFF), 58.dp.toPx(), b, style = Stroke(2.dp.toPx()))
            drawCircle(Color(0xCCFFFFFF), 24.dp.toPx(), b + knob)
        }
        PadButton(
            stringResource(when (around.action) { 1 -> R.string.hangout_sit; 2 -> R.string.hangout_swing; 3 -> R.string.hangout_stand; else -> R.string.hangout_jump }),
            down != 0, if (around.action in 1..2) CandyCrimson else CandyRose,
            Modifier.align(Alignment.BottomEnd).padding(end = 34.dp, bottom = 62.dp).size(92.dp),
        )
    }
}
