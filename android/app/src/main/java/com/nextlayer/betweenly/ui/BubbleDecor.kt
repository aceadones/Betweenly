package com.nextlayer.betweenly.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
                val earIn = Path().apply {
                    moveTo(bx + s * dp(3f), top + dp(2f))
                    lineTo(bx + s * dp(5f), top - dp(6f))
                    lineTo(bx + s * dp(12f), top + dp(2f))
                    close()
                }
                drawPath(earIn, inner)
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
            // Little horns and floppy ears.
            val horn = Color(0xFFE8D6A8)
            for (right in booleanArrayOf(false, true)) {
                val s = if (right) -1f else 1f
                val hx = if (right) x1 - dp(30f) else x0 + dp(30f)
                val p = Path().apply {
                    moveTo(hx - s * dp(3f), top + dp(3f))
                    lineTo(hx + s * dp(1f), top - dp(9f))
                    lineTo(hx + s * dp(5f), top + dp(3f))
                    close()
                }
                drawPath(p, horn)
                val ex = if (right) x1 - dp(6f) else x0 + dp(6f)
                drawOval(lerp(c, Color(0xFFFFB3C1), 0.6f), Offset(ex - dp(7f), top - dp(4f)), Size(dp(14f), dp(9f)))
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
        BubbleStyle.MOO -> {
            val spot = Color(0xFF2A2328)
            drawOval(spot, Offset(x1 - dp(26f), top + dp(2f)), Size(dp(15f), dp(10f)))
            drawOval(spot, Offset(x0 + dp(8f), bodyBottom - dp(11f)), Size(dp(12f), dp(8f)))
            // Pink nose patch on the leaning corner.
            val nx = if (left) x0 + dp(4f) else x1 - dp(26f)
            drawRoundRect(Color(0xFFFFB3C1), Offset(nx, bodyBottom - dp(6f)), Size(dp(22f), dp(10f)), CornerRadius(dp(5f)))
            drawCircle(Color(0xFFB0506A), dp(1.4f), Offset(nx + dp(7f), bodyBottom - dp(1.5f)))
            drawCircle(Color(0xFFB0506A), dp(1.4f), Offset(nx + dp(15f), bodyBottom - dp(1.5f)))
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
