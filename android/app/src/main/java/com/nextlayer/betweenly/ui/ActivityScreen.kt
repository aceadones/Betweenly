@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nextlayer.betweenly.DrawStore
import com.nextlayer.betweenly.DuetBridge
import com.nextlayer.betweenly.DuetState
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.unit.Dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Which activities this phone pinned to the top rack. Stored on this phone only, so each person has their own. */
internal object ActivityPins {
    private const val FILE = "activity_pins"
    private const val KEY = "ids"
    private val flow = kotlinx.coroutines.flow.MutableStateFlow<List<String>?>(null)

    fun state(context: android.content.Context): kotlinx.coroutines.flow.StateFlow<List<String>> {
        val app = context.applicationContext
        if (flow.value == null) flow.value = read(app)
        @Suppress("UNCHECKED_CAST")
        return flow as kotlinx.coroutines.flow.StateFlow<List<String>>
    }

    fun toggle(context: android.content.Context, id: String) {
        val app = context.applicationContext
        val now = flow.value ?: read(app)
        val next = if (id in now) now - id else now + id
        flow.value = next
        try {
            app.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString(",")).apply()
        } catch (_: Exception) {
            // The rack still shows for this session.
        }
    }

    private fun read(app: android.content.Context): List<String> = try {
        app.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString(KEY, "")
            .orEmpty().split(',').filter { it.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

private class ActItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val onClick: () -> Unit,
    val media: @Composable () -> Unit,
)

/**
 * Activity is a hub: today's mood and the countdown on top, a rack of the activities this phone
 * pinned (hold any tile to pin it), then sections (Create together, Games, Plan). Moments lives in
 * the dock, and the pet opens from the pet itself.
 *
 * DATA-FLOW: none. Pins are kept in this phone's preferences.
 */
@Composable
fun ActivityScreen(onOpenDrawing: () -> Unit, onOpenPet: () -> Unit = {}, onOpenFrame: () -> Unit = {}, onOpenFeature: (String) -> Unit = {}) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val storeRev by Store.changes.collectAsState()
    val drawRev by DrawStore.changes.collectAsState()
    val partnerFile = remember(drawRev, storeRev) { DrawStore.latestFromPartner(context) }
    val showPreview = remember(drawRev, storeRev) { DrawStore.hasPreview(context) }
    val name = remember(storeRev) { Store.partnerName(context).trim() }
    val slot = remember { arrayOfNulls<Bitmap>(1) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(drawRev, storeRev) {
        val decoded = if (!showPreview) {
            null
        } else {
            withContext(Dispatchers.IO) {
                val bmp = try {
                    // Shared page (paper + both layers), or the older single-file fallback.
                    DrawStore.loadPreview(context, 720)
                } catch (_: Exception) {
                    null
                }
                if (!isActive && bmp != null) {
                    if (!bmp.isRecycled) bmp.recycle()
                    null
                } else {
                    bmp
                }
            }
        }
        val previous = slot[0]
        slot[0] = decoded
        thumb = decoded
        if (previous != null && previous !== decoded) recycleLater(view, previous)
    }
    DisposableEffect(Unit) {
        onDispose { slot[0]?.let { recycleLater(view, it) } }
    }
    val drawSubtitle = when {
        partnerFile != null && name.isNotEmpty() -> stringResource(R.string.draw_from, name)
        partnerFile != null -> stringResource(R.string.draw_partner)
        else -> stringResource(R.string.activity_draw_help)
    }
    val pins by remember { ActivityPins.state(context) }.collectAsState()

    val draw = ActItem("draw", stringResource(R.string.activity_draw), drawSubtitle, onOpenDrawing) {
        DrawMedia(thumb = thumb, waiting = showPreview && thumb == null)
    }
    val letters = ActItem("letters", stringResource(R.string.letters_title), stringResource(R.string.letters_card_sub), { onOpenFeature("Letters") }) {
        ArtMedia(R.drawable.act_letters, Color(0xFFFFE3E7), Color(0xFFFF9FB0), 6.dp)
    }
    val touch = ActItem("touch", stringResource(R.string.touch_title), stringResource(R.string.touch_card_sub), { onOpenFeature("Touch") }) { TouchMedia() }
    val xo = ActItem("xo", stringResource(R.string.xo_title), stringResource(R.string.xo_card_sub), { onOpenFeature("Game") }) {
        ArtMedia(R.drawable.act_xo, Color(0xFFFFE3E7), Color(0xFFFF9FB0))
    }
    val dab = ActItem("dab", stringResource(R.string.dab_title), stringResource(R.string.dab_card_sub), { onOpenFeature("DotsBoxes") }) { DotsMedia() }
    val c4 = ActItem("c4", stringResource(R.string.c4_title), stringResource(R.string.c4_card_sub), { onOpenFeature("ConnectFour") }) {
        EmojiMedia("\uD83D\uDD34\uD83D\uDFE1")
    }
    val hang = ActItem("hang", stringResource(R.string.hang_title), stringResource(R.string.hang_card_sub), { onOpenFeature("Hangman") }) {
        EmojiMedia("\uD83D\uDD24")
    }
    val duel = ActItem("duel", stringResource(R.string.duel_title), stringResource(R.string.duel_card_sub), { onOpenFeature("WordDuel") }) {
        EmojiMedia("\uD83D\uDFE9\uD83D\uDFE8")
    }
    val daily = ActItem("wd", stringResource(R.string.daily_title), stringResource(R.string.daily_card_sub), { onOpenFeature("DailyWord") }) {
        EmojiMedia("\uD83D\uDCC5")
    }
    val lists = ActItem("todo", stringResource(R.string.todo_title), stringResource(R.string.todo_card_sub), { onOpenFeature("Todo") }) { ListsMedia() }
    val all = listOf(draw, letters, touch, xo, dab, c4, hang, duel, daily, lists)
    val pinned = pins.mapNotNull { id -> all.firstOrNull { it.id == id } }
    val pinOf: (ActItem) -> () -> Unit = { item ->
        {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ActivityPins.toggle(context, item.id)
        }
    }
    val bigH = 244.dp
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") {
                Text(
                    stringResource(R.string.tab_activity),
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 4.dp),
                    style = LdType.Display,
                    color = LdColors.colors.ink,
                )
            }
            item(key = "hero") {
                Row(Modifier.fillMaxWidth().height(124.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MoodGlance(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        onClick = { onOpenFeature("Mood") },
                    )
                    CountdownGlance(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        refresh = resumeTick,
                        onClick = { onOpenFeature("Countdown") },
                    )
                }
            }
            item(key = "h_pinned") { SectionHeader(stringResource(R.string.act_sec_pinned)) }
            item(key = "pinned") {
                if (pinned.isEmpty()) {
                    Text(
                        stringResource(R.string.act_pin_hint),
                        modifier = Modifier.padding(horizontal = 6.dp),
                        style = LdType.Caption,
                        color = LdColors.colors.inkMuted,
                    )
                } else {
                    androidx.compose.foundation.lazy.LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) {
                        items(pinned.size, key = { pinned[it].id }) { i ->
                            val item = pinned[i]
                            PinTile(item, onClick = item.onClick, onLong = pinOf(item))
                        }
                    }
                }
            }
            item(key = "h_create") { SectionHeader(stringResource(R.string.act_sec_create)) }
            item(key = "create") {
                Row(Modifier.fillMaxWidth().height(bigH), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BentoTile(
                        title = draw.title,
                        subtitle = draw.subtitle,
                        large = true,
                        index = 2,
                        onClick = draw.onClick,
                        onLong = pinOf(draw),
                        pinned = "draw" in pins,
                        modifier = Modifier.weight(1.15f).fillMaxHeight(),
                    ) { draw.media() }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BentoTile(
                            title = letters.title,
                            subtitle = letters.subtitle,
                            large = false,
                            index = 3,
                            onClick = letters.onClick,
                            onLong = pinOf(letters),
                            pinned = "letters" in pins,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) { letters.media() }
                        BentoTile(
                            title = touch.title,
                            subtitle = touch.subtitle,
                            large = false,
                            index = 4,
                            onClick = touch.onClick,
                            onLong = pinOf(touch),
                            pinned = "touch" in pins,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) { touch.media() }
                    }
                }
            }
            item(key = "h_games") { SectionHeader(stringResource(R.string.act_sec_games)) }
            item(key = "games") {
                Row(Modifier.fillMaxWidth().height(196.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BentoTile(
                        title = xo.title,
                        subtitle = xo.subtitle,
                        large = true,
                        index = 5,
                        onClick = xo.onClick,
                        onLong = pinOf(xo),
                        pinned = "xo" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { xo.media() }
                    BentoTile(
                        title = dab.title,
                        subtitle = dab.subtitle,
                        large = true,
                        index = 6,
                        onClick = dab.onClick,
                        onLong = pinOf(dab),
                        pinned = "dab" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { dab.media() }
                }
            }
            item(key = "games2") {
                Row(Modifier.fillMaxWidth().height(196.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BentoTile(
                        title = c4.title,
                        subtitle = c4.subtitle,
                        large = true,
                        index = 7,
                        onClick = c4.onClick,
                        onLong = pinOf(c4),
                        pinned = "c4" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { c4.media() }
                    BentoTile(
                        title = hang.title,
                        subtitle = hang.subtitle,
                        large = true,
                        index = 8,
                        onClick = hang.onClick,
                        onLong = pinOf(hang),
                        pinned = "hang" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { hang.media() }
                }
            }
            item(key = "games3") {
                Row(Modifier.fillMaxWidth().height(196.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BentoTile(
                        title = duel.title,
                        subtitle = duel.subtitle,
                        large = true,
                        index = 9,
                        onClick = duel.onClick,
                        onLong = pinOf(duel),
                        pinned = "duel" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { duel.media() }
                    BentoTile(
                        title = daily.title,
                        subtitle = daily.subtitle,
                        large = true,
                        index = 10,
                        onClick = daily.onClick,
                        onLong = pinOf(daily),
                        pinned = "wd" in pins,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { daily.media() }
                }
            }
            item(key = "h_plan") { SectionHeader(stringResource(R.string.act_sec_plan)) }
            item(key = "plan") {
                WideTile(
                    title = lists.title,
                    subtitle = lists.subtitle,
                    onClick = lists.onClick,
                    onLong = pinOf(lists),
                    pinned = "todo" in pins,
                    modifier = Modifier.fillMaxWidth().height(112.dp),
                ) { lists.media() }
            }
        }
    }
}

/** A 1 by 1 tile for the pinned rack. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PinTile(item: ActItem, onClick: () -> Unit, onLong: () -> Unit) {
    val interaction = remember(item.id) { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.card)
    val mediaShape = RoundedCornerShape(LdRadius.inner(LdRadius.card, 6.dp))
    Column(
        modifier = Modifier
            .width(116.dp)
            .pressScale(interaction)
            .ldGlass(shape, strong = true)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLong,
            )
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(104.dp).clip(mediaShape)) { item.media() }
        Text(
            item.title,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            style = MaterialTheme.typography.titleSmall,
            color = LdColors.onGlass,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A tiny grid of dots with a few lines and a closed box. */
@Composable
private fun EmojiMedia(text: String) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0)))),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 44.sp)
    }
}

