package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.ArcadeCore
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlin.math.abs
import kotlin.math.hypot

/** How the thumbs control what I am in. */
internal enum class PadMode { Walk, Car, Bike, Fly, Along }

private const val GAS = 1
private const val BRAKE = 2
private const val HAND = 4

/** Where a control sits, from its own lower corner, in dp. */
private class Spot(val x: Float, val y: Float, val right: Boolean) {
    fun at(w: Float, h: Float, density: Float, shift: Float) = Offset(if (right) w - (x + shift) * density else x * density, h - y * density)
}
private val BRAKE_AT = Spot(62f, 104f, false)
private val GAS_AT = Spot(146f, 116f, false)
private val HAND_AT = Spot(62f, 200f, false)
private val WHEEL_AT = Spot(98f, 128f, true)
private val LEVER_AT = Spot(62f, 168f, true)
private val BUTTON_AT = Spot(80f, 108f, true)
private const val WHEEL_R = 70f
private const val LEVER = 86f

/**
 * The controls. On foot: a stick that appears under the left thumb, and one big button. In the car and on the
 * motorbike: the pedals on the left and the steering on the right, which follows a thumb sliding sideways. In the
 * helicopter: the stick flies, and the lever on the right goes up and down. Everywhere else a finger looks around,
 * two fingers move closer and further away, and a short tap asks what was tapped. [shift] makes room at the right edge.
 */
