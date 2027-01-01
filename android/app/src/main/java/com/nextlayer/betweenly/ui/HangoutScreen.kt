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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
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
import com.nextlayer.betweenly.Voice
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot


/** What the Hangout tells the screen. The name tag's place changes every frame, so only its layer reads it. */
private class Around {
    var here by mutableStateOf(false)
    var near by mutableStateOf(false)
    var action by mutableIntStateOf(0)
    var sky by mutableIntStateOf(0)
    var place by mutableIntStateOf(0)
    /** My partner is at the other place. */
    var away by mutableStateOf(false)
    /** The place my partner is at. */
    var herPlace by mutableIntStateOf(0)
    /** 0 on foot, 1 the car, 2 the motorbike, 3 the helicopter, and whether I ride along. */
    var ride by mutableIntStateOf(0)
    var along by mutableStateOf(false)
    /** My partner sits with me. */
    var beside by mutableStateOf(false)
    var inside by mutableStateOf(false)
    var cuddle by mutableStateOf(false)
    var lost by mutableStateOf(false)
    val speed = mutableIntStateOf(0)
    /** My partner's app does not know the rooftop yet. */
    var old by mutableStateOf(false)
    var power by mutableIntStateOf(0)
    var mine by mutableIntStateOf(0)
    var theirs by mutableIntStateOf(0)
    var court by mutableStateOf(false)
    var won by mutableIntStateOf(0)
    /** The arcade game each of us would like to play, plus one. */
    var want by mutableIntStateOf(0)
    var herWant by mutableIntStateOf(0)
    /** The lift's floor I am on (0..4 our tower, 5 and 6 the jump tower), or -1. */
    var floor by mutableIntStateOf(-1)
    /** What is switched at home: 1 lights off, 2 curtains closed, 4 door closed. */
    var room by mutableIntStateOf(0)
    var chute by mutableStateOf(false)
    /** Where food comes from here (1 the café, 2 the shop, 3 a fridge), what I have, and whether there is something to eat. */
    var menu by mutableIntStateOf(0)
    var food by mutableIntStateOf(0)
    var share by mutableStateOf(false)
    var plate by mutableStateOf(false)
    var bed by mutableStateOf(false)
    /** How high I am in the helicopter, in metres. */
    val height = mutableIntStateOf(0)
    /** Under the roof of one of our homes, where there are lights, curtains and a door. */
    var home by mutableStateOf(false)
    val kidX = mutableFloatStateOf(9f)
    val kidY = mutableFloatStateOf(9f)
    val tagX = mutableFloatStateOf(9f)
    val tagY = mutableFloatStateOf(9f)
}

