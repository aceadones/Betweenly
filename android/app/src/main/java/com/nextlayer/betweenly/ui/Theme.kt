package com.nextlayer.betweenly.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Shapes
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.time.Instant
import java.time.ZoneId

/**
 * Glass surfaces on a warm rose ground. Screens read [LdColors] or [MaterialTheme].
 * Accent is crimson #D62448 (hue shifted +6° from #D6245A). White on that fill stays above 4.5:1.
 * [deep] (#A31230) is the pressed end of the button and clears 7:1 with white.
 * [navy] is the wine ink callers already use for text on the page. It is not blue.
 * Text that sits on [darkGlass] uses [onGlass] / [onGlassMuted], not [LdPalette.ink].
 */
object LdColors {
    val primary = Color(0xFFD62448)
    val deep = Color(0xFFA31230)
    val glow = Color(0xFFFF5C76)
    val tint = Color(0xFFFFE3E7)
    val navy = Color(0xFF1A0A12)
    val heart = Color(0xFFFF4E4D)
    /** White at 92% and 70%. Both clear 4.5:1 on [glassFill] over the lightest blush. */
    val onGlass: Color get() = when {
        solidCards -> if (cardIsLight) Color(0xFF241018) else Color.White.copy(alpha = 0.94f)
        glassLight -> Color(0xFF2A0F18)
        else -> Color.White.copy(alpha = 0.92f)
    }
    val onGlassMuted: Color get() = when {
        solidCards -> if (cardIsLight) Color(0xFF5E3A46) else Color.White.copy(alpha = 0.72f)
        glassLight -> Color(0xFF5E3A46)
        else -> Color.White.copy(alpha = 0.70f)
    }
    /** True in light mode: glass is a light frosted fill with dark text. Set by [BetweenlyTheme]. */
    var glassLight by androidx.compose.runtime.mutableStateOf(false)

    /** "off", "blur" or "glass". Set by [BetweenlyTheme] from the saved setting. */
    /** What is drawn: the chosen style, or "off" while battery saver is on and the saver option is set. */
    var surfaceStyle by androidx.compose.runtime.mutableStateOf("off")
    /** What the person picked in Settings. */
    var surfaceChosen by androidx.compose.runtime.mutableStateOf("off")
    /** The solid card colour picked in Settings (0 = default). Used when Card style is Off. */
    var cardColor by androidx.compose.runtime.mutableStateOf(0)
    /** The plain page colour picked in Settings (0 = default). Used when there is no photo. */
    var appBgColor by androidx.compose.runtime.mutableStateOf(0)
    /** Card style Off: every card, bar and dialog is one solid, fully opaque colour. */
    val solidCards: Boolean get() = surfaceStyle == "off"
    val cardFill: Color get() = when {
        cardColor != 0 -> Color(cardColor or 0xFF000000.toInt())
        glassLight -> Color.White
        else -> Color(0xFF2D1A25)
    }
    private val cardIsLight: Boolean get() = cardFill.luminance() > 0.5f
    /** The default plain page colour, for the current theme. */
    val defaultPage: Color get() = if (glassLight) Color(0xFFFBEFF2) else Color(0xFF1E0E18)
    /** Near-black wine at 78%, or the solid card colour when Card style is Off. Dialogs use this; cards use [darkGlass]. */
    val glassFill: Color get() = if (solidCards) cardFill else if (glassLight) Color(0xEEFFFFFF) else Color(0xF2160A11)
    val success = Color(0xFF34C759)
    val white = Color(0xFFFFFFFF)
    val black = Color(0xFF111318)
    val clear = Color.Transparent
    val paper = Color(0xFFFFFFFF)
    /** Transparency checker. Same in light and dark so clear paper stays readable. */
    val checkerLight = Color(0xFFF4F4F6)
    val checkerDark = Color(0xFFD9D9DE)
    /** Warm plate under a brush sample. */
    val previewPlate = Color(0xFFF7F4EF)
    /** Rose wash. The Duet card paints with [navy] and [primary]. */
    val musicDeep = Color(0xFFA31230)
    val musicWashTop = Color(0xFFFFE3E7)
    val musicWashBottom = Color(0xFFFF8A9A)

