package com.nextlayer.betweenly.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.key
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The pet page: both pets in 3D. They breathe, blink, say hi, dance and cuddle, and wear what you picked.
 * The graphics chip draws them from a model in the core ([PetStageView]), so there are no picture or video files.
 *
 * DATA-FLOW: reads [PetStore] and the profile names on this phone. A changed look goes to the partner, encrypted.
 */
@Composable
fun PetScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    val rev by PetStore.changes.collectAsState()
    val storeRev by Store.changes.collectAsState()
    val state = remember(rev) { PetStore.state(context) }
    val partner = remember(storeRev) { Store.partnerName(context).trim() }
    val me = remember(storeRev) { Store.myName(context).trim() }
    val look = remember(rev) { PetStore.look(context) }
    val partnerLook = remember(rev) { PetStore.partnerLook(context) }
    val stage = PetStage.of(state.streak)
    val sad = petIsSad(state)
    val scope = rememberCoroutineScope()
    fun tell(ts: Long) {
        if (ts <= 0L) return
        scope.launch {
            // DATA-FLOW: my pet's look and name, encrypted, to the partner via the relay.
            com.nextlayer.betweenly.Outbox.send(context, PetStore.message(context, ts))
        }
    }
    // Tell the partner my pet once, so they can see it next to theirs.
    LaunchedEffect(Unit) { com.nextlayer.betweenly.Outbox.send(context, PetStore.message(context, 0L)) }
    var renaming by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        AppBackground(Modifier.fillMaxSize())
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Box(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) { ScreenHeader(stringResource(R.string.pet_title), onBack) }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PetStageBox(
                    look.forCore(stage, sad) + partnerLook.forCore(stage, sad),
                    sad,
                    state.streak,
                    look.name.ifBlank { me.ifBlank { stringResource(R.string.pet_name) } },
                    partnerLook.name.ifBlank { partner.ifBlank { stringResource(R.string.pet_name) } },
                    onRename = { renaming = true },
                )
                PetStageLine(state.streak)
                Wardrobe(look) { item -> tell(PetStore.toggleItem(context, item.slot, item.id)) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (i in 0..1) {
                        val chosen = i == look.skin
                        val shape = RoundedCornerShape(LdRadius.card)
                        Row(
                            Modifier
                                .weight(1f)
                                .ldGlass(shape)
                                .border(if (chosen) 2.dp else 0.dp, if (chosen) LdColors.primary else Color.Transparent, shape)
                                .clip(shape)
                                .clickable { tell(PetStore.chooseSkin(context, i)) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PetPicture(remember(stage) { PetStore.Look(i, emptyList()).forCore(stage, false) }, Modifier.size(54.dp, 62.dp))
                            Text(
                                stringResource(if (i == 0) R.string.pet_kind_bunny else R.string.pet_kind_kitten),
                                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                                color = LdColors.onGlass,
                            )
                        }
                    }
                }
                Box(Modifier.padding(horizontal = 20.dp)) { StreakCard(state, partner) }
            }
        }
    }
    if (renaming) {
        var draftName by remember { mutableStateOf(look.name) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.pet_rename_title)) },
            text = {
                androidx.compose.foundation.text.BasicTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(20) },
                    singleLine = true,
                    textStyle = androidx.compose.material3.MaterialTheme.typography.titleLarge.copy(color = LdColors.colors.ink),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(LdColors.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Text(
                    stringResource(R.string.photo_edit_done),
                    modifier = Modifier
                        .clickable {
                            renaming = false
                            tell(PetStore.rename(context, draftName))
                        }
                        .padding(12.dp),
                    color = LdColors.primary,
                )
            },
        )
    }
}

