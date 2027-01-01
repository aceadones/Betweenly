package com.nextlayer.betweenly.ui

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.ArcadeCore
import com.nextlayer.betweenly.ArcadeLink
import com.nextlayer.betweenly.GameStats
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.hypot

internal fun arcadeTitle(id: String): Int = when (id) {
    "kart" -> R.string.arc_kart
    "hop" -> R.string.arc_hop
    "snow" -> R.string.arc_snow
    "tanks" -> R.string.arc_tanks
    "sumo" -> R.string.arc_sumo
    "puck" -> R.string.arc_puck
    "treat" -> R.string.arc_treat
    else -> R.string.arc_tower
}

internal fun arcadeSub(id: String): Int = when (id) {
    "kart" -> R.string.arc_kart_sub
    "hop" -> R.string.arc_hop_sub
    "snow" -> R.string.arc_snow_sub
    "tanks" -> R.string.arc_tanks_sub
    "sumo" -> R.string.arc_sumo_sub
    "puck" -> R.string.arc_puck_sub
    "treat" -> R.string.arc_treat_sub
    else -> R.string.arc_tower_sub
}

private fun arcadeHow(id: String): Int = when (id) {
    "kart" -> R.string.arc_kart_how
    "hop" -> R.string.arc_hop_how
    "snow" -> R.string.arc_snow_how
    "tanks" -> R.string.arc_tanks_how
    "sumo" -> R.string.arc_sumo_how
    "puck" -> R.string.arc_puck_how
    "treat" -> R.string.arc_treat_how
    else -> R.string.arc_tower_how
}

/** The game's own picture, big, on its deep gradient. Used for every game tile. A still picture, so a page full of them costs nothing. */
@Composable
internal fun GameArt(id: String, modifier: Modifier = Modifier) {
    val look = remember(id) { gameLook(id) }
    val icon = rememberDrawableId("ic_game_$id")
    Box(
        modifier.fillMaxSize().background(Brush.radialGradient(listOf(look.bottom, look.top), radius = 520f)),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != 0) Image(painterResource(icon), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(10.dp))
    }
}

/**
 * One arcade game: the start page, then the live game. The game itself runs and draws in the Rust core.
 * [now] goes straight into a game together, when both asked for it in the Hangout.
 * DATA-FLOW: practice sends nothing. Playing together opens [ArcadeLink] while this screen is in front.
 */
@Composable
fun ArcadeScreen(id: String, now: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kind = ArcadeCore.kindOf(id).coerceAtLeast(0)
    // 0 = start page, 1 = practice, 2 = together
    var mode by remember { mutableIntStateOf(if (now) 2 else 0) }
    val ticket = remember { IntArray(1) }
    var level by remember { mutableIntStateOf(1) }
    var invited by remember { mutableStateOf(false) }
    val her = remember { Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) } }

    DisposableEffect(Unit) {
        if (now) ticket[0] = ArcadeLink.open(context, kind, scope)
        onDispose { ArcadeLink.close(ticket[0]) }
    }
    if (mode == 0) {
        GameShell(id, stringResource(arcadeTitle(id)), onBack) {
            val intro: @Composable () -> Unit = {
                val icon = rememberDrawableId("ic_game_$id")
                if (icon != 0) Image(painterResource(icon), null, Modifier.size(if (isWide()) 130.dp else 210.dp))
                Text(stringResource(arcadeHow(id)), color = GameInk, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
            }
            val menu: @Composable () -> Unit = {
                GameButton(stringResource(R.string.arc_together, her), {
                    ticket[0] = ArcadeLink.open(context, kind, scope)
                    mode = 2
                }, Modifier.fillMaxWidth(), height = 62.dp, fontSize = 20.sp)
                GameButton(
                    stringResource(if (invited) R.string.arc_invited else R.string.arc_invite, her),
                    {
                        val g = ChatInvites.game(id)
                        if (g != null && ChatInvites.sendGame(context, g)) invited = true
                    },
                    Modifier.fillMaxWidth(), candy = CandyRose, enabled = !invited,
                )
                Column(Modifier.fillMaxWidth().gamePanel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.arc_practice), color = GameInk, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(R.string.arc_easy, R.string.arc_normal, R.string.arc_hard).forEachIndexed { i, label ->
                            GameButton(stringResource(label), {
                                level = i
                                ArcadeCore.practice(kind, System.nanoTime().toInt(), listOf(0.15f, 0.5f, 0.95f)[i])
                                mode = 1
                            }, Modifier.weight(1f), candy = CandyWine, height = 50.dp, fontSize = 15.sp)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.sound_title), color = GameInk, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    SoundButton()
                }
                GameLeaderboard(listOf(id))
            }
            if (isWide()) Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(0.8f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { intro() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { menu() }
            } else Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                intro()
                menu()
            }
        }
    } else {
        ArcadePlay(id, together = mode == 2, her = her) {
            if (now) {
                onBack()
            } else {
                if (mode == 2) ArcadeLink.close(ticket[0]) else ArcadeCore.stop()
                mode = 0
            }
        }
    }
}

