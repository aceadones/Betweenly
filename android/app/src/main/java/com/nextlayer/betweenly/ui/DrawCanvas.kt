package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The paper. In shared mode [partner] is their layer, drawn under this phone's
 * ink so both show on one page.
 *
 * One finger always draws. Two fingers pinch to zoom (0.5x to 8x) and pan, a quick
 * two-finger double tap or the Fit pill resets. The view only changes how the page
 * is shown: points are stored in paper coordinates (0..1), so zoom never changes the
 * drawing or what the partner sees. Export stays square; the clip is only on screen.
 *
 * Finished strokes sit in one ink bitmap that is drawn as is; only the live stroke
 * is redrawn per frame (see [DrawingViewModel.drawInk]).
 */
@Composable
internal fun StudioPaper(
    model: DrawingViewModel,
    partner: Bitmap?,
    enabled: Boolean,
    /** Where the page sits at 100%, in this composable's own pixels. The canvas itself is the whole area, so a zoomed page can run under the bars. */
    page: androidx.compose.ui.geometry.Rect,
    modifier: Modifier = Modifier,
    /** Called after the eyedropper has set a colour, so the choice can be saved. */
    onPicked: () -> Unit = {},
) {
    val partnerNow = androidx.compose.runtime.rememberUpdatedState(partner)
    val pickedNow = androidx.compose.runtime.rememberUpdatedState(onPicked)
    val description = stringResource(R.string.draw_canvas_cd)
    val border = when (model.paper) {
        PaperKind.Dark -> Color.White.copy(alpha = 0.22f)
        else -> Color.Black.copy(alpha = 0.10f)
    }
    val psNow = minOf(page.width, page.height).coerceAtLeast(1f)
    val oxNow = page.left + (page.width - psNow) / 2f
    val oyNow = page.top + (page.height - psNow) / 2f
    // Read inside the gesture, so a layout change (keyboard, insets) never restarts a stroke in progress.
    val geoState = androidx.compose.runtime.rememberUpdatedState(floatArrayOf(oxNow, oyNow, psNow))
    val ps = psNow
    val ox = oxNow
    val oy = oyNow
    Box(
        modifier.semantics { contentDescription = description },
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(enabled, model) {
                    if (!enabled || !model.canDraw()) return@pointerInput
                    var lastTwoTap = 0L
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val pointerId = down.id
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        var started = false
                        var transforming = false
                        var drawn = 0f
                        var lastPos = down.position
                        var twoStart = 0L
                        var twoMove = 0f
                        var lastTime = down.uptimeMillis
                        // A finger that lands off the page (zoomed out, or in the empty margin) never starts a line.
                        val g0 = geoState.value
                        val ox = g0[0]
                        val oy = g0[1]
                        val ps = g0[2]
                        val downNx = (((down.position.x - model.viewPanX) / model.viewScale) - ox) / ps
                        val downNy = (((down.position.y - model.viewPanY) / model.viewScale) - oy) / ps
                        val allowed = downNx in 0f..1f && downNy in 0f..1f
                        if (model.eyedrop) {
                            // Eyedropper: the colour under the finger shows in a bubble; lifting takes it.
                            val s0 = model.viewScale
                            fun look(pos: Offset) {
                                val nx = (((pos.x - model.viewPanX) / s0) - ox) / ps
                                val ny = (((pos.y - model.viewPanY) / s0) - oy) / ps
                                model.eyeMove(pos.x, pos.y, nx, ny, partnerNow.value)
                            }
                            look(down.position)
                            down.consume()
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.count { it.pressed } >= 2) {
                                    applyTransform(model, ev, w, h, geoState.value)
                                    for (c in ev.changes) if (c.positionChanged()) c.consume()
                                    continue
                                }
                                val change = ev.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                look(change.position)
                                change.consume()
                            }
                            if (model.eyeCommit()) pickedNow.value()
                            return@awaitEachGesture
                        }
                        if (model.placed != null) {
                            // A photo is being placed: drag its body or a dot; a tap outside sets it down.
                            val side = model.side.toFloat()
                            val kk = side / ps
                            val sc0 = model.viewScale
                            val hitR = 26.dp.toPx() / sc0 * kk
                            val hit = model.hitPlaced(downNx * side, downNy * side, hitR)
                            down.consume()
                            if (hit == null) {
                                model.commitPlaced()
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    for (c in ev.changes) c.consume()
                                    if (ev.changes.none { it.pressed }) break
                                }
                                return@awaitEachGesture
                            }
                            var last = down.position
                            while (true) {
                                val ev = awaitPointerEvent()
                                val pressedNow = ev.changes.count { it.pressed }
                                if (pressedNow >= 2) {
                                    applyTransform(model, ev, w, h, geoState.value)
                                    for (c in ev.changes) if (c.positionChanged()) c.consume()
                                    continue
                                }
                                val change = ev.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val s2 = model.viewScale
                                val dx = (change.position.x - last.x) / s2 * (side / ps)
                                val dy = (change.position.y - last.y) / s2 * (side / ps)
                                last = change.position
                                if (dx != 0f || dy != 0f) model.dragPlaced(hit, dx, dy)
                                change.consume()
                            }
                            return@awaitEachGesture
                        }
                        fun accept(offset: Offset) {
                            if (!allowed) return
                            val s = model.viewScale
                            val nx = ((((offset.x - model.viewPanX) / s) - ox) / ps).coerceIn(0f, 1f)
                            val ny = ((((offset.y - model.viewPanY) / s) - oy) / ps).coerceIn(0f, 1f)
                            if (!started) {
                                model.beginStroke(nx, ny)
                                started = true
                            } else {
                                model.moveStroke(nx, ny)
                            }
                            drawn += (offset - lastPos).getDistance()
                            lastPos = offset
                        }
                        try {
                            accept(down.position)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                lastTime = event.changes.maxOf { it.uptimeMillis }
                                val pressed = event.changes.count { it.pressed }
                                if (!transforming && pressed >= 2) {
                                    // A second finger: a pinch, not a line. A stroke that only just began
                                    // (a stray dot or a few pixels) is thrown away; a real one is kept.
                                    if (started) {
                                        if (drawn < 24f && lastTime - down.uptimeMillis < 350L) model.cancelStroke() else model.endStroke()
                                    }
                                    transforming = true
                                    twoStart = lastTime
                                }
                                if (!transforming) {
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    accept(change.position)
                                    change.consume()
                                    if (!change.pressed) break
                                    continue
                                }
                                if (pressed >= 2) {
                                    applyTransform(model, event, w, h, geoState.value)?.let { twoMove += it }
                                }
                                for (c in event.changes) if (c.positionChanged()) c.consume()
                                if (pressed == 0) break
                            }
                            // A quick tap on one of this layer's photos picks it (and drops the dot it would have drawn).
                            if (!transforming && started && allowed && drawn < 10.dp.toPx() &&
                                lastTime - down.uptimeMillis < 350L
                            ) {
                                val sd = model.side.toFloat()
                                if (model.photoAt(downNx * sd, downNy * sd)) {
                                    model.cancelStroke()
                                    model.selectPhotoAt(downNx * sd, downNy * sd)
                                }
                            }
                        } finally {
                            model.endStroke()
                        }
                        if (transforming) {
                            val quick = lastTime - twoStart < 260L && twoMove < viewConfiguration.touchSlop * 2f
                            if (quick) {
                                if (twoStart - lastTwoTap < 420L && lastTwoTap != 0L) {
                                    model.resetView()
                                    lastTwoTap = 0L
                                } else {
                                    lastTwoTap = twoStart
                                }
                            } else {
                                lastTwoTap = 0L
                            }
                        }
                    }
                },
        ) {
            val frame = model.frame
            if (frame < 0 || !model.canDraw()) return@Canvas
            val scale = model.viewScale
            val panX = model.viewPanX
            val panY = model.viewPanY
            model.image.prepareToDraw()
            val k = ps / model.side.toFloat()
            val sidePx = model.side
            withTransform({
                translate(panX, panY)
                scale(scale, scale, Offset.Zero)
                translate(ox, oy)
                scale(k, k, Offset.Zero)
            }) {
                // Clear paper really is clear: nothing is painted, so the app background shows through.
                val argb = model.paper.argb
                if (argb != null) drawRect(Color(argb), size = Size(sidePx.toFloat(), sidePx.toFloat()))
                val theirs = partner
                if (theirs != null && !theirs.isRecycled && theirs.width > 0 && theirs.height > 0) {
                    val image = theirs.asImageBitmap()
                    image.prepareToDraw()
                    drawImage(
                        image = image,
                        dstSize = IntSize(sidePx, sidePx),
                        filterQuality = FilterQuality.Medium,
                    )
                }
                drawIntoCanvas { canvas -> model.drawInk(canvas.nativeCanvas) }
                val dash = if (model.paper == PaperKind.Clear) {
                    androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f / (scale * k), 8f / (scale * k)))
                } else null
                drawRect(
                    if (model.paper == PaperKind.Clear) Color.Gray.copy(alpha = 0.7f) else border,
                    size = Size(sidePx.toFloat(), sidePx.toFloat()),
                    style = Stroke(width = 1.dp.toPx() / (scale * k), pathEffect = dash),
                )
                val pl = model.placed
                if (pl != null) {
                    val px = 1f / (scale * k)
                    drawRect(
                        Color(0xFF3A7BD5),
                        topLeft = Offset(pl.left, pl.top),
                        size = Size(pl.w, pl.h),
                        style = Stroke(width = 1.5.dp.toPx() * px),
                    )
                    for (hy in -1..1) for (hx in -1..1) {
                        if (hx == 0 && hy == 0) continue
                        val c = Offset(pl.cx + hx * pl.w / 2f, pl.cy + hy * pl.h / 2f)
                        drawCircle(Color.White, 7.dp.toPx() * px, c)
                        drawCircle(Color(0xFF3A7BD5), 7.dp.toPx() * px, c, style = Stroke(width = 2.dp.toPx() * px))
                    }
                }
                val cursor = model.cursor
                if (model.eraser && model.drawing && cursor != null && model.side > 1) {
                    val radius = model.sizePx / 2f
                    val center = Offset(cursor.x * sidePx, cursor.y * sidePx)
                    val px = 1f / (scale * k)
                    drawCircle(Color.Black.copy(alpha = 0.55f), radius, center, style = Stroke(width = 1.5f * px))
                    drawCircle(Color.White.copy(alpha = 0.92f), radius, center, style = Stroke(width = 1f * px))
                }
            }
            // The eyedropper bubble, in screen pixels: it sits above the finger so the finger does not hide it.
            val pick = model.eyePick
            if (model.eyedrop && pick != null) {
                val r = 34.dp.toPx()
                val c = Offset(pick.x, (pick.y - r * 2.1f).coerceAtLeast(r + 8.dp.toPx()))
                val has = (pick.argb ushr 24) != 0
                drawCircle(Color.Black.copy(alpha = 0.35f), r + 5.dp.toPx(), c)
                drawCircle(Color.White, r + 3.dp.toPx(), c)
                if (has) drawCircle(Color(pick.argb or 0xFF000000.toInt()), r, c)
                else drawCircle(Color.Gray.copy(alpha = 0.5f), r, c, style = Stroke(width = 2.dp.toPx()))
                drawCircle(Color.Black.copy(alpha = 0.6f), 5.dp.toPx(), Offset(pick.x, pick.y), style = Stroke(width = 2.dp.toPx()))
                drawCircle(Color.White, 5.dp.toPx(), Offset(pick.x, pick.y), style = Stroke(width = 1.dp.toPx()))
            }
        }
        if (model.placed != null) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = with(androidx.compose.ui.platform.LocalDensity.current) { page.top.toDp() } + 8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.draw_img_remove),
                    style = LdType.Body,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { model.removePlaced() }
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
                Text(
                    text = stringResource(R.string.draw_img_done),
                    style = LdType.Body,
                    color = Color(0xFF8FC1FF),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { model.commitPlaced() }
                        .heightIn(min = 36.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
        if (model.viewMoved) {
            Text(
                text = stringResource(R.string.draw_zoom_fit, (model.viewScale * 100f).roundToInt()),
                style = LdType.Body,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = with(androidx.compose.ui.platform.LocalDensity.current) { page.top.toDp() } + 8.dp, end = 24.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { model.resetView() }
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** Pinch and pan from one pointer event. Returns how far it moved (for tap detection), or null if idle. */
private fun applyTransform(model: DrawingViewModel, event: PointerEvent, w: Float, h: Float, geo: FloatArray): Float? {
    val zoom = event.calculateZoom()
    val pan = event.calculatePan()
    if (zoom == 1f && pan == Offset.Zero) return null
    val centroid = event.calculateCentroid(useCurrent = true)
    if (!centroid.isSpecified) return null
    val old = model.viewScale
    val next = (old * zoom).coerceIn(0.5f, 8f)
    val ratio = next / old
    // Keep the paper point that was under the fingers under them.
    val before = centroid - pan
    val nx = centroid.x - (before.x - model.viewPanX) * ratio
    val ny = centroid.y - (before.y - model.viewPanY) * ratio
    model.setViewOnPage(next, nx, ny, w, h, geo[0], geo[1], geo[2])
    return pan.getDistance() + abs(ln(zoom)) * 200f
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChecker(cell: Float, extent: Float) {
    val dark = LdColors.checkerDark
    val light = LdColors.checkerLight
    val step = cell.coerceAtLeast(4f)
    var y = 0f
    var row = 0
    while (y < extent) {
        var x = 0f
        var col = 0
        while (x < extent) {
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
