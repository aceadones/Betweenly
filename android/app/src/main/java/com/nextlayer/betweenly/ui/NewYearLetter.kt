package com.nextlayer.betweenly.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.launch
import org.json.JSONObject

private val Night = Color(0xFF14070D)
private val PaperTop = Color(0xFF35141F)
private val PaperEnd = Color(0xFF210C15)
private val Gold = Color(0xFFE9B872)
private val Cream = Color(0xFFF8E9DC)
private val CreamSoft = Color(0xFFCBB0A8)
private val PaperBrush = Brush.verticalGradient(listOf(PaperTop, PaperEnd))

/** True for the New Year letter: an ordinary letter record with `"sp":1`. */
fun SharedItem.isSpecialLetter(): Boolean = d.optInt("sp") == 1

private const val PREFS = "letters_ui"
private fun seen(context: Context, id: String) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("seen_$id", false)

private fun markSeen(context: Context, id: String) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("seen_$id", true).apply()

/**
 * Shows a special letter from the partner as a light box, once. It counts as shown when the seal is
 * broken; "Later" only hides it until the next start. Afterwards it lives in Letters.
 * Drawn inside the window (not a Dialog), so the app lock still covers it.
 */
@Composable
fun NewYearLetterGate() {
    val context = LocalContext.current
    val letters by rememberShared("letter")
    var laterId by remember { mutableStateOf<String?>(null) }
    var showing by remember { mutableStateOf<SharedItem?>(null) }
    LaunchedEffect(letters) {
        if (showing == null) {
            showing = letters.firstOrNull { it.isSpecialLetter() && !it.mine && it.id != laterId && !seen(context, it.id) }
        }
    }
    showing?.let { letter ->
        SpecialLetterView(letter) {
            laterId = letter.id
            showing = null
        }
    }
}

/** The envelope, its opening, and then the letter with comments under it. */
@Composable
fun SpecialLetterView(letter: SharedItem, onClose: () -> Unit) {
    val special = letter.isSpecialLetter()
    val context = LocalContext.current
    val partner = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val from = if (letter.mine) me else partner
    var opening by rememberSaveable(letter.id) { mutableStateOf(false) }
    var reading by rememberSaveable(letter.id) { mutableStateOf(false) }
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF4A1426), Night), radius = 1500f))
            // Swallows taps so nothing behind the light box is pressed.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
    ) {
        if (reading) {
            LetterPage(letter, from, me, partner, onClose)
            if (special) SoftConfetti(Modifier.fillMaxSize(), seed = 27)
        } else {
            Envelope(
                from = from,
                special = special,
                opening = opening,
                onOpen = {
                    opening = true
                    if (!letter.mine) markSeen(context, letter.id)
                },
                onOpened = { reading = true },
                onLater = onClose,
            )
        }
    }
}

