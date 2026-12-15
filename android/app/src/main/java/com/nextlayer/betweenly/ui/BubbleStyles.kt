package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.BubbleStyleSync
import com.nextlayer.betweenly.R
import kotlin.math.min

/**
 * The five bubble designs: Classic, Glass, Bubbles (little bubbles floating off the top corner),
 * Croc (a small character that sticks out of the corner, its body flowing into the bubble) and
 * Colour (any colour you like). Everything is drawn in code. A style only describes how a bubble
 * looks; who owns it (me or my partner) is decided by [BubbleStyleSync]. Older style ids from
 * earlier versions show as Classic.
 */
internal enum class BubbleStyle(
    val id: String,
    val label: Int,
    val usesColor: Boolean,
    val defaultColor: Color,
    /** Room the decoration needs: above the bubble, below it, and beside it. */
    val padTop: Dp = 0.dp,
    val tail: Dp = 0.dp,
    val padSide: Dp = 0.dp,
    /** True when the decoration sits on both sides (ears, claws), so room is kept on both. */
    val symmetric: Boolean = false,
    /** True for the little animals and flowers drawn by [decoBack] and [decoFront]. */
    val character: Boolean = false,
) {
    CLASSIC("classic", R.string.bstyle_classic, false, LdColors.bubbleMineStart),
    GLASS("glass", R.string.bstyle_glass, true, Color(0xFFFF5C76)),
    BUBBLES("bubbles", R.string.bstyle_bubbles, true, Color(0xFF7FD8F0)),
    CROC("croc", R.string.bstyle_croc, true, Color(0xFF6B73D6)),
    CUSTOM("custom", R.string.bstyle_custom, true, LdColors.bubbleMineStart),
    CRAB("crab", R.string.bstyle_crab, true, Color(0xFFF0674A), padTop = 14.dp, padSide = 9.dp, symmetric = true, character = true),
    BLOSSOM("blossom", R.string.bstyle_blossom, true, Color(0xFFF7B7CB), padTop = 9.dp, tail = 8.dp, padSide = 9.dp, symmetric = true, character = true),
    FROGGY("froggy", R.string.bstyle_froggy, true, Color(0xFF44B35E), padTop = 14.dp, padSide = 4.dp, symmetric = true, character = true),
    KITTY("kitty", R.string.bstyle_kitty, true, Color(0xFFFFD9B8), padTop = 13.dp, padSide = 8.dp, symmetric = true, character = true),
    BUNNY("bunny", R.string.bstyle_bunny, true, Color(0xFFD9C8FF), padTop = 28.dp, tail = 6.dp, padSide = 6.dp, symmetric = true, character = true),
    BEAR("bear", R.string.bstyle_bear, true, Color(0xFFC98B5E), padTop = 10.dp, tail = 5.dp, padSide = 4.dp, symmetric = true, character = true),
    MOO("moo", R.string.bstyle_moo, true, Color(0xFFF6F4EE), padTop = 12.dp, tail = 5.dp, padSide = 8.dp, symmetric = true, character = true),
    PANDA("panda", R.string.bstyle_panda, true, Color(0xFFF1F2F4), padTop = 10.dp, tail = 6.dp, padSide = 4.dp, symmetric = true, character = true),
    STRAWBERRY("strawberry", R.string.bstyle_strawberry, true, Color(0xFFE63B55), padTop = 14.dp, padSide = 2.dp, symmetric = true, character = true),
    CHICK("chick", R.string.bstyle_chick, true, Color(0xFFFFE27A), padTop = 11.dp, tail = 7.dp, padSide = 8.dp, symmetric = true, character = true),
    STARRY("starry", R.string.bstyle_starry, true, Color(0xFF3A3F8F), padTop = 12.dp, padSide = 4.dp, symmetric = true, character = true);

    companion object {
        fun of(id: String): BubbleStyle = entries.firstOrNull { it.id == id } ?: CLASSIC
    }
}

/** Everything a bubble needs to paint itself and to keep its text readable. Built once, then shared. */
@Immutable
internal class BubbleSpec(
    val style: BubbleStyle,
    val outgoing: Boolean,
    val shape: Shape,
    /** Solid or gradient fill. Null for the glass look, which paints itself. */
    val fill: Brush?,
    /** One opaque colour that stands in for the plate when checking contrast. */
    val plate: Color,
    val accent: Color,
    /** Faint colour laid over glass. */
    val tint: Color?,
    val ink: Color,
    val meta: Color,
    val inkLight: Boolean,
    /** Room under, above and beside the bubble for decorations that stick out of it. */
    val tail: Dp = 0.dp,
    val padTop: Dp = 0.dp,
    val padSide: Dp = 0.dp,
) {
    /** Quoted reply inside this bubble: darker than the plate for light text, lighter for dark text. */
    val quoteFill: Color = if (inkLight) Color.Black.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.6f)

    /** The accent bar of the quote, or the ink colour when the brand red would vanish into the plate. */
    val quoteBar: Color = if (contrastRatio(plate, LdColors.primary) >= 3f) LdColors.primary else ink
}