/**
 * Hangout: one world with a city to drive in, our tower with a penthouse and a garden on its roof, and a house by the sea, where both pets can walk, sit, swing, swim and
 * hug. It opens at once, alone or together. The rooftop also has a basketball ring, fireworks and the arcade games
 * ([onPlay]). In the city there is a car and a motorbike to drive, alone or together.
 * The place, the moves and the picture are made in the Rust core.
 *
 * DATA-FLOW: while this screen is in front, [ArcadeLink] carries where my pet stands and what it does (about 30 bytes, 45 in the city,
 * 15 times a second, sealed for my partner only). With a mic on, [Voice] uses the same link. Only the last place I chose is saved, on this phone.
 * Nothing runs afterwards.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HangoutScreen(onBack: () -> Unit, onPlay: (String, Boolean) -> Unit) {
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
    val sounds = rememberSounds(com.nextlayer.betweenly.Sounds::hangout)
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    WideBars(wide)
    var ready by remember { mutableStateOf(false) }
    var drawn by remember { mutableStateOf(false) }
    var invited by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var skyName by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf(false) }
    var swingHint by remember { mutableStateOf(false) }
    var places by remember { mutableStateOf(false) }
    /** The reactions are open, and the less used buttons. */
    var faces by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val ticket = remember { IntArray(1) }
    val first = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE).getInt("hangout_place", 0) }
    fun go(place: Int) {
        places = false
        scope.launch(Dispatchers.Default) {
            ArcadeCore.ask(10, place.toFloat(), 0f)
            context.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putInt("hangout_place", place).apply()
        }
    }
    // The lift: the doors close, it goes dark for a moment, and they open on the other floor.
    val dark = remember { androidx.compose.animation.core.Animatable(0f) }
    fun lift(to: Int) {
        if (dark.isRunning) return
        scope.launch {
            dark.animateTo(1f, Motion.tween(260))
            ArcadeCore.ask(24, to.toFloat(), 0f)
            delay(220L)
            dark.animateTo(0f, Motion.tween(360))
        }
    }
    // I came because of an invite: go to where my partner is, once.
    val follow = remember { com.nextlayer.betweenly.GameInvite.follow() }
    LaunchedEffect(Unit) {
        if (follow) kotlinx.coroutines.withTimeoutOrNull(20_000L) {
            androidx.compose.runtime.snapshotFlow { if (around.away && !around.old) around.herPlace else if (around.here) -2 else -1 }.first { it != -1 }
        }?.let { if (it >= 0) go(it) }
    }
    var dock by remember { mutableIntStateOf(0) }
    val keys = WindowInsets.imeAnimationTarget.getBottom(density)
    val room = with(density) { (if (social.open) dock + maxOf(keys, WindowInsets.navigationBars.getBottom(density)) else 0).toDp() }

    LaunchedEffect(Unit) {
        ticket[0] = ArcadeLink.open(context, ArcadeCore.HANGOUT, scope)
        // Building the place takes a moment, so it never happens on the screen's own thread.
        hint = withContext(Dispatchers.Default) {
            val p = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
            ArcadeCore.hangout(PetStore.look(context).forCore(PetStage.ADULT, false), p.getInt("hangout_place", 0))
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
            ArcadeLink.close(ticket[0])
        }
    }
    val kid by com.nextlayer.betweenly.Kid.state.collectAsState()
    var kidPanel by remember { mutableStateOf(false) }
    var welcome by remember { mutableStateOf(false) }
    val kidWas = remember { arrayOf<Boolean?>(null) }
    LaunchedEffect(ready) { if (ready) withContext(Dispatchers.IO) { com.nextlayer.betweenly.Kid.load(context) }.also { kidWas[0] = com.nextlayer.betweenly.Kid.state.value.born; ArcadeCore.ask(31, if (kidWas[0] == true) 1f else 0f, 0f) } }
    LaunchedEffect(kid) {
        val was = kidWas[0] ?: return@LaunchedEffect
        if (kid.born && !was) {
            // Both said yes: here it is.
            kidWas[0] = true
            kidPanel = false
            ArcadeCore.ask(31, 1f, 1f)
            welcome = true
            delay(5_000L)
            welcome = false
        } else if (kid.asked) kidPanel = true
    }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val h = FloatArray(12)
        var beat = 0
        while (true) {
            withFrameNanos { }
            if (!ArcadeCore.hud(h)) continue
            around.tagX.floatValue = h[2]
            around.tagY.floatValue = h[3]
            val a = h[4].toInt()
            around.action = a and 31
            around.floor = (a shr 5 and 15).let { if (it == 15) -1 else it }
            around.room = a shr 9 and 7
            around.chute = a shr 12 and 1 != 0
            around.bed = a shr 13 and 1 != 0
            around.menu = a shr 14 and 3
            around.food = a shr 16 and 15
            around.share = a shr 20 and 1 != 0
            around.plate = a shr 21 and 1 != 0
            val b = h[5].toInt()
            around.here = b and 1 != 0
            around.near = b and 2 != 0
            around.away = b and 4 != 0
            around.old = b and 8 != 0
            around.power = b shr 4 and 15
            around.mine = b shr 8 and 31
            around.theirs = b shr 13 and 31
            around.court = b shr 18 and 1 != 0
            around.won = b shr 19 and 3
            val c = h[6].toInt()
            around.sky = c and 3
            around.place = c shr 2 and 3
            around.want = (c shr 4 and 7) or (a shr 22 and 1 shl 3)
            around.herWant = (c shr 7 and 7) or (a shr 23 and 1 shl 3)
            around.ride = c shr 10 and 3
            around.along = c shr 12 and 1 != 0
            around.inside = c shr 13 and 1 != 0
            // The dial changes a few times a second: redrawing it every frame would cost more than the car itself.
            if (beat % 8 == 0) around.speed.intValue = c shr 14 and 255
            around.cuddle = c shr 22 and 1 != 0
            around.lost = c shr 23 and 1 != 0
            around.beside = b shr 21 and 1 != 0
            around.herPlace = b shr 22 and 3
            if (around.ride == 3 && beat % 8 == 0) around.height.intValue = ArcadeCore.ask(30, 0f, 0f)
            val k = ArcadeCore.ask(32, 0f, 0f)
            around.kidX.floatValue = if (k > 0) ((k shr 16) - 2000) / 1000f else 9f
            around.kidY.floatValue = if (k > 0) ((k and 0xFFFF) - 2000) / 1000f else 9f
            if (beat % 12 == 0) around.home = ArcadeCore.ask(34, 0f, 0f) == 1
            val fx = h[8].toInt()
            sounds[0]?.let {
                it.happened(ArcadeCore.ask(15, 0f, 0f))
                if (beat % 3 == 0) it.engine(ArcadeCore.ask(21, 0f, 0f))
                if (beat++ % 30 == 0) it.around(ArcadeCore.ask(16, 0f, 0f))
            }
            when {
                fx and 8 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                fx and 5 != 0 -> view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }
    // At an arcade machine: alone it opens the game's own page. Together it starts once both said yes.
    LaunchedEffect(around.want, around.herWant, around.here) {
        val id = ArcadeCore.IDS.getOrNull(around.want - 1) ?: return@LaunchedEffect
        if (!around.here) {
            onPlay(id, false)
        } else if (around.want == around.herWant) {
            // My yes needs a moment to reach the other phone.
            delay(700L)
            Voice.keep()
            onPlay(id, true)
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

    val deaf by com.nextlayer.betweenly.Voice.theyAreDeaf.collectAsState()
    Box(Modifier.fillMaxSize().background(Color(0xFF2A3A66))) {
        if (ready) AndroidView(factory = { c -> ArcadeSurface(c, 3) { view.post { drawn = true } }.also { surface[0] = it } }, modifier = Modifier.fillMaxSize().padding(bottom = room))
        // A picture of the place until the real one is ready.
        AnimatedVisibility(!drawn, Modifier.fillMaxSize(), enter = EnterTransition.None, exit = fadeOut(Motion.tween(500))) {
            Image(painterResource(when (first) { 1 -> R.drawable.hangout_roof; 2 -> R.drawable.hangout_city; else -> R.drawable.hangout_wait }), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        if (social.open) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { social.open = false })
        } else if (ready) {
            val a = around.action
            val (icon, name) = padAction(a)
            HangoutPads(
                when { around.ride == 0 -> PadMode.Walk; around.along -> PadMode.Along; around.ride == 3 -> PadMode.Fly; around.ride == 2 -> PadMode.Bike; else -> PadMode.Car },
                icon, stringResource(name), caption = a > 0, power = around.power, shift = if (wide) 78f else 0f, onTap = { x, y ->
                val got = ArcadeCore.ask(2, x, y)
                val hit = got == 1
                if (got > 0) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                menu = hit
            },
            )
        }
        if (kid.born && !social.open) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                kid.name,
                Modifier.graphicsLayer {
                    val (x, y) = around.kidX.floatValue to around.kidY.floatValue
                    alpha = if (x in -1.1f..1.1f && y in -1.1f..1.1f) 1f else 0f
                    translationX = x * view.width / 2f
                    translationY = -y * view.height / 2f - size.height / 2f
                }.background(Color(0x66140810), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                color = Color(0xFFFFE3C9), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameIconButton(Lu.ArrowLeft, stringResource(R.string.back), onBack)
                Row(
                    (if (wide) Modifier.width(300.dp) else Modifier.weight(1f)).gamePanel(RoundedCornerShape(24.dp)).padding(start = 14.dp, end = 6.dp).heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(9.dp).background(if (around.here) Color(0xFF7BE0A0) else Color(0xFFFFC857), CircleShape))
                    Text(
                        when {
                            skyName > 0 -> stringResource(listOf(R.string.hangout_sky_0, R.string.hangout_sky_1, R.string.hangout_sky_2, R.string.hangout_sky_3)[(skyName - 1) and 3])
                            around.away && around.old -> stringResource(R.string.hangout_old, her)
                            around.away -> stringResource(listOf(R.string.hangout_at_house, R.string.hangout_on_roof, R.string.hangout_in_city, R.string.hangout_at_home)[around.herPlace and 3])
                            around.here && deaf -> stringResource(R.string.voice_they_deaf, her)
                            around.here -> stringResource(R.string.hangout_here, her)
                            link == ArcadeLink.State.Connecting -> stringResource(R.string.hangout_offline)
                            link == ArcadeLink.State.Unavailable -> stringResource(R.string.hangout_solo)
                            else -> stringResource(R.string.hangout_alone, her)
                        },
                        Modifier.weight(1f), color = GameInk, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (around.away) {
                        GameButton(stringResource(R.string.hangout_join), { go(around.herPlace) }, Modifier.width(80.dp), candy = CandyRose, height = 40.dp, fontSize = 14.sp)
                    } else if (!around.here && link != ArcadeLink.State.Unavailable) {
                        GameButton(
                            stringResource(if (invited) R.string.hangout_invited else R.string.hangout_invite),
                            { ChatInvites.game("hangout")?.let { if (ChatInvites.sendGame(context, it)) invited = true } },
                            Modifier.width(92.dp), candy = CandyRose, enabled = !invited, height = 40.dp, fontSize = 14.sp,
                        )
                    }
                }
                if (wide) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                VoiceButton(her, link)
            }
            if (ready && !social.open) Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                // Left: what I am in, or what this room has.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (around.ride > 0) SpeedDial({ around.speed.intValue }, if (around.ride == 3) ({ around.height.intValue }) else null)
                    else if (around.home && around.floor < 0) {
                        val off = around.room and 1 != 0
                        GameIconButton(Lu.Lamp, stringResource(if (off) R.string.hangout_lights_on else R.string.hangout_lights_off), { ArcadeCore.ask(25, 1f, 0f) }, candy = if (off) CandyWine else CandyYellow)
                        val shut = around.room and 2 != 0
                        GameIconButton(Lu.Blinds, stringResource(if (shut) R.string.hangout_curtains_open else R.string.hangout_curtains_close), { ArcadeCore.ask(25, 2f, 0f) }, candy = if (shut) CandyCrimson else CandyWine)
                        val closed = around.room and 4 != 0
                        GameIconButton(Lu.DoorClosed, stringResource(if (closed) R.string.hangout_door_open else R.string.hangout_door_close), { ArcadeCore.ask(25, 4f, 0f) }, candy = if (closed) CandyCrimson else CandyWine)
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (faces) GameSocialBar("hangout", social, Modifier.widthIn(max = 420.dp))
                    if (around.court || around.won > 0) Text(
                        when (around.won) {
                            1 -> stringResource(R.string.hangout_you_won)
                            2 -> stringResource(R.string.hangout_they_won, her)
                            else -> if (around.here) stringResource(R.string.hangout_score, around.mine, her, around.theirs) else stringResource(R.string.hangout_score_alone, around.mine)
                        },
                        Modifier.gamePanel(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 9.dp),
                        color = GameInk, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                }
                // Right: one column of what I can do. The rest opens next to it.
                val riding = around.ride > 0
                val rest: @Composable () -> Unit = {
                    Box {
                        GameIconButton(Lu.Smile, stringResource(R.string.game_comment_open), { faces = !faces }, candy = if (faces) CandyCrimson else CandyWine)
                    }
                    GameIconButton(Lu.MapPin, stringResource(R.string.hangout_places), { places = !places })
                    GameIconButton(Lu.Baby, if (kid.born) kid.name else stringResource(R.string.kid_title), { kidPanel = !kidPanel }, candy = if (kid.asked) CandyCrimson else CandyWine)
                }
                if (more) Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (riding) rest()
                    SoundButton()
                    GameIconButton(listOf(Lu.Sun, Lu.Sun, Lu.Sun, Lu.Moon)[around.sky and 3], stringResource(R.string.hangout_sky), { skyName = ArcadeCore.ask(4, 0f, 0f) + 1 })
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (riding) {
                        GameIconButton(Lu.LogOut, stringResource(R.string.hangout_get_out), { ArcadeCore.ask(17, 0f, 0f) }, candy = CandyCrimson)
                        GameIconButton(Lu.Eye, stringResource(if (around.inside) R.string.hangout_view_out else R.string.hangout_view_in), { ArcadeCore.ask(18, 0f, 0f) }, candy = if (around.inside) CandyRose else CandyWine)
                        if (around.ride != 3) GameIconButton(Lu.Megaphone, stringResource(R.string.hangout_horn), { ArcadeCore.ask(19, 0f, 0f) })
                        if (around.beside) GameIconButton(Lu.Heart, stringResource(R.string.hangout_cuddle), { ArcadeCore.ask(3, 0f, 0f) }, candy = if (around.cuddle) CandyCrimson else CandyRose)
                    } else rest()
                    if (around.lost) GameIconButton(Lu.Car, stringResource(R.string.hangout_bring), { ArcadeCore.ask(20, 0f, 0f) }, candy = CandyRose)
                    GameIconButton(if (more) Lu.X else Lu.Ellipsis, stringResource(R.string.hangout_more), { more = !more })
                }
            }
            GameCommentToast("hangout", social, Modifier.padding(top = 6.dp))
        }
        // An arcade game one of us would like to play.
        val ask = if (around.want > 0) around.want else around.herWant
        ArcadeCore.IDS.getOrNull(ask - 1)?.takeIf { around.here && !social.open }?.let { id ->
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 340.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0x99280A18)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val name = stringResource(arcadeTitle(id))
                val both = around.want == around.herWant
                Text(
                    stringResource(if (both) R.string.hangout_starting else if (around.want > 0) R.string.hangout_asking else R.string.hangout_asks, her, name),
                    color = GameInk, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
                if (!both) {
                    if (around.want > 0) GameButton(stringResource(R.string.hangout_cancel), { ArcadeCore.ask(11, -1f, 0f) }, Modifier.width(150.dp), candy = CandyWine, height = 48.dp, fontSize = 16.sp)
                    else GameButton(stringResource(R.string.hangout_play), { ArcadeCore.ask(11, (ask - 1).toFloat(), 0f) }, Modifier.width(150.dp), height = 48.dp, fontSize = 16.sp)
                }
            }
        }
        // Standing in a lift: its floors.
        if (around.floor >= 0 && !social.open && !places) {
            val floors = if (around.floor < 5) listOf(4 to R.string.floor_roof, 3 to R.string.floor_play, 2 to R.string.floor_bed, 1 to R.string.floor_hall, 0 to R.string.floor_street)
            else listOf(6 to R.string.floor_top, 5 to R.string.floor_street_only)
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).width(250.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0x99280A18)).padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((i, name) in floors) GameButton(
                    stringResource(name), { lift(i) }, Modifier.fillMaxWidth(), candy = if (i == around.floor) CandyWine else CandyRose, enabled = i != around.floor, height = if (wide) 40.dp else 48.dp, fontSize = 15.sp,
                )
            }
        }
        if (kidPanel && !social.open) KidPanel(kid, her, { ArcadeCore.ask(33, 0f, 0f); kidPanel = false }) { kidPanel = false }
        AnimatedVisibility(welcome, Modifier.align(Alignment.Center), enter = fadeIn(Motion.tween(300)), exit = fadeOut(Motion.tween(500))) {
            Text(
                stringResource(R.string.kid_born, kid.name),
                Modifier.padding(bottom = 260.dp).background(Color(0x99140810), RoundedCornerShape(24.dp)).padding(horizontal = 22.dp, vertical = 12.dp),
                color = Color(0xFFFFE3C9), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
            )
        }
        if (around.bed && !social.open) {
            val night = around.room == 7
            GameButton(
                stringResource(if (night) R.string.hangout_morning else R.string.hangout_sleep), { ArcadeCore.ask(25, 0f, if (night) 2f else 1f) },
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = if (wide) 24.dp else 210.dp).width(160.dp), candy = CandyCrimson, height = 48.dp, fontSize = 16.sp,
            )
        }
        HangoutFood(around, her, wide && !social.open, social.open)
        if (dark.value > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = dark.value }.background(Color(0xFF14080F)))
        if (places) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { places = false }, contentAlignment = Alignment.Center) {
                val list: @Composable (Modifier) -> Unit = { shape ->
                    for ((i, pic, name) in listOf(Triple(3, R.drawable.hangout_roof, R.string.hangout_penthouse), Triple(0, R.drawable.act_hangout, R.string.hangout_house), Triple(1, R.drawable.hangout_roof, R.string.hangout_roof), Triple(2, R.drawable.hangout_city, R.string.hangout_city))) {
                        Box(shape.height(if (wide) 150.dp else 118.dp).clip(RoundedCornerShape(20.dp)).clickable { go(i) }, contentAlignment = Alignment.BottomStart) {
                            Image(painterResource(pic), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Row(Modifier.fillMaxWidth().background(Color(0x99140810)).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(name), Modifier.weight(1f), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                if (i == around.place) Text(stringResource(R.string.hangout_you_are_here), color = Color(0xFFFFC7D4), fontSize = 13.sp)
                            }
                        }
                    }
                }
                val panel = Modifier.padding(24.dp).widthIn(max = if (wide) 760.dp else 360.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0xCC280A18)).padding(14.dp)
                if (wide) Row(panel, horizontalArrangement = Arrangement.spacedBy(12.dp)) { list(Modifier.weight(1f)) }
                else Column(panel, verticalArrangement = Arrangement.spacedBy(12.dp)) { list(Modifier.fillMaxWidth()) }
            }
        }
        AnimatedVisibility(
            (hint || swingHint) && !social.open,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = if (wide) 24.dp else 236.dp, start = 24.dp, end = 24.dp),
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