@Composable
private fun Envelope(from: String, special: Boolean, opening: Boolean, onOpen: () -> Unit, onOpened: () -> Unit, onLater: () -> Unit) {
    val enter = remember { Animatable(0f) }
    val seal = remember { Animatable(0f) }
    val flap = remember { Animatable(0f) }
    val paper = remember { Animatable(0f) }
    val leave = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, Motion.tween(700)) }
    LaunchedEffect(opening) {
        if (!opening) return@LaunchedEffect
        seal.animateTo(1f, Motion.tween(420))
        flap.animateTo(1f, Motion.tween(850, Motion.easeInOut))
        paper.animateTo(1f, Motion.tween(850))
        leave.animateTo(1f, Motion.tween(420, Motion.easeInOut))
        onOpened()
    }
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (special) Image(
            painterResource(R.drawable.ny_2027),
            contentDescription = null,
            modifier = Modifier.widthIn(max = 230.dp).fillMaxWidth(0.62f).graphicsLayer {
                alpha = enter.value * (1f - paper.value)
                translationY = (1f - enter.value) * -40.dp.toPx()
            },
        )
        BoxWithConstraints(
            Modifier.padding(top = 36.dp, bottom = 28.dp).widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1080f / 794f)
                .graphicsLayer {
                    val s = 0.86f + 0.14f * enter.value
                    scaleX = s; scaleY = s
                    alpha = enter.value
                },
        ) {
            val w = maxWidth
            val h = maxHeight
            // The envelope drops away at the end while the paper comes forward.
            val body = Modifier.fillMaxSize().graphicsLayer {
                translationY = leave.value * 260.dp.toPx()
                alpha = 1f - leave.value
            }
            // Pivot: the fold, 8% down the picture.
            val fold = Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0.08f)
                cameraDistance = 14f * density
                rotationX = flap.value * 180f
                translationY = leave.value * 260.dp.toPx()
                alpha = 1f - leave.value
            }
            val folded = flap.value < 0.5f
            Image(painterResource(R.drawable.ny_back), null, body)
            if (!folded) Image(painterResource(R.drawable.ny_flap_in), null, fold)
            if (opening) {
                Box(
                    Modifier
                        .offset(x = w * 0.11f, y = h * 0.14f)
                        .size(w * 0.78f, h * 0.74f)
                        .graphicsLayer {
                            translationY = -paper.value * size.height * 0.92f + leave.value * size.height * 0.5f
                            val s = 1f + leave.value * 0.28f
                            scaleX = s; scaleY = s
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .background(PaperBrush)
                        .border(1.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Image(painterResource(if (special) R.drawable.ny_2027 else R.drawable.ny_seal), null, Modifier.padding(top = 18.dp).fillMaxWidth(if (special) 0.5f else 0.2f))
                }
            }
            Image(painterResource(R.drawable.ny_front), null, body)
            if (folded) Image(painterResource(R.drawable.ny_flap), null, fold)
            if (seal.value < 1f) SealButton(Modifier.align(Alignment.Center), w * 0.26f, seal.value, !opening, onOpen)
        }
        Column(
            Modifier.graphicsLayer { alpha = enter.value * (1f - seal.value) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(if (special) R.string.ny_from else R.string.letters_from, from),
                style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 23.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium),
                color = Cream,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.ny_tap),
                Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = CreamSoft,
                textAlign = TextAlign.Center,
            )
            Box(
                Modifier.padding(top = 18.dp).heightIn(min = 48.dp).clip(CircleShape)
                    .clickable(enabled = !opening, role = Role.Button, onClick = onLater).padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.ny_later), style = MaterialTheme.typography.labelLarge, color = CreamSoft) }
        }
    }
}

