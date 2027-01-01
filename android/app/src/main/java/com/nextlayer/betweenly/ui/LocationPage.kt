package com.nextlayer.betweenly.ui

import androidx.compose.ui.semantics.selected
import androidx.lifecycle.repeatOnLifecycle
import android.content.Intent
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.BatteryUpdates
import com.nextlayer.betweenly.LocationSharing
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.RingController
import com.nextlayer.betweenly.RingState
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.UpdatePrompt
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** About fifteen streets across on a phone. */
private const val HOME_ZOOM = 14.6f

/**
 * Where my partner is: the map edge to edge, and one sheet over it. Pulled down, the sheet shows who,
 * when and how far, and the four things to do. Pulled up, it adds battery, their time, the speed alert
 * and my own sharing. The Location tab and the full page opened from a notification are this same page.
 *
 * DATA-FLOW: distance and my own pin read this phone's last fix and send nothing. Map squares: [MapFiles].
 * Ping, ring, battery refresh, the speed alert and the sharing switches send encrypted messages.
 */
@Composable
internal fun LocationPage(onBack: (() -> Unit)?, insets: PaddingValues) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val revision by Store.changes.collectAsState()
    val now = rememberNow()
    val loc = remember(revision) { Store.partnerLoc(context) }
    val sharing = remember(revision) { Store.partnerSharing(context) }
    val name = remember(revision) { Store.partnerName(context).ifBlank { context.getString(R.string.partner_fallback) } }
    val face = rememberFace(revision) { Store.partnerAvatar(context) }
    val myFace = rememberFace(revision) { Store.myAvatar(context) }
    val myInitial = remember(revision) { initialOf(Store.myName(context)) }
    val lat = loc?.lat
    val lon = loc?.lon
    val live = sharing && loc?.live == true
    val phoneOff = remember(revision) { sharing && Store.partnerLocOff(context) }
    var me by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    LaunchedEffect(lat, lon) { me = withContext(Dispatchers.IO) { quietFix(context) } }
    LaunchedEffect(Unit) { RingController.ensure(context) }
    val meters = me?.let { m -> if (lat != null && lon != null) metersBetween(m.first, m.second, lat, lon) else null }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullH = constraints.maxHeight.toFloat()
        val top = with(density) { insets.calculateTopPadding().toPx() }
        val bottom = with(density) { insets.calculateBottomPadding().toPx() }
        val sheet = remember { SheetState() }
        val hasPlace = lat != null && lon != null
        val map = if (lat != null && lon != null) rememberMapState(lat, lon, 14.15f) else null

        if (map != null && lat != null && lon != null) {
            MapStatusIcons()
            // The pin glides from the old place to the new one, and the map goes with it unless the person moved the map.
            val spot = remember { mutableStateOf(mapX(lon) to mapY(lat)) }
            var opened by remember { mutableStateOf(false) }
            LaunchedEffect(map) {
                snapshotFlow { sheet.visible }.collect { map.coverBottom = it + bottom; map.coverTop = top }
            }
            LaunchedEffect(lat, lon) {
                val to = mapX(lon) to mapY(lat)
                val from = spot.value
                if (!opened) {
                    opened = true
                    spot.value = to
                    withTimeoutOrNull(1_500) { snapshotFlow { map.size.width > 0 && sheet.ready }.first { it } }
                    map.flyTo(to.first, to.second, HOME_ZOOM)
                } else {
                    val jump = hypot(to.first - from.first, to.second - from.second) * 40_075_016.0 * cos(Math.toRadians(lat))
                    if (!Motion.enabled || jump > 5_000) {
                        spot.value = to
                    } else launch {
                        Animatable(0f).animateTo(1f, tween(1200, easing = Motion.easeInOut)) {
                            spot.value = (from.first + (to.first - from.first) * value) to (from.second + (to.second - from.second) * value)
                        }
                    }
                    if (!map.free) map.flyTo(to.first, to.second, map.cam.zoom)
                }
            }
            LoveMap(map, Modifier.fillMaxSize(), onTap = { scope.launch { sheet.settle(open = false) } }) {
                val mine = me
                if (mine != null && meters != null && meters > 60) {
                    LoveThread(map, { spot.value }, mapX(mine.second) to mapY(mine.first))
                    MapPin(map, mapX(mine.second), mapY(mine.first)) { FaceDot(myFace, myInitial, 34.dp, Color.White) }
                }
                MapPin(map, spot.value.first, spot.value.second) { AccuracyGlow(map, loc.acc ?: 0f, lat) }
                MapPin(map, spot.value.first, spot.value.second, anchorY = 1f) {
                    PartnerPin(face, name, live, sharing) {
                        map.free = false
                        scope.launch { map.flyTo(mapX(lon), mapY(lat), 16.6f) }
                    }
                }
            }
            MapScrim(top)
        } else {
            Waiting(name, sharing, loc != null, Modifier.padding(insets).padding(bottom = 300.dp))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = insets.calculateTopPadding()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (onBack != null) GlassIconButton(onClick = onBack, icon = Lu.ArrowLeft, description = stringResource(R.string.back), solid = true)
            Column(Modifier.weight(1f).padding(horizontal = if (onBack != null) 8.dp else 0.dp)) {
                val offer by UpdatePrompt.info.collectAsState()
                if (onBack == null) offer?.let { UpdateBanner(it) }
                if (hasPlace && !sharing) {
                    Text(
                        stringResource(
                            R.string.location_off_last,
                            if ((loc?.lastSeen ?: 0L) > 0L) lastSeenPhrase(context, loc!!.lastSeen, now) else stringResource(R.string.no_update_yet),
                        ),
                        Modifier.ldGlass(RoundedCornerShape(LdRadius.tile), solid = true).padding(horizontal = 14.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LdColors.onGlass,
                    )
                }
            }
        }

        // Round map buttons ride on the top edge of the sheet.
        if (map != null && lat != null && lon != null) {
            // Side by side, so the pet at the edge of the screen stays above them.
            Row(
                Modifier.align(Alignment.BottomEnd)
                    .graphicsLayer { translationY = -(bottom + sheet.visible.coerceAtMost(fullH * 0.6f)); alpha = 1f - sheet.openness * 1.6f }
                    .padding(end = 14.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val mine = me
                if (mine != null && meters != null && meters > 60) {
                    GlassIconButton(
                        onClick = {
                            val ax = mapX(mine.second)
                            val ay = mapY(mine.first)
                            val bx = mapX(lon)
                            val by = mapY(lat)
                            var mid = (ax + bx) / 2
                            if (kotlin.math.abs(ax - bx) > 0.5) mid += 0.5
                            map.free = true
                            scope.launch {
                                sheet.settle(open = false)
                                map.flyTo(mid, (ay + by) / 2, map.fitZoom(ax, ay, bx, by, with(density) { 88.dp.toPx() }))
                            }
                        },
                        icon = Lu.Users, description = stringResource(R.string.map_both), solid = true,
                    )
                }
                AnimatedVisibility(
                    map.free,
                    enter = fadeIn(Motion.tween(Motion.MED)) + scaleIn(Motion.tween(Motion.MED), initialScale = 0.7f),
                    exit = fadeOut(Motion.tween(Motion.FAST)) + scaleOut(Motion.tween(Motion.FAST), targetScale = 0.7f),
                ) {
                    GlassIconButton(
                        onClick = {
                            map.free = false
                            scope.launch { map.flyTo(mapX(lon), mapY(lat), HOME_ZOOM) }
                        },
                        icon = Lu.LocateFixed, description = stringResource(R.string.recenter), solid = true,
                    )
                }
            }
            Text(
                stringResource(R.string.map_attribution),
                Modifier.align(Alignment.BottomStart)
                    .graphicsLayer { translationY = -(bottom + sheet.visible); alpha = 1f - sheet.openness }
                    .padding(start = 16.dp, end = 80.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = LdColors.colors.ink.copy(alpha = 0.62f),
            )
        }

        // The strip under the sheet, behind the dock or the gesture bar, so the sheet reaches the edge of the glass.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(insets.calculateBottomPadding() + 1.dp).background(sheetFill()))
        PageSheet(sheet, fullH - top - bottom, Modifier.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding()), peek = {
            val seen = if (loc == null || loc.lastSeen <= 0L) stringResource(R.string.no_update_yet) else lastSeenPhrase(context, loc.lastSeen, now)
            val status = when {
                phoneOff -> stringResource(R.string.loc_phone_off)
                live -> stringResource(R.string.home_sharing_live)
                sharing -> stringResource(R.string.sharing_on)
                loc != null -> stringResource(R.string.sharing_paused)
                else -> stringResource(R.string.no_location_yet)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FaceDot(face, initialOf(name), 52.dp, if (sharing) LdColors.primary else LdColors.onGlassMuted)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, color = LdColors.onGlass, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) LdColors.success else if (sharing) LdColors.glow else LdColors.onGlassMuted))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            status,
                            style = MaterialTheme.typography.bodyMedium, color = LdColors.onGlassMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (meters != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        if (meters < 60) {
                            Text(stringResource(R.string.map_together), style = MaterialTheme.typography.titleMedium, color = LdColors.glow, maxLines = 1)
                        } else {
                            Text(distanceText(context, meters), style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), color = LdColors.onGlass, maxLines = 1)
                            Text(stringResource(R.string.map_apart), style = MaterialTheme.typography.labelMedium, color = LdColors.onGlassMuted, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val ask = rememberBatteryAsk()
                val bat = loc?.bat ?: -1
                val batSeen = if (loc == null) 0L else batterySeenAt(loc.bat, loc.batSeen, loc.lastSeen)
                Fact(
                    label = stringResource(R.string.stat_battery),
                    value = if (bat in 0..100) stringResource(R.string.battery_pct, bat) else stringResource(R.string.battery_unknown_short),
                    detail = when {
                        ask.busy -> stringResource(R.string.battery_checking)
                        ask.silent -> stringResource(R.string.battery_no_answer)
                        loc?.chg == true && bat in 0..100 -> batteryPhrase(context, bat, true).substringAfter("· ", "")
                        batSeen > 0L -> stringResource(R.string.battery_age, lastSeenPhrase(context, batSeen, now))
                        else -> null
                    },
                    muted = batteryIsStale(batSeen, now),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    leading = {
                        if (ask.busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(26.dp), color = LdColors.glow, strokeWidth = 3.dp)
                        else BatteryRing(percent = if (bat in 0..100) bat else -1, diameter = 26.dp)
                    },
                    // A silent nudge: asks my partner's phone to send its battery now. No notification there.
                    onClick = { ask.now() },
                )
                Fact(
                    label = stringResource(R.string.loc_last_seen),
                    value = seen,
                    detail = null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    leading = { LuIcon(Lu.MapPin, contentDescription = null, tint = LdColors.onGlassMuted, size = 22.dp) },
                )
            }
            Actions(lat, lon, name, snackbar)
            MySharing(name, snackbar)
        }) {
            Row(Modifier.height(IntrinsicSize.Max)) {
                Fact(
                    label = stringResource(R.string.partner_sheet_time_label),
                    value = partnerLocalTime(context, now) ?: stringResource(R.string.home_dash),
                    detail = null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    leading = { LuIcon(Lu.Clock, contentDescription = null, tint = LdColors.onGlassMuted, size = 22.dp) },
                )
            }
            Column(Modifier.fillMaxWidth().tile().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SpeedLimitRow()
                SpeedConsentCard()
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding() + 8.dp))
    }
}

