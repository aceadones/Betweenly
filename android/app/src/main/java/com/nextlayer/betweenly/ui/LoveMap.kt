package com.nextlayer.betweenly.ui

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import com.nextlayer.betweenly.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the map looks: a world position from 0 to 1 in both directions, and a zoom. */
internal data class MapCam(val x: Double, val y: Double, val zoom: Float)

internal fun mapX(lon: Double): Double = ((lon + 180.0) / 360.0).let { it - floor(it) }
internal fun mapY(lat: Double): Double {
    val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
    return (1.0 - asinh(tan(r)) / PI) / 2.0
}

/**
 * The camera of a [LoveMap]. Everything that moves reads it while drawing or placing, never while composing,
 * so a drag redraws the map without rebuilding the page around it.
 */
@Stable
internal class MapState(lat: Double, lon: Double, zoom: Float) {
    var cam by mutableStateOf(MapCam(mapX(lon), mapY(lat), zoom))
        internal set
    var size by mutableStateOf(IntSize.Zero)
        internal set
    /** Space covered by a sheet or bar. The camera's point sits in the middle of what is left. */
    var coverTop by mutableStateOf(0f)
    var coverBottom by mutableStateOf(0f)
    /** True after the person moved the map by hand, until something recentres it. */
    var free by mutableStateOf(false)

    val focus: Offset get() = Offset(size.width / 2f, coverTop + (size.height - coverTop - coverBottom) / 2f)

    fun toScreen(x: Double, y: Double): Offset {
        val c = cam
        val w = MapTiles.world(c.zoom)
        var dx = x - c.x
        if (dx > 0.5) dx -= 1.0 else if (dx < -0.5) dx += 1.0
        val f = focus
        return Offset((f.x + dx * w).toFloat(), (f.y + (y - c.y) * w).toFloat())
    }

    internal fun pan(d: Offset) {
        val w = MapTiles.world(cam.zoom)
        cam = clean(cam.x - d.x / w, cam.y - d.y / w, cam.zoom)
    }

    internal fun zoomBy(factor: Float, at: Offset) {
        if (!factor.isFinite() || factor <= 0f) return
        val c = cam
        val z = (c.zoom + log2(factor)).coerceIn(MIN, MAX)
        val f = focus
        val a = MapTiles.world(c.zoom)
        val b = MapTiles.world(z)
        // The spot under the fingers stays under the fingers.
        cam = clean(c.x + (at.x - f.x) / a - (at.x - f.x) / b, c.y + (at.y - f.y) / a - (at.y - f.y) / b, z)
    }

    private fun clean(x: Double, y: Double, z: Float) = MapCam(x - floor(x), y.coerceIn(0.0, 1.0), z.coerceIn(MIN, MAX))

    /** Glides to a place. A long way pulls back first and comes down at the end, like looking at a globe. */
    suspend fun flyTo(x: Double, y: Double, zoom: Float) {
        val from = cam
        var dx = x - from.x
        if (dx > 0.5) dx -= 1.0 else if (dx < -0.5) dx += 1.0
        val dy = y - from.y
        val to = zoom.coerceIn(MIN, MAX)
        if (!Motion.enabled || size.width == 0) { cam = clean(x, y, to); return }
        val far = hypot(dx, dy) * MapTiles.world(min(from.zoom, to)) / max(1, size.width)
        val dip = if (far > 1.5) min(log2(far).toFloat() + 0.6f, min(from.zoom, to) - MIN).coerceAtLeast(0f) else 0f
        val ms = (420 + 190 * ln(1.0 + far) + 60 * abs(to - from.zoom)).coerceIn(380.0, 1700.0).toInt()
        Animatable(0f).animateTo(1f, tween(ms, easing = Motion.easeInOut)) {
            val t = value
            // Travel happens mostly while pulled back, so the ground never rushes past.
            val z = from.zoom + (to - from.zoom) * t - dip * (4f * t * (1f - t))
            cam = clean(from.x + dx * t, from.y + dy * t, z)
        }
    }

