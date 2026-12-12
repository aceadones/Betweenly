package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Thumbnails for the Activity tiles. Everything is drawn in code (no bitmaps) so it stays crisp and
// adds nothing to the APK. Each tile plays its loop ONCE (about 3.5 s), then rests on its finished
// frame for 8-12 s with NO animation running (so no frames are requested), then plays again. Starts
// are staggered per tile. The animated value is only read inside draw / graphicsLayer lambdas, so
// nothing recomposes per frame, and LazyColumn disposing an off-screen tile cancels its effect.

private val ArtInk = Color(0xFF2A0F18)
private val ArtRed = Color(0xFFD62448)
private val ArtBlue = Color(0xFF3A7BD5)
private val ArtGreen = Color(0xFF5FB36A)
private val ArtYellow = Color(0xFFE9B93A)
private val ArtGrey = Color(0xFF9C98A6)

private fun Modifier.artBg(): Modifier =
    background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0))))

/** Plays 0..1 once over [ms], rests on 1 (the finished frame) 8-12 s, fades out briefly, repeats. */
@Composable
private fun rememberLoop(salt: Int, ms: Int = 3500): State<Float> {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(salt * 300L)
        while (true) {
            a.snapTo(0f)
            a.animateTo(1f, tween(ms, easing = LinearEasing))
            delay(8000L + (salt * 937L) % 4000L)
            a.animateTo(1.06f, tween(250, easing = LinearEasing))
        }
    }
    return a.asState()
}