/** What the screen shows from the game. Only written when a value changes, so nothing redraws for nothing. */
private class Hud {
    var on by mutableStateOf(false)
    var phase by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
    var mine by mutableIntStateOf(0)
    var theirs by mutableIntStateOf(0)
    var a by mutableIntStateOf(0)
    var b by mutableIntStateOf(0)
    var result by mutableIntStateOf(0)
    var ask by mutableStateOf(false)
    var round by mutableIntStateOf(0)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArcadePlay(id: String, together: Boolean, her: String, onLeave: () -> Unit) {
    BackHandler(onBack = onLeave)
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val link by ArcadeLink.state.collectAsState()
    val hud = remember { Hud() }
    val surface = remember { arrayOfNulls<ArcadeSurface>(1) }
    val social = rememberGameSocial(id)
    val sounds = rememberSounds(com.nextlayer.betweenly.Sounds::arcade)
    val wide = isWide()
    WideBars(wide)
    val density = LocalDensity.current
    var dock by remember { mutableIntStateOf(0) }
    // The size the keyboard is going to, so the game's picture is resized once and not on every step of the slide.
    val keys = WindowInsets.imeAnimationTarget.getBottom(density)
    val room = with(density) { (if (social.open) dock + maxOf(keys, WindowInsets.navigationBars.getBottom(density)) else 0).toDp() }

    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> {
                    surface[0]?.onResume()
                    if (together) ArcadeLink.resume(scope)
                }
                Lifecycle.Event.ON_PAUSE -> {
                    surface[0]?.onPause()
                    if (together) ArcadeLink.pause()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(watch)
        view.keepScreenOn = true
        onDispose {
            lifecycle.removeObserver(watch)
            view.keepScreenOn = false
        }
    }
    LaunchedEffect(Unit) {
        val h = FloatArray(12)
        while (true) {
            withFrameNanos { }
            hud.on = ArcadeCore.hud(h)
            if (!hud.on) continue
            hud.phase = h[0].toInt()
            hud.count = h[1].toInt()
            hud.mine = h[2].toInt()
            hud.theirs = h[3].toInt()
            hud.a = h[4].toInt()
            hud.b = h[5].toInt()
            hud.result = h[7].toInt()
            hud.ask = h[9] > 0f
            hud.round = h[11].toInt()
            val fx = h[8].toInt()
            if (fx != 0 && hud.phase != 3) sounds[0]?.game(id, fx)
            when {
                fx and 8 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                fx and 5 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }
    LaunchedEffect(hud.phase, hud.count, hud.on) {
        val s = sounds[0] ?: return@LaunchedEffect
        s.bed(R.raw.b_play, if (hud.on && hud.phase in 1..2 && !s.ownMusic) 0.25f else 0f)
        if (hud.on && hud.phase == 1 && hud.count > 0) s.play(R.raw.s_pop, 0.7f)
        if (hud.phase == 2) s.play(R.raw.s_good, 0.45f)
    }
    LaunchedEffect(hud.result, hud.round) {
        if (hud.result != 0) sounds[0]?.play(when (hud.result) { 1 -> R.raw.s_win; 2 -> R.raw.s_lose; else -> R.raw.s_good }, 0.6f)
    }
    // One finished round together counts once, on each phone by itself.
    LaunchedEffect(hud.result, hud.round) {
        val r = hud.result
        if (!together || r == 0) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            GameStats.onResult(context, id, when (r) { 1 -> GameStats.Outcome.ME; 2 -> GameStats.Outcome.THEM; else -> GameStats.Outcome.DRAW })
            PetStore.record(context, mine = true)
            PetStore.record(context, mine = false)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF1A0714))) {
        AndroidView(factory = { c -> ArcadeSurface(c).also { surface[0] = it } }, modifier = Modifier.fillMaxSize().padding(bottom = room))
        val playing = hud.on && (!together || link == ArcadeLink.State.Playing)
        if (social.open) {
            // While a comment is written, a tap on the game goes back to playing.
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { social.open = false })
        } else if (hud.on) {
            ArcadePads(id, hud.a, enabled = hud.phase in 1..2)
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameIconButton(Lu.ArrowLeft, stringResource(R.string.back), onLeave)
                if (hud.on) ScorePill(id, hud.mine, hud.theirs, if (together) her else stringResource(R.string.arc_computer), hud.b, hud.a, if (wide) Modifier.width(if (id == "kart") 290.dp else 236.dp) else Modifier.weight(1f))
                // Lying down, the middle stays free: the far end of the field is there.
                if (wide) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                if (wide && together && hud.on && !social.open) GameSocialBar(id, social, Modifier.width(220.dp))
                if (together) VoiceButton(her, link)
            }
            if (!wide && together && hud.on && !social.open) GameSocialBar(id, social, Modifier.padding(top = 2.dp))
            if (together) VoiceNote(her, Modifier.padding(top = 6.dp))
            if (together) GameCommentToast(id, social, Modifier.padding(top = 6.dp))
        }
        if (!social.open) when {
            together && link == ArcadeLink.State.Unavailable -> Notice(stringResource(R.string.arc_no_room), stringResource(R.string.arc_no_room_sub), R.string.back, onLeave)
            together && !hud.on -> Notice(
                stringResource(if (link == ArcadeLink.State.Connecting) R.string.arc_connecting else R.string.arc_waiting, her),
                stringResource(R.string.arc_waiting_sub, her), R.string.back, onLeave,
            )
            hud.phase == 3 -> Column(
                Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 420.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0x99280A18)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GameBanner(
                    when (hud.result) {
                        1 -> stringResource(R.string.arc_won)
                        2 -> if (together) stringResource(R.string.arc_lost, her) else stringResource(R.string.arc_lost_computer)
                        else -> stringResource(R.string.arc_draw)
                    },
                    when (hud.result) { 1 -> BannerTone.Win; 2 -> BannerTone.Lose; else -> BannerTone.Wait },
                    Modifier.height(62.dp),
                )
                if (together && hud.ask) Text(stringResource(R.string.arc_wants_again, her), color = GameInk, fontSize = 14.sp)
                GameButton(stringResource(R.string.arc_again), { ArcadeCore.again() }, Modifier.fillMaxWidth(), height = 58.dp)
                GameButton(stringResource(R.string.arc_leave), onLeave, Modifier.fillMaxWidth(), candy = CandyWine, height = 50.dp, fontSize = 16.sp)
            }
            together && !playing -> Notice(stringResource(R.string.arc_away, her), stringResource(R.string.arc_away_sub), R.string.arc_leave, onLeave)
            hud.phase == 0 -> Notice(stringResource(R.string.arc_waiting, her), stringResource(R.string.arc_waiting_round), R.string.arc_leave, onLeave)
            hud.phase == 1 && hud.count > 0 -> Text(
                "${hud.count}",
                Modifier.align(Alignment.Center).padding(bottom = if (wide) 30.dp else 120.dp),
                color = Color.White, fontSize = 110.sp, fontWeight = FontWeight.ExtraBold,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0xCC3B0F22), Offset(0f, 8f), 18f)),
            )
        }
        if (hud.phase == 3 && hud.result == 1) PartyBurst(Modifier.fillMaxSize(), seed = hud.round + 3)
        if (together) GameReactionLayer(id, Modifier.fillMaxSize())
        if (social.open) {
            GameSocialBar(
                id, social,
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)).onSizeChanged { dock = it.height },
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Notice(title: String, body: String, button: Int, onClick: () -> Unit) {
    Column(
        Modifier.align(Alignment.Center).padding(28.dp).widthIn(max = 400.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0x99280A18)).padding(22.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = GameInk, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
        Text(body, color = GameInkMuted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        GameButton(stringResource(button), onClick, Modifier.fillMaxWidth(), candy = CandyWine, height = 50.dp, fontSize = 16.sp)
    }
}

/** You against them, in the units of the game: laps, height, lives, points or floors. */
@Composable
private fun ScorePill(id: String, mine: Int, theirs: Int, her: String, b: Int, a: Int, modifier: Modifier) {
    Row(modifier.gamePanel(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        val unit: @Composable (Int) -> String = { n ->
            when (id) {
                "kart" -> stringResource(R.string.arc_lap, n)
                "hop" -> "$n%"
                "snow" -> "❤️ $n"
                else -> "$n"
            }
        }
        if (id == "tower") {
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.arc_floors, mine, mine), Modifier.weight(1f), color = GameInk, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            if (b in 1..4) Text("$b", color = Color(0xFFFFC857), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            return@Row
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.you), color = Color(0xFFFF8FA5), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(unit(mine), color = GameInk, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
        if (id == "kart") Text(stringResource(if (b == 1) R.string.arc_first else R.string.arc_second), color = Color(0xFFFFC857), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        // Treat Rain runs against the clock.
        if (id == "treat") Text(stringResource(R.string.arc_seconds, a), color = if (a <= 10) Color(0xFFFF8FA5) else Color(0xFFFFC857), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
            Text(her, color = Color(0xFF9CC7F5), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(unit(theirs), color = GameInk, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        }
    }
}

/**
 * The touch controls. The left half is a stick that appears under your thumb, the right half is the main button, and
 * the small round one above it (Heart Kart only) uses what you picked up. Stack Tower is one big button.
 */
@Composable
private fun ArcadePads(id: String, item: Int, enabled: Boolean) {
    var base by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    var down by remember { mutableIntStateOf(0) }
    val label = stringResource(
        when (id) {
            "kart" -> R.string.arc_btn_drift
            "hop", "treat" -> R.string.arc_btn_hop
            "sumo" -> R.string.arc_btn_dash
            "puck" -> R.string.arc_btn_turbo
            "tower" -> R.string.arc_btn_drop
            else -> R.string.arc_btn_throw
        },
    )
    val icon = when (id) {
        "kart" -> Lu.Wind
        "hop", "treat" -> Lu.Jump
        "tower" -> Lu.Drop
        "sumo" -> Lu.Zap
        "puck" -> Lu.Gauge
        "tanks" -> Lu.Crosshair
        else -> Lu.Toss
    }
    val wide = isWide()
    // Lying down, the buttons sit lower, where the thumbs are.
    val low = if (wide) 26.dp else 56.dp
    DisposableEffect(Unit) { onDispose { ArcadeCore.input(0f, 0f, 0) } }
    Box(
        Modifier.fillMaxSize().pointerInput(id, wide) {
            val reach = 62.dp.toPx()
            var stick: PointerId? = null
            val held = HashMap<PointerId, Int>()
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    for (c in e.changes) {
                        if (c.pressed && !c.previousPressed && !c.isConsumed) {
                            val x = c.position.x / size.width
                            when {
                                id == "tower" -> held[c.id] = ArcadeCore.STICK_BUTTON_A
                                x < 0.55f && stick == null -> { stick = c.id; base = c.position; knob = Offset.Zero }
                                id == "kart" && size.height - c.position.y > (low + 102.dp).toPx() -> held[c.id] = ArcadeCore.STICK_BUTTON_B
                                else -> held[c.id] = ArcadeCore.STICK_BUTTON_A
                            }
                        } else if (!c.pressed) {
                            if (c.id == stick) { stick = null; base = null; knob = Offset.Zero }
                            held.remove(c.id)
                        } else if (c.id == stick) {
                            val d = c.position - (base ?: c.position)
                            val l = hypot(d.x, d.y)
                            // The base follows a thumb that slides far, so turning back is always quick.
                            if (l > reach) base = c.position - d * (reach / l)
                            knob = if (l > reach) d * (reach / l) else d
                        }
                        c.consume()
                    }
                    down = held.values.fold(0) { a, b -> a or b }
                    ArcadeCore.input(knob.x / reach, knob.y / reach, down)
                }
            }
        },
    ) {
        if (!enabled) return@Box
        Canvas(Modifier.fillMaxSize()) {
            val b = base ?: Offset(96.dp.toPx(), size.height - (low + 72.dp).toPx())
            if (id != "tower") {
                drawCircle(Color(0x33FFFFFF), 62.dp.toPx(), b)
                drawCircle(Color(0x66FFFFFF), 62.dp.toPx(), b, style = Stroke(2.dp.toPx()))
                drawCircle(Color(0xCCFFFFFF), 26.dp.toPx(), b + knob)
            }
        }
        val mine = id != "tower" || item == 1
        if (mine) PadIcon(icon, label, true, down and 1 != 0, if (id == "sumo" && item == 1) CandyYellow else CandyCrimson, if (id == "tower") Modifier.align(if (wide) Alignment.BottomEnd else Alignment.BottomCenter).padding(bottom = low, end = if (wide) 40.dp else 0.dp).size(128.dp) else Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = low).size(104.dp))
        if (id == "kart" && item != 0) {
            PadIcon(if (item == 1) Lu.Zap else Lu.Heart, stringResource(if (item == 1) R.string.arc_btn_boost else R.string.arc_btn_heart), false, down and 2 != 0, CandyYellow, Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = low + 120.dp).size(80.dp))
        }
        if (id == "snow" || id == "tanks") {
            Row(Modifier.align(Alignment.BottomEnd).padding(end = 44.dp, bottom = low - 22.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(if (id == "snow") 3 else 4) { Box(Modifier.size(11.dp).clip(CircleShape).background(if (it < item) Color.White else Color(0x44FFFFFF))) }
            }
        }
    }
}

/** The surface the core draws on, held to 60 pictures a second so a fast screen does not cost twice the battery. */
internal class ArcadeSurface(context: Context, private val es: Int = 2, private val onFirst: () -> Unit = {}) : GLSurfaceView(context), GLSurfaceView.Renderer {
    private var last = 0L
    private var shown = 0

    init {
        setEGLContextClientVersion(es)
        // Smooth edges where the phone can do it, plain where it cannot.
        setEGLConfigChooser(Chooser(es))
        preserveEGLContextOnPause = true
        setRenderer(this)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        last = 0L
        ArcadeCore.glInit()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                holder.surface.setFrameRate(60f, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            } catch (_: Exception) {
                // The surface went away. The next one asks again.
            }
        }
        ArcadeCore.glSize(w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        var now = System.nanoTime()
        // A 90 or 120 Hz screen that ignores the request above is held back here.
        val spare = 15_200_000L - (now - last)
        if (last != 0L && spare > 1_000_000L) {
            Thread.sleep(spare / 1_000_000L)
            now = System.nanoTime()
        }
        val dt = if (last == 0L) 0f else (now - last) / 1e9f
        last = now
        ArcadeCore.glFrame(dt)
        if (shown < 2 && ++shown == 2) onFirst()
    }

    private class Chooser(private val es: Int) : EGLConfigChooser {
        override fun chooseConfig(egl: javax.microedition.khronos.egl.EGL10, display: javax.microedition.khronos.egl.EGLDisplay): EGLConfig {
            // The Hangout smooths its own picture, so it needs nothing extra here.
            for (samples in if (es == 3) intArrayOf(0) else intArrayOf(4, 0)) {
                val want = intArrayOf(0x3024, 8, 0x3023, 8, 0x3022, 8, 0x3025, if (es == 3) 0 else 16, 0x3040, if (es == 3) 0x40 else 4, 0x3032, if (samples > 0) 1 else 0, 0x3031, samples, 0x3038)
                val got = arrayOfNulls<EGLConfig>(1)
                val n = IntArray(1)
                if (egl.eglChooseConfig(display, want, got, 1, n) && n[0] > 0) got[0]?.let { return it }
            }
            throw IllegalStateException("no screen format")
        }
    }
}
