package com.nextlayer.betweenly.ui

import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Real glass: the blurred background ([Backdrop]) is shown through the surface, lined up with where
 * the surface is on screen, so it slides over the picture as the card scrolls. On top come a frost
 * veil, the tint, a soft top highlight and a thin light rim.
 *
 * Per surface and per frame this is one textured rectangle (bilinear, a small bitmap), two flat
 * fills and two thin strokes. There is no per-frame blur, no bitmap allocation and no state write.
 * The position is kept in the node and only the draw is invalidated, never composition.
 *
 * Dialogs, menus and popups are other windows: [popup] is detected from the window type, their
 * position is taken on screen and shifted by the main window's, and the backdrop is drawn opaque
 * under a thin tint so what is behind the popup never reads through.
 */
internal fun isOverlayWindow(view: View): Boolean {
    val lp = view.rootView.layoutParams as? WindowManager.LayoutParams ?: return false
    return lp.type != WindowManager.LayoutParams.TYPE_BASE_APPLICATION
}

@Composable
internal fun Modifier.glassSurface(
    shape: Shape,
    fill: Color,
    frame: Boolean = false,
    popupHint: Boolean? = null,
): Modifier {
    val view = LocalView.current
    val popup = popupHint ?: remember(view) { isOverlayWindow(view) }
    return this.then(
        GlassElement(
            shape = shape,
            fill = fill,
            style = LdColors.surfaceStyle,
            light = LdColors.glassLight,
            popup = popup || frame,
            frame = frame,
        ),
    )
}

private data class GlassElement(
    val shape: Shape,
    val fill: Color,
    val style: String,
    val light: Boolean,
    val popup: Boolean,
    val frame: Boolean,
) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(shape, fill, style, light, popup, frame)

    override fun update(node: GlassNode) {
        node.configure(shape, fill, style, light, popup, frame)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassSurface"
        properties["style"] = style
    }
}