/** The two pets on a soft light, their names, and what they can do. */
@Composable
private fun PetStageBox(pets: IntArray, sad: Boolean, streak: Int, mine: String, theirs: String, onRename: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hearts = remember { Animatable(1f) }
    var view by remember { mutableStateOf<PetStageView?>(null) }
    val quiet = !Motion.enabled
    val told = stringResource(R.string.pet_stage_view)
    val glow = LdColors.primary
    Box(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(300.dp)) {
            val c = Offset(size.width / 2f, size.height * 0.55f)
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.34f), glow.copy(alpha = 0.10f), Color.Transparent), c, size.width * 0.44f), size.width * 0.44f, c)
            // Where they stand.
            for (k in listOf(-1, 1)) {
                val x = size.width * (0.5f + k * 0.2125f)
                val w = size.width * 0.36f
                translate(x - w / 2f, size.height * 0.915f - w * 0.09f) {
                    scale(1f, 0.18f, Offset.Zero) {
                        drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.42f), Color.Transparent), Offset(w / 2f, w / 2f), w / 2f), w / 2f, Offset(w / 2f, w / 2f))
                    }
                }
            }
        }
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { c ->
                PetStageView(c).also { v ->
                    view = v
                    v.onAct = { a, _ ->
                        if (a == PetAct.CUDDLE || a == PetAct.HI) scope.launch {
                            hearts.snapTo(0f)
                            hearts.animateTo(1f, tween(if (a == PetAct.CUDDLE) 2600 else 1500, easing = Motion.easeOut))
                        }
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .semantics { contentDescription = told }
                .pointerInput(Unit) {
                    detectTapGestures { p -> view?.play(listOf(PetAct.HI, PetAct.HOP, PetAct.SPIN).random(), if (p.x < size.width / 2f) 0 else 1) }
                },
            update = { it.show(pets, quiet) },
        )
        val p = hearts.value
        if (p < 1f) {
            for (i in -1..1) {
                Text(
                    "❤",
                    color = LdColors.primary.copy(alpha = 1f - p),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .graphicsLayer {
                            translationY = 110.dp.toPx() - p * 90.dp.toPx()
                            translationX = i * 36.dp.toPx() + sin(p * PI.toFloat() * 2f + i) * 8.dp.toPx()
                            scaleX = 0.7f + 0.6f * p
                            scaleY = scaleX
                        },
                    style = androidx.compose.material3.MaterialTheme.typography.headlineSmall,
                )
            }
        }
        StreakBadge(streak, Modifier.align(Alignment.TopCenter))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0..1) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .then(if (i == 0) Modifier.clickable(onClickLabel = stringResource(R.string.pet_rename), onClick = onRename) else Modifier)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (i == 0) mine else theirs, maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, color = LdColors.colors.ink)
                if (i == 0) androidx.compose.material3.Icon(Lu.Pencil, null, Modifier.size(14.dp), tint = LdColors.colors.inkMuted)
            }
        }
    }
    if (!sad) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            for ((act, label) in listOf(PetAct.HI to R.string.pet_act_hi, PetAct.DANCE to R.string.pet_act_dance, PetAct.CUDDLE to R.string.pet_act_cuddle, PetAct.SPIN to R.string.pet_act_spin)) {
                Text(
                    stringResource(label),
                    modifier = Modifier
                        .ldGlass(RoundedCornerShape(50), strong = true)
                        .clip(RoundedCornerShape(50))
                        .clickable { view?.play(act) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = LdColors.onGlass,
                )
            }
        }
    }
}

@Composable
private fun StreakCard(state: PetStore.State, partner: String) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(LdRadius.card)
    Row(
        Modifier
            .fillMaxWidth()
            .ldGlass(shape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Flame(lit = state.streak > 0, modifier = Modifier.size(56.dp), streak = state.streak)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (state.restorable > 0) {
                Text(
                    stringResource(R.string.pet_restore, state.restorable),
                    modifier = Modifier
                        .clickable { PetStore.restore(context) }
                        .ldGlass(RoundedCornerShape(50), strong = true)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                    color = LdColors.primary,
                )
                Text(
                    stringResource(R.string.pet_restore_help),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = LdColors.onGlassMuted,
                )
            }
            Text(
                if (state.streak == 1) {
                    stringResource(R.string.pet_streak_one)
                } else {
                    stringResource(R.string.pet_streak_n, state.streak)
                },
                style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                color = LdColors.onGlass,
            )
        }
    }
}

/** The three layers of a flame and its glow. */
private class FlameTone(val outer: List<Color>, val mid: List<Color>, val core: List<Color>, val glow: Color)