/** Shared, memoised specs. The key is tiny, so a lookup per bubble per recomposition is cheap. */
internal object BubbleSpecs {
    private data class Key(val style: BubbleStyle, val color: Int, val outgoing: Boolean, val light: Boolean)

    private val cache = HashMap<Key, BubbleSpec>()

    fun get(style: BubbleStyle, color: Int, outgoing: Boolean, light: Boolean): BubbleSpec {
        val key = Key(style, color, outgoing, light)
        synchronized(cache) {
            cache[key]?.let { return it }
            val made = build(style, color, outgoing, light)
            if (cache.size > 96) cache.clear()
            cache[key] = made
            return made
        }
    }

    private class Fit(val ink: Color, val stops: List<Color>)

    private fun worst(ink: Color, stops: List<Color>): Float =
        stops.minOf { contrastRatio(it, ink) }

    /** Picks the ink that clears every stop. Darkens the stops in the rare mid-tone case where nothing does. */
    private fun fit(stops: List<Color>): Fit {
        val inks = arrayOf(Color.White, LdColors.navy, Color.Black)
        var best = inks[0]
        var score = -1f
        for (ink in inks) {
            val s = worst(ink, stops)
            if (s > score) {
                score = s
                best = ink
            }
        }
        if (score >= 4.5f) return Fit(best, stops)
        var cur = stops
        repeat(10) {
            cur = cur.map { lerp(it, Color.Black, 0.12f) }
            if (worst(Color.White, cur) >= 4.5f) return Fit(Color.White, cur)
        }
        return Fit(Color.White, cur)
    }

    private fun isLight(ink: Color) = ink.red + ink.green + ink.blue > 1.5f

    private fun solid(
        style: BubbleStyle,
        outgoing: Boolean,
        stops: List<Color>,
        shape: Shape,
        diagonal: Boolean = false,
        tail: Dp = 0.dp,
        padTop: Dp = 0.dp,
        padSide: Dp = 0.dp,
    ): BubbleSpec {
        val f = fit(stops)
        val s = f.stops
        val brush: Brush = when {
            s.size == 1 -> SolidColor(s[0])
            diagonal -> Brush.linearGradient(s)
            else -> Brush.verticalGradient(s)
        }
        val plate = s.minBy { contrastRatio(it, f.ink) }
        return BubbleSpec(
            style = style,
            outgoing = outgoing,
            shape = shape,
            fill = brush,
            plate = plate,
            accent = s.last(),
            tint = null,
            ink = f.ink,
            meta = contrastMeta(plate, f.ink),
            inkLight = isLight(f.ink),
            tail = tail,
            padTop = padTop,
            padSide = padSide,
        )
    }

    private fun glassSpec(style: BubbleStyle, outgoing: Boolean, light: Boolean, tint: Color?): BubbleSpec =
        BubbleSpec(
            style = style,
            outgoing = outgoing,
            shape = ChatTheme.bubble,
            fill = null,
            plate = if (light) Color(0xFFF3E6EA) else Color(0xFF2A1218),
            accent = tint ?: LdColors.primary,
            tint = tint,
            ink = LdColors.onGlass,
            meta = LdColors.onGlassMuted,
            inkLight = !light,
        )

    private fun build(style: BubbleStyle, color: Int, outgoing: Boolean, light: Boolean): BubbleSpec {
        val base = if (color == 0) style.defaultColor else Color(color)
        return when (style) {
            BubbleStyle.CLASSIC ->
                if (outgoing) {
                    val s = solid(
                        style, true, listOf(LdColors.bubbleMineStart, LdColors.bubbleMineEnd),
                        ChatTheme.bubble, diagonal = true,
                    )
                    BubbleSpec(
                        s.style, true, s.shape, s.fill, s.plate, s.accent, null,
                        Color.White, LdColors.onMineMuted, true,
                    )
                } else {
                    glassSpec(style, false, light, null)
                }
            BubbleStyle.GLASS -> glassSpec(style, outgoing, light, base.copy(alpha = 0.16f))
            BubbleStyle.CUSTOM -> solid(style, outgoing, listOf(base), ChatTheme.bubble)
            BubbleStyle.BUBBLES -> solid(
                style, outgoing, listOf(lerp(base, Color.White, 0.12f), base), ChatTheme.bubble,
                padTop = 14.dp,
            )
            BubbleStyle.CROC -> solid(
                style, outgoing, listOf(base), ChatTheme.bubble,
                tail = 12.dp, padTop = 10.dp, padSide = 24.dp,
            )
            BubbleStyle.CRAB, BubbleStyle.BLOSSOM, BubbleStyle.FROGGY, BubbleStyle.KITTY,
            BubbleStyle.BUNNY, BubbleStyle.BEAR, BubbleStyle.MOO, BubbleStyle.PANDA, BubbleStyle.STRAWBERRY,
            BubbleStyle.CHICK, BubbleStyle.STARRY -> solid(
                style, outgoing, listOf(base), ChatTheme.bubble,
                tail = style.tail, padTop = style.padTop, padSide = style.padSide,
            )
        }
    }
}