@Composable
private fun DotsMedia() {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0)))),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize().padding(18.dp)) {
            val n = 3
            val step = minOf(size.width, size.height) / n
            val ox = (size.width - step * n) / 2f
            val oy = (size.height - step * n) / 2f
            fun p(r: Int, c: Int) = Offset(ox + c * step, oy + r * step)
            drawRect(Color(0x55D62448), p(0, 0), Size(step, step))
            val red = Color(0xFFD62448)
            val blue = Color(0xFF3A7BD5)
            val w = step * 0.09f
            drawLine(red, p(0, 0), p(0, 1), w, StrokeCap.Round)
            drawLine(red, p(1, 0), p(1, 1), w, StrokeCap.Round)
            drawLine(red, p(0, 0), p(1, 0), w, StrokeCap.Round)
            drawLine(red, p(0, 1), p(1, 1), w, StrokeCap.Round)
            drawLine(blue, p(1, 1), p(1, 2), w, StrokeCap.Round)
            drawLine(blue, p(1, 2), p(2, 2), w, StrokeCap.Round)
            drawLine(blue, p(2, 0), p(2, 1), w, StrokeCap.Round)
            for (r in 0..n) for (c in 0..n) drawCircle(Color.White, step * 0.075f, p(r, c))
        }
    }
}

