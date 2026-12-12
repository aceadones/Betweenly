package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A screen point (relative to the paper's parent) to 0..1 of the paper, undoing zoom, turn and pan. */
internal fun screenToPaper(model: DrawingViewModel, paper: Rect, p: Offset): Offset {
    val w = paper.width.coerceAtLeast(1f)
    val h = paper.height.coerceAtLeast(1f)
    val s = model.viewScale
    val r = model.viewRot
    val qx = p.x - paper.center.x - model.viewTx
    val qy = p.y - paper.center.y - model.viewTy
    val c = cos(-r)
    val sn = sin(-r)
    val ux = (qx * c - qy * sn) / s + w / 2f
    val uy = (qx * sn + qy * c) / s + h / 2f
    return Offset(ux / w, uy / h)
}

/**
 * The paper. One finger draws. Two fingers move, zoom and turn the paper (or the picture being placed).
 * In shared mode [partner] is their layer, drawn under this phone's layers so both show on one page.
 * The viewport is clipped to the card; export stays square and untouched by the view.
 */
@Composable
internal fun StudioPaper(
    model: DrawingViewModel,
    partner: Bitmap?,
    enabled: Boolean,
    paper: Rect?,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.draw_canvas_cd)
    val border = when (model.paper) {
        PaperKind.Dark -> Color.White.copy(alpha = 0.22f)
        else -> Color.Black.copy(alpha = 0.10f)
    }
    // The system's swipe zones (back from the sides, home from the bottom). A touch that starts there is
    // a system gesture, not a stroke, now that the page reaches the screen edges.
    val density = LocalDensity.current
    val dir = LocalLayoutDirection.current
    val gestures = WindowInsets.systemGestures
    val edgeL = gestures.getLeft(density, dir).toFloat()
    val edgeR = gestures.getRight(density, dir).toFloat()
    val edgeT = gestures.getTop(density).toFloat()
    val edgeB = gestures.getBottom(density).toFloat()
    // The canvas is the whole screen, with no clip, so a zoomed page slides under the bars and buttons.
    // [paper] is where the page sits when not zoomed.
    Canvas(
        modifier
            .semantics { contentDescription = description }
            .pointerInput(enabled, model, paper, edgeL, edgeR, edgeT, edgeB) {
                if (!enabled || !model.canDraw() || paper == null) return@pointerInput
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val dp0 = down.position
                    if (dp0.x < edgeL || dp0.x > size.width - edgeR || dp0.y < edgeT || dp0.y > size.height - edgeB) {
                        return@awaitEachGesture
                    }
                    val w = paper.width.coerceAtLeast(1f)
                    val h = paper.height.coerceAtLeast(1f)
                    val cx = paper.center.x
                    val cy = paper.center.y

                    // Screen point to 0..1 of the paper, undoing the view.
                    fun toPaper(p: Offset): Offset {
                        val s = model.viewScale
                        val r = model.viewRot
                        val qx = p.x - cx - model.viewTx
                        val qy = p.y - cy - model.viewTy
                        val c = cos(-r)
                        val sn = sin(-r)
                        val ux = (qx * c - qy * sn) / s + w / 2f
                        val uy = (qx * sn + qy * c) / s + h / 2f
                        return Offset(ux / w, uy / h)
                    }

                    // Three fingers tapped together undo. The view is put back as it was before the tap.
                    val startScale = model.viewScale
                    val startRot = model.viewRot
                    val startTx = model.viewTx
                    val startTy = model.viewTy
                    var threeAt = 0L
                    var threeFrom: List<Offset> = emptyList()
                    var threeTravel = 0f
                    var cancelled = true
                    val floating = model.floatImage != null
                    val tool = model.tool
                    var mode = 0 // 0 waiting, 1 drawing, 2 two fingers, 3 dragging the picture
                    var moved = false
                    val origin = down.position
                    val startAt = toPaper(origin)
                    if (model.eyedrop) {
                        mode = 5
                        model.eyeMove(startAt.x, startAt.y, partner)
                    } else if (floating) {
                        mode = 3
                    } else if (tool != DrawTool.Fill) {
                        model.beginStroke(startAt.x, startAt.y)
                        mode = 1
                    }
                    down.consume()
                    var prevA: Offset? = null
                    var prevB: Offset? = null
                    var lastSingle = origin
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                cancelled = false
                                if (mode == 4) {
                                    if (System.currentTimeMillis() - threeAt < 450L && threeTravel < slop * 3f && !floating) {
                                        model.viewScale = startScale
                                        model.viewRot = startRot
                                        model.viewTx = startTx
                                        model.viewTy = startTy
                                        model.undo()
                                    }
                                    break
                                }
                                if (mode == 5) model.eyeCommit()
                                if (mode == 0 && !moved && tool == DrawTool.Fill) model.tapFill(startAt.x, startAt.y)
                                break
                            }
                            if (pressed.size >= 3 && mode != 4) {
                                if (mode == 1) model.cancelStroke()
                                if (mode == 5) model.setEyedrop(false)
                                mode = 4
                                threeAt = System.currentTimeMillis()
                                threeFrom = pressed.map { it.position }
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (mode == 4) {
                                for ((i, c) in pressed.withIndex()) {
                                    val from = threeFrom.getOrNull(i) ?: continue
                                    threeTravel = max(threeTravel, hypot(c.position.x - from.x, c.position.y - from.y))
                                }
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            if (pressed.size >= 2) {
                                if (mode == 1) model.cancelStroke()
                                if (mode == 5) model.setEyedrop(false)
                                if (mode != 2) {
                                    mode = 2
                                    prevA = pressed[0].position
                                    prevB = pressed[1].position
                                    event.changes.forEach { it.consume() }
                                    continue
                                }
                                val a = pressed[0].position
                                val b = pressed[1].position
                                val pa = prevA ?: a
                                val pb = prevB ?: b
                                val oldC = (pa + pb) / 2f
                                val newC = (a + b) / 2f
                                val oldD = hypot(pb.x - pa.x, pb.y - pa.y).coerceAtLeast(1f)
                                val newD = hypot(b.x - a.x, b.y - a.y).coerceAtLeast(1f)
                                val oldAng = atan2(pb.y - pa.y, pb.x - pa.x)
                                val newAng = atan2(b.y - a.y, b.x - a.x)
                                val zoom = newD / oldD
                                var turn = newAng - oldAng
                                if (turn > Math.PI.toFloat()) turn -= (2 * Math.PI).toFloat()
                                if (turn < -Math.PI.toFloat()) turn += (2 * Math.PI).toFloat()
                                if (floating) {
                                    val before = toPaper(oldC)
                                    val after = toPaper(newC)
                                    model.transformFloat(after.x - before.x, after.y - before.y, zoom, turn)
                                } else {
                                    val anchor = toPaper(oldC)
                                    val ns = (model.viewScale * zoom).coerceIn(0.4f, 8f)
                                    val nr = model.viewRot + turn
                                    val ux = anchor.x * w - w / 2f
                                    val uy = anchor.y * h - h / 2f
                                    val c = cos(nr)
                                    val sn = sin(nr)
                                    model.viewScale = ns
                                    model.viewRot = nr
                                    model.viewTx = newC.x - cx - ns * (ux * c - uy * sn)
                                    model.viewTy = newC.y - cy - ns * (ux * sn + uy * c)
                                }
                                prevA = a
                                prevB = b
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val one = pressed[0]
                            val pos = one.position
                            if (!moved && hypot(pos.x - origin.x, pos.y - origin.y) > slop) moved = true
                            when (mode) {
                                1 -> {
                                    val q = toPaper(pos)
                                    model.moveStroke(q.x, q.y)
                                }
                                5 -> {
                                    val q = toPaper(pos)
                                    model.eyeMove(q.x, q.y, partner)
                                }
                                3 -> {
                                    val before = toPaper(lastSingle)
                                    val after = toPaper(pos)
                                    model.transformFloat(after.x - before.x, after.y - before.y, 1f, 0f)
                                }
                                else -> Unit
                            }
                            lastSingle = pos
                            one.consume()
                        }
                    } finally {
                        // Android cancels a touch it takes over (a back or home swipe): drop that stroke.
                        if (cancelled) model.cancelStroke() else model.endStroke()
                        if (cancelled && model.eyedrop) model.setEyedrop(false)
                    }
                }
            }
            .fillMaxSize(),
    ) {
        val frame = model.frame
        if (frame < 0 || !model.canDraw() || paper == null) return@Canvas
        val turned = model.viewRot * 180f / Math.PI.toFloat()
        inset(paper.left, paper.top, size.width - paper.right, size.height - paper.bottom) {
            val cxp = size.width / 2f
            val cyp = size.height / 2f
            withTransform({
                translate(model.viewTx, model.viewTy)
                rotate(turned, Offset(cxp, cyp))
                scale(model.viewScale, model.viewScale, Offset(cxp, cyp))
            }) {
                drawPaper(model, partner)
                drawRect(border, topLeft = Offset.Zero, size = size, style = Stroke(width = 1.dp.toPx() / model.viewScale))
            }
        }
    }
}

