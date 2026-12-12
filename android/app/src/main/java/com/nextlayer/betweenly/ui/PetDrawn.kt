package com.nextlayer.betweenly.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.nextlayer.betweenly.R

/*
 * Pet accessories drawn in code: no image files, so the APK does not grow.
 * Every drawer paints into a box of w x h pixels whose top-left is (0, 0).
 * The box height is w * aspect, set in [petDrawnItems]. Where the box sits on the pet is [spotFor].
 *
 * TO ADD ONE MORE: write a drawer here, add a PetItem(id, slot, 0, label, aspect, draw) to
 * [petDrawnItems], add a case in spotFor, and add the label string. Ids go up to 40.
 */

private val Pink = Color(0xFFFF6FA3)
private val Rose = Color(0xFFD62448)
private val Gold = Color(0xFFFFC83D)
private val GoldDark = Color(0xFFE0A100)
private val Ink = Color(0xFF2A1A24)

private fun heart(cx: Float, cy: Float, s: Float): Path = Path().apply {
    moveTo(cx, cy + 0.9f * s)
    cubicTo(cx - 1.3f * s, cy + 0.1f * s, cx - 0.9f * s, cy - 0.9f * s, cx, cy - 0.35f * s)
    cubicTo(cx + 0.9f * s, cy - 0.9f * s, cx + 1.3f * s, cy + 0.1f * s, cx, cy + 0.9f * s)
    close()
}

