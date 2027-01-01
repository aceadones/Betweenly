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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlin.random.Random

/**
 * Shared look for the games: bright candy-coloured keys and tiles with a hard 3D edge underneath that
 * sinks when pressed, and a burst of confetti for a win. Nothing here touches the network or storage.
 * DATA-FLOW: none.
 */

/** A face colour and the darker edge colour under it. Opaque on purpose, so it looks the same on every theme. */
internal class Candy(val face: Color, val edge: Color)

// The app's rose and wine, with a calm green and gold for right and nearly-right.
internal val CandyRose = Candy(Color(0xFFF2728C), Color(0xFFB5304D))
internal val CandyCrimson = Candy(Color(0xFFD62448), Color(0xFF8E0F28))
internal val CandyWine = Candy(Color(0xFF8A4560), Color(0xFF55263A))
internal val CandyGreen = Candy(Color(0xFF4DB37A), Color(0xFF2A7B50))
internal val CandyYellow = Candy(Color(0xFFF0B545), Color(0xFFB07F18))
internal val CandyGrey = Candy(Color(0xFF9A8590), Color(0xFF66535C))
internal val CandyRed = Candy(Color(0xFFA82A47), Color(0xFF5E1328))

private val KeyTextModern = TextStyle(
    fontSize = 20.sp,
    fontWeight = FontWeight.ExtraBold,
    shadow = Shadow(Color.Black.copy(alpha = 0.28f), Offset(0f, 2f), 3f),
)

private val KeyTextLetter = KeyTextModern.copy(fontFamily = FontFamily.Serif)

/** Keys, buttons and game titles, in the font picked in Settings. */
private val KeyText: TextStyle get() = if (LdFont.letter) KeyTextLetter else KeyTextModern

/** The phone lies on its side. */
@Composable
internal fun isWide(): Boolean =
    androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

