package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How one stroke looks. Colour is opaque RGB; [opacity] is the 5..100 % slider.
 *
 * Rendering has two families:
 * - [PathBrush]: the whole stroke is ONE smoothed [Path] (round caps and joins). A
 *   translucent stroke is a single fill, so it can never darken where it crosses
 *   itself. Glow brushes (neon, watercolor) are that same path stroked a few times,
 *   wide and faint first, core last. The live stroke is redrawn from its points
 *   every frame; finished strokes are baked once into the ink bitmap.
 * - [StampPainter]: spray, dotted and calligraphy are deliberate stamps, so they
 *   grow one stamp at a time along the path. Every speck comes from [unitHash],
 *   never a clock, so replay (undo, redo) rebuilds identical pixels.
 *
 * The eraser is a path stroked with [PorterDuff.Mode.CLEAR] on the ink layer.
 */
internal class StrokeStyle(
    val kind: BrushKind,
    val colorArgb: Int,
    val sizePx: Float,
    val opacity: Float,
    val erase: Boolean,
)

internal fun isStampStyle(style: StrokeStyle): Boolean =
    !style.erase && (style.kind == BrushKind.Spray || style.kind == BrushKind.Dotted || style.kind == BrushKind.Calligraphy)

/** Draws a whole stroke as one smooth path. Reuse one instance per stroke; [draw] allocates nothing. */
internal class PathBrush(private val style: StrokeStyle, seed: Int) {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fade = style.opacity.coerceIn(0.05f, 1f)
    private val width = widthFor(style)
    private val dashA = 0.7f + (seed and 3) * 0.25f
    private var grain: Paint? = null
    private val rgb = style.colorArgb or (0xFF shl 24)

    init {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = capFor(style)
        paint.strokeJoin = if (!style.erase && (style.kind == BrushKind.Marker || style.kind == BrushKind.Highlighter)) {
            Paint.Join.BEVEL
        } else {
            Paint.Join.ROUND
        }
        if (style.erase) paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        if (!style.erase && style.kind == BrushKind.Pencil) {
            val g = Paint(Paint.ANTI_ALIAS_FLAG)
            g.style = Paint.Style.STROKE
            g.strokeCap = Paint.Cap.ROUND
            g.strokeJoin = Paint.Join.ROUND
            try {
                g.pathEffect = DashPathEffect(floatArrayOf(dashA, 1.9f + (seed and 1)), 0f)
            } catch (_: Exception) {
                // No grain; the core line still draws.
            }
            grain = g
        }
    }

    fun draw(canvas: Canvas, xs: FloatArray, ys: FloatArray, n: Int) {
        if (n <= 0) return
        build(xs, ys, n)
        if (style.erase) {
            paint.color = 0xFF000000.toInt()
            paint.strokeWidth = width
            canvas.drawPath(path, paint)
            return
        }
        when (style.kind) {
            BrushKind.Marker -> solid(canvas, rgb, width, 0.62f)
            BrushKind.Highlighter -> solid(canvas, rgb, width, 0.34f)
            BrushKind.Pencil -> {
                val g = grain
                if (g != null) {
                    g.color = rgb
                    g.strokeWidth = width * 1.9f
                    g.alpha = (fade * 0.3f * 255f).toInt().coerceIn(1, 255)
                    canvas.drawPath(path, g)
                }
                solid(canvas, rgb, width, 0.78f)
            }
            BrushKind.Watercolor -> {
                // Soft edge: the same path, wide and faint first, tighter and stronger after.
                solid(canvas, rgb, width * 1.0f, 0.10f)
                solid(canvas, rgb, width * 0.82f, 0.13f)
                solid(canvas, rgb, width * 0.64f, 0.16f)
                solid(canvas, rgb, width * 0.46f, 0.20f)
            }
            BrushKind.Neon -> {
                val s = style.sizePx.coerceIn(1f, 64f)
                solid(canvas, rgb, s * 2.4f, 0.07f)
                solid(canvas, rgb, s * 1.85f, 0.10f)
                solid(canvas, rgb, s * 1.4f, 0.15f)
                solid(canvas, rgb, s * 1.0f, 0.24f)
                solid(canvas, rgb, s * 0.7f, 0.45f)
                solid(canvas, lighten(style.colorArgb, 0.78f), width, 1f)
            }
            else -> solid(canvas, rgb, width, 1f)
        }
    }

    private fun solid(canvas: Canvas, color: Int, w: Float, strength: Float) {
        paint.color = color
        paint.strokeWidth = w.coerceAtLeast(1f)
        paint.alpha = (fade * strength * 255f).toInt().coerceIn(1, 255)
        canvas.drawPath(path, paint)
    }