    /** Zoom that shows both places with room around them. */
    fun fitZoom(ax: Double, ay: Double, bx: Double, by: Double, margin: Float): Float {
        var dx = abs(ax - bx)
        if (dx > 0.5) dx = 1.0 - dx
        val w = (size.width - 2 * margin).coerceAtLeast(80f)
        val h = (size.height - coverTop - coverBottom - 2 * margin).coerceAtLeast(80f)
        val base = MapTiles.world(0f)
        val zx = if (dx < 1e-9) MAX.toDouble() else log2(w / (dx * base))
        val dy = abs(ay - by)
        val zy = if (dy < 1e-9) MAX.toDouble() else log2(h / (dy * base))
        return min(zx, zy).toFloat().coerceIn(MIN, 16.5f)
    }

    companion object {
        const val MIN = 1.2f
        const val MAX = 18.6f
    }
}

@Composable
internal fun rememberMapState(lat: Double, lon: Double, zoom: Float): MapState {
    val dark = isSystemInDarkTheme()
    val density = LocalDensity.current.density
    MapTiles.setup(dark, density)
    return remember { MapState(lat, lon, zoom) }
}

/** Keeps [content] pinned to a place on the map. [anchorY] 0.5 centres it, 1 puts its bottom edge there. */
@Composable
internal fun MapPin(state: MapState, x: Double, y: Double, anchorY: Float = 0.5f, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val px = rememberUpdatedState(x)
    val py = rememberUpdatedState(y)
    Box(
        modifier.graphicsLayer {
            val at = state.toScreen(px.value, py.value)
            translationX = at.x - size.width / 2f
            translationY = at.y - size.height * anchorY
            // Off screen: skip it completely, including its animation.
            alpha = if (at.x < -size.width || at.y < -size.height || at.x > state.size.width + size.width || at.y > state.size.height + size.height) 0f else 1f
        },
        content = content,
    )
}

/**
 * Betweenly's own map. It is drawn on this phone from small data squares ([MapFiles]), so it stays sharp at
 * every zoom and wears the app's colours. Drag with glide, pinch, double-tap to come closer, or double-tap
 * and slide to zoom with one thumb. DATA-FLOW: see [MapFiles].
 */