/** The fire changes colour every 10 days of streak: orange, red, pink, purple, blue, teal, green, then gold-white. */
private fun flameTone(streak: Int): FlameTone = when ((streak.coerceAtLeast(0) / 10) % 8) {
    0 -> FlameTone(
        listOf(Color(0xFFE5282A), Color(0xFFFF6A00), Color(0xFFFF9A00)),
        listOf(Color(0xFFFF8A00), Color(0xFFFFC21F), Color(0xFFFFD84D)),
        listOf(Color(0xFFFFE27A), Color(0xFFFFF7D6)), Color(0x66FF8A00),
    )
    1 -> FlameTone(
        listOf(Color(0xFF8E0B1B), Color(0xFFD7152B), Color(0xFFFF3B30)),
        listOf(Color(0xFFE5282A), Color(0xFFFF5A3C), Color(0xFFFF8A5B)),
        listOf(Color(0xFFFFB199), Color(0xFFFFE3D8)), Color(0x66E5282A),
    )
    2 -> FlameTone(
        listOf(Color(0xFFB3125F), Color(0xFFE8317F), Color(0xFFFF6FA9)),
        listOf(Color(0xFFFF4F97), Color(0xFFFF8FBF), Color(0xFFFFB3D2)),
        listOf(Color(0xFFFFD3E5), Color(0xFFFFF1F7)), Color(0x66FF4F97),
    )
    3 -> FlameTone(
        listOf(Color(0xFF4B1A9E), Color(0xFF7B3FE4), Color(0xFFA777FF)),
        listOf(Color(0xFF8E5BFF), Color(0xFFB896FF), Color(0xFFD3BEFF)),
        listOf(Color(0xFFE6DAFF), Color(0xFFF7F2FF)), Color(0x667B3FE4),
    )
    4 -> FlameTone(
        listOf(Color(0xFF0B3DB8), Color(0xFF1F6BFF), Color(0xFF5BA0FF)),
        listOf(Color(0xFF3A86FF), Color(0xFF7DB4FF), Color(0xFFAECFFF)),
        listOf(Color(0xFFD3E6FF), Color(0xFFF2F8FF)), Color(0x661F6BFF),
    )
    5 -> FlameTone(
        listOf(Color(0xFF00707A), Color(0xFF00B3B8), Color(0xFF3FE0D6)),
        listOf(Color(0xFF16C9C0), Color(0xFF6BEBE0), Color(0xFFA6F5EC)),
        listOf(Color(0xFFD2FBF6), Color(0xFFF1FFFD)), Color(0x6600B3B8),
    )
    6 -> FlameTone(
        listOf(Color(0xFF0F6B2E), Color(0xFF1FB455), Color(0xFF6BE08A)),
        listOf(Color(0xFF34D06A), Color(0xFF8BEFA6), Color(0xFFBDF7CC)),
        listOf(Color(0xFFDDFBE5), Color(0xFFF4FFF7)), Color(0x661FB455),
    )
    else -> FlameTone(
        listOf(Color(0xFFC79200), Color(0xFFFFC72C), Color(0xFFFFE27A)),
        listOf(Color(0xFFFFD84D), Color(0xFFFFF0A3), Color(0xFFFFF8CC)),
        listOf(Color(0xFFFFFFFF), Color(0xFFFFFDF2)), Color(0x66FFD84D),
    )
}