    /** Quadratic midpoints: each input point is a control point, so the curve is smooth with no corners. */
    private fun build(xs: FloatArray, ys: FloatArray, n: Int) {
        path.rewind()
        path.moveTo(xs[0], ys[0])
        when {
            n == 1 -> path.lineTo(xs[0] + 0.01f, ys[0])
            n == 2 -> path.lineTo(xs[1], ys[1])
            else -> {
                for (i in 1 until n - 1) {
                    path.quadTo(xs[i], ys[i], (xs[i] + xs[i + 1]) * 0.5f, (ys[i] + ys[i + 1]) * 0.5f)
                }
                path.lineTo(xs[n - 1], ys[n - 1])
            }
        }
    }
}

/** Spray, dotted and calligraphy: stamps laid at even spacing along a smoothed path, one segment at a time. */
internal class StampPainter(
    private val target: Canvas,
    private val style: StrokeStyle,
    private val seed: Int,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val oval = RectF()
    private val fade = style.opacity.coerceIn(0.05f, 1f)
    private var started = false
    private var lastX = 0f
    private var lastY = 0f
    private var midX = 0f
    private var midY = 0f
    private var seg = 0
    private var carry = 0f

    init {
        paint.style = Paint.Style.FILL
        paint.color = style.colorArgb or (0xFF shl 24)
    }

    fun start(x: Float, y: Float) {
        started = true
        lastX = x
        lastY = y
        midX = x
        midY = y
        carry = 0f
        seg = 0
        emit(x, y, 0)
    }

    fun extend(x: Float, y: Float) {
        if (!started) {
            start(x, y)
            return
        }
        val nx = (lastX + x) * 0.5f
        val ny = (lastY + y) * 0.5f
        seg++
        trace(midX, midY, lastX, lastY, nx, ny, line = false, token = seg)
        midX = nx
        midY = ny
        lastX = x
        lastY = y
    }

    fun finish() {
        if (!started) return
        seg++
        trace(midX, midY, lastX, lastY, lastX, lastY, line = true, token = seg)
    }

    private fun trace(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, line: Boolean, token: Int) {
        val spacing = spacing()
        if (line) {
            walk(x0, y0, x1, y1, token, spacing)
            return
        }
        val approx = hypot(cx - x0, cy - y0) + hypot(x1 - cx, y1 - cy)
        val steps = (approx / 2.5f).toInt().coerceIn(1, 32)
        var px = x0
        var py = y0
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            val x = bez(t, x0, cx, x1)
            val y = bez(t, y0, cy, y1)
            walk(px, py, x, y, token * 32 + i, spacing)
            px = x
            py = y
        }
    }

    private fun walk(x0: Float, y0: Float, x1: Float, y1: Float, token: Int, spacing: Float) {
        val dx = x1 - x0
        val dy = y1 - y0
        val dist = hypot(dx, dy)
        if (dist < 0.01f || spacing < 0.5f) return
        val ux = dx / dist
        val uy = dy / dist
        var traveled = 0f
        var i = 0
        while (i < 800) {
            val need = spacing - carry
            if (need <= 0.01f) {
                emit(x0 + ux * traveled, y0 + uy * traveled, token + i)
                carry = 0f
                i++
                continue
            }
            if (traveled + need > dist) {
                carry += dist - traveled
                return
            }
            traveled += need
            carry = 0f
            emit(x0 + ux * traveled, y0 + uy * traveled, token + i)
            i++
        }
    }

    private fun emit(x: Float, y: Float, token: Int) {
        when (style.kind) {
            BrushKind.Spray -> cluster(x, y, token)
            BrushKind.Dotted -> {
                paint.alpha = (fade * 255f).toInt().coerceIn(1, 255)
                target.drawCircle(x, y, (style.sizePx * 0.34f).coerceAtLeast(0.5f), paint)
            }
            BrushKind.Calligraphy -> {
                paint.alpha = (fade * 255f).toInt().coerceIn(1, 255)
                nib(x, y)
            }
            else -> Unit
        }
    }

    private fun nib(x: Float, y: Float) {
        val rx = style.sizePx * 0.55f
        val ry = (style.sizePx * 0.15f).coerceAtLeast(0.7f)
        target.save()
        target.translate(x, y)
        target.rotate(-36f)
        oval.set(-rx, -ry, rx, ry)
        target.drawOval(oval, paint)
        target.restore()
    }

    private fun cluster(x: Float, y: Float, token: Int) {
        val spread = style.sizePx * 0.52f
        val radius = (style.sizePx * 0.075f).coerceAtLeast(0.6f)
        val count = (4f + style.sizePx / 8f).toInt().coerceIn(4, 12)
        for (k in 0 until count) {
            val ang = unitHash(seed, token, k) * 6.2831855f
            val dist = sqrt(unitHash(seed, token, k + 40)) * spread
            paint.alpha = (fade * (0.25f + 0.75f * unitHash(seed, token, k + 80)) * 255f).toInt().coerceIn(1, 255)
            target.drawCircle(x + cos(ang) * dist, y + sin(ang) * dist, radius, paint)
        }
    }

    private fun spacing(): Float {
        val s = style.sizePx.coerceIn(1f, 64f)
        return when (style.kind) {
            BrushKind.Spray -> (s * 0.4f).coerceAtLeast(2f)
            BrushKind.Dotted -> (s * 1.65f).coerceAtLeast(3f)
            BrushKind.Calligraphy -> (s * 0.14f).coerceAtLeast(1.2f)
            else -> s
        }
    }
}

