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
    /** 0 on foot, 1 the car, 2 the motorbike, and whether I ride along. */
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
    val tagX = mutableFloatStateOf(9f)
    val tagY = mutableFloatStateOf(9f)
}

/**
 * Hangout: a house by the sea, a rooftop over a city or the city itself, where both pets can walk, sit, swing, swim and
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
    val ticket = remember { IntArray(1) }
    val first = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE).getInt("hangout_place", 0) }
    fun go(place: Int) {
        places = false
        scope.launch(Dispatchers.Default) {
            ArcadeCore.ask(10, place.toFloat(), 0f)
            context.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putInt("hangout_place", place).apply()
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
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val h = FloatArray(12)
        var beat = 0
        while (true) {
            withFrameNanos { }
            if (!ArcadeCore.hud(h)) continue
            around.tagX.floatValue = h[2]
            around.tagY.floatValue = h[3]
            around.action = h[4].toInt()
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
            around.want = c shr 4 and 7
            around.herWant = c shr 7 and 7
            around.ride = c shr 10 and 3
            around.along = c shr 12 and 1 != 0
            around.inside = c shr 13 and 1 != 0
            around.speed.intValue = c shr 14 and 255
            around.cuddle = c shr 22 and 1 != 0
            around.lost = c shr 23 and 1 != 0
            around.beside = b shr 21 and 1 != 0
            around.herPlace = b shr 22 and 3
            val fx = h[8].toInt()
            sounds[0]?.let {
                it.happened(ArcadeCore.ask(15, 0f, 0f))
                if (around.place == 2 && beat % 3 == 0) it.engine(ArcadeCore.ask(21, 0f, 0f))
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

    Box(Modifier.fillMaxSize().background(Color(0xFF2A3A66))) {
        if (ready) AndroidView(factory = { c -> ArcadeSurface(c, 3) { view.post { drawn = true } }.also { surface[0] = it } }, modifier = Modifier.fillMaxSize().padding(bottom = room))
        // A picture of the place until the real one is ready.
        AnimatedVisibility(!drawn, Modifier.fillMaxSize(), enter = EnterTransition.None, exit = fadeOut(Motion.tween(500))) {
            Image(painterResource(when (first) { 1 -> R.drawable.hangout_roof; 2 -> R.drawable.hangout_city; else -> R.drawable.hangout_wait }), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
        val extras: @Composable () -> Unit = {
            SoundButton()
            GameIconButton(Lu.MapPin, stringResource(R.string.hangout_places), { places = !places })
            if (around.lost) GameButton(stringResource(R.string.hangout_bring), { ArcadeCore.ask(20, 0f, 0f) }, Modifier.width(140.dp), candy = CandyRose, height = 44.dp, fontSize = 15.sp)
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
                            around.away && around.old -> stringResource(R.string.hangout_old, her)
                            around.away -> stringResource(listOf(R.string.hangout_at_house, R.string.hangout_on_roof, R.string.hangout_in_city)[around.herPlace.coerceAtMost(2)])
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
                if (wide && ready && !social.open) extras()
                VoiceButton(her, link)
                GameIconButton(listOf(Lu.Sun, Lu.Sun, Lu.Sun, Lu.Moon)[around.sky and 3], stringResource(R.string.hangout_sky), { skyName = ArcadeCore.ask(4, 0f, 0f) + 1 })
            }
            if (!social.open) GameSocialBar("hangout", social, if (wide) Modifier.widthIn(max = 420.dp) else Modifier.padding(top = 2.dp))
            if (!social.open && ready && !wide) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { extras() }
            // In the car: the view, the horn, a cuddle and the door.
            if (around.ride > 0 && !social.open) Row(Modifier.padding(top = 8.dp).align(if (wide) Alignment.End else Alignment.Start), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameIconButton(Lu.LogOut, stringResource(R.string.hangout_get_out), { ArcadeCore.ask(17, 0f, 0f) })
                GameIconButton(Lu.Eye, stringResource(if (around.inside) R.string.hangout_view_out else R.string.hangout_view_in), { ArcadeCore.ask(18, 0f, 0f) }, candy = if (around.inside) CandyCrimson else CandyRose)
                GameIconButton(Lu.Megaphone, stringResource(R.string.hangout_horn), { ArcadeCore.ask(19, 0f, 0f) })
                if (around.beside) GameIconButton(Lu.Heart, stringResource(R.string.hangout_cuddle), { ArcadeCore.ask(3, 0f, 0f) }, candy = if (around.cuddle) CandyCrimson else CandyRose)
                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.hangout_speed, around.speed.intValue),
                        Modifier.widthIn(min = 92.dp).background(Color(0x99140810), CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
                        color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 1,
                    )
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
        if (places) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) { places = false }, contentAlignment = Alignment.Center) {
                val list: @Composable (Modifier) -> Unit = { shape ->
                    for ((i, pic, name) in listOf(Triple(0, R.drawable.act_hangout, R.string.hangout_house), Triple(1, R.drawable.hangout_roof, R.string.hangout_roof), Triple(2, R.drawable.hangout_city, R.string.hangout_city))) {
                        Box(shape.height(150.dp).clip(RoundedCornerShape(20.dp)).clickable { go(i) }, contentAlignment = Alignment.BottomStart) {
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

/** Left thumb: a stick that appears where it lands. Right thumb: look around, two fingers there: closer and further away. A short tap asks what was tapped. */
@Composable
private fun HangoutPads(around: Around, onTap: (Float, Float) -> Unit) {
    var base by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    var down by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { ArcadeCore.input(0f, 0f, 0) } }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            val reach = 58.dp.toPx()
            // The pedals: gas, brake and hand brake, by number of the finger on them.
            val pedals = HashMap<PointerId, Int>()
            fun pedal(p: Offset): Int = PEDALS.minByOrNull { (p - it.at(this.size.width.toFloat(), this.size.height.toFloat(), density)).getDistance() / it.r }
                ?.takeIf { (p - it.at(this.size.width.toFloat(), this.size.height.toFloat(), density)).getDistance() < (it.r + 16f) * density }?.bit ?: 0
            val slop = 10.dp.toPx()
            val turn = 2.6f / 360.dp.toPx()
            var stick: PointerId? = null
            var eye: PointerId? = null
            var second: PointerId? = null
            var gap = 0f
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
                            val driving = around.ride > 0 && !around.along
                            val foot = if (driving) pedal(c.position) else 0
                            when {
                                foot != 0 -> { pedals[c.id] = foot; moved += c.id }
                                onButton && !driving && button == null -> { button = c.id; moved += c.id }
                                c.position.x < size.width * 0.45f && c.position.y > size.height * 0.35f && stick == null && !around.along -> { stick = c.id; base = c.position; knob = Offset.Zero }
                                eye == null -> eye = c.id
                                second == null -> { second = c.id; gap = 0f; moved += c.id; eye?.let { moved += it } }
                            }
                        } else if (!c.pressed) {
                            val s = start.remove(c.id)
                            if (s != null && !moved.remove(c.id) && c.uptimeMillis - s.second < 260L) {
                                onTap(c.position.x / size.width * 2f - 1f, 1f - c.position.y / size.height * 2f)
                            }
                            if (c.id == stick) { stick = null; base = null; knob = Offset.Zero }
                            if (c.id == second) second = null
                            if (c.id == eye) { eye = second; second = null }
                            if (c.id == button) button = null
                            pedals.remove(c.id)
                        } else {
                            start[c.id]?.let { if ((c.position - it.first).getDistance() > slop) moved += c.id }
                            // A thumb can slide from one pedal to the next.
                            if (c.id in pedals) pedal(c.position).let { if (it != 0) pedals[c.id] = it }
                            if (c.id == stick) {
                                val d = c.position - (base ?: c.position)
                                val l = hypot(d.x, d.y)
                                if (l > reach) base = c.position - d * (reach / l)
                                knob = if (l > reach) d * (reach / l) else d
                            } else if (c.id == eye && second == null) {
                                val d = c.position - c.previousPosition
                                ArcadeCore.ask(1, d.x * turn, d.y * turn * 0.8f)
                            }
                        }
                        c.consume()
                    }
                    // Two fingers on the looking side: how much further apart they are than a moment ago.
                    val a = e.changes.firstOrNull { it.id == eye && it.pressed }?.position
                    val b = e.changes.firstOrNull { it.id == second && it.pressed }?.position
                    if (a != null && b != null) {
                        val far = (a - b).getDistance().coerceAtLeast(40.dp.toPx())
                        if (gap > 0f && far != gap) ArcadeCore.ask(14, far / gap, 0f)
                        gap = far
                    }
                    down = if (around.ride > 0 && !around.along) pedals.values.fold(0) { x, y -> x or y } else if (button != null) ArcadeCore.STICK_BUTTON_A else 0
                    ArcadeCore.input(knob.x / reach, -knob.y / reach, down)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val b = base ?: Offset(92.dp.toPx(), size.height - 120.dp.toPx())
            if (!around.along) {
                drawCircle(Color(0x26FFFFFF), 58.dp.toPx(), b)
                drawCircle(Color(0x59FFFFFF), 58.dp.toPx(), b, style = Stroke(2.dp.toPx()))
                drawCircle(Color(0xCCFFFFFF), 24.dp.toPx(), b + if (around.ride > 0) Offset(knob.x, 0f) else knob)
            }
            // How hard the ball will fly: let go while the bar is in the green part.
            if (around.power > 0) {
                val c = Offset(size.width - 80.dp.toPx(), size.height - 108.dp.toPx())
                val r = 66.dp.toPx()
                val at = Offset(c.x - r, c.y - r)
                val box = androidx.compose.ui.geometry.Size(r * 2, r * 2)
                fun arc(from: Float, to: Float, color: Color, wide: Float) =
                    drawArc(color, 150f + 240f * from, 240f * (to - from), false, at, box, style = Stroke(wide, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                arc(0f, 1f, Color(0x80140810), 13.dp.toPx())
                arc(0.64f, 0.80f, Color(0xFF7BE0A0), 13.dp.toPx())
                val k = (around.power - 1) / 14f
                arc(0f, k.coerceAtLeast(0.01f), Color.White, 5.dp.toPx())
            }
        }
        if (around.ride > 0 && !around.along) {
            for (p in PEDALS) PadButton(
                stringResource(p.label), down and p.bit != 0, p.candy,
                Modifier.align(Alignment.BottomEnd).padding(end = (p.x - p.r).dp, bottom = (p.y - p.r).dp).size((p.r * 2).dp), small = p.r < 44f,
            )
        } else PadButton(
            stringResource(when (around.action) { 1 -> R.string.hangout_sit; 2 -> R.string.hangout_swing; 3 -> R.string.hangout_stand; 4 -> R.string.hangout_throw; 5 -> R.string.hangout_fire; in 6..10 -> R.string.hangout_play; 11 -> R.string.hangout_drive; 12 -> R.string.hangout_get_in; 13 -> R.string.hangout_get_out; else -> R.string.hangout_jump }),
            down != 0, if (around.action in 1..2 || around.action >= 4) CandyCrimson else CandyRose,
            Modifier.align(Alignment.BottomEnd).padding(end = 34.dp, bottom = 62.dp).size(92.dp),
        )
    }
}

/** A pedal: its middle from the lower right corner and its size in dp, and the bit the core knows it by. */
private class Pedal(val bit: Int, val label: Int, val candy: Candy, val x: Float, val y: Float, val r: Float) {
    fun at(w: Float, h: Float, density: Float) = Offset(w - x * density, h - y * density)
}

private val PEDALS = listOf(
    Pedal(1, R.string.hangout_gas, CandyCrimson, 74f, 104f, 48f),
    Pedal(2, R.string.hangout_brake, CandyRose, 176f, 78f, 38f),
    Pedal(4, R.string.hangout_hand, CandyWine, 158f, 168f, 36f),
)