@Composable
private fun Modifier.tile(): Modifier = clip(RoundedCornerShape(LdRadius.tile)).background(LdColors.onGlass.copy(alpha = 0.07f))

@Composable
internal fun FaceDot(face: Bitmap?, initial: String, size: Dp, ring: Color) {
    Box(
        Modifier.size(size).clip(CircleShape).background(ring).padding(2.5.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(LdColors.glow, LdColors.deep))),
        contentAlignment = Alignment.Center,
    ) {
        if (face != null) {
            Image(face.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(initial, color = Color.White, fontWeight = FontWeight.Bold, style = if (size > 44.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall)
        }
    }
}

/**
 * My partner's pin. While they are live a soft ring leaves it every few seconds and then rests, so the
 * screen is still most of the time and costs no battery for looking alive.
 */
@Composable
private fun PartnerPin(face: Bitmap?, name: String, live: Boolean, sharing: Boolean, onClick: () -> Unit) {
    val drop = remember { Animatable(if (Motion.enabled) 0f else 1f) }
    LaunchedEffect(Unit) { drop.animateTo(1f, Motion.spring(dampingRatio = 0.55f, stiffness = 260f)) }
    val wave = remember { Animatable(1f) }
    val pulse = live && Motion.enabled
    LaunchedEffect(pulse) {
        while (pulse) {
            wave.snapTo(0f)
            wave.animateTo(1f, tween(1500, easing = Motion.easeOut))
            delay(2_400)
        }
    }
    val color = if (sharing) LdColors.primary else Color(0xFF7A5C68)
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(width = 72.dp, height = 78.dp).graphicsLayer {
            scaleX = 0.4f + 0.6f * drop.value
            scaleY = scaleX
            alpha = drop.value.coerceIn(0f, 1f)
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
        }.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 29.dp.toPx()
            val c = Offset(size.width / 2, r + 3.dp.toPx())
            if (wave.value < 1f) drawCircle(LdColors.glow.copy(alpha = 0.55f * (1f - wave.value)), r * (1f + 0.55f * wave.value), c)
            drawOval(Color.Black.copy(alpha = 0.35f), Offset(c.x - 9.dp.toPx(), size.height - 6.dp.toPx()), androidx.compose.ui.geometry.Size(18.dp.toPx(), 6.dp.toPx()))
            val tail = Path().apply {
                moveTo(c.x - r * 0.52f, c.y + r * 0.82f)
                quadraticTo(c.x - r * 0.12f, c.y + r * 1.15f, c.x, size.height - 3.dp.toPx())
                quadraticTo(c.x + r * 0.12f, c.y + r * 1.15f, c.x + r * 0.52f, c.y + r * 0.82f)
                close()
            }
            drawPath(tail, color)
            drawCircle(color, r, c)
        }
        Box(Modifier.padding(top = 6.dp)) { FaceDot(face, initialOf(name), 52.dp, Color.White) }
    }
}