private fun seg(t: Float, a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun easeOut(p: Float): Float { val m = 1f - p; return 1f - m * m * m }
private fun easeInOut(p: Float): Float = p * p * (3f - 2f * p)
private fun back(p: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; val q = p - 1f; return 1f + c3 * q * q * q + c1 * q * q }
private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
private fun life(t: Float): Float = seg(t, 0f, 0.05f) * (1f - seg(t, 1f, 1.06f))
private fun Color.a(x: Float): Color = copy(alpha = (alpha * x).coerceIn(0f, 1f))

/** The loop fades in and out through a layer alpha, which the render thread applies. */
private fun Modifier.loopFade(loop: State<Float>): Modifier = graphicsLayer { alpha = life(loop.value) }

@Composable
private fun rememberLetters(chars: String): Map<Char, TextLayoutResult> {
    val measurer = rememberTextMeasurer()
    return remember(chars) {
        chars.toSet().associateWith {
            measurer.measure(it.toString(), TextStyle(fontSize = 28.sp, fontWeight = FontWeight.ExtraBold))
        }
    }
}

private fun DrawScope.letter(r: TextLayoutResult?, center: Offset, box: Float, color: Color) {
    if (r == null) return
    val k = box * 0.62f / r.size.height
    withTransform({ translate(center.x, center.y); scale(k, k, Offset.Zero) }) {
        drawText(r, color = color, topLeft = Offset(-r.size.width / 2f, -r.size.height / 2f))
    }
}

private fun DrawScope.heart(c: Offset, s: Float, color: Color, shine: Boolean = true) {
    if (s <= 0f) return
    val p = Path().apply {
        moveTo(c.x, c.y + 0.85f * s)
        cubicTo(c.x - 0.2f * s, c.y + 0.7f * s, c.x - 1f * s, c.y + 0.15f * s, c.x - 1f * s, c.y - 0.35f * s)
        cubicTo(c.x - 1f * s, c.y - 0.85f * s, c.x - 0.2f * s, c.y - 1f * s, c.x, c.y - 0.45f * s)
        cubicTo(c.x + 0.2f * s, c.y - 1f * s, c.x + 1f * s, c.y - 0.85f * s, c.x + 1f * s, c.y - 0.35f * s)
        cubicTo(c.x + 1f * s, c.y + 0.15f * s, c.x + 0.2f * s, c.y + 0.7f * s, c.x, c.y + 0.85f * s)
        close()
    }
    drawPath(p, color)
    if (shine) drawCircle(Color.White.a(0.45f), s * 0.12f, Offset(c.x - 0.52f * s, c.y - 0.42f * s))
}

private fun bez(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
    val m = 1f - t
    return m * m * m * a + 3f * m * m * t * b + 3f * m * t * t * c + t * t * t * d
}

private fun bezD(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
    val m = 1f - t
    return 3f * m * m * (b - a) + 6f * m * t * (c - b) + 3f * t * t * (d - c)
}

private fun DrawScope.crayon(tip: Offset, angleDeg: Float, u: Float, color: Color, alpha: Float) {
    if (alpha <= 0f) return
    val bw = u * 0.085f
    val cone = u * 0.07f
    val len = u * 0.3f
    withTransform({ rotate(angleDeg, tip) }) {
        val c = Path().apply {
            moveTo(tip.x, tip.y); lineTo(tip.x - cone, tip.y - bw / 2f); lineTo(tip.x - cone, tip.y + bw / 2f); close()
        }
        drawPath(c, color.a(alpha))
        drawRoundRect(color.a(alpha), Offset(tip.x - cone - len, tip.y - bw / 2f), Size(len, bw), CornerRadius(bw * 0.28f))
        drawRect(Color.White.a(0.55f * alpha), Offset(tip.x - cone - len * 0.6f, tip.y - bw / 2f), Size(len * 0.14f, bw))
    }
}

private fun DrawScope.curveWithCrayon(a: Offset, b: Offset, c: Offset, d: Offset, prog: Float, color: Color, width: Float, u: Float, crayonAlpha: Float) {
    if (prog <= 0f) return
    val path = Path().apply {
        moveTo(a.x, a.y)
        for (i in 1..20) {
            val tt = prog * i / 20f
            lineTo(bez(a.x, b.x, c.x, d.x, tt), bez(a.y, b.y, c.y, d.y, tt))
        }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    val tip = Offset(bez(a.x, b.x, c.x, d.x, prog), bez(a.y, b.y, c.y, d.y, prog))
    val ang = atan2(bezD(a.y, b.y, c.y, d.y, prog), bezD(a.x, b.x, c.x, d.x, prog)) * (180f / PI.toFloat())
    crayon(tip, ang, u, color, crayonAlpha)
}

/** Draw together, before any drawing exists: two crayons scribble in from both sides and meet in a heart. */
@Composable
internal fun DrawTogetherArt() {
    val loop = rememberLoop(0)
    Canvas(Modifier.fillMaxSize().loopFade(loop)) {
        val t = loop.value
        val w = size.width
        val h = size.height
        val u = min(w, h)
        val cx = w / 2f
        val cy = h * 0.44f
        val prog = easeInOut(seg(t, 0.06f, 0.52f))
        val crayonA = 1f - seg(t, 0.52f, 0.62f)
        val sw = u * 0.06f
        val end = Offset(cx, cy + u * 0.16f)
        curveWithCrayon(
            Offset(w * 0.1f, h * 0.82f), Offset(w * 0.14f, h * 0.3f), Offset(w * 0.34f, h * 0.9f), end.copy(x = cx - u * 0.04f),
            prog, ArtBlue, sw, u, crayonA,
        )
        curveWithCrayon(
            Offset(w * 0.9f, h * 0.76f), Offset(w * 0.86f, h * 0.2f), Offset(w * 0.66f, h * 0.84f), end.copy(x = cx + u * 0.04f),
            prog, ArtRed, sw, u, crayonA,
        )
        val ps = back(seg(t, 0.52f, 0.66f))
        val beat = 1f + 0.06f * sin((t - 0.66f) * 2f * PI.toFloat() * 3f) * seg(t, 0.66f, 0.7f)
        heart(Offset(cx, cy), u * 0.21f * ps * beat, ArtRed)
        // Tiny sparkles pop beside the heart.
        val sp = seg(t, 0.6f, 0.75f)
        if (sp > 0f) {
            val sa = sin(sp * PI.toFloat())
            drawCircle(Color.White.a(0.9f * sa), u * 0.025f, Offset(cx - u * 0.3f, cy - u * 0.2f))
            drawCircle(Color.White.a(0.9f * sa), u * 0.02f, Offset(cx + u * 0.32f, cy - u * 0.12f))
            drawCircle(Color.White.a(0.9f * sa), u * 0.015f, Offset(cx + u * 0.18f, cy - u * 0.34f))
        }
    }
}

/** Touch: two hands reach in with pointing fingers, fingertips meet, a ripple spreads and a heart pops. */
/** Touch: two hands meeting (a picture), with ripples and a small heart rising from the fingertips. */
@Composable
internal fun TouchArt() {
    val loop = rememberLoop(1, 3300)
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.nextlayer.betweenly.R.drawable.act_touch),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Canvas(Modifier.fillMaxSize()) {
            val t = loop.value
            if (t <= 0f || t >= 1f) return@Canvas
            val u = min(size.width, size.height)
            val tip = Offset(size.width / 2f, size.height * 0.495f)
            // Two soft ripples spread from where the fingertips meet.
            for (k in 0..1) {
                val rp = seg(t, 0.05f + k * 0.18f, 0.75f + k * 0.18f)
                if (rp > 0f && rp < 1f) {
                    drawCircle(Color.White.a((1f - rp) * 0.75f), u * 0.04f + easeOut(rp) * u * 0.45f, tip, style = Stroke(u * 0.02f))
                }
            }
            // A little heart floats up from the touch and fades.
            val hp = seg(t, 0.15f, 0.95f)
            if (hp > 0f && hp < 1f) {
                val c = Offset(tip.x + sin(hp * 6f) * u * 0.03f, tip.y - easeOut(hp) * u * 0.42f)
                heart(c, u * 0.09f * (0.6f + 0.4f * easeOut(seg(hp, 0f, 0.3f))), ArtRed.a(1f - seg(hp, 0.6f, 1f)))
            }
        }
    }
}