@Composable
private fun PinBadge(modifier: Modifier) {
    Box(
        modifier.size(22.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(Lu.Pin, contentDescription = null, tint = Color.White, size = 13.dp)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text.uppercase(),
        modifier = Modifier.padding(start = 6.dp, top = 22.dp, bottom = 0.dp),
        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.4.sp),
        color = LdColors.colors.inkMuted,
        maxLines = 1,
    )
}

/** Today's two moods at a glance. */
@Composable
private fun MoodGlance(modifier: Modifier, onClick: () -> Unit) {
    val items by rememberShared("mood")
    val mineItem = moodNowItem(items, true)
    val hersItem = moodNowItem(items, false)
    val mine = moodEmoji(mineItem?.d?.optString("m"))
    val hers = moodEmoji(hersItem?.d?.optString("m"))
    GlanceTile(modifier, onClick) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.act_mood_today),
                style = LdType.Caption,
                color = LdColors.onGlassMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (mine == null && hers == null) {
                // Nothing yet today: an inviting line instead of two empty dots.
                Text(
                    stringResource(R.string.act_mood_empty),
                    style = MaterialTheme.typography.titleMedium,
                    color = LdColors.onGlass,
                    maxLines = 2,
                )
            } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                for ((emoji, item) in listOf(mine to mineItem, hers to hersItem)) {
                    val key = item?.d?.optString("m")
                    if (item != null && MoodStickers.isSticker(key)) {
                        MoodPic(item.id, key!!, item.d.optString("img"), Modifier.size(44.dp))
                    } else {
                        Text(emoji ?: "\u2014", style = MaterialTheme.typography.headlineMedium, color = LdColors.onGlassMuted)
                    }
                }
            }
        }
    }
}

