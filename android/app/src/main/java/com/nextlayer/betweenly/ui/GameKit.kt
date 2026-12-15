package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

/**
 * Shared look for the games: bright candy-coloured keys and tiles with a hard 3D edge underneath that
 * sinks when pressed, and a burst of confetti for a win. Nothing here touches the network or storage.
 * DATA-FLOW: none.
 */

/** A face colour and the darker edge colour under it. Opaque on purpose, so it looks the same on every theme. */
internal class Candy(val face: Color, val edge: Color)

internal val CandyBlue = Candy(Color(0xFF3FA9F5), Color(0xFF1B6BC0))
internal val CandyViolet = Candy(Color(0xFFA06BFF), Color(0xFF6038C8))
internal val CandyOrange = Candy(Color(0xFFFF8A3D), Color(0xFFC95410))
internal val CandyGreen = Candy(Color(0xFF3DD16F), Color(0xFF1F9447))
internal val CandyYellow = Candy(Color(0xFFFFC928), Color(0xFFC28F00))
internal val CandyGrey = Candy(Color(0xFF7A7690), Color(0xFF4F4B63))
internal val CandyRed = Candy(Color(0xFFFF5A5F), Color(0xFFBE262C))

private val RowCandy = listOf(CandyBlue, CandyViolet, CandyOrange)

private val KeyText = TextStyle(
    fontSize = 20.sp,
    fontWeight = FontWeight.ExtraBold,
    shadow = Shadow(Color.Black.copy(alpha = 0.28f), Offset(0f, 2f), 3f),
)

/** The colour of a tile in a word game: 2 = right place, 1 = in the word, anything else = not in it. */
internal fun candyForScore(score: Int): Candy = when (score) {
    2 -> CandyGreen
    1 -> CandyYellow
    else -> CandyGrey
}

/** A rounded block with a gradient face and a solid edge below it. [pressed] sinks the face into the edge. */
@Composable
internal fun CandySurface(
    candy: Candy,
    modifier: Modifier = Modifier,
    radius: Dp = 11.dp,
    depth: Dp = 4.dp,
    pressed: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val lift by animateDpAsState(if (pressed) depth / 4 else depth, tween(60), label = "candyLift")
    Box(modifier) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(radius)).background(candy.edge))
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(bottom = lift)
                .clip(RoundedCornerShape(radius))
                .background(Brush.verticalGradient(listOf(lerp(candy.face, Color.White, 0.28f), candy.face))),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

/** A big letter on a candy block, for the little guessed-letter badges. */
@Composable
internal fun CandyLetter(ch: Char, candy: Candy, modifier: Modifier = Modifier) {
    CandySurface(candy, modifier, radius = 9.dp, depth = 3.dp) {
        Text(ch.uppercaseChar().toString(), color = Color.White, style = KeyText.copy(fontSize = 16.sp))
    }
}

@Composable
private fun RowScope.Cap(label: String, weight: Float, candy: Candy, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    CandySurface(
        candy,
        Modifier
            .weight(weight)
            .height(54.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        pressed = pressed,
    ) {
        Text(label, color = Color.White, style = KeyText)
    }
}

internal const val KEY_MISS = 0
internal const val KEY_NEAR = 1
internal const val KEY_HIT = 2

/**
 * A QWERTY keyboard that fills the width, centred, with colourful 3D keys. [marks] colours a letter by what it
 * earned: [KEY_HIT] green, [KEY_NEAR] yellow, [KEY_MISS] grey (or red with [missRed]). With [lockUsed], a marked
 * letter cannot be pressed again. Enter and delete show only when their callbacks are given.
 */
@Composable
internal fun GameKeyboard(
    marks: Map<Char, Int>,
    enabled: Boolean,
    onKey: (Char) -> Unit,
    modifier: Modifier = Modifier,
    lockUsed: Boolean = false,
    missRed: Boolean = false,
    onDelete: (() -> Unit)? = null,
    onEnter: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for ((r, row) in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").withIndex()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (r == 1) Spacer(Modifier.weight(0.5f))
                if (r == 2) {
                    if (onEnter != null) Cap("↵", 1.5f, CandyGreen, enabled, onEnter) else Spacer(Modifier.weight(1.5f))
                }
                for (ch in row) {
                    val m = marks[ch]
                    val candy = when (m) {
                        KEY_HIT -> CandyGreen
                        KEY_NEAR -> CandyYellow
                        KEY_MISS -> if (missRed) CandyRed else CandyGrey
                        else -> RowCandy[r]
                    }
                    Cap(ch.uppercaseChar().toString(), 1f, candy, enabled && !(lockUsed && m != null)) { onKey(ch) }
                }
                if (r == 2) {
                    if (onDelete != null) Cap("⌫", 1.5f, CandyRed, enabled, onDelete) else Spacer(Modifier.weight(1.5f))
                }
                if (r == 1) Spacer(Modifier.weight(0.5f))
            }
        }
    }
}

private class Piece(
    val x: Float,
    val delay: Float,
    val drift: Float,
    val spin: Float,
    val w: Float,
    val h: Float,
    val color: Color,
    val round: Boolean,
)

private val PartyColors = listOf(
    Color(0xFFFF5A5F), Color(0xFFFFC928), Color(0xFF3DD16F), Color(0xFF3FA9F5),
    Color(0xFFA06BFF), Color(0xFFFF8A3D), Color(0xFFFF6FB1),
)

/** A short fall of coloured confetti over the whole screen. With Reduce animations on, it draws nothing. */
@Composable
internal fun PartyBurst(modifier: Modifier = Modifier, seed: Int = 1) {
    val pieces = remember(seed) {
        val r = Random(seed)
        List(64) {
            Piece(
                x = r.nextFloat(),
                delay = r.nextFloat() * 0.35f,
                drift = (r.nextFloat() - 0.5f) * 160f,
                spin = r.nextFloat() * 720f - 360f,
                w = 8f + r.nextFloat() * 8f,
                h = 5f + r.nextFloat() * 6f,
                color = PartyColors[r.nextInt(PartyColors.size)],
                round = r.nextInt(4) == 0,
            )
        }
    }
    val t = remember { Animatable(if (Motion.enabled) 0f else 1f) }
    LaunchedEffect(seed) {
        if (Motion.enabled) {
            t.snapTo(0f)
            t.animateTo(1f, tween(2800))
        } else {
            t.snapTo(1f)
        }
    }
    Canvas(modifier) {
        val p = t.value
        for (pc in pieces) {
            val local = ((p - pc.delay) / (1f - pc.delay)).coerceIn(0f, 1f)
            if (local <= 0f || local >= 1f) continue
            val x = pc.x * size.width + pc.drift * local
            val y = -24f + (local * 0.6f + local * local * 0.4f) * (size.height + 48f)
            val a = if (local > 0.8f) (1f - local) / 0.2f else 1f
            val color = pc.color.copy(alpha = a)
            val w = pc.w * density
            val h = pc.h * density
            if (pc.round) {
                drawCircle(color, w / 2f, Offset(x, y))
            } else {
                rotate(pc.spin * local, Offset(x, y)) {
                    drawRect(color, Offset(x - w / 2f, y - h / 2f), Size(w, h))
                }
            }
        }
    }
}