/** A flame drawn with gradients. Lit when a streak is alive, grey when it is not. */
@Composable
fun Flame(lit: Boolean, modifier: Modifier = Modifier, streak: Int = 0) {
    val tone = flameTone(streak)
    // It flickers for a few seconds when it appears and then rests: an endless flicker keeps the whole phone awake.
    val flicker = remember { Animatable(1f) }
    LaunchedEffect(lit, Motion.enabled) {
        if (!lit || !Motion.enabled) return@LaunchedEffect
        repeat(4) {
            flicker.animateTo(1.04f, tween(480, easing = Motion.easeInOut))
            flicker.animateTo(0.97f, tween(480, easing = Motion.easeInOut))
        }
        flicker.animateTo(1f, tween(400))
    }
    Canvas(modifier.graphicsLayer {
        scaleX = 1f + (flicker.value - 1f) * 0.6f
        scaleY = flicker.value
        transformOrigin = TransformOrigin(0.5f, 1f)
    }) {
        val w = size.width
        val h = size.height
        fun DrawScope.flame(path: Path, brush: Brush) = drawPath(path, brush)
        if (lit) {
            drawCircle(
                Brush.radialGradient(
                    listOf(tone.glow, Color.Transparent),
                    center = Offset(w / 2f, h * 0.66f),
                    radius = w * 0.7f,
                ),
                radius = w * 0.7f,
                center = Offset(w / 2f, h * 0.66f),
            )
        }
        val outer = Path().apply {
            moveTo(w * 0.52f, h * 0.02f)
            cubicTo(w * 0.60f, h * 0.22f, w * 0.90f, h * 0.38f, w * 0.88f, h * 0.65f)
            cubicTo(w * 0.87f, h * 0.86f, w * 0.70f, h * 0.99f, w * 0.50f, h * 0.99f)
            cubicTo(w * 0.30f, h * 0.99f, w * 0.13f, h * 0.86f, w * 0.12f, h * 0.65f)
            cubicTo(w * 0.11f, h * 0.50f, w * 0.20f, h * 0.40f, w * 0.29f, h * 0.31f)
            cubicTo(w * 0.30f, h * 0.44f, w * 0.38f, h * 0.50f, w * 0.44f, h * 0.48f)
            cubicTo(w * 0.40f, h * 0.30f, w * 0.43f, h * 0.14f, w * 0.52f, h * 0.02f)
            close()
        }
        val mid = Path().apply {
            moveTo(w * 0.50f, h * 0.30f)
            cubicTo(w * 0.58f, h * 0.46f, w * 0.78f, h * 0.56f, w * 0.76f, h * 0.74f)
            cubicTo(w * 0.75f, h * 0.90f, w * 0.63f, h * 0.98f, w * 0.50f, h * 0.98f)
            cubicTo(w * 0.37f, h * 0.98f, w * 0.25f, h * 0.90f, w * 0.24f, h * 0.74f)
            cubicTo(w * 0.23f, h * 0.62f, w * 0.34f, h * 0.55f, w * 0.40f, h * 0.48f)
            cubicTo(w * 0.42f, h * 0.58f, w * 0.46f, h * 0.60f, w * 0.48f, h * 0.58f)
            cubicTo(w * 0.46f, h * 0.46f, w * 0.47f, h * 0.38f, w * 0.50f, h * 0.30f)
            close()
        }
        val core = Path().apply {
            moveTo(w * 0.50f, h * 0.58f)
            cubicTo(w * 0.57f, h * 0.68f, w * 0.66f, h * 0.76f, w * 0.64f, h * 0.88f)
            cubicTo(w * 0.62f, h * 0.97f, w * 0.56f, h * 0.99f, w * 0.50f, h * 0.99f)
            cubicTo(w * 0.44f, h * 0.99f, w * 0.38f, h * 0.97f, w * 0.36f, h * 0.88f)
            cubicTo(w * 0.34f, h * 0.76f, w * 0.43f, h * 0.68f, w * 0.50f, h * 0.58f)
            close()
        }
        if (lit) {
            flame(outer, Brush.verticalGradient(tone.outer))
            flame(mid, Brush.verticalGradient(tone.mid))
            flame(core, Brush.verticalGradient(tone.core))
        } else {
            flame(outer, Brush.verticalGradient(listOf(Color(0xFF9B8F95), Color(0xFFB9AEB3))))
            flame(mid, Brush.verticalGradient(listOf(Color(0xFFB9AEB3), Color(0xFFCFC6CA))))
            flame(core, Brush.verticalGradient(listOf(Color(0xFFD9D2D5), Color(0xFFEDE8EA))))
        }
    }
}


/**
 * A small 3D pet that floats over the main screens. Drag it anywhere; when you let go it slides to the nearest side and
 * stays there. Tap it to open the pet page. The place it was left is remembered.
 *
 * BATTERY: between its little movements it is one still picture and nothing runs. Every 20 to 40 seconds it says hi or
 * hops for two seconds.
 * DATA-FLOW: none. The side and height are stored on this phone.
 */