@Composable
internal fun HangoutPads(mode: PadMode, icon: ImageVector, label: String, caption: Boolean, power: Int, shift: Float, onTap: (Float, Float) -> Unit) {
    var base by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    var down by remember { mutableIntStateOf(0) }
    /** The steering, or the lever: -1 to 1. */
    var slide by remember { mutableFloatStateOf(0f) }
    val shown by animateFloatAsState(slide, Motion.spring(dampingRatio = 0.7f, stiffness = 700f), label = "slide")
    DisposableEffect(Unit) { onDispose { ArcadeCore.input(0f, 0f, 0) } }
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = label }.pointerInput(mode, shift) {
            base = null; knob = Offset.Zero; down = 0; slide = 0f
            ArcadeCore.input(0f, 0f, 0)
            val reach = 58.dp.toPx()
            val slop = 10.dp.toPx()
            val turn = 2.6f / 360.dp.toPx()
            val drives = mode == PadMode.Car || mode == PadMode.Bike
            fun near(s: Spot, p: Offset, r: Float) = (p - s.at(size.width.toFloat(), size.height.toFloat(), density, shift)).getDistance() < r * density
            fun pedal(p: Offset): Int = when {
                near(GAS_AT, p, 58f) && p.x > (GAS_AT.x + BRAKE_AT.x) / 2f * density -> GAS
                near(BRAKE_AT, p, 54f) -> BRAKE
                near(HAND_AT, p, 42f) -> HAND
                else -> 0
            }
            val pedals = HashMap<PointerId, Int>()
            var stick: PointerId? = null
            var slider: PointerId? = null
            var from = 0f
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
                            val p = c.position
                            start[c.id] = p to c.uptimeMillis
                            val foot = if (drives) pedal(p) else 0
                            val low = p.y > size.height * 0.35f
                            when {
                                foot != 0 -> { pedals[c.id] = foot; moved += c.id }
                                drives && slider == null && near(WHEEL_AT, p, WHEEL_R + 34f) -> { slider = c.id; from = p.x; moved += c.id }
                                mode == PadMode.Fly && slider == null && abs(p.x - LEVER_AT.at(size.width.toFloat(), size.height.toFloat(), density, shift).x) < 52f * density && near(LEVER_AT, p, LEVER + 40f) -> { slider = c.id; from = p.y; moved += c.id }
                                mode == PadMode.Walk && button == null && near(BUTTON_AT, p, 62f) -> { button = c.id; moved += c.id }
                                (mode == PadMode.Walk || mode == PadMode.Fly) && stick == null && p.x < size.width * 0.45f && low -> { stick = c.id; base = p; knob = Offset.Zero }
                                eye == null -> eye = c.id
                                second == null -> { second = c.id; gap = 0f; moved += c.id; eye?.let { moved += it } }
                            }
                        } else if (!c.pressed) {
                            val s = start.remove(c.id)
                            if (s != null && !moved.remove(c.id) && c.uptimeMillis - s.second < 260L) {
                                onTap(c.position.x / size.width * 2f - 1f, 1f - c.position.y / size.height * 2f)
                            }
                            if (c.id == stick) { stick = null; base = null; knob = Offset.Zero }
                            if (c.id == slider) { slider = null; slide = 0f }
                            if (c.id == second) second = null
                            if (c.id == eye) { eye = second; second = null }
                            if (c.id == button) button = null
                            pedals.remove(c.id)
                        } else {
                            start[c.id]?.let { if ((c.position - it.first).getDistance() > slop) moved += c.id }
                            // A thumb can slide from one pedal to the next.
                            if (c.id in pedals) pedal(c.position).let { if (it != 0) pedals[c.id] = it }
                            if (c.id == slider) {
                                slide = if (drives) ((c.position.x - from) / (78f * density)).coerceIn(-1f, 1f) else ((from - c.position.y) / (LEVER * 0.7f * density)).coerceIn(-1f, 1f)
                            } else if (c.id == stick) {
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
                    down = when {
                        drives -> pedals.values.fold(0) { x, y -> x or y }
                        mode == PadMode.Fly -> if (slide > 0.2f) GAS else if (slide < -0.2f) BRAKE else 0
                        button != null -> ArcadeCore.STICK_BUTTON_A
                        else -> 0
                    }
                    if (drives) ArcadeCore.input(slide, 0f, down) else ArcadeCore.input(knob.x / reach, -knob.y / reach, down)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            fun Spot.here() = at(size.width, size.height, density, shift)
            when (mode) {
                PadMode.Walk, PadMode.Fly -> {
                    val b = base ?: Offset(92.dp.toPx(), size.height - 120.dp.toPx())
                    drawCircle(Color(0x40140810), 60.dp.toPx(), b)
                    drawCircle(Color(0x73FFFFFF), 60.dp.toPx(), b, style = Stroke(2.dp.toPx()))
                    for (i in 0 until 4) rotate(i * 90f, b) { chevron(b - Offset(0f, 45.dp.toPx()), 6.dp.toPx(), Color(0xA6FFFFFF)) }
                    knob(b + knob, 25.dp.toPx())
                    if (mode == PadMode.Fly) lever(LEVER_AT.here(), shown)
                }
                PadMode.Car, PadMode.Bike -> {
                    pedal(BRAKE_AT.here(), 66.dp.toPx(), 62.dp.toPx(), down and BRAKE != 0, Color(0xFFE0526F))
                    pedal(GAS_AT.here(), 58.dp.toPx(), 98.dp.toPx(), down and GAS != 0, Color(0xFF64C98B))
                    slider(WHEEL_AT.here(), shown)
                    if (mode == PadMode.Car) wheel(WHEEL_AT.here(), shown) else bars(WHEEL_AT.here(), shown)
                }
                PadMode.Along -> Unit
            }
            // How hard the ball will fly: let go while the bar is in the green part.
            if (power > 0) {
                val r = 66.dp.toPx()
                val at = BUTTON_AT.here() - Offset(r, r)
                fun arc(a: Float, b: Float, color: Color, wide: Float) = drawArc(color, 150f + 240f * a, 240f * (b - a), false, at, Size(r * 2, r * 2), style = Stroke(wide, cap = StrokeCap.Round))
                arc(0f, 1f, Color(0x80140810), 13.dp.toPx())
                arc(0.64f, 0.80f, Color(0xFF7BE0A0), 13.dp.toPx())
                arc(0f, ((power - 1) / 14f).coerceAtLeast(0.01f), Color.White, 5.dp.toPx())
            }
        }
        if (mode == PadMode.Walk) PadIcon(
            icon, label, caption, down != 0, if (caption) CandyCrimson else CandyRose,
            Modifier.align(Alignment.BottomEnd).padding(end = (BUTTON_AT.x + shift - 46f).dp, bottom = (BUTTON_AT.y - 46f).dp).size(92.dp),
        )
        if (mode == PadMode.Car || mode == PadMode.Bike) PadIcon(
            if (mode == PadMode.Bike) Lu.Wheelie else Lu.HandBrake, label, false, down and HAND != 0, CandyWine,
            Modifier.align(Alignment.BottomStart).padding(start = (HAND_AT.x - 29f).dp, bottom = (HAND_AT.y - 29f).dp).size(58.dp), 28f,
        )
    }
}