    /** Deep end of the mine bubble. White text on #B01839 stays above 6:1. */
    val bubbleMine = Color(0xFFB01839)
    val bubbleMineStart = Color(0xFFD62448)
    val bubbleMineEnd = Color(0xFFB01839)
    val onMineMuted = Color(0xDBFFFFFF)
    val metaTheirs = Color(0xFF7A4A53)

    fun mineBrush(): Brush = Brush.linearGradient(listOf(bubbleMineStart, bubbleMineEnd))

    val cameraBg = Color(0xFF000000)
    val cameraContent = Color(0xFFFFFFFF)
    val cameraScrim = Color(0x66000000)
    val cameraFaint = Color(0x66FFFFFF)
    val cameraError = Color(0xFFFFB4AB)

    val mapPlaceholderLight = Color(0xFFF6D5DB)
    val mapPlaceholderDark = Color(0xFF2A0F1C)

    /** Wallpaper swatches, same order as Store "color:0" … "color:5". */
    val wallpapers: List<Color> = listOf(
        Color(0xFFF6D5D9),
        Color(0xFFF6E6C8),
        Color(0xFFD5EBD8),
        Color(0xFFFFD6DE),
        Color(0xFFE4D7F6),
        Color(0xFF1A0A12),
        // Dark ones, added later: the order is what the messages carry, so new colours only go at the end.
        Color(0xFF3A1022),
        Color(0xFF241536),
        Color(0xFF12243A),
        Color(0xFF122B24),
        Color(0xFF33201A),
    )

    val inkRed = Color(0xFFD64545)
    val inkOrange = Color(0xFFE8882F)
    val inkYellow = Color(0xFFF2C14E)
    val inkGreen = Color(0xFF3E9B5B)
    val inkBlue = Color(0xFF3A7BD5)
    val inkPurple = Color(0xFF8A4FBF)
    val hueRed = Color(0xFFFF0000)
    val hueYellow = Color(0xFFFFFF00)
    val hueGreen = Color(0xFF00FF00)
    val hueCyan = Color(0xFF00FFFF)
    val hueBlue = Color(0xFF0000FF)
    val hueMagenta = Color(0xFFFF00FF)

    val light = LdPalette(
        skyTop = Color(0xFFFFE9ED),
        skyMid = Color(0xFFFFF7F9),
        skyBottom = Color(0xFFFFFFFF),
        blobA = Color(0x8CFFFFFF),
        blobB = Color(0x66FFE3E7),
        blobC = Color(0x33FF5C76),
        glass = Color(0xB8FFFFFF),
        glassStrong = Color(0xD6FFFFFF),
        glassBorder = Color(0x99FFFFFF),
        ink = Color(0xFF1A0A12),
        inkMuted = Color(0xFF7A4A53),
        chipOn = Color(0xFFFFFFFF),
        chipOnInk = Color(0xFF1A0A12),
        pill = Color(0xFFD62448),
        onPill = Color(0xFFFFFFFF),
        pillBorder = Color(0x00000000),
        knob = Color(0xFFFFFFFF),
        onKnob = Color(0xFFA31230),
        shadow = Color(0x33A31230),
        bubbleTheirs = Color(0xB8FFFFFF),
        navIdle = Color(0xFF8E5963),
        dialog = Color(0xFFFFF7F9),
        textPrimary = Color(0xFFA31230),
        // Kept for callers that still read the token. Popups paint [glassFill] via [darkGlass].
        menu = Color(0xF5FFFFFF),
        menuBorder = Color(0x33A31230),
    )