/** Our little one: agree on a name, change it, or call it over. */
@Composable
private fun KidPanel(kid: com.nextlayer.betweenly.Kid.State, her: String, onCall: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    fun suggest(name: String) {
        if (name.isBlank()) return
        com.nextlayer.betweenly.Kid.suggest(context, name)
        draft = ""
    }
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { onClose() }.windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(20.dp).widthIn(max = 340.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0xCC280A18))
                .clickable(remember { MutableInteractionSource() }, indication = null) { }.padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (kid.born) kid.name else stringResource(R.string.kid_title), color = GameInk, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            when {
                kid.asked -> {
                    Text(stringResource(R.string.kid_asks, her, kid.theirs), color = GameInk, fontSize = 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
                    GameButton(stringResource(R.string.kid_yes, kid.theirs), { suggest(kid.theirs) }, Modifier.fillMaxWidth(), height = 50.dp, fontSize = 17.sp)
                }
                kid.waiting -> Text(stringResource(R.string.kid_waiting, kid.mine, her), color = GameInk, fontSize = 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
                kid.born -> GameButton(stringResource(R.string.kid_call), onCall, Modifier.fillMaxWidth(), height = 50.dp, fontSize = 17.sp)
                else -> Text(stringResource(R.string.kid_intro), color = GameInk, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            }
            if (kid.asked || kid.waiting || kid.born) Text(stringResource(R.string.kid_other), color = GameInkMuted, fontSize = 13.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x26FFFFFF)).padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty()) Text(stringResource(R.string.kid_hint), color = GameInkMuted, fontSize = 16.sp)
                    androidx.compose.foundation.text.BasicTextField(
                        draft, { draft = it.replace("\n", "").take(16) }, Modifier.fillMaxWidth(), singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = GameInk, fontSize = 16.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xFFFFC857)),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { suggest(draft) }),
                    )
                }
                GameButton(stringResource(R.string.kid_suggest), { suggest(draft) }, Modifier.width(112.dp), candy = CandyRose, enabled = draft.isNotBlank(), height = 48.dp, fontSize = 14.sp)
            }
        }
    }
}