/** Days until you meet, or days together. */
@Composable
private fun CountdownGlance(modifier: Modifier, refresh: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("cd")
    val glance = remember(items, refresh) {
        val today = LocalDate.now()
        val all = Countdowns.entries(context, items)
        val irl = all.firstOrNull { it.key == Countdowns.IRL }?.date
        val met = all.firstOrNull { it.key == Countdowns.MET }?.date
        when {
            irl != null && irl.isAfter(today) -> Triple(ChronoUnit.DAYS.between(today, irl), 0, true)
            met != null && !met.isAfter(today) -> Triple(ChronoUnit.DAYS.between(met, today), 1, true)
            else -> Triple(0L, 2, false)
        }
    }
    GlanceTile(modifier, onClick) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                stringResource(R.string.cd_title),
                style = LdType.Caption,
                color = LdColors.onGlassMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (glance.third) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        glance.first.toString(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = LdColors.onGlass,
                        maxLines = 1,
                    )
                    Text(
                        stringResource(if (glance.second == 0) R.string.act_cd_to_go else R.string.act_cd_since_met),
                        modifier = Modifier.padding(bottom = 4.dp),
                        style = LdType.Caption,
                        color = LdColors.onGlassMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    stringResource(R.string.act_cd_none),
                    style = MaterialTheme.typography.titleMedium,
                    color = LdColors.onGlass,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun GlanceTile(modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.card)
    Box(
        modifier
            .pressScale(interaction)
            .ldGlass(shape, strong = true)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(14.dp),
    ) { content() }
}

/** The first list and its first few entries. */
@Composable
private fun ListsMedia() {
    val cats by rememberShared("todo_cat")
    val entries by rememberShared("todo")
    val first = cats.minByOrNull { it.ts }
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE9C7), Color(0xFFFFB86B)))).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (first == null) {
            Text("\uD83D\uDCDD", style = androidx.compose.material3.MaterialTheme.typography.displaySmall)
        } else {
            Text(first.d.optString("name"), style = androidx.compose.material3.MaterialTheme.typography.titleSmall, color = Color(0xFF2A0F18), maxLines = 1)
            entries.filter { it.d.optString("cat") == first.id }.sortedBy { it.ts }.take(3).forEach {
                val done = it.d.optInt("done") == 1
                Text(
                    (if (done) "\u2713 " else "\u25CB ") + it.d.optString("text"),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = Color(0xFF2A0F18),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Generated 3D icon on a soft gradient. */
@Composable
private fun ArtMedia(res: Int, top: Color, bottom: Color, pad: Dp = 14.dp) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = androidx.compose.ui.res.painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(pad),
        )
    }
}