@Composable
internal fun LoveMap(
    state: MapState,
    modifier: Modifier = Modifier,
    gestures: Boolean = true,
    onTap: () -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val serif = LdFont.letter
    val density = LocalDensity.current.density
    MapTiles.setup(dark, density)
    val look = if (dark) MapLook.night else MapLook.day
    val scope = rememberCoroutineScope()
    val tap = rememberUpdatedState(onTap)
    val cd = stringResource(R.string.map_cd)
    var names by remember(dark, serif) { mutableStateOf<List<PlacedName>>(emptyList()) }

    DisposableEffect(Unit) { onDispose { MapTiles.rest() } }

    // Ask for tiles only when the set of visible squares changes.
    LaunchedEffect(state, dark) {
        snapshotFlow { visible(state) }.distinctUntilChanged().collect { if (it.isNotEmpty()) MapTiles.want(context, it) }
    }
    // An offline square is tried again now and then while the map is open.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state) {
        // Only while the app is on screen. In the background nothing is asked for.
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                delay(7_000)
                val now = visible(state)
                if (now.any { MapTiles.picture(it) == null }) MapTiles.want(context, now)
            }
        }
    }
    // Names follow the camera in steps, worked out in the background.
    LaunchedEffect(state, dark, serif) {
        snapshotFlow {
            val c = state.cam
            val w = MapTiles.world(c.zoom)
            val step = max(state.size.width, 1) * 0.35
            NameStep((c.x * w / step).roundToInt(), (c.y * w / step).roundToInt(), (c.zoom * 2.5f).roundToInt(), MapTiles.ready.intValue, state.size)
        }.distinctUntilChanged().collectLatest {
            if (state.size.width == 0) return@collectLatest
            delay(60)
            val before = names
            names = withContext(Dispatchers.Default) { MapTiles.names(state.cam, state.size.width, state.size.height, dark, serif, before) }
            // Redraw while the new names fade in, then stop.
            val end = SystemClock.uptimeMillis() + MapTiles.FADE_MS
            while (SystemClock.uptimeMillis() < end) { withFrameNanos { }; fade.intValue++ }
            fade.intValue++
        }
    }

    Box(modifier.clipToBounds().onSizeChanged { state.size = it }.semantics { contentDescription = cd }) {
        val src = remember { Rect() }
        val dst = remember { RectF() }
        val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
        val dot = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        Canvas(
            Modifier.fillMaxSize().then(if (gestures) Modifier.pointerInput(state) { mapGestures(state, scope) { tap.value() } } else Modifier),
        ) {
            MapTiles.ready.intValue
            fade.intValue
            val now = SystemClock.uptimeMillis()
            drawIntoCanvas { c ->
                val canvas = c.nativeCanvas
                canvas.drawColor(look.land)
                forTiles(state) { z, x, y, left, top, side ->
                    val key = squareKey(z, x, y)
                    val bmp = MapTiles.picture(key)
                    val age = if (bmp != null) now - MapTiles.bornAt(key) else 0L
                    dst.set(floor(left), floor(top), floor(left + side), floor(top + side))
                    if (bmp == null || age < MapTiles.FADE_MS) {
                        paint.alpha = 255
                        // The nearest coarser picture, enlarged, until the sharp one is ready.
                        for (up in 1..6) {
                            if (z - up < 1) break
                            val p = MapTiles.picture(squareKey(z - up, x shr up, y shr up)) ?: continue
                            val s = MapTiles.SIZE shr up
                            val sx = (x and ((1 shl up) - 1)) * s
                            val sy = (y and ((1 shl up) - 1)) * s
                            src.set(sx, sy, sx + s, sy + s)
                            canvas.drawBitmap(p, src, dst, paint)
                            break
                        }
                        if (bmp == null) for (cx in 0..1) for (cy in 0..1) {
                            val p = MapTiles.picture(squareKey(z + 1, x * 2 + cx, y * 2 + cy)) ?: continue
                            val h = side / 2f
                            dst.set(floor(left + cx * h), floor(top + cy * h), floor(left + (cx + 1) * h), floor(top + (cy + 1) * h))
                            canvas.drawBitmap(p, null, dst, paint)
                        }
                        dst.set(floor(left), floor(top), floor(left + side), floor(top + side))
                    }
                    if (bmp != null) {
                        paint.alpha = if (Motion.enabled) (255 * (age.toFloat() / MapTiles.FADE_MS).coerceIn(0f, 1f)).toInt() else 255
                        canvas.drawBitmap(bmp, null, dst, paint)
                    }
                }
                val zoom = state.cam.zoom
                for (p in names) {
                    val at = state.toScreen(p.name.x, p.name.y)
                    if (at.x < -200f || at.y < -80f || at.x > size.width + 200f || at.y > size.height + 80f) continue
                    val alpha = ((now - p.bornAt).toFloat() / MapTiles.FADE_MS).coerceIn(0f, 1f)
                    if (alpha <= 0f) continue
                    val full = p.halo.alpha
                    p.paint.alpha = (255 * alpha).toInt()
                    p.halo.alpha = (full * alpha).toInt()
                    val base = -(p.paint.ascent() + p.paint.descent()) / 2f
                    canvas.save()
                    canvas.translate(at.x, at.y)
                    if (p.name.angle != 0f) canvas.rotate(p.name.angle)
                    if (p.dot && zoom >= 15.5f) {
                        dot.color = p.paint.color
                        canvas.drawCircle(0f, -p.paint.textSize * 0.95f, 2.2f * density, dot)
                    }
                    canvas.drawText(p.name.text, 0f, base, p.halo)
                    canvas.drawText(p.name.text, 0f, base, p.paint)
                    canvas.restore()
                    p.halo.alpha = full
                }
            }
        }
        overlay()
    }
}

private data class NameStep(val x: Int, val y: Int, val z: Int, val ready: Int, val size: IntSize)

/** Moves while something is fading in. Read only while drawing. */
private val fade = androidx.compose.runtime.mutableIntStateOf(0)