    val dark = LdPalette(
        skyTop = Color(0xFF1A0A12),
        skyMid = Color(0xFF220D18),
        skyBottom = Color(0xFF2A0F1C),
        blobA = Color(0x33FF5C76),
        blobB = Color(0x28D62448),
        blobC = Color(0x14FF5C76),
        glass = Color(0x2EFFFFFF),
        glassStrong = Color(0x40FFFFFF),
        glassBorder = Color(0x66FFFFFF),
        ink = Color(0xFFFFF7F9),
        inkMuted = Color(0xFFE4C6CD),
        chipOn = Color(0xFFFFFFFF),
        chipOnInk = Color(0xFF1A0A12),
        pill = Color(0xFFD62448),
        onPill = Color(0xFFFFFFFF),
        pillBorder = Color(0x00000000),
        knob = Color(0xFFFFFFFF),
        onKnob = Color(0xFFA31230),
        shadow = Color(0x66000000),
        bubbleTheirs = Color(0xE6FFFFFF),
        navIdle = Color(0xFFC9A3AC),
        dialog = Color(0xFF2A0F1C),
        textPrimary = Color(0xFFFF5C76),
        // Wine #2A0F1C at 97%. Light text (ink) sits on this fill.
        menu = Color(0xF72A0F1C),
        menuBorder = Color(0x66FFFFFF),
    )

    val colors: LdPalette
        @Composable get() = if (isSystemInDarkTheme()) dark else light
}

/** True inside a dark-glass surface. [surfaceInk] then returns light text. */
val LocalOnGlass = compositionLocalOf { false }

/**
 * Page ink on the blush or wine background. Light text while [LocalOnGlass] is set,
 * so a row can sit in a glass card or on the page without a second color argument.
 */
@Composable
fun surfaceInk(muted: Boolean = false): Color {
    if (LocalOnGlass.current) return if (muted) LdColors.onGlassMuted else LdColors.onGlass
    val c = LdColors.colors
    return if (muted) c.inkMuted else c.ink
}

@Immutable
class LdPalette(
    val skyTop: Color,
    val skyMid: Color,
    val skyBottom: Color,
    val blobA: Color,
    val blobB: Color,
    val blobC: Color,
    val glass: Color,
    val glassStrong: Color,
    val glassBorder: Color,
    val ink: Color,
    val inkMuted: Color,
    val chipOn: Color,
    val chipOnInk: Color,
    val pill: Color,
    val onPill: Color,
    val pillBorder: Color,
    val knob: Color,
    val onKnob: Color,
    val shadow: Color,
    val bubbleTheirs: Color,
    val navIdle: Color,
    val dialog: Color,
    val textPrimary: Color,
    /**
     * Popup fill. Light is white at 96% opacity. Dark is wine #2A0F1C at 97%.
     * Opaque enough that chat text and photos do not read through menus.
     */
    val menu: Color,
    /** Thin stroke around menus and dialogs. */
    val menuBorder: Color,
)

private val BaseType = Typography()

private val AppType = Typography(
    displaySmall = BaseType.displaySmall.copy(fontWeight = FontWeight.Black, letterSpacing = (-1.1).sp),
    headlineLarge = BaseType.headlineLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.8).sp),
    headlineMedium = BaseType.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    headlineSmall = BaseType.headlineSmall.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.35).sp),
    titleLarge = BaseType.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    titleMedium = BaseType.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.1).sp),
    titleSmall = BaseType.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = BaseType.bodyLarge.copy(fontWeight = FontWeight.Medium),
    bodyMedium = BaseType.bodyMedium.copy(fontWeight = FontWeight.Medium),
    bodySmall = BaseType.bodySmall.copy(fontWeight = FontWeight.Medium),
    labelLarge = BaseType.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = BaseType.labelMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = BaseType.labelSmall.copy(fontWeight = FontWeight.Medium),
)

/**
 * The letter look: the phone's own serif, lighter weights and normal spacing, a little more air between lines.
 * Uses the font Android ships, so it adds nothing to the download and loads nothing from the network.
 */