/** How sure the place is, drawn to scale. */
@Composable
private fun AccuracyGlow(map: MapState, acc: Float, lat: Double) {
    if (acc <= 0f) return
    Canvas(Modifier.size(1.dp)) {
        val r = (acc / (40_075_016.0 * cos(Math.toRadians(lat))) * MapTiles.world(map.cam.zoom)).toFloat()
        if (r < 14.dp.toPx() || r > 2_000f) return@Canvas
        drawCircle(LdColors.glow.copy(alpha = 0.16f), r, center)
        drawCircle(LdColors.glow.copy(alpha = 0.5f), r, center, style = Stroke(1.5.dp.toPx()))
    }
}

/** A dotted thread between the two of you, with a heart in the middle. */
@Composable
private fun LoveThread(map: MapState, them: () -> Pair<Double, Double>, me: Pair<Double, Double>) {
    val line = remember { Path() }
    val heart = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val t = them()
        val a = map.toScreen(me.first, me.second)
        val b = map.toScreen(t.first, t.second)
        val far = hypot(b.x - a.x, b.y - a.y)
        // Zoomed in on one of you the line would leave the screen almost straight away: then there is nothing to show.
        if (far < 40.dp.toPx() || far > size.maxDimension * 3f) return@Canvas
        val lift = (far * 0.22f).coerceAtMost(size.width * 0.3f)
        val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2 - lift)
        line.rewind()
        line.moveTo(a.x, a.y)
        line.quadraticTo(mid.x, mid.y, b.x, b.y)
        drawPath(line, LdColors.glow, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 9.dp.toPx()))))
        val s = 9.dp.toPx()
        val h = Offset(a.x * 0.25f + mid.x * 0.5f + b.x * 0.25f, a.y * 0.25f + mid.y * 0.5f + b.y * 0.25f)
        drawCircle(Color(0xFF2D1420), s * 1.7f, h)
        heart.rewind()
        heart.moveTo(h.x, h.y + s * 0.85f)
        heart.cubicTo(h.x - s * 1.7f, h.y - s * 0.25f, h.x - s * 0.75f, h.y - s * 1.25f, h.x, h.y - s * 0.4f)
        heart.cubicTo(h.x + s * 0.75f, h.y - s * 1.25f, h.x + s * 1.7f, h.y - s * 0.25f, h.x, h.y + s * 0.85f)
        drawPath(heart, LdColors.glow)
    }
}