@Composable
internal fun rememberBubbleSpec(outgoing: Boolean): BubbleSpec {
    val context = LocalContext.current
    val choices = BubbleStyleSync.choices(context)
    val pick = if (outgoing) choices.mine else choices.theirs
    return BubbleSpecs.get(BubbleStyle.of(pick.style), pick.color, outgoing, LdColors.glassLight)
}

/** Preview spec for a picker tile: always drawn as an outgoing bubble in the given style and colour. */
@Composable
internal fun previewBubbleSpec(style: BubbleStyle, color: Int): BubbleSpec =
    BubbleSpecs.get(style, color, true, LdColors.glassLight)

private fun DrawScope.bubbleDots(color: Color, outgoing: Boolean, w: Float, top: Float) {
    // Little bubbles rising off the upper corner on the open side, like the otter's.
    val rim = lerp(color, Color.White, 0.35f)
    val fillA = lerp(color, Color.White, 0.55f)
    val x0 = if (outgoing) w - 18.dp.toPx() else 18.dp.toPx()
    val dir = if (outgoing) -1f else 1f
    fun dot(dx: Float, dy: Float, r: Float) {
        val c = Offset(x0 + dir * dx.dp.toPx(), top + dy.dp.toPx())
        drawCircle(fillA, r.dp.toPx(), c)
        drawCircle(rim, r.dp.toPx(), c, style = Stroke(1.2.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.9f), (r * 0.28f).dp.toPx(), Offset(c.x - r.dp.toPx() * 0.3f, c.y - r.dp.toPx() * 0.3f))
    }
    dot(0f, -3f, 5f)
    dot(14f, -9f, 3.4f)
    dot(24f, -2f, 2.4f)
}

/** Back pass of the croc: head blob and toes, same colour as the bubble so the outline flows into it. */
private fun DrawScope.crocBack(color: Color, outgoing: Boolean, w: Float, bodyBottom: Float) {
    fun x(u: Float, width: Float = 0f) = if (outgoing) u.dp.toPx() else w - u.dp.toPx() - width
    val headW = 44.dp.toPx()
    val headH = 26.dp.toPx()
    // Head: half outside the bubble, half inside it, sitting on the bottom corner.
    drawRoundRect(color, Offset(x(0f, headW), bodyBottom - headH + 8.dp.toPx()), Size(headW, headH), CornerRadius(13.dp.toPx()))
    // Little feet under the bubble
    for (k in 0..2) {
        drawRoundRect(color, Offset(x(30f + k * 9f, 7.dp.toPx()), bodyBottom - 2.dp.toPx()), Size(7.dp.toPx(), 11.dp.toPx()), CornerRadius(3.5.dp.toPx()))
    }
}

/** Front pass: face details over the join between head and bubble. */
private fun DrawScope.crocFront(color: Color, outgoing: Boolean, w: Float, bodyBottom: Float) {
    fun cx(u: Float) = if (outgoing) u.dp.toPx() else w - u.dp.toPx()
    val dark = lerp(color, Color.Black, 0.3f)
    val belly = lerp(color, Color.White, 0.4f)
    val top = bodyBottom - 18.dp.toPx() + 8.dp.toPx()
    // Pale mouth line along the snout
    drawRoundRect(belly, Offset(if (outgoing) 3.dp.toPx() else w - 29.dp.toPx(), top + 11.dp.toPx()), Size(26.dp.toPx(), 4.dp.toPx()), CornerRadius(2.dp.toPx()))
    // Nostril
    drawCircle(dark, 1.6.dp.toPx(), Offset(cx(6f), top + 5.dp.toPx()))
    // Two round eyes on top of the head
    for (k in 0..1) {
        val c = Offset(cx(if (outgoing) 18f + k * 11f else 18f + k * 11f), top - 1.dp.toPx())
        drawCircle(color, 6.5.dp.toPx(), c)
        drawCircle(Color.White, 5.dp.toPx(), c)
        drawCircle(Color(0xFF1A1020), 2.2.dp.toPx(), Offset(c.x + (if (outgoing) 1f else -1f).dp.toPx(), c.y + 0.8.dp.toPx()))
    }
    // Small orange cap
    drawRoundRect(Color(0xFFFF8A3D), Offset(cx(if (outgoing) 16f else 28f) - (if (outgoing) 0f else 0f), top - 14.dp.toPx()), Size(14.dp.toPx(), 6.dp.toPx()), CornerRadius(3.dp.toPx()))
}