/** X and O: a tiny game plays itself out and the top row wins. */
@Composable
internal fun XoArt() {
    val loop = rememberLoop(2)
    Box(Modifier.fillMaxSize().artBg()) {
        Canvas(Modifier.fillMaxSize().loopFade(loop)) {
            val t = loop.value
            val u = min(size.width, size.height)
            val b = u * 0.8f
            val cell = b / 3f
            val ox = (size.width - b) / 2f
            val oy = (size.height - b) / 2f
            val grid = Color.White.a(0.9f)
            val gw = u * 0.032f
            for (i in 1..2) {
                drawLine(grid, Offset(ox + i * cell, oy + cell * 0.08f), Offset(ox + i * cell, oy + b - cell * 0.08f), gw, StrokeCap.Round)
                drawLine(grid, Offset(ox + cell * 0.08f, oy + i * cell), Offset(ox + b - cell * 0.08f, oy + i * cell), gw, StrokeCap.Round)
            }
            fun center(r: Int, c: Int) = Offset(ox + (c + 0.5f) * cell, oy + (r + 0.5f) * cell)
            fun mark(isX: Boolean, r: Int, c: Int, start: Float) {
                val p = seg(t, start, start + 0.1f)
                if (p <= 0f) return
                val m = center(r, c)
                val q = cell * 0.24f
                val sw = u * 0.055f
                if (isX) {
                    val p1 = easeOut(seg(p, 0f, 0.55f))
                    val p2 = easeOut(seg(p, 0.45f, 1f))
                    drawLine(ArtRed, Offset(m.x - q, m.y - q), Offset(m.x - q + 2 * q * p1, m.y - q + 2 * q * p1), sw, StrokeCap.Round)
                    if (p2 > 0f) drawLine(ArtRed, Offset(m.x + q, m.y - q), Offset(m.x + q - 2 * q * p2, m.y - q + 2 * q * p2), sw, StrokeCap.Round)
                } else {
                    val rr = cell * 0.26f
                    drawArc(
                        ArtBlue, -90f, 360f * easeOut(p), false, Offset(m.x - rr, m.y - rr), Size(rr * 2, rr * 2),
                        style = Stroke(sw, cap = StrokeCap.Round),
                    )
                }
            }
            mark(true, 0, 0, 0.08f)
            mark(false, 1, 1, 0.20f)
            mark(true, 0, 2, 0.32f)
            mark(false, 2, 0, 0.44f)
            mark(true, 0, 1, 0.56f)
            val wp = easeOut(seg(t, 0.68f, 0.8f))
            if (wp > 0f) {
                val a = center(0, 0)
                val z = center(0, 2)
                drawLine(
                    Color(0xFFFFC94D), Offset(a.x - cell * 0.3f, a.y), Offset(mix(a.x - cell * 0.3f, z.x + cell * 0.3f, wp), a.y),
                    u * 0.04f, StrokeCap.Round,
                )
            }
        }
    }
}

