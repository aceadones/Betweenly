package com.nextlayer.betweenly.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.pow

/**
 * Chat colors and shapes. Screens read these instead of hardcoding a color,
 * so a later visual pass can retune the theme in one place.
 */
object ChatTheme {
    /** Outer bubble corner. Media inset 4dp uses [LdRadius.inner] so the inner corner is 16dp. */
    val bubbleRadius = 20.dp
    val bubble = RoundedCornerShape(bubbleRadius)
    val composerRadius = 28.dp
    val chip = RoundedCornerShape(50)
    val swatch = RoundedCornerShape(12.dp)
    val photoMax = 300.dp
    val stickerMax = 180.dp
    /** The longest side of a sticker or GIF is never shown smaller than this, so tiny ones stay easy to see. */
    val stickerMin = 120.dp

    /** Solid wallpaper choices, in the same order as Store's "color:0" … "color:10". */
    val wallpapers: List<Color> = LdColors.wallpapers

    val viewerScrim = LdColors.cameraBg
    val viewerContent = LdColors.cameraContent

    @Composable
    fun mine(): Color = rememberBubbleSpec(outgoing = true).plate

    @Composable
    fun onMine(): Color = ink(outgoing = true)

    @Composable
    fun theirs(): Color = rememberBubbleSpec(outgoing = false).plate

    @Composable
    fun onTheirs(): Color = ink(outgoing = false)

    /** The ink of the bubble style: white, navy, or black, whichever clears the fill by 4.5:1. */
    @Composable
    fun ink(outgoing: Boolean): Color = rememberBubbleSpec(outgoing).ink

    @Composable
    fun meta(outgoing: Boolean): Color = rememberBubbleSpec(outgoing).meta

    @Composable
    fun timestamp(): Color = meta(outgoing = false)

    @Composable
    fun bar(): Color = LdColors.clear

    fun onWallpaper(color: Color): Color {
        val luminance = color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f
        return if (luminance > 0.62f) LdColors.navy else LdColors.white
    }
}

private fun channelLinear(value: Float): Float {
    val c = value.coerceIn(0f, 1f)
    return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
}

private fun luminance(color: Color): Float {
    return 0.2126f * channelLinear(color.red) +
        0.7152f * channelLinear(color.green) +
        0.0722f * channelLinear(color.blue)
}

internal fun contrastRatio(a: Color, b: Color): Float {
    val left = luminance(a)
    val right = luminance(b)
    val lighter = maxOf(left, right)
    val darker = minOf(left, right)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/** Picks white, navy, or black. White or black always clears 4.5:1, so the winner does too. */
internal fun contrastInk(background: Color): Color {
    val choices = arrayOf(Color.White, LdColors.navy, Color.Black)
    var best = choices[0]
    var score = contrastRatio(background, best)
    for (index in 1 until choices.size) {
        val next = contrastRatio(background, choices[index])
        if (next > score) {
            score = next
            best = choices[index]
        }
    }
    return best
}

internal fun contrastMeta(background: Color, ink: Color): Color {
    val mixed = Color(
        red = ink.red * 0.82f + background.red * 0.18f,
        green = ink.green * 0.82f + background.green * 0.18f,
        blue = ink.blue * 0.82f + background.blue * 0.18f,
        alpha = 1f,
    )
    return if (contrastRatio(background, mixed) >= 4.5f) mixed else ink
}