/** Soft shade under the clock so it stays readable on the map. */
@Composable
private fun MapScrim(top: Float) {
    val shade = if (LdColors.glassLight) Color.White else Color(0xFF190C14)
    Box(
        Modifier.fillMaxWidth().height(with(LocalDensity.current) { top.toDp() } + 36.dp)
            .background(Brush.verticalGradient(listOf(shade.copy(alpha = 0.85f), shade.copy(alpha = 0f)))),
    )
}

@Composable
private fun Waiting(name: String, sharing: Boolean, known: Boolean, modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.appear(0).size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(LdColors.glow, LdColors.deep))), contentAlignment = Alignment.Center) {
            LuIcon(Lu.MapPin, contentDescription = null, tint = Color.White, size = 38.dp)
        }
        Spacer(Modifier.height(18.dp))
        Text(
            if (known && !sharing) stringResource(R.string.location_off) else stringResource(R.string.home_waiting, name),
            Modifier.appear(1), style = MaterialTheme.typography.titleLarge, color = LdColors.colors.ink, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Actions(lat: Double?, lon: Double?, name: String, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val ring by RingController.state.collectAsState()
    var pinged by remember { mutableIntStateOf(0) }
    var tick by remember { mutableStateOf(false) }
    LaunchedEffect(pinged) { if (pinged > 0) { tick = true; delay(1_100); tick = false } }
    // Says whether the ring left this phone.
    var before by remember { mutableStateOf<RingState>(RingState.Idle) }
    LaunchedEffect(ring) {
        val was = before
        before = ring
        if (was is RingState.Starting) {
            if (ring is RingState.Ringing) snackbar.showSnackbar(context.getString(R.string.ring_sent))
            else if (ring is RingState.Idle) snackbar.showSnackbar(context.getString(R.string.ring_failed))
        }
    }
    val ringing = ring is RingState.Ringing || ring is RingState.Stopping
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val here = lat != null && lon != null
        Act(stringResource(R.string.map_directions), Lu.Navigation, Modifier.weight(1f), strong = true, enabled = here) {
            if (lat != null && lon != null) PartnerMaps.directions(context, lat, lon, name)
        }
        Act(stringResource(R.string.home_ping), if (tick) Lu.Check else Lu.Bell, Modifier.weight(1f)) {
            if (Store.isPaired(context)) { RingController.sendPing(context); pinged++ }
        }
        Act(
            stringResource(if (ringing) R.string.home_stop_ring else R.string.home_ring), Lu.BellRing, Modifier.weight(1f),
            strong = ringing, busy = ring is RingState.Starting || ring is RingState.Stopping,
        ) {
            when (ring) {
                is RingState.Idle -> RingController.startCall(context)
                is RingState.Ringing -> RingController.stopCall(context)
                else -> Unit
            }
        }
        Act(stringResource(R.string.map_google_short), Lu.ExternalLink, Modifier.weight(1f), enabled = here, spoken = stringResource(R.string.map_open_google)) {
            if (lat != null && lon != null) PartnerMaps.open(context, lat, lon, name)
        }
    }
}