/** The dishes, as numbered in core/src/arcade/shops.rs, and where each can be had: 1 the café, 2 the shop, 4 a fridge. */
private class Dish(val id: Int, val name: Int, val look: String, val at: Int)

private val DISHES = listOf(
    Dish(1, R.string.food_cake, "\uD83C\uDF70", 5), Dish(2, R.string.food_pizza, "\uD83C\uDF55", 5), Dish(3, R.string.food_burger, "\uD83C\uDF54", 1),
    Dish(4, R.string.food_pasta, "\uD83C\uDF5D", 1), Dish(5, R.string.food_sundae, "\uD83C\uDF68", 5), Dish(6, R.string.food_cocoa, "\u2615", 5),
    Dish(7, R.string.food_boba, "\uD83E\uDDCB", 3), Dish(8, R.string.food_fries, "\uD83C\uDF5F", 3), Dish(9, R.string.food_donut, "\uD83C\uDF69", 2),
    Dish(10, R.string.food_sushi, "\uD83C\uDF63", 1), Dish(11, R.string.food_biryani, "\uD83C\uDF5B", 5), Dish(12, R.string.food_dosa, "\uD83E\uDD5E", 4),
    Dish(13, R.string.food_melon, "\uD83C\uDF49", 6), Dish(14, R.string.food_apple, "\uD83C\uDF4E", 6), Dish(15, R.string.food_milk, "\uD83C\uDF6A", 6),
)