@Composable
private fun PetMedia(streak: Int, skinRev: Int = 0) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFFB7C2)))),
    ) {
        val petCtx = androidx.compose.ui.platform.LocalContext.current
        val skin = com.nextlayer.betweenly.PetStore.skin(petCtx)
        val partnerSkin = com.nextlayer.betweenly.PetStore.partnerLook(petCtx).skin
        val sadNow = petIsSad(com.nextlayer.betweenly.PetStore.state(petCtx))
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.8f),
            horizontalArrangement = Arrangement.spacedBy((-6).dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(petRes(skin, sadNow)),
                contentDescription = null,
                modifier = Modifier.fillMaxHeight(),
            )
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(petRes(partnerSkin, sadNow)),
                contentDescription = null,
                modifier = Modifier.fillMaxHeight(),
            )
        }
        Row(
            Modifier.align(Alignment.TopEnd).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Flame(lit = streak > 0, modifier = Modifier.size(24.dp), streak = streak)
            if (streak > 0) {
                Text(
                    "$streak",
                    color = Color(0xFF2A0F18),
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                )
            }
        }
    }
}

@Composable
private fun TouchMedia() {
    val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "beat")
    val k by pulse.animateFloat(
        1f, 1.18f,
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.keyframes {
                durationMillis = 1100
                1f at 0
                1.18f at 120
                1.02f at 260
                1.12f at 380
                1f at 560
            },
        ),
        label = "k",
    )
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0)))),
        contentAlignment = Alignment.Center,
    ) {
        com.nextlayer.betweenly.ui.icons.LuIcon(
            com.nextlayer.betweenly.ui.icons.Lu.Heart,
            contentDescription = null,
            tint = Color(0xFFD62448),
            size = 88.dp,
            modifier = Modifier.graphicsLayer { scaleX = k; scaleY = k },
        )
    }
}


@Composable
private fun duetChip(installed: Boolean, now: DuetState.Now?): String {
    if (!installed) return stringResource(R.string.duet_install)
    if (now == null || (now.title.isBlank() && !now.playing)) {
        return stringResource(R.string.activity_open)
    }
    return if (now.playing) {
        stringResource(R.string.duet_chip_playing)
    } else {
        stringResource(R.string.duet_chip_paused)
    }
}