private inline fun forTiles(state: MapState, block: (z: Int, x: Int, y: Int, left: Float, top: Float, side: Float) -> Unit) {
    val s = state.size
    if (s.width == 0 || s.height == 0) return
    val c = state.cam
    val world = MapTiles.world(c.zoom)
    val z = MapTiles.level(c.zoom)
    val n = 1 shl z
    val side = world / n
    val f = state.focus
    val ox = c.x * world - f.x
    val oy = c.y * world - f.y
    for (ty in floor(oy / side).toInt()..floor((oy + s.height) / side).toInt()) {
        if (ty !in 0 until n) continue
        for (tx in floor(ox / side).toInt()..floor((ox + s.width) / side).toInt()) {
            block(z, Math.floorMod(tx, n), ty, (tx * side - ox).toFloat(), (ty * side - oy).toFloat(), side.toFloat())
        }
    }
}

/** Visible tiles, the middle ones first. */
private fun visible(state: MapState): List<Long> {
    val out = ArrayList<Pair<Long, Float>>()
    val f = state.focus
    forTiles(state) { z, x, y, l, t, side -> out.add(squareKey(z, x, y) to hypot(l + side / 2 - f.x, t + side / 2 - f.y)) }
    // The order only matters roughly, so it is rounded: a small drag must not look like a new wish.
    return out.sortedBy { it.second }.map { it.first }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.mapGestures(state: MapState, scope: kotlinx.coroutines.CoroutineScope, onTap: () -> Unit) {
    val slop = viewConfiguration.touchSlop
    val near = 48.dp.toPx()
    var moving: Job? = null
    var waiting: Job? = null
    var lastAt = 0L
    var lastPos = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        moving?.cancel()
        val second = down.uptimeMillis - lastAt < 280 && (down.position - lastPos).getDistance() < near
        if (second) waiting?.cancel()
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var travelled = Offset.Zero
        var active = false
        var pinched = false
        var lastUp = down.uptimeMillis
        while (true) {
            val event = awaitPointerEvent()
            val held = event.changes.count { it.pressed }
            lastUp = event.changes.maxOf { it.uptimeMillis }
            if (held == 0) break
            val pan = event.calculatePan()
            val zoom = event.calculateZoom()
            if (held > 1) pinched = true
            travelled += pan
            if (!active && (travelled.getDistance() > slop || held > 1 && abs(zoom - 1f) > 0.004f)) {
                active = true
                state.free = true
                waiting?.cancel()
            }
            if (active) {
                if (second && !pinched) {
                    // Double-tap, keep the finger down and slide: zoom with one thumb.
                    state.zoomBy(2f.pow(pan.y / (120.dp.toPx())), state.focus)
                } else {
                    if (pan != Offset.Zero) state.pan(pan)
                    if (held > 1 && zoom != 1f) state.zoomBy(zoom, event.calculateCentroid(useCurrent = true))
                }
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
            if (held == 1) event.changes.firstOrNull { it.pressed }?.let { tracker.addPosition(it.uptimeMillis, it.position) } else tracker.resetTracking()
        }
        if (active) {
            lastAt = 0L
            if (!second && !pinched && Motion.enabled) {
                val v = tracker.calculateVelocity()
                val speed = hypot(v.x, v.y)
                if (speed > 120f) {
                    val cap = min(1f, 9000f / speed)
                    moving = scope.launch {
                        var was = Offset.Zero
                        AnimationState(Offset.VectorConverter, Offset.Zero, Offset(v.x * cap, v.y * cap))
                            .animateDecay(exponentialDecay(frictionMultiplier = 1.35f)) {
                                state.pan(value - was)
                                was = value
                            }
                    }
                }
            }
        } else if (second) {
            lastAt = 0L
            state.free = true
            moving = scope.launch {
                val at = down.position
                var was = 0f
                Animatable(0f).animateTo(1f, Motion.tween(260)) {
                    state.zoomBy(2f.pow(value - was), at)
                    was = value
                }
            }
        } else if (lastUp - down.uptimeMillis < 400) {
            lastAt = lastUp
            lastPos = down.position
            waiting = scope.launch { delay(290); onTap() }
        }
    }
}