/**
 * Paints the bubble. Fills are shared brushes and outlines are cached per size, so a long
 * list only pays for what is on screen. [media] keeps the regular rounded shape and no
 * decoration, so a photo inset never meets a character.
 */
@Composable
internal fun Modifier.bubblePlate(spec: BubbleSpec, lit: Boolean, media: Boolean = false): Modifier {
    val shape = if (media) ChatTheme.bubble else spec.shape
    val accent = spec.accent
    val decorated = !media && (spec.style == BubbleStyle.BUBBLES || spec.style == BubbleStyle.CROC || spec.style.character)
    val top = if (decorated) spec.padTop else 0.dp
    val bottom = if (decorated) spec.tail else 0.dp
    val side = if (decorated) spec.padSide else 0.dp
    val both = spec.style.symmetric
    val sideStart = if (both || spec.outgoing) side else 0.dp
    val sideEnd = if (both || !spec.outgoing) side else 0.dp
    var m: Modifier = this
    if (decorated) {
        val style = spec.style
        val outgoing = spec.outgoing
        val color = accent
        m = m.drawWithCache {
            val topPx = top.toPx()
            val bottomPx = bottom.toPx()
            val bodyBottom = size.height - bottomPx
            val sidePx = side.toPx()
            // Padding flips in right-to-left layouts, so the drawing flips with it.
            val onLeft = outgoing != (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
            onDrawWithContent {
                if (style == BubbleStyle.CROC) crocBack(color, onLeft, size.width, bodyBottom)
                if (style.character) decoBack(style, color, onLeft, size.width, topPx, sidePx, bodyBottom)
                drawContent()
                when {
                    style == BubbleStyle.BUBBLES -> bubbleDots(color, onLeft, size.width, topPx)
                    style.character -> decoFront(style, color, onLeft, size.width, topPx, sidePx, bodyBottom)
                    else -> crocFront(color, onLeft, size.width, bodyBottom)
                }
            }
        }.padding(start = sideStart, end = sideEnd, top = top, bottom = bottom)
    }
    m = when (spec.style) {
        BubbleStyle.CLASSIC, BubbleStyle.GLASS -> {
            if (spec.fill != null) {
                m.clip(shape).background(spec.fill, shape)
            } else {
                val glass = m.darkGlass(shape)
                val tint = spec.tint
                if (tint != null) glass.background(tint) else glass
            }
        }
        else -> m.clip(shape).background(spec.fill ?: SolidColor(spec.plate), shape)
    }
    return if (lit) m.border(2.dp, LdColors.white, shape) else m
}

/**
 * True for one to three emoji and nothing else (spaces allowed). Those messages are shown big,
 * without a bubble. Handles skin tones, joined sequences, variation selectors and flags.
 */
internal fun isEmojiOnly(raw: String): Boolean {
    val text = raw.trim()
    if (text.isEmpty() || text.length > 48) return false
    var count = 0
    var i = 0
    var afterJoiner = false
    var pendingFlag = false
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        when {
            Character.isWhitespace(cp) -> {
                if (afterJoiner) return false
                pendingFlag = false
            }
            cp == 0x200D -> afterJoiner = true
            cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F -> Unit
            cp in 0x1F1E6..0x1F1FF -> {
                if (pendingFlag) {
                    pendingFlag = false
                } else {
                    pendingFlag = true
                    count++
                }
                afterJoiner = false
            }
            isEmojiBase(cp) -> {
                if (!afterJoiner) count++
                afterJoiner = false
                pendingFlag = false
            }
            else -> return false
        }
        if (count > 3) return false
    }
    return count in 1..3
}

private fun isEmojiBase(cp: Int): Boolean = when (cp) {
    in 0x1F300..0x1FAFF, in 0x1F000..0x1F2FF -> true
    in 0x2600..0x27BF -> true
    in 0x2194..0x2199, 0x21A9, 0x21AA, 0x2934, 0x2935 -> true
    0x231A, 0x231B, 0x2328, 0x23CF, in 0x23E9..0x23F3, in 0x23F8..0x23FA -> true
    in 0x2B05..0x2B07, 0x2B1B, 0x2B1C, 0x2B50, 0x2B55 -> true
    0x203C, 0x2049, 0x24C2, 0x25B6, 0x25C0, 0x3030, 0x303D, 0x3297, 0x3299 -> true
    in 0x25FB..0x25FE, 0x25AA, 0x25AB -> true
    else -> false
}