private fun star(cx: Float, cy: Float, r: Float): Path = Path().apply {
    for (i in 0 until 10) {
        val a = -PI / 2 + i * PI / 5
        val rr = if (i % 2 == 0) r else r * 0.45f
        val x = cx + (rr * cos(a)).toFloat()
        val y = cy + (rr * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

private fun DrawScope.flower(c: Offset, r: Float, petal: Color) {
    for (i in 0 until 5) {
        val a = i * 2 * PI / 5 - PI / 2
        drawCircle(petal, r * 0.5f, Offset(c.x + (r * 0.55f * cos(a)).toFloat(), c.y + (r * 0.55f * sin(a)).toFloat()))
    }
    drawCircle(Gold, r * 0.34f, c)
}

internal fun DrawScope.drawFlowerCrown(w: Float, h: Float) {
    val stroke = h * 0.16f
    drawArc(
        Color(0xFF3FA55B), 180f, 180f, false,
        topLeft = Offset(stroke / 2, h * 0.30f), size = Size(w - stroke, h * 1.4f),
        style = Stroke(stroke, cap = StrokeCap.Round),
    )
    val petals = listOf(Pink, Color.White, Color(0xFFB993FF), Color.White, Pink)
    for (i in 0 until 5) {
        val a = PI + PI * (i + 0.5) / 5
        val x = w / 2 + (w / 2 - stroke / 2) * cos(a).toFloat()
        val y = h * 0.30f + h * 0.7f + h * 0.7f * sin(a).toFloat()
        flower(Offset(x, y), h * 0.30f, petals[i])
    }
}

internal fun DrawScope.drawBeanie(w: Float, h: Float) {
    val dome = Path().apply {
        moveTo(0f, h * 0.85f)
        cubicTo(0f, -h * 0.12f, w, -h * 0.12f, w, h * 0.85f)
        close()
    }
    drawPath(dome, Color(0xFF3AA8B8))
    for (i in 1..3) {
        val x = w * i / 4f
        drawLine(Color.White.copy(alpha = 0.25f), Offset(x, h * 0.2f), Offset(x, h * 0.72f), strokeWidth = w * 0.03f, cap = StrokeCap.Round)
    }
    drawRoundRect(Color(0xFF2B7F8D), Offset(-w * 0.02f, h * 0.68f), Size(w * 1.04f, h * 0.32f), CornerRadius(h * 0.14f))
    for (i in 1..9) {
        val x = w * i / 10f
        drawLine(Color.White.copy(alpha = 0.18f), Offset(x, h * 0.72f), Offset(x, h * 0.96f), strokeWidth = w * 0.015f)
    }
    drawCircle(Color.White, w * 0.085f, Offset(w / 2, h * 0.10f))
}

internal fun DrawScope.drawHalo(w: Float, h: Float) {
    drawOval(Gold.copy(alpha = 0.30f), Offset(w * 0.04f, h * 0.15f), Size(w * 0.92f, h * 0.7f), style = Stroke(h * 0.40f))
    drawOval(Gold, Offset(w * 0.06f, h * 0.25f), Size(w * 0.88f, h * 0.5f), style = Stroke(h * 0.22f))
}

internal fun DrawScope.drawStarClips(w: Float, h: Float) {
    val r = h * 0.46f
    for ((cx, cy, rr) in listOf(Triple(w * 0.10f, h * 0.55f, r), Triple(w * 0.90f, h * 0.55f, r * 0.85f))) {
        drawPath(star(cx, cy, rr * 1.15f), Gold.copy(alpha = 0.35f))
        drawPath(star(cx, cy, rr), Gold)
        drawPath(star(cx, cy, rr * 0.45f), Color.White.copy(alpha = 0.7f))
    }
}

internal fun DrawScope.drawHeadphones(w: Float, h: Float) {
    val band = w * 0.055f
    drawArc(
        Ink, 180f, 180f, false,
        topLeft = Offset(w * 0.085f, band / 2), size = Size(w * 0.83f, h * 1.3f),
        style = Stroke(band, cap = StrokeCap.Round),
    )
    for (x in listOf(0f, w * 0.80f)) {
        drawRoundRect(Rose, Offset(x, h * 0.46f), Size(w * 0.20f, h * 0.54f), CornerRadius(w * 0.08f))
        drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(x + w * 0.04f, h * 0.55f), Size(w * 0.12f, h * 0.36f), CornerRadius(w * 0.05f))
    }
}

internal fun DrawScope.drawHairBow(w: Float, h: Float) {
    val cy = h / 2
    val left = Path().apply {
        moveTo(w * 0.5f, cy)
        cubicTo(w * 0.28f, -h * 0.1f, 0f, h * 0.05f, 0f, cy)
        cubicTo(0f, h * 0.95f, w * 0.28f, h * 1.1f, w * 0.5f, cy)
        close()
    }
    val right = Path().apply {
        moveTo(w * 0.5f, cy)
        cubicTo(w * 0.72f, -h * 0.1f, w, h * 0.05f, w, cy)
        cubicTo(w, h * 0.95f, w * 0.72f, h * 1.1f, w * 0.5f, cy)
        close()
    }
    drawPath(left, Pink)
    drawPath(right, Pink)
    drawPath(left, Rose.copy(alpha = 0.35f), style = Stroke(w * 0.02f))
    drawPath(right, Rose.copy(alpha = 0.35f), style = Stroke(w * 0.02f))
    drawCircle(Rose, w * 0.12f, Offset(w / 2, cy))
    drawCircle(Color.White.copy(alpha = 0.35f), w * 0.04f, Offset(w * 0.47f, cy - w * 0.03f))
}

internal fun DrawScope.drawRoundGlasses(w: Float, h: Float) {
    val r = h * 0.46f
    val lx = w * 0.27f
    val rx = w * 0.73f
    val cy = h / 2
    for (cx in listOf(lx, rx)) {
        drawCircle(Color(0xFF8FD3FF).copy(alpha = 0.22f), r, Offset(cx, cy))
        drawCircle(Ink, r, Offset(cx, cy), style = Stroke(w * 0.022f))
        drawArc(Color.White.copy(alpha = 0.55f), 200f, 50f, false, Offset(cx - r * 0.7f, cy - r * 0.7f), Size(r * 1.4f, r * 1.4f), style = Stroke(w * 0.014f, cap = StrokeCap.Round))
    }
    drawArc(Ink, 200f, 140f, false, Offset(lx + r - w * 0.02f, cy - h * 0.2f), Size(rx - lx - 2 * r + w * 0.04f, h * 0.4f), style = Stroke(w * 0.02f))
}

internal fun DrawScope.drawCheeks(w: Float, h: Float) {
    for (cx in listOf(w * 0.12f, w * 0.88f)) {
        drawOval(Pink.copy(alpha = 0.45f), Offset(cx - w * 0.11f, h * 0.15f), Size(w * 0.22f, h * 0.7f))
        drawPath(heart(cx, h * 0.5f, w * 0.045f), Rose.copy(alpha = 0.75f))
    }
}

internal fun DrawScope.drawNecklace(w: Float, h: Float) {
    drawArc(
        GoldDark, 0f, 180f, false,
        topLeft = Offset(w * 0.02f, -h * 0.30f), size = Size(w * 0.96f, h * 1.05f),
        style = Stroke(w * 0.025f, cap = StrokeCap.Round),
    )
    drawPath(heart(w / 2, h * 0.80f, w * 0.12f), Rose)
    drawPath(heart(w / 2 - w * 0.03f, h * 0.76f, w * 0.04f), Color.White.copy(alpha = 0.55f))
}

internal fun DrawScope.drawBellCollar(w: Float, h: Float) {
    drawRoundRect(Rose, Offset(0f, h * 0.05f), Size(w, h * 0.30f), CornerRadius(h * 0.15f))
    drawLine(Color.White.copy(alpha = 0.3f), Offset(w * 0.06f, h * 0.14f), Offset(w * 0.94f, h * 0.14f), strokeWidth = h * 0.04f, cap = StrokeCap.Round)
    val r = h * 0.30f
    val c = Offset(w / 2, h * 0.66f)
    drawCircle(GoldDark, r, c)
    drawCircle(Gold, r * 0.86f, c)
    drawArc(Color.White.copy(alpha = 0.55f), 200f, 60f, false, Offset(c.x - r * 0.6f, c.y - r * 0.6f), Size(r * 1.2f, r * 1.2f), style = Stroke(h * 0.04f, cap = StrokeCap.Round))
    drawLine(GoldDark, Offset(c.x - r * 0.7f, c.y + r * 0.25f), Offset(c.x + r * 0.7f, c.y + r * 0.25f), strokeWidth = h * 0.045f)
    drawCircle(GoldDark, r * 0.14f, Offset(c.x, c.y + r * 0.55f))
}

internal fun DrawScope.drawCape(w: Float, h: Float) {
    val red = Color(0xFFD62448)
    val dark = Color(0xFF9F1830)
    val left = Path().apply {
        moveTo(w * 0.28f, 0f)
        cubicTo(w * 0.14f, h * 0.30f, w * 0.02f, h * 0.65f, 0f, h)
        cubicTo(w * 0.15f, h * 0.92f, w * 0.26f, h * 0.96f, w * 0.34f, h * 0.88f)
        cubicTo(w * 0.32f, h * 0.55f, w * 0.34f, h * 0.30f, w * 0.38f, h * 0.06f)
        close()
    }
    val right = Path().apply {
        moveTo(w * 0.72f, 0f)
        cubicTo(w * 0.86f, h * 0.30f, w * 0.98f, h * 0.65f, w, h)
        cubicTo(w * 0.85f, h * 0.92f, w * 0.74f, h * 0.96f, w * 0.66f, h * 0.88f)
        cubicTo(w * 0.68f, h * 0.55f, w * 0.66f, h * 0.30f, w * 0.62f, h * 0.06f)
        close()
    }
    drawPath(left, red)
    drawPath(right, red)
    drawPath(left, dark, style = Stroke(w * 0.015f))
    drawPath(right, dark, style = Stroke(w * 0.015f))
    drawLine(Gold, Offset(w * 0.30f, h * 0.03f), Offset(w * 0.70f, h * 0.03f), strokeWidth = h * 0.035f, cap = StrokeCap.Round)
    drawCircle(Gold, w * 0.04f, Offset(w * 0.30f, h * 0.03f))
    drawCircle(Gold, w * 0.04f, Offset(w * 0.70f, h * 0.03f))
}

internal fun DrawScope.drawBalloon(w: Float, h: Float) {
    val s = w * 0.42f
    val c = Offset(w / 2, w * 0.5f)
    val string = Path().apply {
        moveTo(c.x, c.y + s * 0.9f)
        cubicTo(w * 0.30f, h * 0.60f, w * 0.72f, h * 0.78f, w * 0.48f, h)
    }
    drawPath(string, Color.White.copy(alpha = 0.85f), style = Stroke(w * 0.018f, cap = StrokeCap.Round))
    drawPath(heart(c.x, c.y, s), Rose)
    drawPath(heart(c.x - s * 0.33f, c.y - s * 0.35f, s * 0.22f), Color.White.copy(alpha = 0.5f))
}

internal fun DrawScope.drawWand(w: Float, h: Float) {
    drawLine(Color(0xFFEFE6F5), Offset(w * 0.18f, h * 0.95f), Offset(w * 0.64f, h * 0.38f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
    drawLine(Pink, Offset(w * 0.18f, h * 0.95f), Offset(w * 0.30f, h * 0.80f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
    val c = Offset(w * 0.70f, h * 0.30f)
    drawPath(star(c.x, c.y, w * 0.34f), Gold.copy(alpha = 0.35f))
    drawPath(star(c.x, c.y, w * 0.27f), Gold)
    drawPath(star(c.x + w * 0.20f, c.y - h * 0.10f, w * 0.06f), Color.White)
    drawPath(star(c.x - w * 0.24f, c.y + h * 0.08f, w * 0.05f), Color.White)
}

internal fun DrawScope.drawSantaHat(w: Float, h: Float) {
    val body = Path().apply {
        moveTo(w * 0.08f, h * 0.80f)
        cubicTo(w * 0.20f, h * 0.10f, w * 0.70f, -h * 0.05f, w * 0.92f, h * 0.30f)
        cubicTo(w * 0.80f, h * 0.30f, w * 0.78f, h * 0.50f, w * 0.92f, h * 0.80f)
        close()
    }
    drawPath(body, Color(0xFFE53935))
    drawPath(body, Color(0xFFB71C1C), style = Stroke(w * 0.015f))
    drawRoundRect(Color.White, Offset(0f, h * 0.72f), Size(w, h * 0.26f), CornerRadius(h * 0.13f))
    drawCircle(Color.White, h * 0.15f, Offset(w * 0.92f, h * 0.30f))
}

internal fun DrawScope.drawCatEars(w: Float, h: Float) {
    drawArc(Ink, 190f, 160f, false, Offset(w * 0.04f, h * 0.55f), Size(w * 0.92f, h * 0.9f), style = Stroke(h * 0.10f, cap = StrokeCap.Round))
    for (left in listOf(true, false)) {
        val x0 = if (left) w * 0.10f else w * 0.58f
        val ear = Path().apply {
            moveTo(x0, h * 0.78f)
            lineTo(x0 + w * 0.10f, h * 0.02f)
            lineTo(x0 + w * 0.32f, h * 0.70f)
            close()
        }
        drawPath(ear, Ink)
        val inner = Path().apply {
            moveTo(x0 + w * 0.06f, h * 0.70f)
            lineTo(x0 + w * 0.11f, h * 0.22f)
            lineTo(x0 + w * 0.25f, h * 0.66f)
            close()
        }
        drawPath(inner, Pink)
    }
}

internal fun DrawScope.drawStarGlasses(w: Float, h: Float) {
    val cy = h * 0.5f
    val r = h * 0.55f
    for (cx in listOf(w * 0.27f, w * 0.73f)) {
        drawPath(star(cx, cy, r), Color(0xFFFF4FA0))
        drawPath(star(cx, cy, r * 0.70f), Color(0xFF2A1A24).copy(alpha = 0.75f))
        drawCircle(Color.White.copy(alpha = 0.6f), r * 0.10f, Offset(cx - r * 0.18f, cy - r * 0.15f))
    }
    drawLine(Color(0xFFFF4FA0), Offset(w * 0.40f, cy - h * 0.05f), Offset(w * 0.60f, cy - h * 0.05f), strokeWidth = h * 0.10f, cap = StrokeCap.Round)
}

internal fun DrawScope.drawMoustache(w: Float, h: Float) {
    val tash = Path().apply {
        moveTo(w * 0.5f, h * 0.35f)
        cubicTo(w * 0.38f, h * 0.05f, w * 0.12f, h * 0.10f, w * 0.02f, h * 0.45f)
        cubicTo(w * 0.10f, h * 0.30f, w * 0.18f, h * 0.95f, w * 0.5f, h * 0.62f)
        cubicTo(w * 0.82f, h * 0.95f, w * 0.90f, h * 0.30f, w * 0.98f, h * 0.45f)
        cubicTo(w * 0.88f, h * 0.10f, w * 0.62f, h * 0.05f, w * 0.5f, h * 0.35f)
        close()
    }
    drawPath(tash, Color(0xFF4A2C1E))
}

internal fun DrawScope.drawPearls(w: Float, h: Float) {
    val n = 11
    for (i in 0 until n) {
        val a = PI * i / (n - 1)
        val x = w / 2 - (w * 0.46f) * cos(a).toFloat()
        val y = h * 0.10f + (h * 0.70f) * sin(a).toFloat()
        val r = w * 0.045f
        drawCircle(Color(0xFFF7F1E8), r, Offset(x, y))
        drawCircle(Color(0xFFD8CBB8), r, Offset(x, y), style = Stroke(w * 0.008f))
        drawCircle(Color.White, r * 0.35f, Offset(x - r * 0.3f, y - r * 0.3f))
    }
}

internal fun DrawScope.drawRose(w: Float, h: Float) {
    drawLine(Color(0xFF2E8B57), Offset(w * 0.5f, h * 0.35f), Offset(w * 0.5f, h * 0.98f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
    val leaf = Path().apply {
        moveTo(w * 0.5f, h * 0.65f)
        cubicTo(w * 0.85f, h * 0.50f, w * 0.95f, h * 0.70f, w * 0.5f, h * 0.72f)
        close()
    }
    drawPath(leaf, Color(0xFF3FA55B))
    val c = Offset(w * 0.5f, h * 0.22f)
    drawCircle(Rose, w * 0.30f, c)
    drawCircle(Color(0xFFE8455F), w * 0.21f, Offset(c.x - w * 0.03f, c.y + w * 0.02f))
    drawArc(Color(0xFF9E1030), 30f, 260f, false, Offset(c.x - w * 0.12f, c.y - w * 0.12f), Size(w * 0.24f, w * 0.24f), style = Stroke(w * 0.035f, cap = StrokeCap.Round))
}

/** Accessories drawn in code. Slots: 0 head, 1 face, 2 neck, 3 hand or body. */
val petDrawnItems = listOf(
    PetItem(9, 0, 0, R.string.acc_flowercrown, 0.50f) { w, h -> drawFlowerCrown(w, h) },
    PetItem(10, 0, 0, R.string.acc_beanie, 0.80f) { w, h -> drawBeanie(w, h) },
    PetItem(12, 0, 0, R.string.acc_starclips, 0.30f) { w, h -> drawStarClips(w, h) },
    PetItem(13, 0, 0, R.string.acc_headphones, 0.75f) { w, h -> drawHeadphones(w, h) },
    PetItem(14, 0, 0, R.string.acc_hairbow, 0.70f) { w, h -> drawHairBow(w, h) },
    PetItem(16, 1, 0, R.string.acc_cheeks, 0.25f) { w, h -> drawCheeks(w, h) },
    PetItem(17, 2, 0, R.string.acc_necklace, 0.70f) { w, h -> drawNecklace(w, h) },
    PetItem(18, 2, 0, R.string.acc_bellcollar, 0.50f) { w, h -> drawBellCollar(w, h) },
    PetItem(22, 0, 0, R.string.acc_santa, 0.62f) { w, h -> drawSantaHat(w, h) },
    PetItem(23, 0, 0, R.string.acc_catears, 0.45f) { w, h -> drawCatEars(w, h) },
    PetItem(24, 1, 0, R.string.acc_starglasses, 0.42f) { w, h -> drawStarGlasses(w, h) },
    PetItem(25, 1, 0, R.string.acc_moustache, 0.36f) { w, h -> drawMoustache(w, h) },
    PetItem(26, 2, 0, R.string.acc_pearls, 0.55f) { w, h -> drawPearls(w, h) },
    PetItem(27, 3, 0, R.string.acc_rose, 1.6f) { w, h -> drawRose(w, h) },
)