private val LetterType = Typography().let { b ->
    fun TextStyle.serif(w: FontWeight, extraLine: Float = 0f) =
        copy(fontFamily = FontFamily.Serif, fontWeight = w, letterSpacing = 0.sp, lineHeight = (lineHeight.value + extraLine).sp)
    Typography(
        displayLarge = b.displayLarge.serif(FontWeight.Medium),
        displayMedium = b.displayMedium.serif(FontWeight.Medium),
        displaySmall = b.displaySmall.serif(FontWeight.Medium),
        headlineLarge = b.headlineLarge.serif(FontWeight.Medium),
        headlineMedium = b.headlineMedium.serif(FontWeight.Medium),
        headlineSmall = b.headlineSmall.serif(FontWeight.Medium),
        titleLarge = b.titleLarge.serif(FontWeight.SemiBold),
        titleMedium = b.titleMedium.serif(FontWeight.SemiBold),
        titleSmall = b.titleSmall.serif(FontWeight.SemiBold),
        bodyLarge = b.bodyLarge.serif(FontWeight.Normal, 1f),
        bodyMedium = b.bodyMedium.serif(FontWeight.Normal, 1f),
        bodySmall = b.bodySmall.serif(FontWeight.Normal),
        labelLarge = b.labelLarge.serif(FontWeight.SemiBold),
        labelMedium = b.labelMedium.serif(FontWeight.SemiBold),
        labelSmall = b.labelSmall.serif(FontWeight.Normal),
    )
}

/** True while the person has picked the letter font. Set by [BetweenlyTheme], read by [LdType]. */
internal object LdFont {
    var letter by mutableStateOf(false)
}

/**
 * Display, Title, Body, and Caption stay on the compact scale used by sheets.
 * [Hero], [Lead], and [PageTitle] are the editorial sizes for story screens.
 */
object LdType {
    private val HeroModern = TextStyle(
        fontSize = 56.sp,
        lineHeight = 60.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1.8).sp,
    )
    private val HeroLetter = HeroModern.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    val Hero: TextStyle get() = if (LdFont.letter) HeroLetter else HeroModern

    private val LeadModern = TextStyle(
        fontSize = 40.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1.2).sp,
    )
    private val LeadLetter = LeadModern.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    val Lead: TextStyle get() = if (LdFont.letter) LeadLetter else LeadModern

    private val PageTitleModern = TextStyle(
        fontSize = 30.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.6).sp,
    )
    private val PageTitleLetter = PageTitleModern.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    val PageTitle: TextStyle get() = if (LdFont.letter) PageTitleLetter else PageTitleModern

    val Display: TextStyle
        @Composable get() = MaterialTheme.typography.headlineLarge

    val Title: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium

    val Body: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge

    val Caption: TextStyle
        @Composable get() = MaterialTheme.typography.bodySmall
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(LdRadius.card),
    extraLarge = RoundedCornerShape(32.dp),
)

private val LightColors = lightColorScheme(
    primary = LdColors.primary,
    onPrimary = LdColors.white,
    primaryContainer = LdColors.tint,
    onPrimaryContainer = LdColors.navy,
    secondary = LdColors.deep,
    onSecondary = LdColors.white,
    secondaryContainer = LdColors.tint,
    onSecondaryContainer = LdColors.navy,
    background = LdColors.clear,
    onBackground = LdColors.navy,
    surface = LdColors.light.dialog,
    onSurface = LdColors.navy,
    surfaceVariant = LdColors.light.glass,
    onSurfaceVariant = LdColors.light.inkMuted,
    outline = Color(0xFF8A656C),
    error = Color(0xFFB42318),
    onError = LdColors.white,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceTint = LdColors.clear,
    surfaceContainerLowest = LdColors.light.menu,
    surfaceContainerLow = LdColors.light.menu,
    surfaceContainer = LdColors.light.menu,
    surfaceContainerHigh = LdColors.light.menu,
    surfaceContainerHighest = LdColors.light.menu,
    inverseSurface = LdColors.navy,
    inverseOnSurface = LdColors.white,
    scrim = Color(0x99000000),
)