/** Dots and Boxes: lines draw in turns and two boxes close in red and blue. */
@Composable
internal fun DotsArt() {
    val loop = rememberLoop(3)
    Box(Modifier.fillMaxSize().artBg()) {
        Canvas(Modifier.fillMaxSize().loopFade(loop)) {
            val t = loop.value
            val u = min(size.width, size.height)
            val b = u * 0.76f
            val step = b / 3f
            val ox = (size.width - b) / 2f
            val oy = (size.height - b) / 2f
            fun p(r: Int, c: Int) = Offset(ox + c * step, oy + r * step)
            fun fillBox(r: Int, c: Int, color: Color, start: Float) {
                val k = back(seg(t, start, start + 0.08f))
                if (k <= 0f) return
                val m = Offset(ox + (c + 0.5f) * step, oy + (r + 0.5f) * step)
                val half = step * 0.5f * k
                drawRoundRect(color.a(0.38f), Offset(m.x - half, m.y - half), Size(half * 2, half * 2), CornerRadius(step * 0.12f))
            }
            fillBox(0, 0, ArtRed, 0.66f)
            fillBox(1, 1, ArtBlue, 0.8f)
            val w = step * 0.1f
            fun edge(r1: Int, c1: Int, r2: Int, c2: Int, color: Color, start: Float) {
                val k = easeOut(seg(t, start, start + 0.07f))
                if (k <= 0f) return
                val a = p(r1, c1)
                val z = p(r2, c2)
                drawLine(color, a, Offset(mix(a.x, z.x, k), mix(a.y, z.y, k)), w, StrokeCap.Round)
            }
            edge(0, 0, 0, 1, ArtRed, 0.06f)
            edge(1, 1, 1, 2, ArtBlue, 0.15f)
            edge(0, 0, 1, 0, ArtRed, 0.24f)
            edge(1, 2, 2, 2, ArtBlue, 0.33f)
            edge(1, 0, 1, 1, ArtRed, 0.42f)
            edge(2, 1, 2, 2, ArtBlue, 0.51f)
            edge(0, 1, 1, 1, ArtRed, 0.6f)
            edge(1, 1, 2, 1, ArtBlue, 0.72f)
            for (r in 0..3) for (c in 0..3) drawCircle(Color.White, step * 0.08f, p(r, c))
        }
    }
}

private class Drop(val col: Int, val row: Int, val color: Color, val start: Float)

private val c4Red = Color(0xFFE53950)
private val c4Yellow = Color(0xFFFFC83D)
private val c4Drops = listOf(
    Drop(2, 0, c4Red, 0.05f), Drop(1, 0, c4Yellow, 0.16f), Drop(2, 1, c4Red, 0.27f),
    Drop(3, 0, c4Yellow, 0.38f), Drop(2, 2, c4Red, 0.49f), Drop(1, 1, c4Yellow, 0.6f), Drop(2, 3, c4Red, 0.71f),
)