@Composable
fun PetOverlay(onOpen: () -> Unit) {
    if (PetOverlayGate.hidden) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev by PetStore.changes.collectAsState()
    val state = remember(rev) { PetStore.state(context) }
    val stage = PetStage.of(state.streak)
    val sad = petIsSad(state)
    val look = remember(rev) { PetStore.look(context) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val petW = 78.dp
    val petH = 88.dp
    val wide = with(density) { petW.roundToPx() }
    val high = with(density) { petH.roundToPx() }
    var pic by remember { mutableStateOf<ImageBitmap?>(null) }
    val moving = Motion.enabled && !sad
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(look.skin, look.outfit, stage, sad, moving) {
        val core = look.forCore(stage, sad)
        withContext(Dispatchers.Default) {
            val buf = java.nio.ByteBuffer.allocateDirect(wide * high * 4)
            pic = PetPics.pets(core, wide, high, into = buf).asImageBitmap()
            if (!moving) return@withContext
            owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                withContext(Dispatchers.Default) {
                    while (true) {
                        delay(Random.nextLong(20_000L, 40_000L))
                        val act = if (Random.nextInt(3) == 0) PetAct.HOP else PetAct.HI
                        val start = System.nanoTime()
                        while (true) {
                            val t = (System.nanoTime() - start) / 1e9f
                            if (t >= act.seconds) break
                            pic = PetPics.pets(core, wide, high, act, t, buf).asImageBitmap()
                            delay(34L)
                        }
                        pic = PetPics.pets(core, wide, high, into = buf).asImageBitmap()
                    }
                }
            }
        }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        // Only my pet floats here. My partner's pet shows on the pet page when this one is tapped.
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        val pw = wide.toFloat()
        val ph = high.toFloat()
        val margin = with(density) { (-4).dp.toPx() }
        val top = with(density) { 120.dp.toPx() }
        val imePx = WindowInsets.ime.getBottom(density).toFloat()
        val bottom = with(density) { 200.dp.toPx() } + imePx
        val (side0, frac0) = remember { PetStore.overlayPos(context) }
        val x = remember { Animatable(if (side0 == 0) margin else wPx - pw - margin) }
        val y = remember { Animatable((frac0 * hPx).coerceIn(top, (hPx - bottom - ph).coerceAtLeast(top))) }
        // Keep the pet above the keyboard and the message bar.
        LaunchedEffect(imePx) {
            val limit = (hPx - bottom - ph).coerceAtLeast(top)
            if (y.value > limit) y.animateTo(limit, tween(200))
        }
        Box(
            Modifier
                .offset { IntOffset(x.value.toInt(), y.value.toInt()) }
                .size(petW, petH)
                .pointerInput(wPx, hPx) {
                    detectDragGestures(
                        onDragEnd = {
                            val toRight = x.value + pw / 2f > wPx / 2f
                            val targetX = if (toRight) wPx - pw - margin else margin
                            scope.launch { x.animateTo(targetX, spring(0.7f, Spring.StiffnessMedium)) }
                            PetStore.saveOverlayPos(context, if (toRight) 1 else 0, y.value / hPx)
                        },
                    ) { change, drag ->
                        change.consume()
                        scope.launch {
                            x.snapTo((x.value + drag.x).coerceIn(0f, wPx - pw))
                            y.snapTo((y.value + drag.y).coerceIn(top, (hPx - bottom - ph).coerceAtLeast(top)))
                        }
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.pet_title),
                    onClick = onOpen,
                ),
        ) {
            Canvas(Modifier.fillMaxSize()) { pic?.let { drawImage(it) } }
            StreakBadge(
                state.streak,
                Modifier.align(Alignment.TopCenter).offset(y = petH * ((1.05f - stage.tall) * 0.80f) - 14.dp),
                small = true,
            )
        }
    }
}

