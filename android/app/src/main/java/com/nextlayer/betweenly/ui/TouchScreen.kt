package com.nextlayer.betweenly.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.sp
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.Touch
import com.nextlayer.betweenly.TouchFx
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.AppScope
import kotlinx.coroutines.isActive
import androidx.compose.runtime.rememberUpdatedState
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One expanding ring. [mine] rings are rose; a partner's are pale. */
private class Ring(val mine: Boolean) {
    val p = Animatable(0f)
}

/** One press in the rhythm. [end] is -1 while the finger is still down. */
private class Press(val start: Long, val end: Long)

private const val ST_IDLE = 0
private const val ST_WAIT = 1
private const val ST_SENT = 2
private const val ST_FAILED = 3
private const val ST_SENDING = 4

/**
 * Touch: press and release the heart in the rhythm of a heartbeat (or hold it) and your partner's
 * phone vibrates with the same rhythm. The heart beats with your presses, rings spread from each
 * tap, and a strip shows the rhythm you tapped. When your partner sends one while this screen is
 * open, their heartbeat plays back as pulses.
 *
 * DATA-FLOW: the rhythm only (numbers), encrypted, to the partner via the relay with a wake ping,
 * through [Touch.send]. The partner's pulse comes from [TouchFx], in memory, never stored.
 */