@Composable
private fun Act(
    label: String, icon: ImageVector, modifier: Modifier = Modifier, strong: Boolean = false, busy: Boolean = false,
    enabled: Boolean = true, spoken: String = label, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.tile)
    val ink = if (strong) Color.White else LdColors.onGlass
    Column(
        modifier.pressScale(interaction).clip(shape)
            .background(if (strong) Brush.verticalGradient(listOf(LdColors.primary, LdColors.deep)) else Brush.verticalGradient(List(2) { LdColors.onGlass.copy(alpha = 0.09f) }))
            .clickable(interactionSource = interaction, indication = LocalIndication.current, enabled = enabled && !busy, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken }
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.dp) else LuIcon(icon, contentDescription = null, tint = ink, size = 22.dp)
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Fact(label: String, value: String, detail: String?, modifier: Modifier, muted: Boolean = false, leading: @Composable () -> Unit, onClick: (() -> Unit)? = null) {
    Row(
        modifier.tile().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = LdColors.onGlassMuted, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = if (muted) LdColors.onGlassMuted else LdColors.onGlass, maxLines = 1)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted, maxLines = 2)
        }
    }
}

/** Asking my partner's phone for its battery: [now] on a tap; by itself when this page opens and every 5 minutes while it is in front. */
@Stable
private class BatteryAsk(private val context: Context, private val scope: kotlinx.coroutines.CoroutineScope) {
    var busy by mutableStateOf(false)
    var silent by mutableStateOf(false)
    private var job: Job? = null

