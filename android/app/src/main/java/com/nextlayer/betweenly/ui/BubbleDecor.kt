package com.nextlayer.betweenly.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Little animals and flowers that stick out of a bubble's corners. All drawn in code, nothing
 * downloaded. Two passes: [decoBack] runs before the bubble is painted (parts that hide behind it,
 * like ears and claws) and [decoFront] after it (faces, flowers, spots).
 *
 * Geometry: the bubble body spans x from [side] to w - [side] and y from [top] to [bodyBottom]. [left]
 * is the side the character leans to (the open side of the bubble).
 */
internal fun DrawScope.decoBack(style: BubbleStyle, c: Color, left: Boolean, w: Float, top: Float, side: Float, bodyBottom: Float) {
    fun dp(v: Float) = v.dp.toPx()
    val dark = lerp(c, Color.Black, 0.3f)
    val x0 = side
    val x1 = w - side
    when (style) {
        BubbleStyle.CRAB -> {
            // Claws on both top corners, each with a small notch, and two eye stalks.
            for (right in booleanArrayOf(false, true)) {
                val cx = if (right) x1 - dp(2f) else x0 + dp(2f)
                val cy = top + dp(1f)
                drawCircle(c, dp(9f), Offset(cx, cy))
                val notch = Path().apply {
                    moveTo(cx, cy - dp(9f))
                    lineTo(cx + (if (right) -dp(5f) else dp(5f)), cy - dp(2f))
                    lineTo(cx + (if (right) dp(5f) else -dp(5f)), cy - dp(2f))
                    close()
                }
                drawPath(notch, dark)
            }
            for (ex in floatArrayOf(x0 + dp(26f), x1 - dp(26f))) {
                drawLine(c, Offset(ex, top + dp(3f)), Offset(ex, top - dp(5f)), strokeWidth = dp(2.4f), cap = StrokeCap.Round)
            }
        }
        BubbleStyle.KITTY -> {
            val inner = lerp(c, Color(0xFFFF8FB0), 0.6f)
            for (right in booleanArrayOf(false, true)) {
                val s = if (right) -1f else 1f
                val bx = if (right) x1 - dp(8f) else x0 + dp(8f)
                val ear = Path().apply {
                    moveTo(bx, top + dp(4f))
                    lineTo(bx + s * dp(4f), top - dp(11f))
                    lineTo(bx + s * dp(18f), top + dp(2f))
                    close()
                }
                drawPath(ear, c)
                drawPath(ear, c, style = Stroke(dp(3.5f), join = StrokeJoin.Round))
                val earIn = Path().apply {
                    moveTo(bx + s * dp(3f), top + dp(2f))
                    lineTo(bx + s * dp(5f), top - dp(6f))
                    lineTo(bx + s * dp(12f), top + dp(2f))
                    close()
                }
                drawPath(earIn, inner)
                drawPath(earIn, inner, style = Stroke(dp(2f), join = StrokeJoin.Round))
            }
            // Whiskers poking out of the sides.
            val wc = dark.copy(alpha = 0.75f)
            val mid = (top + bodyBottom) / 2f
            for (k in -1..1) {
                drawLine(wc, Offset(x0 + dp(4f), mid + k * dp(5f)), Offset(x0 - dp(6f), mid + k * dp(8f)), strokeWidth = dp(1.2f), cap = StrokeCap.Round)
                drawLine(wc, Offset(x1 - dp(4f), mid + k * dp(5f)), Offset(x1 + dp(6f), mid + k * dp(8f)), strokeWidth = dp(1.2f), cap = StrokeCap.Round)
            }
        }
        BubbleStyle.BUNNY -> {
            val inner = lerp(c, Color(0xFFFF8FB0), 0.55f)
            val dir = if (left) 1f else -1f
            val start = if (left) x0 + dp(14f) else x1 - dp(14f)
            for (k in 0..1) {
                val ex = start + dir * k * dp(14f)
                val tilt = dir * (if (k == 0) -dp(2f) else dp(3f))
                val ear = Path().apply {
                    moveTo(ex - dp(5f), top + dp(4f))
                    cubicTo(ex - dp(6f) + tilt, top - dp(14f), ex + dp(1f) + tilt, top - dp(26f), ex + tilt + dp(0.5f), top - dp(26f))
                    cubicTo(ex + dp(7f) + tilt, top - dp(24f), ex + dp(6f), top - dp(10f), ex + dp(5f), top + dp(4f))
                    close()
                }
                drawPath(ear, c)
                drawPath(ear, c, style = Stroke(dp(3.5f), join = StrokeJoin.Round))
                val earIn = Path().apply {
                    moveTo(ex - dp(2f), top + dp(2f))
                    cubicTo(ex - dp(3f) + tilt, top - dp(10f), ex + tilt, top - dp(19f), ex + tilt + dp(0.5f), top - dp(19f))
                    cubicTo(ex + dp(4f) + tilt, top - dp(17f), ex + dp(3f), top - dp(8f), ex + dp(2f), top + dp(2f))
                    close()
                }
                drawPath(earIn, inner)
            }
            // Fluffy tail on the other bottom corner.
            val tx = if (left) x1 - dp(2f) else x0 + dp(2f)
            drawCircle(lerp(c, Color.White, 0.75f), dp(6.5f), Offset(tx, bodyBottom - dp(3f)))
        }
        BubbleStyle.BEAR -> {
            val inner = lerp(c, Color.White, 0.45f)
            for (right in booleanArrayOf(false, true)) {
                val cx = if (right) x1 - dp(12f) else x0 + dp(12f)
                drawCircle(c, dp(8f), Offset(cx, top + dp(1f)))
                drawCircle(inner, dp(4.2f), Offset(cx, top - dp(0.5f)))
            }
        }
        BubbleStyle.MOO -> {
            // Two small rounded horns sitting on top, and floppy ears out at the corners.
            val horn = Color(0xFFE9D6A4)
            val earOut = lerp(c, Color(0xFF2A2328), 0.14f)
            val earIn = lerp(c, Color(0xFFFFB3C1), 0.7f)
            for (right in booleanArrayOf(false, true)) {
                val out = if (right) 1f else -1f
                val ecx = if (right) x1 - dp(1f) else x0 + dp(1f)
                val ecy = top + dp(5f)
                rotate(out * 22f, Offset(ecx, ecy)) {
                    drawOval(earOut, Offset(ecx - dp(7.5f), ecy - dp(4.5f)), Size(dp(15f), dp(9f)))
                    drawOval(earIn, Offset(ecx - dp(4.5f), ecy - dp(2.2f)), Size(dp(9f), dp(4.8f)))
                }
                val hx = if (right) x1 - dp(21f) else x0 + dp(21f)
                val hy = top - dp(2f)
                rotate(out * 12f, Offset(hx, hy)) {
                    drawRoundRect(horn, Offset(hx - dp(3.25f), hy - dp(5.5f)), Size(dp(6.5f), dp(11f)), CornerRadius(dp(3.25f)))
                }
            }
        }
        BubbleStyle.PANDA -> {
            val ink = lerp(c, Color(0xFF1E1B22), 0.88f)
            for (right in booleanArrayOf(false, true)) {
                val cx = if (right) x1 - dp(13f) else x0 + dp(13f)
                drawCircle(ink, dp(7.5f), Offset(cx, top + dp(1f)))
            }
            val dir = if (left) 1f else -1f
            for (k in 0..1) {
                val fx = (if (left) x0 + dp(12f) else x1 - dp(12f)) + dir * k * dp(15f)
                drawRoundRect(ink, Offset(fx - dp(6f), bodyBottom - dp(5f)), Size(dp(12f), dp(11f)), CornerRadius(dp(5.5f)))
            }
        }
        BubbleStyle.STRAWBERRY -> {
            val leaf = Color(0xFF3FA34D)
            val cx = if (left) x0 + dp(26f) else x1 - dp(26f)
            for (deg in floatArrayOf(-58f, 58f, -24f, 24f)) {
                rotate(deg, Offset(cx, top + dp(1f))) { drawPath(leafPath(cx, top + dp(1f), dp(11f), dp(4.2f)), leaf) }
            }
            drawPath(leafPath(cx, top + dp(1f), dp(13f), dp(4.6f)), lerp(leaf, Color.White, 0.12f))
        }
        BubbleStyle.CHICK -> {
            val dark = lerp(c, Color(0xFFFF9A2E), 0.35f)
            val orange = Color(0xFFFF9A2E)
            val dir = if (left) 1f else -1f
            val tx = if (left) x0 + dp(24f) else x1 - dp(24f)
            for (k in -1..1) {
                rotate(k * 22f, Offset(tx, top + dp(2f))) {
                    drawRoundRect(dark, Offset(tx - dp(2.2f), top - dp(8f)), Size(dp(4.4f), dp(11f)), CornerRadius(dp(2.2f)))
                }
            }
            val bx = if (left) x0 else x1
            val by = top + dp(18f)
            val beak = Path().apply {
                moveTo(bx + dir * dp(3f), by - dp(4.5f))
                lineTo(bx - dir * dp(6f), by + dp(0.5f))
                lineTo(bx + dir * dp(3f), by + dp(5f))
                close()
            }
            drawPath(beak, orange)
            drawPath(beak, orange, style = Stroke(dp(2f), join = StrokeJoin.Round))
            for (k in 0..1) {
                val fx = (if (left) x0 + dp(18f) else x1 - dp(18f)) + dir * k * dp(12f)
                drawRoundRect(orange, Offset(fx - dp(4f), bodyBottom - dp(2f)), Size(dp(8f), dp(7f)), CornerRadius(dp(3f)))
            }
        }
        BubbleStyle.FROGGY -> {
            // The two bulging eye sockets share the bubble's colour, so the eyes grow out of it.
            for (ex in floatArrayOf(x0 + dp(24f), x1 - dp(24f))) drawCircle(c, dp(9f), Offset(ex, top + dp(1f)))
        }
        else -> Unit
    }
}