/** Connect Four: discs fall into a small blue board (drawn in front, so they show through the holes). */
@Composable
internal fun ConnectFourArt() {
    val loop = rememberLoop(4)
    Box(Modifier.fillMaxSize().artBg()) {
        Box(
            Modifier.fillMaxSize().loopFade(loop).drawWithCache {
                val w = size.width
                val h = size.height
                val cell = min(w * 0.86f / 5f, h * 0.9f / 5.1f)
                val bx = (w - 5f * cell) / 2f
                val boardTop = h - 4f * cell - cell * 0.3f
                val rad = cell * 0.38f
                val board = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRoundRect(RoundRect(Rect(bx, boardTop, bx + 5f * cell, boardTop + 4f * cell), CornerRadius(cell * 0.28f)))
                    for (c in 0 until 5) for (r in 0 until 4) {
                        addOval(Rect(Offset(bx + (c + 0.5f) * cell, boardTop + (r + 0.5f) * cell), rad))
                    }
                }
                val holeBg = Color(0xFFFFE3E7)
                onDrawBehind {
                    val t = loop.value
                    for (c in 0 until 5) for (r in 0 until 4) {
                        drawCircle(holeBg, rad, Offset(bx + (c + 0.5f) * cell, boardTop + (r + 0.5f) * cell))
                    }
                    for (d in c4Drops) {
                        val p = seg(t, d.start, d.start + 0.1f)
                        if (p <= 0f) continue
                        val x = bx + (d.col + 0.5f) * cell
                        val yEnd = boardTop + (3.5f - d.row) * cell
                        val y = mix(-cell, yEnd, p * p)
                        drawCircle(d.color, rad, Offset(x, y))
                        drawCircle(Color.White.a(0.3f), rad * 0.6f, Offset(x, y), style = Stroke(rad * 0.14f))
                    }
                    drawPath(board, Color(0xFF3A6FD0))
                    // Winning column glows.
                    val gp = seg(t, 0.8f, 0.9f)
                    if (gp > 0f) {
                        val ga = sin(gp * PI.toFloat())
                        for (r in 0 until 4) {
                            drawCircle(
                                Color.White.a(0.9f * ga), rad * 1.08f,
                                Offset(bx + 2.5f * cell, boardTop + (3.5f - r) * cell), style = Stroke(rad * 0.16f),
                            )
                        }
                    }
                }
            },
        )
    }
}

/** Hangman, gentle version: a smiling balloon bobs above a word that fills in letter by letter. */
@Composable
internal fun HangmanArt() {
    val loop = rememberLoop(5)
    val letters = rememberLetters("HEART")
    Box(Modifier.fillMaxSize().artBg()) {
        Canvas(Modifier.fillMaxSize().loopFade(loop)) {
            val t = loop.value
            val w = size.width
            val h = size.height
            val u = min(w, h)
            val ph = t * 2f * PI.toFloat()
            val bx = w / 2f + sin(ph) * u * 0.012f
            val by = h * 0.3f + sin(ph) * u * 0.02f
            val rx = u * 0.19f
            val ry = u * 0.225f
            // String.
            val sway = sin(ph) * u * 0.035f
            val str = Path().apply {
                moveTo(bx, by + ry + u * 0.03f)
                quadraticTo(bx + sway * 2f, by + ry + u * 0.12f, bx - sway, h * 0.58f)
            }
            drawPath(str, Color.White.a(0.9f), style = Stroke(u * 0.015f, cap = StrokeCap.Round))
            // Knot and body.
            val knot = Path().apply {
                moveTo(bx, by + ry - u * 0.005f); lineTo(bx - u * 0.035f, by + ry + u * 0.04f); lineTo(bx + u * 0.035f, by + ry + u * 0.04f); close()
            }
            drawPath(knot, ArtRed)
            drawOval(ArtRed, Offset(bx - rx, by - ry), Size(rx * 2f, ry * 2f))
            drawOval(Color.White.a(0.4f), Offset(bx - rx * 0.62f, by - ry * 0.62f), Size(rx * 0.3f, ry * 0.4f))
            // Face.
            val eyeY = by - ry * 0.02f
            drawCircle(ArtInk, u * 0.022f, Offset(bx - rx * 0.36f, eyeY))
            drawCircle(ArtInk, u * 0.022f, Offset(bx + rx * 0.36f, eyeY))
            drawArc(
                ArtInk, 25f, 130f, false, Offset(bx - rx * 0.3f, by - ry * 0.12f), Size(rx * 0.6f, ry * 0.5f),
                style = Stroke(u * 0.02f, cap = StrokeCap.Round),
            )
            drawCircle(Color.White.a(0.35f), u * 0.03f, Offset(bx - rx * 0.62f, eyeY + u * 0.05f))
            drawCircle(Color.White.a(0.35f), u * 0.03f, Offset(bx + rx * 0.62f, eyeY + u * 0.05f))
            // The word.
            val word = "HEART"
            val reveal = floatArrayOf(0.55f, 0.25f, 0.1f, 0.7f, 0.4f)
            val tile = min(w * 0.16f, u * 0.19f)
            val gap = tile * 0.16f
            val x0 = (w - (5f * tile + 4f * gap)) / 2f
            val y0 = h * 0.7f
            for (i in 0 until 5) {
                val x = x0 + i * (tile + gap)
                val k = back(seg(t, reveal[i], reveal[i] + 0.08f))
                if (k <= 0f) {
                    drawRoundRect(Color.White.a(0.75f), Offset(x, y0 + tile * 0.86f), Size(tile, tile * 0.1f), CornerRadius(tile * 0.05f))
                } else {
                    val c = Offset(x + tile / 2f, y0 + tile / 2f)
                    withTransform({ scale(k, k, c) }) {
                        drawRoundRect(Color.White, Offset(x, y0), Size(tile, tile), CornerRadius(tile * 0.28f))
                        letter(letters[word[i]], c, tile, ArtInk)
                    }
                }
            }
        }
    }
}