/** A round game button with a picture, and a word under it for what is not obvious. */
@Composable
internal fun PadIcon(icon: ImageVector, label: String, caption: Boolean, pressed: Boolean, candy: Candy, modifier: Modifier, size: Float = 40f) {
    CandySurface(candy, modifier, radius = 64.dp, depth = 7.dp, pressed = pressed) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LuIcon(icon, contentDescription = label, tint = Color.White, size = (if (caption) size - 8f else size).dp, duo = false)
            if (caption) Text(label, color = Color.White, fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

private fun DrawScope.chevron(c: Offset, s: Float, color: Color, wide: Float = 2.5f) {
    val p = Path().apply { moveTo(c.x - s, c.y + s * 0.5f); lineTo(c.x, c.y - s * 0.5f); lineTo(c.x + s, c.y + s * 0.5f) }
    drawPath(p, color, style = Stroke(wide.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.knob(c: Offset, r: Float) {
    drawCircle(Color(0x55140810), r, c + Offset(0f, r * 0.14f))
    drawCircle(Brush.verticalGradient(listOf(Color.White, Color(0xFFF3C4D0)), c.y - r, c.y + r), r, c)
    drawCircle(Color(0x33A03050), r * 0.58f, c, style = Stroke(2.dp.toPx()))
}

/** A metal pedal with rubber ribs. It tips back under the thumb. */
private fun DrawScope.pedal(c: Offset, w: Float, h: Float, pressed: Boolean, tint: Color) {
    scale(if (pressed) 0.95f else 1f, if (pressed) 0.88f else 1f, Offset(c.x, c.y + h / 2f)) {
        val a = Offset(c.x - w / 2f, c.y - h / 2f)
        val round = CornerRadius(14.dp.toPx())
        drawRoundRect(Color(0x80140810), a + Offset(0f, 5.dp.toPx()), Size(w, h), round)
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFF2EEF2), Color(0xFF9A93A0)), a.y, a.y + h), a, Size(w, h), round)
        drawRoundRect(if (pressed) tint else Color(0xFF3A3340), a + Offset(6.dp.toPx(), 6.dp.toPx()), Size(w - 12.dp.toPx(), h - 12.dp.toPx()), CornerRadius(9.dp.toPx()))
        val n = (h / 15.dp.toPx()).toInt()
        for (i in 1 until n) {
            val y = a.y + h * i / n
            drawLine(if (pressed) Color.White else tint, Offset(c.x - w * 0.28f, y), Offset(c.x + w * 0.28f, y), 4.dp.toPx(), StrokeCap.Round)
        }
    }
}

/** The groove the thumb slides along. */
private fun DrawScope.slider(c: Offset, k: Float) {
    val half = (WHEEL_R + 18f).dp.toPx()
    val y = c.y + (WHEEL_R + 16f).dp.toPx()
    drawLine(Color(0x80140810), Offset(c.x - half, y), Offset(c.x + half, y), 12.dp.toPx(), StrokeCap.Round)
    drawLine(Color(0xFFFF7D9A), Offset(c.x, y), Offset(c.x + k * (half - 4.dp.toPx()), y), 6.dp.toPx(), StrokeCap.Round)
    drawCircle(Color.White, 8.dp.toPx(), Offset(c.x + k * (half - 4.dp.toPx()), y))
}

private fun DrawScope.wheel(c: Offset, k: Float) {
    val r = WHEEL_R.dp.toPx()
    drawCircle(Color(0x59140810), r + 8.dp.toPx(), c)
    rotate(k * 115f, c) {
        drawCircle(Color(0xFFCFC6D3), r - 7.dp.toPx(), c, style = Stroke(20.dp.toPx()))
        drawCircle(Color(0xFF4A3B50), r - 7.dp.toPx(), c, style = Stroke(16.dp.toPx()))
        drawCircle(Color(0x59FFFFFF), r - 4.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        // A mark at the top shows how far it is turned.
        drawArc(Color(0xFFF0577C), -98f, 16f, false, c - Offset(r - 7.dp.toPx(), r - 7.dp.toPx()), Size((r - 7.dp.toPx()) * 2, (r - 7.dp.toPx()) * 2), style = Stroke(16.dp.toPx()))
        for (a in floatArrayOf(-8f, 188f, 90f)) rotate(a, c) { drawLine(Color(0xFFB9B0BD), c, c + Offset(r - 14.dp.toPx(), 0f), 11.dp.toPx()) }
        drawCircle(Color(0xFF2A212D), 21.dp.toPx(), c)
        drawCircle(Color(0xFFB9B0BD), 21.dp.toPx(), c, style = Stroke(2.dp.toPx()))
        val s = 9.dp.toPx()
        val p = Path().apply {
            moveTo(c.x, c.y + s)
            cubicTo(c.x - s * 1.9f, c.y - s * 0.2f, c.x - s * 0.8f, c.y - s * 1.5f, c.x, c.y - s * 0.4f)
            cubicTo(c.x + s * 0.8f, c.y - s * 1.5f, c.x + s * 1.9f, c.y - s * 0.2f, c.x, c.y + s)
        }
        drawPath(p, Color(0xFFF0577C))
    }
}

/** The handlebars of the motorbike. */
private fun DrawScope.bars(c: Offset, k: Float) {
    val r = WHEEL_R.dp.toPx()
    drawCircle(Color(0x59140810), r + 8.dp.toPx(), c)
    rotate(k * 42f, c) {
        val p = Path().apply {
            moveTo(c.x - r * 0.92f, c.y + r * 0.10f)
            lineTo(c.x - r * 0.52f, c.y - r * 0.08f)
            quadraticTo(c.x - r * 0.25f, c.y - r * 0.42f, c.x, c.y - r * 0.10f)
            quadraticTo(c.x + r * 0.25f, c.y - r * 0.42f, c.x + r * 0.52f, c.y - r * 0.08f)
            lineTo(c.x + r * 0.92f, c.y + r * 0.10f)
        }
        drawPath(p, Color(0xFFD5CED8), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (s in floatArrayOf(-1f, 1f)) {
            val (a, b) = c + Offset(s * r * 0.92f, r * 0.10f) to c + Offset(s * r * 0.58f, -r * 0.05f)
            drawLine(Color(0xFFCFC6D3), a, b, 20.dp.toPx(), StrokeCap.Round)
            drawLine(Color(0xFF8E2F4A), a, b, 16.dp.toPx(), StrokeCap.Round)
        }
        drawCircle(Color(0xFF2A212D), 17.dp.toPx(), c)
        drawCircle(Color(0xFFFFE9B8), 11.dp.toPx(), c)
        drawCircle(Color(0xFFD5CED8), 17.dp.toPx(), c, style = Stroke(3.dp.toPx()))
    }
}

/** Up and down. It goes back to the middle by itself, and the helicopter hovers. */
private fun DrawScope.lever(c: Offset, k: Float) {
    val h = LEVER.dp.toPx()
    val w = 27.dp.toPx()
    drawRoundRect(Color(0x66140810), c - Offset(w, h), Size(w * 2, h * 2), CornerRadius(w))
    drawRoundRect(Color(0x73FFFFFF), c - Offset(w, h), Size(w * 2, h * 2), CornerRadius(w), style = Stroke(2.dp.toPx()))
    for (i in 0..1) {
        chevron(c - Offset(0f, h - (18 + i * 11).dp.toPx()), 7.dp.toPx(), if (k > 0.2f) Color(0xFF7BE0A0) else Color(0xA6FFFFFF))
        rotate(180f, c) { chevron(c - Offset(0f, h - (18 + i * 11).dp.toPx()), 7.dp.toPx(), if (k < -0.2f) Color(0xFFFF8FA6) else Color(0xA6FFFFFF)) }
    }
    knob(c - Offset(0f, k * (h - w)), 25.dp.toPx())
}

/** Speed on a round dial, and the height in the helicopter under it. */
@Composable
internal fun SpeedDial(speed: () -> Int, height: (() -> Int)?, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val k = (speed() / 160f).coerceIn(0f, 1f)
                drawCircle(Color(0x99140810))
                val a = Offset(7.dp.toPx(), 7.dp.toPx())
                val s = Size(size.width - a.x * 2, size.height - a.y * 2)
                drawArc(Color(0x40FFFFFF), 135f, 270f, false, a, s, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                if (k > 0.005f) drawArc(if (k > 0.75f) Color(0xFFFF6B82) else Color(0xFFFFC857), 135f, 270f * k, false, a, s, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${speed()}", color = Color.White, fontSize = 23.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold)
                Text("km/h", color = Color(0xCCFFFFFF), fontSize = 10.sp, lineHeight = 11.sp)
            }
        }
        if (height != null) Text("\u2191 ${height()} m", Modifier.padding(top = 4.dp).clip(CircleShape).background(Color(0x99140810)).padding(horizontal = 10.dp, vertical = 3.dp), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
    }
}