private class GlassNode(
    var shape: Shape,
    var fill: Color,
    var style: String,
    var light: Boolean,
    var popup: Boolean,
    var frame: Boolean,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var px = 0f
    private var py = 0f

    private var cachedSize = Size.Zero
    private var outline: Outline? = null
    private var clip: Path? = null
    private var spec: Brush? = null
    private var sheen: Brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Transparent)
    private var rim: Brush = sheen

    init {
        rebuildBrushes()
    }

    fun configure(shape: Shape, fill: Color, style: String, light: Boolean, popup: Boolean, frame: Boolean) {
        val shapeChanged = this.shape != shape
        val same = !shapeChanged && this.fill == fill && this.style == style && this.light == light &&
            this.popup == popup && this.frame == frame
        if (same) return
        this.shape = shape
        this.fill = fill
        this.style = style
        this.light = light
        this.popup = popup
        this.frame = frame
        cachedSize = Size.Zero
        rebuildBrushes()
        invalidateDraw()
    }

    private fun rebuildBrushes() {
        val glass = style == "glass"
        sheen = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (light) 0.55f else 0.12f),
            0.24f to Color.White.copy(alpha = if (light) 0.12f else 0.04f),
            0.55f to Color.Transparent,
        )
        rim = if (light) {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.95f),
                1f to Color(0xFFD62448).copy(alpha = 0.18f),
            )
        } else {
            Brush.linearGradient(
                0f to Color.White.copy(alpha = if (glass || frame) 0.45f else 0.22f),
                0.5f to Color.White.copy(alpha = 0.05f),
                1f to Color(0xFFFF5C76).copy(alpha = if (glass) 0.22f else 0.06f),
            )
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        val p = coordinates.positionOnScreen() - Backdrop.origin
        if (abs(p.x - px) > 0.5f || abs(p.y - py) > 0.5f) {
            px = p.x
            py = p.y
            // Draw only. Nothing is recomposed when a card moves.
            invalidateDraw()
        }
    }

    private fun ContentDrawScope.ensure() {
        if (cachedSize == size && outline != null) return
        cachedSize = size
        val strokePx = 1.dp.toPx()
        val inner = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
        outline = shape.createOutline(inner, layoutDirection, this)
        clip = if (frame) {
            when (val full = shape.createOutline(size, layoutDirection, this@ensure)) {
                is Outline.Generic -> full.path
                is Outline.Rounded -> Path().apply { addRoundRect(full.roundRect) }
                is Outline.Rectangle -> Path().apply { addRect(full.rect) }
            }
        } else null
        spec = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (light) 0.9f else 0.5f),
            1f to Color.Transparent,
            endY = size.height * 0.35f,
        )
    }

    override fun ContentDrawScope.draw() {
        ensure()
        val glass = style == "glass"
        val backdropOn = style != "off"

        // Which blurred picture lies behind this surface, and where it starts in the window.
        var img: androidx.compose.ui.graphics.ImageBitmap? = null
        var bx = 0f
        var by = 0f
        var sx = 1f
        var sy = 1f
        if (backdropOn) {
            val wall = Backdrop.wall
            val r = Backdrop.wallRect
            if (wall != null && r.width > 1f && r.contains(Offset(px + size.width / 2f, py + size.height / 2f))) {
                img = wall
                bx = r.left
                by = r.top
                sx = r.width / wall.width
                sy = r.height / wall.height
            } else {
                val sky = Backdrop.image
                val win = Backdrop.size
                if (sky != null && win.width > 1) {
                    img = sky
                    sx = win.width / sky.width.toFloat()
                    sy = win.height / sky.height.toFloat()
                }
            }
        }

        val shown = img
        if (frame) {
            val c = clip
            if (c != null) clipPath(c) { paintLayers(shown, bx, by, sx, sy, glass) } else paintLayers(shown, bx, by, sx, sy, glass)
        } else {
            paintLayers(shown, bx, by, sx, sy, glass)
        }
        drawContent()
    }

    private fun DrawScope.paintLayers(
        img: androidx.compose.ui.graphics.ImageBitmap?,
        bx: Float,
        by: Float,
        sx: Float,
        sy: Float,
        glass: Boolean,
    ) {
        if (img != null) {
            // The stretched blurred picture, lined up with the window. Bilinear: the bitmap is tiny and soft.
            withTransform({
                translate(bx - px, by - py)
                scale(sx, sy, Offset.Zero)
            }) {
                drawImage(img, filterQuality = FilterQuality.Low)
            }
            if (!frame) drawRect(frostedTint(glass))
            else drawRect(Color.White.copy(alpha = if (light) 0.10f else if (glass) 0.09f else 0.06f))
        } else if (!frame) {
            if (style == "off") {
                // Card style Off: one solid, fully opaque colour. Nothing shows through.
                drawRect(LdColors.cardFill)
                if (fill.alpha < 1f && fill != LdColors.glassFill) drawRect(fill)
            } else {
                // No picture yet: a flat tint that still reads.
                drawRect(fill)
            }
        }
        if (!frame && style != "off") drawRect(sheen)
        val o = outline
        if (o != null) {
            val inset = 0.5.dp.toPx()
            if (glass && img != null && !frame) {
                translate(left = inset, top = inset) {
                    drawOutline(o, spec ?: sheen, style = Stroke(width = 1.5.dp.toPx()))
                }
            }
            translate(left = inset, top = inset) {
                drawOutline(o, rim, style = Stroke(width = 1.dp.toPx()))
            }
        }
    }

    /** Frost veil and tint as one fill: the tint over the veil, so there is a single translucent rect. */
    private fun frostedTint(glass: Boolean): Color {
        val veil = Color.White.copy(alpha = if (light) 0.10f else if (glass) 0.09f else 0.06f)
        val tintAlpha = if (popup) {
            // Menus and dialogs sit over busy content: the picture is opaque, the tint thin but readable.
            minOf(fill.alpha, if (light) 0.80f else 0.60f)
        } else {
            // Dark glass is darker, so text on it stays readable over any photo.
            fill.alpha * (if (glass) (if (light) 0.45f else 0.74f) else (if (light) 0.62f else 0.86f))
        }
        val a2 = tintAlpha
        val a1 = veil.alpha
        val oa = a2 + a1 * (1f - a2)
        if (oa <= 0f) return Color.Transparent
        fun mix(c2: Float, c1: Float) = (c2 * a2 + c1 * a1 * (1f - a2)) / oa
        return Color(mix(fill.red, 1f), mix(fill.green, 1f), mix(fill.blue, 1f), oa)
    }
}