internal fun DrawScope.decoFront(style: BubbleStyle, c: Color, left: Boolean, w: Float, top: Float, side: Float, bodyBottom: Float) {
    fun dp(v: Float) = v.dp.toPx()
    val x0 = side
    val x1 = w - side
    fun eye(center: Offset, r: Float, pupil: Float, look: Float = 0f) {
        drawCircle(Color.White, r, center)
        drawCircle(Color(0xFF1A1020), pupil, Offset(center.x + look, center.y + pupil * 0.2f))
        drawCircle(Color.White, pupil * 0.35f, Offset(center.x + look - pupil * 0.3f, center.y - pupil * 0.3f))
    }
    when (style) {
        BubbleStyle.CRAB -> {
            for (ex in floatArrayOf(x0 + dp(26f), x1 - dp(26f))) eye(Offset(ex, top - dp(7f)), dp(5f), dp(2.2f))
            // A pale shine line along the top, like a shell.
            drawRoundRect(
                lerp(c, Color.White, 0.55f),
                Offset(x0 + dp(14f), top + dp(5f)),
                Size(x1 - x0 - dp(28f), dp(2.2f)),
                CornerRadius(dp(1.1f)),
            )
        }
        BubbleStyle.FROGGY -> {
            for (ex in floatArrayOf(x0 + dp(24f), x1 - dp(24f))) eye(Offset(ex, top - dp(1f)), dp(6.5f), dp(3f), look = if (left) dp(1f) else -dp(1f))
            // Orange stripe along the bottom edge.
            drawRoundRect(
                Color(0xFFFF6B3D),
                Offset(x0 + dp(12f), bodyBottom - dp(6f)),
                Size(x1 - x0 - dp(24f), dp(3f)),
                CornerRadius(dp(1.5f)),
            )
        }
        BubbleStyle.BLOSSOM -> {
            fun flower(center: Offset, r: Float, petal: Color, mid: Color) {
                for (k in 0 until 5) {
                    val a = Math.toRadians(k * 72.0 - 90.0)
                    val p = Offset(center.x + (Math.cos(a) * r * 0.95f).toFloat(), center.y + (Math.sin(a) * r * 0.95f).toFloat())
                    drawCircle(petal, r * 0.62f, p)
                    drawCircle(lerp(petal, Color(0xFFB03A6E), 0.45f), r * 0.62f, p, style = Stroke(dp(0.9f)))
                }
                drawCircle(mid, r * 0.5f, center)
            }
            val petal = Color(0xFFFFD1E0)
            val mid = Color(0xFFFFC94D)
            flower(Offset(x0 + dp(3f), top + dp(2f)), dp(7f), petal, mid)
            flower(Offset(x1 - dp(3f), bodyBottom - dp(2f)), dp(5.5f), petal, mid)
            // Tiny sparkles.
            drawCircle(Color(0xFFFFFFFF), dp(1.8f), Offset(x0 + dp(20f), top - dp(2f)))
            drawCircle(Color(0xFFFFFFFF), dp(1.4f), Offset(x1 - dp(22f), bodyBottom + dp(3f)))
        }
        BubbleStyle.PANDA -> {
            val nx = if (left) x0 + dp(16f) else x1 - dp(16f)
            drawCircle(Color(0xFFFF9DB5).copy(alpha = 0.8f), dp(4f), Offset(if (left) nx - dp(8f) else nx + dp(8f), bodyBottom - dp(8f)))
            drawRoundRect(Color(0xFF1E1B22), Offset(nx - dp(4f), bodyBottom - dp(8f)), Size(dp(8f), dp(5.5f)), CornerRadius(dp(2.8f)))
            drawCircle(Color.White.copy(alpha = 0.7f), dp(1f), Offset(nx - dp(1.5f), bodyBottom - dp(6.6f)))
        }
        BubbleStyle.STRAWBERRY -> {
            val seed = Color(0xFFFFE9A0).copy(alpha = 0.85f)
            val body = Path().apply { addRoundRect(RoundRect(x0, top, x1, bodyBottom, CornerRadius(dp(20f)))) }
            val fx = if (left) x1 else x0
            val dir = if (left) -1f else 1f
            clipPath(body) {
                val pts = floatArrayOf(10f, 7f, 22f, 14f, 36f, 6f, 50f, 15f, 64f, 7f)
                var i = 0
                while (i < pts.size) {
                    val px = fx + dir * dp(pts[i])
                    if (px > x0 + dp(6f) && px < x1 - dp(6f)) {
                        val py = if (pts[i + 1] > 10f) bodyBottom - dp(pts[i + 1] - 8f) else top + dp(pts[i + 1])
                        drawOval(seed, Offset(px - dp(1.3f), py - dp(2f)), Size(dp(2.6f), dp(4f)))
                    }
                    i += 2
                }
            }
        }
        BubbleStyle.CHICK -> {
            val dir = if (left) 1f else -1f
            val ex = if (left) x0 + dp(13f) else x1 - dp(13f)
            val ey = top + dp(11f)
            drawCircle(Color(0xFF1A1020), dp(2.3f), Offset(ex, ey))
            drawCircle(Color.White, dp(0.8f), Offset(ex - dp(0.7f), ey - dp(0.8f)))
            // Cheek under the eye, toward the beak, so it never sits on the text.
            drawCircle(Color(0xFFFF9DB5).copy(alpha = 0.7f), dp(2.6f), Offset(ex - dir * dp(4f), ey + dp(7.5f)))
        }
        BubbleStyle.STARRY -> {
            val gold = Color(0xFFFFE9A8)
            val mx = if (left) x0 + dp(24f) else x1 - dp(24f)
            val moon = Path.combine(
                PathOperation.Difference,
                Path().apply { addOval(Rect(Offset(mx, top - dp(2f)), dp(8f))) },
                Path().apply { addOval(Rect(Offset(mx + (if (left) dp(4.5f) else -dp(4.5f)), top - dp(4f)), dp(7f))) },
            )
            drawPath(moon, gold)
            val fx = if (left) x1 else x0
            val dir = if (left) -1f else 1f
            sparkle(fx + dir * dp(14f), top - dp(4f), dp(4.5f), gold)
            sparkle(fx + dir * dp(30f), top + dp(2f), dp(2.6f), gold.copy(alpha = 0.8f))
            sparkle(if (left) x0 + dp(12f) else x1 - dp(12f), bodyBottom - dp(9f), dp(2.6f), gold.copy(alpha = 0.8f))
        }
        BubbleStyle.MOO -> {
            // Soft patches, cut off by the bubble's own edge like real cow markings.
            val spot = lerp(c, Color(0xFF2A2328), 0.3f)
            val fx = if (left) x1 else x0
            val dir = if (left) -1f else 1f
            val body = Path().apply { addRoundRect(RoundRect(x0, top, x1, bodyBottom, CornerRadius(dp(20f)))) }
            clipPath(body) {
                drawOval(spot, Offset(fx + dir * dp(8f) - dp(14f), top - dp(5f)), Size(dp(28f), dp(17f)))
                if (x1 - x0 > dp(96f)) {
                    drawOval(spot, Offset(fx + dir * dp(36f) - dp(8f), bodyBottom - dp(5f)), Size(dp(16f), dp(10f)))
                }
            }
            // Pink muzzle on the leaning corner.
            val nx = if (left) x0 + dp(7f) else x1 - dp(27f)
            drawRoundRect(Color(0xFFFFB3C1), Offset(nx, bodyBottom - dp(5f)), Size(dp(20f), dp(10f)), CornerRadius(dp(5f)))
            drawCircle(Color(0xFFB0506A), dp(1.5f), Offset(nx + dp(6.5f), bodyBottom))
            drawCircle(Color(0xFFB0506A), dp(1.5f), Offset(nx + dp(13.5f), bodyBottom))
        }
        BubbleStyle.BEAR -> {
            // A little pale muzzle on the leaning corner.
            val mx = if (left) x0 + dp(4f) else x1 - dp(26f)
            drawRoundRect(lerp(c, Color.White, 0.5f), Offset(mx, bodyBottom - dp(5f)), Size(dp(22f), dp(10f)), CornerRadius(dp(5f)))
            drawCircle(Color(0xFF3A2418), dp(1.8f), Offset(mx + dp(11f), bodyBottom - dp(1f)))
        }
        else -> Unit
    }
}

/** A leaf pointing up from [bx], [by]: a pointed oval of length [len] and half width [half]. */
private fun leafPath(bx: Float, by: Float, len: Float, half: Float): Path = Path().apply {
    moveTo(bx, by)
    cubicTo(bx - half * 1.6f, by - len * 0.35f, bx - half, by - len * 0.85f, bx, by - len)
    cubicTo(bx + half, by - len * 0.85f, bx + half * 1.6f, by - len * 0.35f, bx, by)
    close()
}

/** A four-point sparkle centred on [cx], [cy] with arms of length [r]. */
private fun DrawScope.sparkle(cx: Float, cy: Float, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(cx, cy - r)
        quadraticTo(cx, cy, cx + r, cy)
        quadraticTo(cx, cy, cx, cy + r)
        quadraticTo(cx, cy, cx - r, cy)
        quadraticTo(cx, cy, cx, cy - r)
        close()
    }
    drawPath(p, color)
}