/** Word Duel: two speech bubbles trade four-letter guesses in green, yellow and grey tiles. */
@Composable
internal fun WordDuelArt() {
    val loop = rememberLoop(6)
    val letters = rememberLetters("LOVEHUGS")
    Box(Modifier.fillMaxSize().artBg()) {
        Canvas(Modifier.fillMaxSize().loopFade(loop)) {
            val t = loop.value
            val w = size.width
            val h = size.height
            val bh = h * 0.34f
            val bw = w * 0.74f
            val rad = bh * 0.34f
            fun bubble(x: Float, y: Float, tailLeft: Boolean, word: String, colors: Array<Color>, start: Float) {
                val k = back(seg(t, start, start + 0.1f))
                if (k <= 0f) return
                val c = Offset(x + bw / 2f, y + bh / 2f)
                withTransform({ scale(k, k, c) }) {
                    drawRoundRect(Color.White, Offset(x, y), Size(bw, bh), CornerRadius(rad))
                    val tail = Path().apply {
                        if (tailLeft) {
                            moveTo(x + bw * 0.1f, y + bh - 1f); lineTo(x + bw * 0.28f, y + bh - 1f); lineTo(x + bw * 0.06f, y + bh + h * 0.075f)
                        } else {
                            moveTo(x + bw * 0.72f, y + bh - 1f); lineTo(x + bw * 0.9f, y + bh - 1f); lineTo(x + bw * 0.94f, y + bh + h * 0.075f)
                        }
                        close()
                    }
                    drawPath(tail, Color.White)
                    val tile = min(bh * 0.68f, bw * 0.2f)
                    val gap = tile * 0.14f
                    val sx = x + (bw - (4f * tile + 3f * gap)) / 2f
                    for (i in 0 until 4) {
                        val tk = back(seg(t, start + 0.06f + i * 0.04f, start + 0.16f + i * 0.04f))
                        val tc = Offset(sx + i * (tile + gap) + tile / 2f, y + bh / 2f)
                        if (tk <= 0f) continue
                        withTransform({ scale(tk, tk, tc) }) {
                            drawRoundRect(colors[i], Offset(tc.x - tile / 2f, tc.y - tile / 2f), Size(tile, tile), CornerRadius(tile * 0.24f))
                            letter(letters[word[i]], tc, tile, Color.White)
                        }
                    }
                }
            }
            bubble(w * 0.06f, h * 0.1f, true, "LOVE", arrayOf(ArtGreen, ArtYellow, ArtGrey, ArtGreen), 0.04f)
            bubble(w * 0.2f, h * 0.52f, false, "HUGS", arrayOf(ArtGrey, ArtGreen, ArtGreen, ArtYellow), 0.42f)
        }
    }
}