private val DarkColors = darkColorScheme(
    primary = LdColors.glow,
    onPrimary = LdColors.navy,
    primaryContainer = LdColors.deep,
    onPrimaryContainer = LdColors.tint,
    secondary = Color(0xFFFFD6DE),
    onSecondary = LdColors.navy,
    secondaryContainer = LdColors.deep,
    onSecondaryContainer = LdColors.tint,
    background = LdColors.clear,
    onBackground = Color(0xFFFFF7F9),
    surface = LdColors.dark.dialog,
    onSurface = Color(0xFFFFF7F9),
    surfaceVariant = LdColors.dark.glass,
    onSurfaceVariant = LdColors.dark.inkMuted,
    outline = Color(0xFFC9A3AC),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceTint = LdColors.clear,
    surfaceContainerLowest = LdColors.dark.menu,
    surfaceContainerLow = LdColors.dark.menu,
    surfaceContainer = LdColors.dark.menu,
    surfaceContainerHigh = LdColors.dark.menu,
    surfaceContainerHighest = LdColors.dark.menu,
    inverseSurface = Color(0xFFFFF7F9),
    inverseOnSurface = LdColors.navy,
    scrim = Color(0xCC000000),
)

@Composable
fun BetweenlyTheme(content: @Composable () -> Unit) {
    LdColors.glassLight = !isSystemInDarkTheme()
    val context = LocalContext.current
    val chosen = Store.surfaceStyleFlow(context).collectAsState().value
    val saver = Store.glassSaverFlow(context).collectAsState().value != false
    val pm = remember { context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager }
    var saving by remember { androidx.compose.runtime.mutableStateOf(pm.isPowerSaveMode) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val rx = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { saving = pm.isPowerSaveMode }
        }
        context.registerReceiver(rx, android.content.IntentFilter(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        saving = pm.isPowerSaveMode
        onDispose { try { context.unregisterReceiver(rx) } catch (_: Exception) {} }
    }
    LdColors.surfaceChosen = chosen
    LdColors.cardColor = Store.cardColorFlow(context).collectAsState().value
    LdColors.appBgColor = Store.bgColorFlow(context).collectAsState().value
    LdColors.surfaceStyle = if (saver && saving) "off" else chosen
    val animationsOn = Store.animationsFlow(context).collectAsState().value
    Motion.bind(animationsOn)
    val letterFont = Store.appFontFlow(context).collectAsState().value == "letter"
    LdFont.letter = letterFont
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = if (letterFont) LetterType else AppType,
        shapes = AppShapes,
    ) {
        Box(Modifier.fillMaxSize()) {
            AppBackground()
            content()
        }
    }
}

/**
 * The page behind everything. By default a soft mesh of rose, peach and lilac light (deep plum and
 * wine with glowing rose and violet in dark mode) with a very fine grain. The person can put a photo
 * there instead, with blur and dim ([AppBackgroundPicker]).
 *
 * It is made once into a small bitmap by [AppBgEngine], off the main thread, and drawn as one
 * stretched rectangle. The same bitmap, blurred further, is what [darkGlass] shows through cards.
 */