    private fun seen(): Long = Store.partnerLoc(context)?.batSeen ?: 0L

    fun now(quiet: Boolean = false) {
        if (job?.isActive == true || !Store.isPaired(context)) return
        job = scope.launch {
            val before = seen()
            if (!quiet) busy = true
            silent = false
            try {
                withContext(Dispatchers.IO) { BatteryUpdates.requestFromPartner(context) }
                // The answer comes without a wake, so look for it for a moment.
                val got = withTimeoutOrNull(12_000) {
                    while (seen() <= before) {
                        delay(1_200)
                        // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                        withContext(Dispatchers.IO) { com.nextlayer.betweenly.Inbox.process(context) }
                    }
                    true
                }
                if (got == null && !quiet) silent = true
            } finally {
                busy = false
            }
        }
    }

    suspend fun keepFresh() {
        while (true) {
            if (System.currentTimeMillis() - seen() >= BatteryUpdates.FRESH_MS) now(quiet = true)
            delay(BatteryUpdates.FRESH_MS)
        }
    }
}

@Composable
private fun rememberBatteryAsk(): BatteryAsk {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val ask = remember { BatteryAsk(context, scope) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { ask.keepFresh() }
    }
    return ask
}

/**
 * What my partner sees of me, in one row that is always in view: off, now and then, or live. Under it, what is
 * in the way, with one button that fixes it. [LocationSharing] sends the encrypted messages.
 */