/**
 * A bento tile: art on top, then the title. [large] tiles also show a subtitle and a chevron;
 * small tiles keep to the title so two of them fit beside one large tile.
 */
@Composable
private fun BentoTile(
    title: String,
    subtitle: String,
    large: Boolean,
    index: Int,
    onClick: () -> Unit,
    onLong: (() -> Unit)? = null,
    pinned: Boolean = false,
    modifier: Modifier = Modifier,
    media: @Composable () -> Unit,
) {
    val interaction = remember(title) { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.card)
    val mediaShape = RoundedCornerShape(LdRadius.inner(LdRadius.card, 8.dp))
    Column(
        modifier = modifier
            .appear(index)
            .pressScale(interaction)
            .ldGlass(shape, strong = true)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLong,
            )
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(if (large) 8.dp else 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(mediaShape),
        ) {
            media()
            if (pinned) PinBadge(Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = if (large) LdType.Title else MaterialTheme.typography.titleSmall,
                    color = LdColors.onGlass,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (large) LuIcon(Lu.ChevronRight, contentDescription = null, tint = LdColors.onGlass, size = 18.dp)
            }
            if (large) {
                Text(
                    subtitle,
                    style = LdType.Caption,
                    color = LdColors.onGlassMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A full-width tile: art on the left, text on the right. */
@Composable
private fun WideTile(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onLong: (() -> Unit)? = null,
    pinned: Boolean = false,
    modifier: Modifier = Modifier,
    media: @Composable () -> Unit,
) {
    val interaction = remember(title) { MutableInteractionSource() }
    val shape = RoundedCornerShape(LdRadius.card)
    val mediaShape = RoundedCornerShape(LdRadius.inner(LdRadius.card, 8.dp))
    Row(
        modifier = modifier
            .pressScale(interaction)
            .ldGlass(shape, strong = true)
            .combinedClickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLong,
            )
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.fillMaxHeight().aspectRatio(1.25f).clip(mediaShape)) { media() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = LdType.Title, color = LdColors.onGlass, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = LdType.Caption, color = LdColors.onGlassMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (pinned) PinBadge(Modifier)
        LuIcon(Lu.ChevronRight, contentDescription = null, tint = LdColors.onGlass, size = 18.dp)
        Spacer(Modifier.width(6.dp))
    }
}


@Composable
private fun DrawMedia(thumb: Bitmap?, waiting: Boolean) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(listOf(Color(0xFFFFE4EA), Color(0xFFFFB7C5), Color(0xFFFF8AA0))),
            ),
    ) {
        when {
            thumb != null && !thumb.isRecycled -> Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = stringResource(R.string.draw_partner),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            waiting -> Unit
            else -> EmptyDrawing()
        }
    }
}

@Composable
private fun EmptyDrawing() {
    Box(Modifier.fillMaxSize()) {
        EmptyDrawingArt()
        LuIcon(
            Lu.Pencil,
            contentDescription = null,
            modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            tint = LdColors.navy,
            size = 22.dp,
        )
    }
}

@Composable
private fun EmptyDrawingArt() {
    Canvas(Modifier.fillMaxSize()) {
        val left = 18.dp.toPx()
        val right = size.width - 22.dp.toPx()
        val mid = size.height * 0.46f
        val path = Path().apply {
            moveTo(left, mid + 18.dp.toPx())
            quadraticBezierTo(left + (right - left) * 0.32f, mid - 42.dp.toPx(), (left + right) / 2f, mid - 4.dp.toPx())
            quadraticBezierTo(left + (right - left) * 0.72f, mid + 34.dp.toPx(), right, mid - 16.dp.toPx())
        }
        drawPath(
            path,
            brush = Brush.linearGradient(
                listOf(LdColors.inkBlue, LdColors.inkRed),
                start = Offset(left, mid),
                end = Offset(right, mid),
            ),
            style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