@Composable
fun AppBackground(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = LdColors.colors
    val dark = isSystemInDarkTheme()
    val cfg by Store.appBgFlow(context).collectAsState()
    val win = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val wantGlass = LdColors.surfaceStyle != "off"
    var look by remember { mutableStateOf<AppBgLook?>(null) }
    val plainColor = LdColors.appBgColor.let { if (it != 0) it or 0xFF000000.toInt() else LdColors.defaultPage.toArgb() }
    LaunchedEffect(dark, win, cfg.rev, cfg.blur, cfg.dim, plainColor) {
        if (win.width < 8 || win.height < 8) return@LaunchedEffect
        // A slider drag restarts this block; only the last position is rendered.
        if (look != null) kotlinx.coroutines.delay(90)
        look = AppBgEngine.look(context, dark, win.width, win.height, cfg, plainColor)
    }
    val glassImage = remember(look) { look?.glass?.asImageBitmap() }
    val visibleImage = remember(look) { look?.visible?.asImageBitmap() }
    androidx.compose.runtime.LaunchedEffect(glassImage, wantGlass, win) {
        Backdrop.size = win
        Backdrop.image = if (wantGlass) glassImage else null
    }
    androidx.compose.runtime.SideEffect {
        AppBgEngine.shown = visibleImage
        AppBgEngine.shownScrim = look?.scrim ?: 0f
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { Backdrop.image = null }
    }
    val grain = remember(dark) { AppBgEngine.grainTile(dark) }
    val grainBrush = remember(grain) {
        androidx.compose.ui.graphics.ShaderBrush(
            androidx.compose.ui.graphics.ImageShader(
                grain,
                androidx.compose.ui.graphics.TileMode.Repeated,
                androidx.compose.ui.graphics.TileMode.Repeated,
            ),
        )
    }
    Canvas(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { Backdrop.origin = it.positionOnScreen() },
    ) {
        val img = visibleImage
        if (img == null) {
            drawRect(Color(plainColor))
        } else {
            drawImage(
                img,
                dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
                filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
            )
            val scrim = look?.scrim ?: 0f
            if (scrim > 0f) drawRect(Color.Black.copy(alpha = scrim))
            if (cfg.rev > 0) drawRect(grainBrush, alpha = if (dark) 0.05f else 0.04f)
        }
    }
}

@Composable
fun Modifier.ldGlass(
    shape: Shape = RoundedCornerShape(LdRadius.card),
    strong: Boolean = false,
    solid: Boolean = false,
): Modifier {
    // strong and solid used to pick a lighter plate. Every glass surface is dark glass.
    if (strong || solid) Unit
    return this.darkGlass(shape)
}

/**
 * For dialogs that paint their own (translucent) container: puts the blurred page and a light rim
 * under it, so the dialog reads as glass instead of a flat sheet. Use with `containerColor = LdColors.glassFill`.
 */
@Composable
fun Modifier.ldPopupFrame(shape: Shape = MaterialTheme.shapes.extraLarge): Modifier =
    this.glassSurface(shape, LdColors.glassFill, frame = true, popupHint = true)

/** Accent tap pill. Same control as [LdButton] primary. */
@Composable
fun PrimaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LdButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
}

/** Glass pill with accent text. Same control as [LdButton] secondary. */
@Composable
fun SecondaryPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LdButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        style = LdButtonStyle.Secondary,
        enabled = enabled,
    )
}

@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .size(48.dp)
            .ldGlass(CircleShape, strong = !solid, solid = solid)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(icon, contentDescription = description, tint = LdColors.onGlass)
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .ldGlass(RoundedCornerShape(LdRadius.tile))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = LdColors.onGlassMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            color = LdColors.onGlass,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun VerifiedDot() {
    Box(
        Modifier.size(18.dp).clip(CircleShape).background(LdColors.primary),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(Lu.Check, contentDescription = null, tint = LdColors.white, size = 12.dp)
    }
}

@Composable
fun GreetingHeader(
    name: String,
    revision: Int,
    loadAvatar: () -> ByteArray?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = LdColors.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RoundAvatar(revision, loadAvatar, name, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(greetingPhrase(), style = MaterialTheme.typography.labelLarge, color = c.inkMuted)
            Text(
                name,
                style = MaterialTheme.typography.headlineMedium,
                color = c.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions()
    }
}

@Composable
private fun greetingPhrase(): String {
    val now = rememberNow()
    val hour = remember(now) {
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
    }
    val id = when (hour) {
        in 5..11 -> R.string.greeting_morning
        in 12..16 -> R.string.greeting_afternoon
        in 17..21 -> R.string.greeting_evening
        else -> R.string.greeting_night
    }
    return stringResource(id)
}