@Composable
fun TouchScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val partner = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }

    val rings = remember { mutableStateListOf<Ring>() }
    val beat = remember { Animatable(1f) }
    val mineK = remember { Animatable(0f) }
    val theirK = remember { Animatable(0f) }
    val arc = remember { Animatable(0f) }
    val trace = remember { mutableStateListOf<Press>() }
    val steps = remember { mutableListOf<Long>() }
    var status by remember { mutableIntStateOf(ST_IDLE) }
    var down by remember { mutableStateOf(false) }
    var partnerOn by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(0L) }
    var kissMode by remember { mutableStateOf(false) }
    val kissNow = rememberUpdatedState(kissMode)
    val kissJob = remember { arrayOfNulls<Job>(1) }
    val kissUntil by TouchFx.kissUntil.collectAsState()
    val partnerKissPos by TouchFx.kissPos.collectAsState()
    var myKiss by remember { mutableStateOf<Offset?>(null) }
    var areaSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(kissUntil) {
        while (kissUntil > System.currentTimeMillis()) {
            clock = System.currentTimeMillis()
            delay(250)
        }
        clock = System.currentTimeMillis()
    }
    val partnerKissing = kissUntil > clock
    // Fast refresh while this screen is open, so a live kiss arrives within about a second.
    LaunchedEffect(Unit) {
        while (isActive) {
            try {
                // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                Inbox.process(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(1_000L)
        }
    }
    val holder = remember { arrayOf<Job?>(null, null) }
    val heldRef = remember { BooleanArray(1) }

    DisposableEffect(Unit) {
        onDispose {
            if (heldRef[0]) Touch.hold(context, false)
            if (kissJob[0] != null) {
                kissJob[0]?.cancel()
                AppScope.scope.launch { Touch.sendKiss(context.applicationContext, false, wake = false) }
            }
        }
    }
    LaunchedEffect(down) {
        while (down) {
            withFrameNanos { nowMs = System.currentTimeMillis() }
        }
    }

    fun ring(mine: Boolean) {
        if (rings.size > 8) return
        val r = Ring(mine)
        rings.add(r)
        scope.launch {
            r.p.animateTo(1f, Motion.tween(900))
            rings.remove(r)
        }
    }

    fun pulseUp(mine: Boolean) {
        ring(mine)
        scope.launch { beat.animateTo(if (mine) 1.14f else 1.1f, Motion.spring(Spring.DampingRatioNoBouncy, Spring.StiffnessHigh)) }
        scope.launch { (if (mine) mineK else theirK).animateTo(1f, Motion.tween(110)) }
    }

    fun pulseDown(mine: Boolean) {
        scope.launch { beat.animateTo(1f, Motion.spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium)) }
        scope.launch { (if (mine) mineK else theirK).animateTo(0f, Motion.tween(420)) }
    }

    LaunchedEffect(partnerKissing) {
        if (partnerKissing) {
            while (isActive) {
                pulseUp(false)
                delay(450)
                pulseDown(false)
                delay(450)
            }
        }
    }

    // A partner's heartbeat, played as pulses while this screen is open.
    LaunchedEffect(Unit) {
        TouchFx.incoming.collect { t ->
            holder[1]?.cancel()
            holder[1] = launch {
                partnerOn = true
                var i = 0
                while (i < t.size) {
                    delay(t[i].coerceIn(0L, 3_000L))
                    val press = t.getOrElse(i + 1) { 140L }.coerceIn(60L, 2_500L)
                    pulseUp(false)
                    delay(press)
                    pulseDown(false)
                    i += 2
                }
                delay(700)
                partnerOn = false
            }
        }
    }

    fun scheduleSend() {
        holder[0]?.cancel()
        holder[0] = scope.launch {
            status = ST_WAIT
            arc.snapTo(0f)
            launch { arc.animateTo(1f, Motion.tween(1_200, LinearEasing)) }
            delay(1_200)
            val toSend = steps.toList()
            steps.clear()
            status = ST_SENDING
            val ok = withContext(NonCancellable) {
                // DATA-FLOW: the rhythm of my presses (numbers only), encrypted, to my partner.
                try { Touch.send(context.applicationContext, toSend) } catch (_: Exception) { false }
            }
            ensureActive()
            arc.snapTo(0f)
            status = if (ok) ST_SENT else ST_FAILED
        }
    }

    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        initialValue = 1f,
        targetValue = if (Motion.enabled) 1.025f else 1f,
        animationSpec = infiniteRepeatable(tween(1_600), RepeatMode.Reverse),
        label = "breathK",
    )

    FeatureScaffold(stringResource(R.string.touch_title), onBack) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SettingsSegmented(
                options = listOf(stringResource(R.string.touch_mode_heart), stringResource(R.string.touch_mode_kiss)),
                selectedIndex = if (kissMode) 1 else 0,
                onSelect = { kissMode = it == 1 },
            )
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Crossfade(partnerOn || partnerKissing, animationSpec = Motion.tween(180), label = "topline") { on ->
                    Text(
                        if (partnerKissing) stringResource(R.string.touch_partner_kiss, partner)
                        else if (on) stringResource(R.string.touch_partner_pulse, partner)
                        else if (kissMode) stringResource(R.string.touch_kiss_hint)
                        else stringResource(R.string.touch_hint),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (on) LdColors.glow else LdColors.colors.inkMuted,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            val heartCd = stringResource(R.string.touch_heart_cd)
            Box(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 360.dp)
                    .aspectRatio(1f)
                    .onSizeChanged { areaSize = it }
                    .semantics { contentDescription = heartCd; role = Role.Button }
                    .pointerInput(Unit) {
                        var lastUp = 0L
                        awaitEachGesture {
                            val first = awaitFirstDown()
                            if (kissNow.value) {
                                // Live kiss: tell my partner now, keep telling them while I hold, and tell them when I let go.
                                down = true
                                heldRef[0] = true
                                Touch.hold(context, true)
                                pulseUp(true)
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                myKiss = Offset(first.position.x / w, first.position.y / h)
                                kissJob[0]?.cancel()
                                kissJob[0] = scope.launch {
                                    var firstSend = true
                                    var lastSent: Offset? = null
                                    var lastAt = 0L
                                    while (isActive) {
                                        val at = myKiss
                                        val now = System.currentTimeMillis()
                                        val moved = at != null && lastSent.let { l -> l == null || (at - l).getDistance() > 0.02f }
                                        // Send at once on the first touch and on movement (at most five a second);
                                        // otherwise repeat every 1.5 s so the kiss stays alive.
                                        if (firstSend || (moved && now - lastAt >= 200L) || now - lastAt >= 1_500L) {
                                            Touch.sendKiss(context.applicationContext, true, wake = firstSend, x = at?.x ?: -1f, y = at?.y ?: -1f)
                                            firstSend = false
                                            lastSent = at
                                            lastAt = now
                                        }
                                        delay(60L)
                                    }
                                }
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull() ?: break
                                    if (!ch.pressed) break
                                    myKiss = Offset((ch.position.x / w).coerceIn(0f, 1f), (ch.position.y / h).coerceIn(0f, 1f))
                                    ch.consume()
                                }
                                myKiss = null
                                down = false
                                heldRef[0] = false
                                Touch.hold(context, false)
                                pulseDown(true)
                                kissJob[0]?.cancel()
                                kissJob[0] = null
                                scope.launch(NonCancellable) { Touch.sendKiss(context.applicationContext, false, wake = false) }
                                return@awaitEachGesture
                            }
                            holder[0]?.cancel()
                            val t0 = System.currentTimeMillis()
                            if (steps.isEmpty()) trace.clear()
                            status = ST_IDLE
                            val gap = if (steps.isEmpty()) 0L else t0 - lastUp
                            val track = steps.size < 38
                            if (track) trace.add(Press(t0, -1L))
                            nowMs = t0
                            down = true
                            heldRef[0] = true
                            Touch.hold(context, true)
                            pulseUp(true)
                            waitForUpOrCancellation()
                            val t1 = System.currentTimeMillis()
                            down = false
                            heldRef[0] = false
                            Touch.hold(context, false)
                            lastUp = t1
                            if (track) {
                                trace[trace.lastIndex] = Press(t0, t1)
                                steps.add(gap)
                                steps.add(t1 - t0)
                            }
                            pulseDown(true)
                            if (steps.isNotEmpty()) scheduleSend()
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    drawHeartScene(
                        beat = beat.value * breath,
                        mine = mineK.value,
                        theirs = theirK.value,
                        rings = rings,
                        sendArc = if (status == ST_WAIT) arc.value else 0f,
                    )
                }
                // Lips where the kiss is: under my finger, and where my partner's finger is on their screen.
                val lipSize = 56.dp
                val density = androidx.compose.ui.platform.LocalDensity.current
                val lipPx = with(density) { lipSize.roundToPx() }
                if (areaSize.width > 0) {
                    val mine = myKiss
                    if (kissMode && mine != null) {
                        Text(
                            "\uD83D\uDC8B",
                            fontSize = 44.sp,
                            modifier = Modifier
                                .offset { androidx.compose.ui.unit.IntOffset((mine.x * areaSize.width - lipPx / 2f).toInt(), (mine.y * areaSize.height - lipPx / 2f).toInt()) }
                                .graphicsLayer { scaleX = 1f + 0.12f * beat.value; scaleY = 1f + 0.12f * beat.value },
                        )
                    }
                    val theirs = partnerKissPos
                    if (partnerKissing && theirs != null) {
                        Text(
                            "\uD83D\uDC8B",
                            fontSize = 44.sp,
                            modifier = Modifier
                                .offset { androidx.compose.ui.unit.IntOffset((theirs.x * areaSize.width - lipPx / 2f).toInt(), (theirs.y * areaSize.height - lipPx / 2f).toInt()) }
                                .graphicsLayer { scaleX = 1f + 0.12f * beat.value; scaleY = 1f + 0.12f * beat.value },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .ldGlass(RoundedCornerShape(LdRadius.card)),
                contentAlignment = Alignment.Center,
            ) {
                RhythmTrace(trace, nowMs, Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp))
                if (trace.isEmpty()) {
                    Text(
                        stringResource(R.string.touch_trace_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = LdColors.onGlassMuted,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Crossfade(status, animationSpec = Motion.tween(200), label = "status") { st ->
                    when (st) {
                        ST_SENT -> StatusPill(stringResource(R.string.touch_sent_to, partner), good = true)
                        ST_FAILED -> StatusPill(stringResource(R.string.touch_failed), good = false)
                        ST_SENDING, ST_WAIT -> Text(
                            stringResource(R.string.touch_sending),
                            style = MaterialTheme.typography.labelLarge,
                            color = LdColors.colors.inkMuted,
                        )
                        else -> Spacer(Modifier.height(1.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, good: Boolean) {
    Row(
        Modifier
            .heightIn(min = 40.dp)
            .ldGlass(RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (good) LuIcon(Lu.Check, null, tint = LdColors.success, size = 18.dp)
        Text(text, style = MaterialTheme.typography.labelLarge, color = LdColors.onGlass)
    }
}

/** The rhythm tapped so far: one rounded bar per press, spaced by the gaps. */
@Composable
private fun RhythmTrace(presses: List<Press>, nowMs: Long, modifier: Modifier) {
    Canvas(modifier) {
        val mid = size.height / 2f
        drawLine(
            Color.White.copy(alpha = 0.12f),
            Offset(0f, mid),
            Offset(size.width, mid),
            strokeWidth = 1.dp.toPx(),
            cap = StrokeCap.Round,
        )
        if (presses.isEmpty()) return@Canvas
        val first = presses.first().start
        val last = presses.last()
        val tEnd = maxOf(if (last.end > 0L) last.end else nowMs, last.start + 150L)
        val span = maxOf(tEnd - first, 1_800L).toFloat()
        val barMin = 8.dp.toPx()
        presses.forEach { p ->
            val end = if (p.end > 0L) p.end else maxOf(nowMs, p.start + 100L)
            val x = (p.start - first) / span * size.width
            val w = maxOf((end - p.start) / span * size.width, barMin)
            val left = minOf(x, size.width - w)
            val h = size.height * 0.72f
            val corner = CornerRadius(barMin / 2f, barMin / 2f)
            drawRoundRect(
                LdColors.glow.copy(alpha = 0.28f),
                Offset(left - 3.dp.toPx(), mid - h / 2f - 3.dp.toPx()),
                Size(w + 6.dp.toPx(), h + 6.dp.toPx()),
                CornerRadius(barMin, barMin),
            )
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0xFFFF8FA3), LdColors.primary), startY = mid - h / 2f, endY = mid + h / 2f),
                Offset(left, mid - h / 2f),
                Size(w, h),
                corner,
            )
        }
    }
}

private fun heartPath(left: Float, top: Float, w: Float, h: Float): Path = Path().apply {
    fun x(u: Float) = left + u * w
    fun y(v: Float) = top + v * h
    moveTo(x(0.5f), y(0.95f))
    cubicTo(x(0.10f), y(0.66f), x(0f), y(0.46f), x(0f), y(0.29f))
    cubicTo(x(0f), y(0.11f), x(0.13f), y(0f), x(0.28f), y(0f))
    cubicTo(x(0.40f), y(0f), x(0.47f), y(0.06f), x(0.5f), y(0.17f))
    cubicTo(x(0.53f), y(0.06f), x(0.60f), y(0f), x(0.72f), y(0f))
    cubicTo(x(0.87f), y(0f), x(1f), y(0.11f), x(1f), y(0.29f))
    cubicTo(x(1f), y(0.46f), x(0.90f), y(0.66f), x(0.5f), y(0.95f))
    close()
}

/**
 * The glowing heart: outer glow, expanding rings, a body shaded like a lit sphere, a glossy inner
 * highlight and a rim light. [mine] and [theirs] are 0..1 intensities of a press from either phone.
 */
private fun DrawScope.drawHeartScene(
    beat: Float,
    mine: Float,
    theirs: Float,
    rings: List<Ring>,
    sendArc: Float,
) {
    val w = size.width
    val c = center
    val hw = w * 0.56f
    val hh = hw * 0.95f
    val left = c.x - hw / 2f
    val top = c.y - hh * 0.52f

    // Outer glow, brighter while pressed.
    val glowR = w * (0.50f + 0.06f * mine + 0.05f * theirs) * beat
    drawCircle(
        Brush.radialGradient(
            0f to LdColors.glow.copy(alpha = 0.30f + 0.38f * mine),
            0.55f to LdColors.primary.copy(alpha = 0.12f + 0.14f * mine),
            1f to Color.Transparent,
            center = c,
            radius = glowR,
        ),
        radius = glowR,
        center = c,
    )
    if (theirs > 0f) {
        drawCircle(
            Brush.radialGradient(
                0f to Color(0xFFFFE3E7).copy(alpha = 0.42f * theirs),
                1f to Color.Transparent,
                center = c,
                radius = w * 0.5f,
            ),
            radius = w * 0.5f,
            center = c,
        )
    }

    // Ripple rings.
    rings.forEach { r ->
        val p = r.p.value
        val rad = hw * 0.42f + (w * 0.5f - hw * 0.42f) * p
        val col = if (r.mine) LdColors.glow else Color(0xFFFFE3E7)
        drawCircle(col.copy(alpha = (1f - p) * 0.55f), rad, c, style = Stroke(width = (5.dp.toPx() * (1f - p)).coerceAtLeast(1.dp.toPx())))
    }

    // Floor glow under the heart.
    drawOval(
        Brush.radialGradient(
            0f to LdColors.primary.copy(alpha = 0.34f),
            1f to Color.Transparent,
            center = Offset(c.x, top + hh * 1.04f),
            radius = hw * 0.5f,
        ),
        topLeft = Offset(c.x - hw * 0.5f, top + hh * 0.98f),
        size = Size(hw, hh * 0.16f),
    )

    if (sendArc > 0f) {
        val r = w * 0.47f
        drawArc(
            Color.White.copy(alpha = 0.55f),
            startAngle = -90f,
            sweepAngle = 360f * sendArc,
            useCenter = false,
            topLeft = Offset(c.x - r, c.y - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
        )
    }

    scale(beat, c) {
        val path = heartPath(left, top, hw, hh)
        // Body: a lit sphere, light from the upper left.
        drawPath(
            path,
            Brush.radialGradient(
                0f to Color(0xFFFF9BAD),
                0.38f to Color(0xFFFF4263),
                0.78f to LdColors.primary,
                1f to Color(0xFF8E0F2B),
                center = Offset(left + hw * 0.36f, top + hh * 0.28f),
                radius = hw * 0.95f,
            ),
        )
        // Depth at the bottom.
        drawPath(
            path,
            Brush.verticalGradient(
                0.45f to Color.Transparent,
                1f to Color(0xFF3A0010).copy(alpha = 0.5f),
                startY = top,
                endY = top + hh,
            ),
        )
        if (mine > 0f || theirs > 0f) drawPath(path, Color.White.copy(alpha = 0.12f * maxOf(mine, theirs)))
        // Glossy highlight on the upper left lobe.
        rotate(-28f, Offset(left + hw * 0.24f, top + hh * 0.2f)) {
            drawOval(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = 0.85f),
                    1f to Color.Transparent,
                    center = Offset(left + hw * 0.24f, top + hh * 0.2f),
                    radius = hw * 0.16f,
                ),
                topLeft = Offset(left + hw * 0.1f, top + hh * 0.11f),
                size = Size(hw * 0.28f, hw * 0.17f),
            )
        }
        drawCircle(Color.White.copy(alpha = 0.7f), hw * 0.022f, Offset(left + hw * 0.17f, top + hh * 0.2f))
        // A faint second glint on the right lobe.
        drawCircle(Color.White.copy(alpha = 0.16f), hw * 0.05f, Offset(left + hw * 0.78f, top + hh * 0.18f))
        // Rim light.
        drawPath(
            path,
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.6f),
                0.5f to Color.Transparent,
                1f to Color(0xFFFF5C76).copy(alpha = 0.4f),
                start = Offset(left, top),
                end = Offset(left + hw, top + hh),
            ),
            style = Stroke(width = 2.dp.toPx()),
        )
    }
}