@Composable
private fun MySharing(name: String, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.changes.collectAsState()
    val share = remember(revision) { Store.shareOn(context) }
    val live = remember(revision) { Store.liveOn(context) }
    var look by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { look++ } }
    val phoneOn = remember(revision, look) { LocationSharing.phoneLocationOn(context) }
    val always = remember(revision, look) { LocationSharing.hasBackgroundLocation(context) }
    var wanted by remember { mutableIntStateOf(0) }

    fun apply(mode: Int) {
        when (mode) {
            // DATA-FLOW: sharing on or off, inside an encrypted "share" message, to my partner. See LocationSharing.setShare.
            0 -> LocationSharing.setShare(context, false)
            1 -> { if (live) LocationSharing.setLive(context, false); if (!share) LocationSharing.setShare(context, true) }
            // DATA-FLOW: live on. It also shares location. Encrypted, to my partner. See LocationSharing.setLive.
            else -> LocationSharing.setLive(context, true)
        }
    }
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) { got ->
        look++
        if (got.values.any { it }) apply(wanted)
        else scope.launch { snackbar.showSnackbar(context.getString(R.string.location_permission_hint)) }
    }
    val mode = if (!share) 0 else if (live) 2 else 1
    Column(Modifier.fillMaxWidth().tile().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.loc_my_title, name), style = MaterialTheme.typography.titleSmall, color = LdColors.onGlass)
        Row(Modifier.fillMaxWidth().clip(CircleShape).background(LdColors.onGlass.copy(alpha = 0.08f)).padding(4.dp)) {
            listOf(R.string.loc_mode_off, R.string.loc_mode_10, R.string.loc_mode_live).forEachIndexed { i, label ->
                val on = mode == i
                val fill by androidx.compose.animation.animateColorAsState(if (on) (if (i == 0) LdColors.onGlass.copy(alpha = 0.2f) else LdColors.primary) else Color.Transparent, Motion.tween(Motion.MED), label = "share")
                Box(
                    Modifier.weight(1f).heightIn(min = 44.dp).clip(CircleShape).background(fill)
                        .clickable(role = Role.RadioButton) {
                            wanted = i
                            if (i != 0 && !LocationSharing.hasLocationPermission(context)) {
                                permission.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
                            } else if (!on) apply(i)
                        }.semantics { selected = on },
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = if (on) (if (i == 0) LdColors.onGlass else Color.White) else LdColors.onGlassMuted, maxLines = 1) }
            }
        }
        if (share && !phoneOn) {
            Notice(stringResource(R.string.loc_fix_off, name), stringResource(R.string.loc_fix_off_button)) {
                openSettings(context, Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
        } else if (share && !always) {
            Notice(stringResource(R.string.loc_fix_always, name), stringResource(R.string.loc_fix_always_button)) {
                openSettings(context, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}")))
            }
        }
    }
}

private fun openSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        // This phone has no such page.
    }
}

@Composable
private fun Notice(text: String, button: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(LdRadius.tile)).background(Color(0x33E9B872)).padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = LdColors.onGlass)
        Box(
            Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(button, style = MaterialTheme.typography.labelLarge, color = LdColors.glow) }
    }
}

private fun sheetFill(): Color = if (LdColors.solidCards) LdColors.cardFill else if (LdColors.glassLight) Color.White else Color(0xFF2D1A25)

/** How far the sheet is pulled up. [hidden] is the part still below the edge, and is read only while placing. */
@Stable
private class SheetState {
    var hidden by mutableFloatStateOf(0f)
    var height by mutableFloatStateOf(0f)
    var peek by mutableFloatStateOf(0f)
    var ready by mutableStateOf(false)
    private var isOpen = false
    private var moving: Job? = null
    val most: Float get() = (height - peek).coerceAtLeast(0f)
    val visible: Float get() = (height - hidden).coerceAtLeast(0f)
    val openness: Float get() = if (most <= 0f) 0f else (1f - hidden / most).coerceIn(0f, 1f)

    fun measured(h: Float, p: Float) {
        if (h == height && p == peek) return
        height = h
        peek = p
        if (moving?.isActive != true) hidden = if (isOpen) 0f else most
        ready = h > 0f && p > 0f
    }