private fun DrawScope.drawPaper(model: DrawingViewModel, partner: Bitmap?) {
    // Zoomed in, sample the page with the sharper filter so edges stay as clean as the pixels allow.
    val fq = if (model.viewScale > 1.05f) FilterQuality.High else FilterQuality.Medium
    val full = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
    if (model.paper == PaperKind.Clear) {
        clipRect(0f, 0f, size.width, size.height) { drawChecker(16.dp.toPx()) }
    } else {
        val argb = model.paper.argb
        if (argb != null) drawRect(Color(argb))
    }
    val theirs = partner
    if (theirs != null && !theirs.isRecycled && theirs.width > 0 && theirs.height > 0) {
        val image = theirs.asImageBitmap()
        image.prepareToDraw()
        drawImage(image = image, dstSize = full, filterQuality = fq)
    }
    val liveStroke = model.liveStroke
    for (layer in model.layerDraws()) {
        layer.image.prepareToDraw()
        if (liveStroke && layer.active) {
            if (model.liveErase) {
                drawIntoCanvas { canvas ->
                    val p = Paint()
                    p.alpha = layer.alpha
                    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), p)
                    drawImage(image = layer.image, dstSize = full, filterQuality = fq)
                    drawImage(
                        image = model.strokeImage,
                        dstSize = full,
                        alpha = model.liveAlpha,
                        blendMode = BlendMode.DstOut,
                        filterQuality = fq,
                    )
                    canvas.restore()
                }
            } else {
                drawImage(image = layer.image, dstSize = full, alpha = layer.alpha, filterQuality = fq)
                model.strokeImage.prepareToDraw()
                drawImage(
                    image = model.strokeImage,
                    dstSize = full,
                    alpha = model.liveAlpha * layer.alpha,
                    filterQuality = fq,
                )
            }
        } else {
            drawImage(image = layer.image, dstSize = full, alpha = layer.alpha, filterQuality = fq)
        }
    }
    val floating = model.floatImage
    if (floating != null) {
        val xf = model.floatXf
        val (fw, fh) = model.floatSize()
        val dw = (fw * xf.scale * size.width).toInt().coerceAtLeast(1)
        val dh = (fh * xf.scale * size.height).toInt().coerceAtLeast(1)
        withTransform({
            translate(xf.cx * size.width, xf.cy * size.height)
            rotate(xf.angle * 180f / Math.PI.toFloat(), Offset.Zero)
        }) {
            drawImage(
                image = floating,
                dstOffset = IntOffset(-dw / 2, -dh / 2),
                dstSize = IntSize(dw, dh),
                filterQuality = fq,
            )
            drawRect(
                Color.White.copy(alpha = 0.9f),
                topLeft = Offset(-dw / 2f, -dh / 2f),
                size = Size(dw.toFloat(), dh.toFloat()),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawRect(
                Color.Black.copy(alpha = 0.55f),
                topLeft = Offset(-dw / 2f, -dh / 2f),
                size = Size(dw.toFloat(), dh.toFloat()),
                style = Stroke(width = 1.dp.toPx()),
            )
        }
    }
    val eye = model.eyeAt
    if (model.eyedrop && eye != null) {
        val at = Offset(eye.x * size.width, eye.y * size.height)
        val lens = Offset(at.x, (at.y - 72.dp.toPx()).coerceAtLeast(30.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.5f), 4.dp.toPx(), at)
        drawCircle(Color.White, 3.dp.toPx(), at)
        drawCircle(Color(model.eyeArgb or 0xFF000000.toInt()), 26.dp.toPx(), lens)
        drawCircle(Color.White, 26.dp.toPx(), lens, style = Stroke(width = 3.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.4f), 28.dp.toPx(), lens, style = Stroke(width = 1.dp.toPx()))
    }
    val cursor = model.cursor
    val ring = model.toolRadiusPx()
    if (ring > 0f && model.drawing && cursor != null && model.side > 1) {
        val radius = ring / model.side.toFloat() * min(size.width, size.height)
        val center = Offset(cursor.x * size.width, cursor.y * size.height)
        drawCircle(Color.Black.copy(alpha = 0.55f), radius, center, style = Stroke(width = 1.5.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.92f), radius, center, style = Stroke(width = 1.dp.toPx()))
    }
}

private fun DrawScope.drawChecker(cell: Float) {
    val dark = LdColors.checkerDark
    val light = LdColors.checkerLight
    val step = cell.coerceAtLeast(4f)
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = 0f
        var col = 0
        while (x < size.width) {
            drawRect(
                color = if ((row + col) % 2 == 0) light else dark,
                topLeft = Offset(x, y),
                size = Size(step, step),
            )
            x += step
            col++
        }
        y += step
        row++
    }
}