/** Daily Word: a five-letter row flips tile by tile into green, yellow and grey, then a second row follows. */
@Composable
internal fun DailyWordArt() {
    val loop = rememberLoop(7)
    val letters = rememberLetters("HEARTSWEET")
    Box(Modifier.fillMaxSize().artBg()) {
        Canvas(Modifier.fillMaxSize().loopFade(loop)) {
            val t = loop.value
            val w = size.width
            val h = size.height
            val tile = min(w * 0.158f, h * 0.2f)
            val gap = tile * 0.14f
            val x0 = (w - (5f * tile + 4f * gap)) / 2f
            val y0 = (h - (3f * tile + 2f * gap)) / 2f
            val rows = arrayOf("HEART", "SWEET", "")
            val res = arrayOf(
                arrayOf(ArtGrey, ArtYellow, ArtGrey, ArtGrey, ArtGreen),
                arrayOf(ArtGreen, ArtGreen, ArtGreen, ArtGreen, ArtGreen),
            )
            val startOf = floatArrayOf(0.08f, 0.5f)
            for (r in 0 until 3) {
                for (i in 0 until 5) {
                    val x = x0 + i * (tile + gap)
                    val y = y0 + r * (tile + gap)
                    val c = Offset(x + tile / 2f, y + tile / 2f)
                    val corner = CornerRadius(tile * 0.22f)
                    if (r == 2) {
                        drawRoundRect(Color.White.a(0.35f), Offset(x, y), Size(tile, tile), corner)
                        drawRoundRect(Color.White.a(0.8f), Offset(x, y), Size(tile, tile), corner, style = Stroke(tile * 0.07f))
                        continue
                    }
                    val appear = if (r == 0) 1f else back(seg(t, 0.38f + i * 0.02f, 0.46f + i * 0.02f))
                    if (appear <= 0f) {
                        drawRoundRect(Color.White.a(0.35f), Offset(x, y), Size(tile, tile), corner)
                        drawRoundRect(Color.White.a(0.8f), Offset(x, y), Size(tile, tile), corner, style = Stroke(tile * 0.07f))
                        continue
                    }
                    val fs = startOf[r] + i * 0.07f
                    val p = seg(t, fs, fs + 0.14f)
                    val sy = max(abs(cos(PI.toFloat() * p)), 0.03f)
                    withTransform({ scale(appear, appear * sy, c) }) {
                        if (p > 0.5f) {
                            drawRoundRect(res[r][i], Offset(x, y), Size(tile, tile), corner)
                            letter(letters[rows[r][i]], c, tile, Color.White)
                        } else {
                            drawRoundRect(Color.White, Offset(x, y), Size(tile, tile), corner)
                            drawRoundRect(ArtGrey.a(0.6f), Offset(x, y), Size(tile, tile), corner, style = Stroke(tile * 0.07f))
                            letter(letters[rows[r][i]], c, tile, ArtInk)
                        }
                    }
                }
            }
        }
    }
}

/** A few little hearts float up once and stay put over the letters art. */
@Composable
internal fun LettersHearts() {
    val loop = rememberLoop(8)
    Canvas(Modifier.fillMaxSize().loopFade(loop)) {
        val t = loop.value
        val w = size.width
        val h = size.height
        val u = min(w, h)
        for (k in 0..2) {
            val p = seg(t, k * 0.12f, k * 0.12f + 0.7f)
            val x = w * (0.22f + 0.28f * k) + sin((p * 1.2f + k) * PI.toFloat()) * u * 0.03f
            val y = mix(h * 0.5f, h * (0.14f + 0.05f * k), easeOut(p))
            heart(Offset(x, y), u * (0.06f + 0.012f * k), ArtRed.a(0.85f * seg(p, 0f, 0.2f)), shine = false)
        }
    }
}