    fun drag(d: Float): Float {
        moving?.cancel()
        val was = hidden
        hidden = (hidden + d).coerceIn(0f, most)
        return hidden - was
    }

    suspend fun settle(open: Boolean, speed: Float = 0f) = kotlinx.coroutines.coroutineScope {
        isOpen = open
        moving?.cancel()
        moving = launch {
            animate(hidden, if (open) 0f else most, speed, Motion.spring(dampingRatio = 0.86f, stiffness = 380f)) { v, _ -> hidden = v.coerceIn(0f, most) }
        }
    }

    suspend fun release(speed: Float) = settle(if (kotlin.math.abs(speed) > 500f) speed < 0 else hidden < most / 2, speed)
}

@Composable
private fun PageSheet(state: SheetState, room: Float, modifier: Modifier, peek: @Composable ColumnScope.() -> Unit, rest: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var peekH by remember { mutableIntStateOf(0) }
    var allH by remember { mutableIntStateOf(0) }
    LaunchedEffect(peekH, allH) { if (peekH > 0 && allH > 0) state.measured(allH.toFloat(), peekH.toFloat()) }
    val nested = remember(state) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0 && state.hidden > 0f) Offset(0f, state.drag(available.y)) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, state.drag(available.y)) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.hidden <= 0f) return Velocity.Zero
                state.release(available.y)
                return available
            }
        }
    }
    val fill = sheetFill()
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    CompositionLocalProvider(LocalOnGlass provides true) {
        Column(
            modifier.fillMaxWidth()
                .graphicsLayer { alpha = if (state.ready) 1f else 0f }
                .clip(androidx.compose.ui.graphics.RectangleShape)
                .offset { IntOffset(0, state.hidden.roundToInt()) }
                .heightIn(max = with(density) { (room * 0.86f).toDp() })
                .onSizeChanged { allH = it.height }
                .clip(shape)
                .background(fill)
                .nestedScroll(nested)
                .draggable(rememberDraggableState { state.drag(it) }, Orientation.Vertical, onDragStopped = { scope.launch { state.release(it) } }),
        ) {
            Column(Modifier.fillMaxWidth().onSizeChanged { peekH = it.height }.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                val label = stringResource(R.string.map_sheet_more)
                Box(
                    Modifier.fillMaxWidth()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { scope.launch { state.settle(open = state.openness < 0.5f) } }
                        .semantics { contentDescription = label; role = Role.Button }
                        .padding(top = 10.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(width = 40.dp, height = 4.dp).clip(CircleShape).background(LdColors.onGlass.copy(alpha = 0.28f))) }
                peek()
            }
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(scroll)
                    .graphicsLayer { alpha = (state.openness * 1.4f).coerceIn(0f, 1f) }
                    .padding(horizontal = 16.dp).padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) { rest() }
        }
    }
}

/**
 * On-device only. Uses the fused provider's last fix and does not request a new one.
 * A missing permission or a missing fix returns null.
 *
 * DATA-FLOW: Play services lastLocation, already on this phone. Nothing is sent.
 */
private fun quietFix(context: Context): Pair<Double, Double>? {
    if (!LocationSharing.hasLocationPermission(context)) return null
    return try {
        Tasks.await(LocationServices.getFusedLocationProviderClient(context).lastLocation, 2, TimeUnit.SECONDS)?.let { it.latitude to it.longitude }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun distanceText(context: Context, meters: Double): String {
    val miles = Locale.getDefault().country in setOf("US", "GB", "LR", "MM")
    return if (miles) context.getString(R.string.home_mi, (meters / 1609.344).coerceAtLeast(0.1))
    else if (meters < 1000.0) context.getString(R.string.home_m, meters.toInt())
    else context.getString(R.string.home_km, meters / 1000.0)
}

private fun metersBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * 6_371_000.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
}