/** Flame and the day count, shown on the pet when a streak is alive. Hidden at zero. */
@Composable
fun StreakBadge(streak: Int, modifier: Modifier = Modifier, small: Boolean = false) {
    if (streak <= 0) return
    Row(
        // The floating pet is narrower than the badge: let the badge size itself and never wrap.
        modifier
            .wrapContentSize(unbounded = true)
            .ldGlass(RoundedCornerShape(50))
            .padding(horizontal = if (small) 5.dp else 8.dp, vertical = if (small) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Flame(lit = true, modifier = Modifier.size(if (small) 16.dp else 24.dp), streak = streak)
        Text(
            "$streak",
            style = if (small) {
                androidx.compose.material3.MaterialTheme.typography.labelMedium
            } else {
                androidx.compose.material3.MaterialTheme.typography.titleMedium
            },
            color = LdColors.onGlass,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Lets a full-screen sheet (photo preview, editor) hide the floating pet while it is open. */
object PetOverlayGate {
    var hidden by mutableStateOf(false)
}

/** "Baby · a teen in 5 days 🔥" under the pets. */
@Composable
private fun PetStageLine(streak: Int) {
    val stage = PetStage.of(streak)
    val next = stage.next
    val text = if (next == null) {
        stringResource(R.string.pet_stage_last, stringResource(stage.label))
    } else {
        val days = next.minDays - streak
        pluralStringResource(R.plurals.pet_stage_next, days, stringResource(stage.label), stringResource(next.label).lowercase(), days)
    }
    Text(
        text,
        modifier = Modifier.fillMaxWidth(),
        textAlign = TextAlign.Center,
        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
        color = LdColors.colors.inkMuted,
    )
}

/** True when the pet should look cold and sad: not both of you have messaged today. */
fun petIsSad(state: PetStore.State): Boolean = !(state.mineToday && state.theirsToday)

/** One wearable. [slot] 0 head, 1 face, 2 neck, 3 back or hand. The core draws it; [id] is its number there. */
internal class PetItem(val id: Int, val slot: Int, val label: Int)

/** Everything the wardrobe offers. Numbers are never used again for something else: the partner's phone knows them. */
internal val petWardrobe = listOf(
    PetItem(1, 0, R.string.acc_crown),
    PetItem(9, 0, R.string.acc_flowercrown),
    PetItem(13, 0, R.string.acc_headphones),
    PetItem(14, 0, R.string.acc_hairbow),
    PetItem(10, 0, R.string.acc_beanie),
    PetItem(28, 0, R.string.acc_wizard),
    PetItem(29, 0, R.string.acc_strawberry),
    PetItem(11, 0, R.string.acc_halo),
    PetItem(3, 0, R.string.acc_cap),
    PetItem(2, 0, R.string.acc_tophat),
    PetItem(15, 1, R.string.acc_roundglasses),
    PetItem(5, 1, R.string.acc_heartglasses),
    PetItem(24, 1, R.string.acc_starglasses),
    PetItem(4, 1, R.string.acc_sunglasses),
    PetItem(7, 2, R.string.acc_scarf),
    PetItem(6, 2, R.string.acc_bowtie),
    PetItem(26, 2, R.string.acc_pearls),
    PetItem(18, 2, R.string.acc_bellcollar),
    PetItem(30, 2, R.string.acc_bandana),
    PetItem(19, 3, R.string.acc_cape),
    PetItem(31, 3, R.string.acc_wings),
    PetItem(32, 3, R.string.acc_butterfly),
    PetItem(33, 3, R.string.acc_backpack),
    PetItem(20, 3, R.string.acc_balloon),
    PetItem(27, 3, R.string.acc_rose),
    PetItem(21, 3, R.string.acc_wand),
    PetItem(8, 3, R.string.acc_guitar),
)

/** The wardrobe: one shelf at a time. Tap an item to wear it, tap again to take it off. */
@Composable
private fun Wardrobe(look: PetStore.Look, onToggle: (PetItem) -> Unit) {
    var shelf by rememberSaveable { mutableStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(R.string.pet_wear_head, R.string.pet_wear_face, R.string.pet_wear_neck, R.string.pet_wear_back).forEachIndexed { i, label ->
                val on = i == shelf
                Text(
                    stringResource(label),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .then(if (on) Modifier.background(LdColors.primary) else Modifier.ldGlass(RoundedCornerShape(50)))
                        .clickable { shelf = i }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = if (on) Color.White else LdColors.onGlass,
                )
            }
        }
        androidx.compose.foundation.lazy.LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val shown = petWardrobe.filter { it.slot == shelf }
            items(shown.size, key = { shown[it].id }) { i ->
                val item = shown[i]
                val worn = look.outfit.getOrNull(item.slot) == item.id
                val shape = RoundedCornerShape(LdRadius.card)
                Column(
                    Modifier
                        .ldGlass(shape)
                        .border(if (worn) 2.dp else 0.dp, if (worn) LdColors.primary else Color.Transparent, shape)
                        .clip(shape)
                        .clickable { onToggle(item) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val art by androidx.compose.runtime.produceState<ImageBitmap?>(null, item.id) {
                        value = withContext(Dispatchers.Default) { PetPics.item(item.id) }
                    }
                    Box(Modifier.size(72.dp, 60.dp)) {
                        art?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize()) }
                    }
                    Text(stringResource(item.label), maxLines = 1, style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted)
                }
            }
        }
        Text(
            stringResource(R.string.pet_wear_note),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = LdColors.colors.inkMuted,
        )
    }
}