/** Draws a whole stroke whose points are already in ink pixels. */
internal fun drawStrokePx(canvas: Canvas, style: StrokeStyle, seed: Int, xs: FloatArray, ys: FloatArray, n: Int) {
    if (n <= 0) return
    if (isStampStyle(style)) {
        val painter = StampPainter(canvas, style, seed)
        painter.start(xs[0], ys[0])
        for (i in 1 until n) painter.extend(xs[i], ys[i])
        painter.finish()
    } else {
        PathBrush(style, seed).draw(canvas, xs, ys, n)
    }
}

internal fun replayStroke(canvas: Canvas, stroke: DrawStroke, side: Int) {
    val pts = stroke.points
    if (pts.isEmpty() || side <= 1) return
    val xs = FloatArray(pts.size)
    val ys = FloatArray(pts.size)
    for (i in pts.indices) {
        xs[i] = pts[i].x * side
        ys[i] = pts[i].y * side
    }
    drawStrokePx(
        canvas,
        StrokeStyle(stroke.kind, stroke.colorArgb, stroke.sizePx, stroke.opacity, stroke.erase),
        stroke.seed,
        xs,
        ys,
        pts.size,
    )
}

/** A short sample of [kind] in [colorArgb], for the brush sheet. */
internal fun brushPreviewBitmap(kind: BrushKind, colorArgb: Int): Bitmap {
    val bitmap = try {
        Bitmap.createBitmap(168, 56, Bitmap.Config.ARGB_8888)
    } catch (_: OutOfMemoryError) {
        return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }
    return try {
        val canvas = Canvas(bitmap)
        val size = when (kind) {
            BrushKind.Highlighter -> 14f
            BrushKind.Watercolor -> 12f
            BrushKind.Spray -> 10f
            BrushKind.Pencil -> 5f
            else -> 7f
        }
        val xs = floatArrayOf(10f, 28f, 50f, 70f, 90f, 108f, 132f, 156f)
        val ys = floatArrayOf(40f, 22f, 16f, 30f, 38f, 24f, 14f, 30f)
        drawStrokePx(canvas, StrokeStyle(kind, colorArgb, size, 1f, false), 11, xs, ys, xs.size)
        bitmap
    } catch (_: Exception) {
        bitmap
    } catch (_: OutOfMemoryError) {
        bitmap
    }
}

/** Two traversals later, so a bitmap is not recycled on the frame that still draws it. */
internal fun recycleLater(view: View, bitmap: Bitmap) {
    view.post {
        view.post {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}

private fun widthFor(style: StrokeStyle): Float {
    val s = style.sizePx.coerceIn(1f, 64f)
    val w = when {
        style.erase -> s
        style.kind == BrushKind.Pencil -> s * 0.45f
        style.kind == BrushKind.Marker -> s * 1.2f
        style.kind == BrushKind.Highlighter -> s * 2.75f
        style.kind == BrushKind.Watercolor -> s * 1.65f
        style.kind == BrushKind.Neon -> s * 0.38f
        else -> s
    }
    return w.coerceAtLeast(1f)
}

private fun capFor(style: StrokeStyle): Paint.Cap {
    if (style.erase) return Paint.Cap.ROUND
    return when (style.kind) {
        BrushKind.Marker, BrushKind.Highlighter -> Paint.Cap.SQUARE
        else -> Paint.Cap.ROUND
    }
}

private fun lighten(color: Int, towardWhite: Float): Int {
    val t = towardWhite.coerceIn(0f, 1f)
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF
    fun mix(c: Int) = (c + (255 - c) * t).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
}

private fun bez(t: Float, a: Float, b: Float, c: Float): Float {
    val u = 1f - t
    return u * u * a + 2f * u * t * b + t * t * c
}

/** Stable 0..1 value. Same inputs always return the same speck. */
private fun unitHash(a: Int, b: Int, c: Int): Float {
    var x = a * 0x27BB2EE6 + b * 0x165667B1 + c * 0x1B873593
    x = x xor (x ushr 16)
    x *= 0x7FEB352D
    x = x xor (x ushr 15)
    x *= 0x846CA68BL.toInt()
    x = x xor (x ushr 16)
    return (x and 0xFFFFFF) / 16777215f
}