/** The gold seal. It breathes slowly until it is pressed, then lifts off. */
@Composable
private fun SealButton(modifier: Modifier, size: androidx.compose.ui.unit.Dp, gone: Float, enabled: Boolean, onOpen: () -> Unit) {
    val beat = if (Motion.enabled && enabled) {
        rememberInfiniteTransition(label = "seal").animateFloat(
            0f, 1f, infiniteRepeatable(androidx.compose.animation.core.tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "beat",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    Image(
        painterResource(R.drawable.ny_seal),
        contentDescription = stringResource(R.string.ny_tap),
        modifier = modifier.size(size)
            .graphicsLayer {
                val s = 1f + beat.value * 0.05f + gone * 0.7f
                scaleX = s; scaleY = s
                rotationZ = gone * 24f
                alpha = 1f - gone
            }
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Button, onClick = onOpen),
    )
}

@Composable
private fun LetterPage(letter: SharedItem, from: String, me: String, partner: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val all by rememberShared("lcom")
    val comments = all.filter { it.d.optString("l") == letter.id }.sortedBy { it.ts }
    val scroll = rememberScrollState()
    var draft by rememberSaveable { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var stickers by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val hand = TextStyle(fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 25.sp)
    fun post(text: String, img: String?) {
        val d = JSONObject().put("l", letter.id).put("b", text)
        if (img != null) d.put("img", img)
        sent = true
        // DATA-FLOW: the letter's id and the comment or small sticker picture, encrypted, to the partner via the relay.
        AppScope.scope.launch { Shared.put(context, "lcom", null, d, wake = true) }
    }
    // When the keyboard opens, the comments stay in view just above it.
    val keyboardUp = rememberKeyboardUp()
    LaunchedEffect(keyboardUp) {
        if (keyboardUp) {
            kotlinx.coroutines.delay(260)
            scroll.animateScrollTo(scroll.maxValue)
        }
    }
    LaunchedEffect(comments.size) {
        if (sent) {
            scroll.animateScrollTo(scroll.maxValue)
            sent = false
        }
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)).clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.X, contentDescription = stringResource(R.string.ny_close), tint = Cream, size = 22.dp) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 560.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp)).background(PaperBrush)
                    .border(1.dp, Brush.verticalGradient(listOf(Gold.copy(alpha = 0.75f), Gold.copy(alpha = 0.2f))), RoundedCornerShape(22.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                Image(painterResource(if (letter.isSpecialLetter()) R.drawable.ny_2027 else R.drawable.ny_seal), null, Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(if (letter.isSpecialLetter()) 0.62f else 0.2f))
                Text(
                    letter.d.optString("title").ifBlank { stringResource(if (letter.isSpecialLetter()) R.string.ny_default_title else R.string.letters_untitled) },
                    Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 20.dp).appear(1),
                    style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 28.sp, lineHeight = 35.sp, fontWeight = FontWeight.SemiBold),
                    color = Gold,
                    textAlign = TextAlign.Center,
                )
                SelectionContainer {
                    Text(
                        letter.d.optString("body"),
                        Modifier.fillMaxWidth().appear(2),
                        style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 30.sp),
                        color = Cream,
                    )
                }
                Text(
                    stringResource(R.string.ny_sign, from),
                    Modifier.fillMaxWidth().padding(top = 26.dp).appear(3),
                    style = TextStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 20.sp),
                    color = Gold,
                    textAlign = TextAlign.End,
                )
            }
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 26.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.ny_comments), style = hand.copy(fontSize = 21.sp, fontWeight = FontWeight.SemiBold), color = Gold)
                if (comments.isEmpty()) {
                    Text(stringResource(R.string.ny_comments_empty), style = hand, color = CreamSoft)
                }
                comments.forEach { c ->
                    val img = c.d.optString("img")
                    if (img.isNotEmpty()) {
                        MoodPic(c.id, MoodStickers.IMG, img, Modifier.align(if (c.mine) Alignment.End else Alignment.Start).size(120.dp))
                        return@forEach
                    }
                    Column(
                        Modifier.align(if (c.mine) Alignment.End else Alignment.Start).widthIn(max = 300.dp)
                            .background(if (c.mine) LdColors.bubbleMine else Color.White.copy(alpha = 0.09f), RoundedCornerShape(18.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(if (c.mine) me else partner, style = hand.copy(fontSize = 13.sp, lineHeight = 18.sp, fontStyle = FontStyle.Italic), color = Cream.copy(alpha = 0.8f))
                        Text(c.d.optString("b"), style = hand, color = Color.White)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.09f))
                    .clickable(role = Role.Button) { keyboard?.hide(); stickers = !stickers },
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.SmilePlus, contentDescription = stringResource(R.string.ny_sticker), tint = if (stickers) Gold else Cream, size = 22.dp) }
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(1000) },
                maxLines = 4,
                textStyle = hand.copy(color = Cream),
                cursorBrush = SolidColor(Gold),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).background(Color.White.copy(alpha = 0.09f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) Text(stringResource(R.string.ny_comment_hint), style = hand, color = CreamSoft)
                        inner()
                    }
                },
            )
            val ready = draft.isNotBlank()
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (ready) LdColors.primary else Color.White.copy(alpha = 0.09f))
                    .clickable(enabled = ready, role = Role.Button) {
                        post(draft.trim(), null)
                        draft = ""
                    },
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.Send, contentDescription = stringResource(R.string.ny_comment_send), tint = if (ready) Color.White else CreamSoft, size = 20.dp) }
        }
        if (stickers) StickerSheet(onPick = { stickers = false; post("", it) }, onClose = { stickers = false })
    }
}

/** A small sealed or opened envelope for the list of letters: the same picture as the big one. */
@Composable
fun MiniEnvelope(sealed: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(1080f / 794f), contentAlignment = Alignment.Center) {
        val fill = Modifier.fillMaxSize()
        Image(painterResource(R.drawable.ny_back), null, fill)
        if (!sealed) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxSize(0.8f).graphicsLayer { translationY = -size.height * 0.12f }
                    .clip(RoundedCornerShape(5.dp)).background(Cream).border(1.dp, Gold, RoundedCornerShape(5.dp)),
            )
        }
        Image(painterResource(R.drawable.ny_front), null, fill)
        if (sealed) {
            Image(painterResource(R.drawable.ny_flap), null, fill)
            Image(painterResource(R.drawable.ny_seal), null, Modifier.fillMaxSize(0.36f))
        }
    }
}