/** The menu of the place you are at, and a small bar to eat, share and put away what you have. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoxScope.HangoutFood(around: Around, her: String, wide: Boolean, hidden: Boolean) {
    var open by remember { mutableStateOf(false) }
    // At the café's table the menu is there as soon as you sit down.
    LaunchedEffect(around.menu) { open = around.menu == 1 && around.food == 0 && !around.plate }
    if (hidden || around.ride > 0) return
    Row(
        Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = if (wide) 18.dp else 190.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (around.plate) GameButton(stringResource(R.string.food_eat), { ArcadeCore.ask(28, 0f, 0f) }, Modifier.width(92.dp), height = 46.dp, fontSize = 15.sp)
        if (around.food > 0) {
            GameButton(stringResource(if (around.share) R.string.food_shared else R.string.food_share), { ArcadeCore.ask(29, 1f, 0f) }, Modifier.width(104.dp), candy = if (around.share) CandyCrimson else CandyRose, height = 46.dp, fontSize = 15.sp)
            GameIconButton(Lu.X, stringResource(R.string.food_away), { ArcadeCore.ask(29, 0f, 0f) }, candy = CandyWine)
        } else if (around.menu > 0 && !open) GameButton(
            stringResource(listOf(R.string.food_menu, R.string.food_shelf, R.string.food_fridge)[around.menu - 1]), { open = true }, Modifier.width(150.dp), candy = CandyCrimson, height = 46.dp, fontSize = 15.sp,
        )
    }
    if (open && around.menu > 0) Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { open = false }, contentAlignment = Alignment.Center) {
        var both by remember { mutableStateOf(true) }
        Column(
            Modifier.padding(20.dp).widthIn(max = if (wide) 620.dp else 360.dp).gamePanel(RoundedCornerShape(28.dp)).background(Color(0xCC280A18)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(listOf(R.string.food_title_cafe, R.string.food_title_shop, R.string.food_title_fridge)[around.menu - 1]), color = GameInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (d in DISHES) if (d.at and (1 shl (around.menu - 1)) != 0) Column(
                    Modifier.size(98.dp, 82.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x33FFFFFF)).clickable { ArcadeCore.ask(27, d.id.toFloat(), if (both) 1f else 0f); open = false },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(d.look, fontSize = 28.sp)
                    Text(stringResource(d.name), color = Color.White, fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            GameButton(stringResource(if (both) R.string.food_for_both else R.string.food_for_me, her), { both = !both }, Modifier.fillMaxWidth(), candy = if (both) CandyCrimson else CandyWine, height = 46.dp, fontSize = 15.sp)
        }
    }
}

/** The picture and the word on the big button for each of the core's actions. */
private fun padAction(a: Int): Pair<androidx.compose.ui.graphics.vector.ImageVector, Int> = when (a) {
    1 -> Lu.Seat to R.string.hangout_sit
    2 -> Lu.Swing to R.string.hangout_swing
    3 -> Lu.Stand to R.string.hangout_stand
    4 -> Lu.Ball to R.string.hangout_throw
    5 -> Lu.Rocket to R.string.hangout_fire
    in 6..10, in 18..20 -> Lu.Gamepad to R.string.hangout_play
    11 -> Lu.Wheel to R.string.hangout_drive
    12 -> Lu.Car to R.string.hangout_get_in
    13 -> Lu.LogOut to R.string.hangout_get_out
    14, 15 -> Lu.Lift to R.string.hangout_lift
    16 -> Lu.Chute to R.string.hangout_leap
    17 -> Lu.Bed to R.string.hangout_lie
    21 -> Lu.Lantern to R.string.hangout_wish
    else -> Lu.Jump to R.string.hangout_jump
}