/** On its side the phone is low, so the clock and the navigation bar make room until a swipe brings them back. */
@Composable
internal fun WideBars(wide: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val context = LocalContext.current
    androidx.compose.runtime.DisposableEffect(wide) {
        val bars = (context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        if (wide) {
            bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (wide) bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * The page of a board game: who plays, whose turn it is, the board and the button under each other, or the board on
 * the left and the rest beside it when the phone lies on its side. [ratio] is the board's width over its height.
 */
@Composable
internal fun BoardPage(ratio: Float, board: @Composable (Modifier) -> Unit, top: @Composable () -> Unit, bottom: @Composable () -> Unit) {
    if (isWide()) {
        Row(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { board(Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true)) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                top()
                bottom()
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            top()
            board(Modifier.fillMaxWidth().aspectRatio(ratio))
            bottom()
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Two parts of a page: under each other, or side by side when the phone lies on its side. */
@Composable
internal fun TwoParts(first: @Composable (Modifier) -> Unit, second: (@Composable (Modifier) -> Unit)?) {
    if (isWide()) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            first(Modifier.weight(1f).fillMaxHeight())
            if (second != null) second(Modifier.weight(1f))
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            first(Modifier.weight(1f).fillMaxWidth())
            if (second != null) second(Modifier)
        }
    }
}

/** The colour of a tile in a word game: 2 = right place, 1 = in the word, anything else = not in it. */
internal fun candyForScore(score: Int): Candy = when (score) {
    3 -> CandyWine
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
            .height(if (isWide()) 42.dp else 54.dp)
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
                    if (onEnter != null) Cap("↵", 1.5f, CandyCrimson, enabled, onEnter) else Spacer(Modifier.weight(1.5f))
                }
                for (ch in row) {
                    val m = marks[ch]
                    val candy = when (m) {
                        KEY_HIT -> CandyGreen
                        KEY_NEAR -> CandyYellow
                        KEY_MISS -> if (missRed) CandyRed else CandyGrey
                        else -> CandyRose
                    }
                    Cap(ch.uppercaseChar().toString(), 1f, candy, enabled && !(lockUsed && m != null)) { onKey(ch) }
                }
                if (r == 2) {
                    if (onDelete != null) Cap("⌫", 1.5f, CandyWine, enabled, onDelete) else Spacer(Modifier.weight(1.5f))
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
    Color(0xFFD62448), Color(0xFFFF5C76), Color(0xFFFF9AAE), Color(0xFFF0B545), Color(0xFFA31230), Color(0xFFFFC9D3),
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

// ------------------------------------------------------------------ Arcade shell

/** Game ink: white on the dark scrim, whatever the app theme is. */
internal val GameInk = Color.White
internal val GameInkMuted = Color(0xCCFFFFFF)

/** A dark wine panel with a hairline edge, the card of every game screen. Same in light and dark theme. */
internal fun Modifier.gamePanel(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp)): Modifier =
    this
        .clip(shape)
        .background(Color(0xB32A0A18))
        .border(1.dp, Color(0x33FFFFFF), shape)

/** The look of one game: the accent candy of its buttons and the fallback gradient when its picture is missing. */
internal class GameLook(val accent: Candy, val top: Color, val bottom: Color)

internal fun gameLook(id: String): GameLook = when (id) {
    "xo" -> GameLook(CandyRose, Color(0xFF4A1230), Color(0xFF8E2748))
    "dab" -> GameLook(CandyCrimson, Color(0xFF331033), Color(0xFF7A2252))
    "c4" -> GameLook(CandyRose, Color(0xFF3B0F1D), Color(0xFF9A2C3E))
    "hang" -> GameLook(CandyWine, Color(0xFF26101C), Color(0xFF65203A))
    "duel" -> GameLook(CandyCrimson, Color(0xFF2E0F2C), Color(0xFF7E2550))
    "kart" -> GameLook(CandyCrimson, Color(0xFF2B1546), Color(0xFF8E2C5C))
    "hop" -> GameLook(CandyRose, Color(0xFF35174F), Color(0xFFB0506E))
    "snow" -> GameLook(CandyWine, Color(0xFF241B45), Color(0xFF6A5492))
    "tanks" -> GameLook(CandyCrimson, Color(0xFF2A1230), Color(0xFF7B2F54))
    "tower" -> GameLook(CandyRose, Color(0xFF3A1648), Color(0xFFA8485E))
    "sumo" -> GameLook(CandyCrimson, Color(0xFF172A4A), Color(0xFF3F7FA8))
    "puck" -> GameLook(CandyRose, Color(0xFF2A1040), Color(0xFF9A3A78))
    "treat" -> GameLook(CandyCrimson, Color(0xFF3F1A2C), Color(0xFFB8643E))
    else -> GameLook(CandyRose, Color(0xFF3C1022), Color(0xFFA03852))
}

/** The id of the drawable called [name] ("bg_game_xo"), or 0 when that picture is not in the app. Looked up by name, so a missing picture never breaks the build. */
@Composable
internal fun rememberDrawableId(name: String): Int {
    val context = LocalContext.current
    return remember(name) { context.resources.getIdentifier(name, "drawable", context.packageName) }
}

/**
 * A big chunky button: a candy block that sinks and bounces when pressed. [candy] picks the colour.
 */
@Composable
internal fun GameButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    candy: Candy = CandyCrimson,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 18.sp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.95f else 1f,
        Motion.spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "gameBtn",
    )
    CandySurface(
        candy,
        modifier
            .height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        radius = 18.dp,
        depth = 6.dp,
        pressed = pressed,
    ) {
        Text(
            label,
            color = Color.White,
            style = KeyText.copy(fontSize = fontSize),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}

/** A round candy button with an icon, for the top bar. */
@Composable
internal fun GameIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    candy: Candy = CandyWine,
    size: Dp = 44.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.92f else 1f,
        Motion.spring(dampingRatio = 0.45f, stiffness = 600f),
        label = "gameIconBtn",
    )
    CandySurface(
        candy,
        modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics { contentDescription = description }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        radius = size / 2,
        depth = 4.dp,
        pressed = pressed,
    ) {
        LuIcon(icon, contentDescription = null, tint = Color.White, size = 22.dp, duo = false)
    }
}

/** How a status banner reads: whose move it is, a win, a loss, or plain waiting. */
internal enum class BannerTone { Mine, Wait, Win, Lose }

/** The one-line status at the top of a game, as a big candy banner that says whose turn it is. */
@Composable
internal fun GameBanner(text: String, tone: BannerTone, modifier: Modifier = Modifier, sub: String? = null) {
    val candy = when (tone) {
        BannerTone.Mine -> CandyRose
        BannerTone.Wait -> CandyWine
        BannerTone.Win -> CandyGreen
        BannerTone.Lose -> CandyRed
    }
    val pulse by androidx.compose.animation.core.rememberInfiniteTransition(label = "bannerPulse").animateFloat(
        initialValue = 1f,
        targetValue = if (Motion.enabled && tone == BannerTone.Mine) 1.025f else 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            tween(700),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "bannerPulseK",
    )
    CandySurface(
        candy,
        modifier.fillMaxWidth().heightIn(min = if (sub == null) 54.dp else 64.dp).graphicsLayer { scaleX = pulse; scaleY = pulse },
        radius = 18.dp,
        depth = 5.dp,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text,
                color = Color.White,
                style = KeyText.copy(fontSize = 19.sp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (sub != null) {
                Text(
                    sub,
                    color = Color.White.copy(alpha = 0.85f),
                    style = KeyText.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/**
 * The frame of every game screen: the game's own full-bleed picture (`bg_game_<id>`, or a rose gradient when the
 * picture is not there), a soft dark scrim so text stays readable, and a top bar with back, the title, the
 * settings cog, and the comment and reaction line at the bottom. [onSettings] opens the new-game sheet.
 * [id] is "xo", "dab", "c4", "hang", "duel" or "dg". [socialKey] is the game chat key; null hides the comment line.
 *
 * DATA-FLOW: none by itself.
 */
@Composable
fun GameShell(
    id: String,
    title: String,
    onBack: () -> Unit,
    onSettings: (() -> Unit)? = null,
    socialKey: String? = id,
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onBack)
    val look = remember(id) { gameLook(id) }
    val bg = rememberDrawableId("bg_game_$id")
    val social = rememberGameSocial(socialKey ?: id)
    val keyboardUp = rememberKeyboardUp()
    // While a comment is written, the title gives its room to the game.
    val writing = social.open && keyboardUp
    val wide = isWide()
    WideBars(wide)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(look.top, look.bottom)))) {
        if (bg != 0) {
            Image(
                painter = painterResource(bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // A soft scrim: darker at the top and bottom, where the bar and the controls sit.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color(0x99180810), Color(0x70180810), Color(0x90180810)),
                ),
            ),
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (!writing) Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (wide) 2.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GameIconButton(Lu.ArrowLeft, stringResource(R.string.back), onBack)
                Text(
                    title,
                    modifier = Modifier.weight(if (wide) 0.7f else 1f),
                    color = Color.White,
                    maxLines = 1,
                    style = TextStyle(
                        fontFamily = if (LdFont.letter) FontFamily.Serif else null,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 3f), 6f),
                    ),
                )
                if (wide && socialKey != null && !social.open && !keyboardUp) GameSocialBar(socialKey, social, Modifier.weight(1f))
                if (onSettings != null) {
                    GameIconButton(Lu.Settings, stringResource(R.string.game_settings), onSettings, candy = look.accent)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                ShrinkToFit(shrink = social.open, Modifier.fillMaxSize(), content)
                if (socialKey != null) GameCommentToast(socialKey, social, Modifier.align(Alignment.BottomStart).padding(12.dp))
            }
            // Out of the way while the keyboard is up for the game's own writing, such as a Hangman word.
            if (socialKey != null && (social.open || !keyboardUp && !wide)) GameSocialBar(socialKey, social)
        }
        if (socialKey != null) GameReactionLayer(socialKey, Modifier.fillMaxSize())
    }
}
