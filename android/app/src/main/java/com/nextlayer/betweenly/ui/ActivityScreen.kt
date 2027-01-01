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
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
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
    val name = remember(storeRev) { Store.partnerName(context).trim() }
    val paired = remember(storeRev) { Store.isPaired(context) }
    val slot = remember { arrayOfNulls<Bitmap>(1) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    var fromPartner by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    // Only when a drawing changed. The store holds its lock while it decodes, so it is never asked from the screen itself.
    LaunchedEffect(drawRev, paired) {
        val (partnerFile, preview) = withContext(Dispatchers.IO) { (DrawStore.latestFromPartner(context) != null) to DrawStore.hasPreview(context, DrawStore.pinned(context)) }
        fromPartner = partnerFile
        showPreview = preview
        val decoded = if (!preview) {
            null
        } else {
            withContext(Dispatchers.IO) {
                val bmp = try {
                    // Shared page (paper + both layers), or the older single-file fallback.
                    DrawStore.loadPreview(context, 900, DrawStore.pinned(context))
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
        fromPartner && name.isNotEmpty() -> stringResource(R.string.draw_from, name)
        fromPartner -> stringResource(R.string.draw_partner)
        else -> stringResource(R.string.activity_draw_help)
    }
    val pins by remember { ActivityPins.state(context) }.collectAsState()

    val draw = ActItem("draw", stringResource(R.string.activity_draw), drawSubtitle, {
        // The tile shows the pinned board, so that is the board it opens.
        if (thumb != null) DrawStore.requestBoard(DrawStore.pinned(context))
        onOpenDrawing()
    }) {
        DrawMedia(thumb = thumb, waiting = showPreview && thumb == null)
    }
    val letters = ActItem("letters", stringResource(R.string.letters_title), stringResource(R.string.letters_card_sub), { onOpenFeature("Letters") }) { VelvetArt(R.drawable.ny_letter, 12.dp) }
    val touch = ActItem("touch", stringResource(R.string.touch_title), stringResource(R.string.touch_card_sub), { onOpenFeature("Touch") }) { VelvetArt(R.drawable.act_touch, 8.dp) }
    val hangout = ActItem("hangout", stringResource(R.string.hangout_title), stringResource(R.string.hangout_card_sub), { onOpenFeature("Hangout") }) {
        Image(androidx.compose.ui.res.painterResource(R.drawable.act_hangout), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    val games = gameItems(onOpenFeature)
    val lists = ActItem("todo", stringResource(R.string.todo_title), stringResource(R.string.todo_card_sub), { onOpenFeature("Todo") }) { VelvetArt(R.drawable.act_lists, 6.dp) }
    val all = listOf(hangout, draw, letters, touch) + games + lists
    val pinned = pins.mapNotNull { id -> all.firstOrNull { it.id == id } }
    val pinOf: (ActItem) -> () -> Unit = { item ->
        {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            ActivityPins.toggle(context, item.id)
        }
    }
    LazyColumn(
        state = rememberMemoryListState("activity"),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "us") {
            UsCard(
                refresh = resumeTick,
                onMood = { onOpenFeature("Mood") },
                onDays = { onOpenFeature("Countdown") },
                modifier = Modifier.padding(horizontal = 16.dp).appear(0),
            )
        }
        if (pinned.isNotEmpty()) {
            item(key = "h_pinned") { SectionHeader(stringResource(R.string.act_sec_pinned)) }
            item(key = "pinned") {
                Shelf(pinned.size, { pinned[it].id }) { i ->
                    val item = pinned[i]
                    ArtTile(item.title, null, item.onClick, pinOf(item), false, Modifier.size(width = 124.dp, height = 140.dp).animateItem()) { item.media() }
                }
            }
        }
        item(key = "h_create") { SectionHeader(stringResource(R.string.act_sec_create)) }
        item(key = "create") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).appear(1), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ArtTile(hangout.title, hangout.subtitle, hangout.onClick, pinOf(hangout), "hangout" in pins, Modifier.fillMaxWidth().height(196.dp), full = true) { hangout.media() }
                ArtTile(draw.title, draw.subtitle, draw.onClick, pinOf(draw), "draw" in pins, Modifier.fillMaxWidth().height(224.dp), full = thumb != null) { draw.media() }
                Row(Modifier.fillMaxWidth().height(158.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ArtTile(letters.title, letters.subtitle, letters.onClick, pinOf(letters), "letters" in pins, Modifier.weight(1f).fillMaxHeight()) { letters.media() }
                    ArtTile(touch.title, touch.subtitle, touch.onClick, pinOf(touch), "touch" in pins, Modifier.weight(1f).fillMaxHeight()) { touch.media() }
                }
            }
        }
        item(key = "h_games") {
            SectionHeader(stringResource(R.string.act_sec_games), stringResource(R.string.act_see_all)) { onOpenFeature("Games") }
        }
        item(key = "games") {
            Shelf(games.size, { games[it].id }, Modifier.appear(2)) { i ->
                val item = games[i]
                ArtTile(item.title, null, item.onClick, pinOf(item), item.id in pins, Modifier.size(width = 148.dp, height = 164.dp)) { item.media() }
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
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(112.dp).appear(3),
            ) { lists.media() }
        }
        if (pinned.isEmpty()) item(key = "pin_hint") {
            Text(
                stringResource(R.string.act_pin_hint),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
                style = LdType.Caption,
                color = LdColors.colors.inkMuted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Shelf(count: Int, key: (Int) -> String, modifier: Modifier = Modifier, tile: @Composable androidx.compose.foundation.lazy.LazyItemScope.(Int) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) { items(count, key = key) { tile(it) } }
}

/** The picture fills the whole tile and its name sits on a soft shade at the bottom. No frame, no shadow. */
@Composable
private fun ArtTile(
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    onLong: () -> Unit,
    pinned: Boolean,
    modifier: Modifier = Modifier,
    full: Boolean = false,
    media: @Composable () -> Unit,
) {
    val interaction = remember(title) { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interaction)
            .clip(RoundedCornerShape(LdRadius.card))
            .background(TileEnd)
            .border(1.dp, TileEdge, RoundedCornerShape(LdRadius.card))
            .combinedClickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button, onClick = onClick, onLongClick = onLong),
    ) {
        Box(Modifier.fillMaxSize().padding(bottom = if (full) 0.dp else if (subtitle != null) 40.dp else 26.dp)) { media() }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(TileShade)
                .padding(start = 14.dp, end = 12.dp, top = 38.dp, bottom = 12.dp),
        ) {
            Text(title, style = if (subtitle != null) LdType.Title else MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = LdType.Caption, color = Color.White.copy(alpha = 0.78f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (pinned) PinBadge(Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

/** Where each long list was scrolled to, so coming back from a game or another tab lands in the same place. Memory only. */
internal object ScrollMemory {
    val pos = HashMap<String, Pair<Int, Int>>()
}

@Composable
internal fun rememberMemoryListState(key: String): androidx.compose.foundation.lazy.LazyListState {
    val saved = remember { ScrollMemory.pos[key] ?: (0 to 0) }
    val state = androidx.compose.foundation.lazy.rememberLazyListState(saved.first, saved.second)
    DisposableEffect(state) {
        onDispose { ScrollMemory.pos[key] = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
    }
    return state
}

/** Every game, in the order of the shelf: the live arcade games, then the turn-based ones. */
@Composable
private fun gameItems(open: (String) -> Unit): List<ActItem> = listOf(
    "kart" to "Kart", "hop" to "Hop", "snow" to "Snow", "tanks" to "Tanks", "tower" to "Tower", "sumo" to "Sumo", "puck" to "Puck", "treat" to "Treat",
).map { (id, route) ->
    ActItem(id, stringResource(arcadeTitle(id)), stringResource(arcadeSub(id)), { open(route) }) { GameArt(id) }
} + listOf(
    ActItem("xo", stringResource(R.string.xo_title), stringResource(R.string.xo_card_sub), { open("Game") }) { GameArt("xo") },
    ActItem("dab", stringResource(R.string.dab_title), stringResource(R.string.dab_card_sub), { open("DotsBoxes") }) { GameArt("dab") },
    ActItem("c4", stringResource(R.string.c4_title), stringResource(R.string.c4_card_sub), { open("ConnectFour") }) { GameArt("c4") },
    ActItem("hang", stringResource(R.string.hang_title), stringResource(R.string.hang_card_sub), { open("Hangman") }) { GameArt("hang") },
    ActItem("duel", stringResource(R.string.duel_title), stringResource(R.string.duel_card_sub), { open("WordDuel") }) { GameArt("duel") },
    ActItem("dg", stringResource(R.string.dg_title), stringResource(R.string.dg_card_sub), { open("DrawGuess") }) { GameArt("dg") },
)

/**
 * The Games page: shelves of games by kind, pinned ones first. Hold a tile to pin it here and on the Activity page.
 * DATA-FLOW: none. Pins are kept in this phone's preferences.
 */
@Composable
fun GamesScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val items = gameItems(onOpen)
    val pins by remember { ActivityPins.state(context) }.collectAsState()
    GameLobby(
        onBack = onBack,
        tiles = items.map { item ->
            LobbyTile(
                id = item.id,
                title = item.title,
                subtitle = item.subtitle,
                pinned = item.id in pins,
                onClick = item.onClick,
                onLong = {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    ActivityPins.toggle(context, item.id)
                },
                media = item.media,
            )
        },
        listState = rememberMemoryListState("games"),
    )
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
private fun SectionHeader(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = LdColors.colors.ink, maxLines = 1)
        if (action != null) {
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = LdColors.colors.inkMuted)
                LuIcon(Lu.ChevronRight, contentDescription = null, tint = LdColors.colors.inkMuted, size = 16.dp)
            }
        }
    }
}

private val TileEnd = Color(0xFF2A0C18)
private val TileEdge = Color(0x4DE9B872)
private val TileShade = Brush.verticalGradient(0f to Color(0x002A0C18), 0.28f to Color(0x662A0C18), 0.55f to Color(0xE62A0C18), 0.7f to TileEnd)
private val Velvet = Brush.radialGradient(listOf(Color(0xFF7C1F3C), Color(0xFF3A0F20)), radius = 520f)

/** One 3D picture in the New Year letter's crimson and gold, on dark velvet. */
@Composable
private fun VelvetArt(res: Int, pad: Dp) {
    Box(Modifier.fillMaxSize().background(Velvet), contentAlignment = Alignment.Center) {
        Image(
            painter = androidx.compose.ui.res.painterResource(res),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(pad),
        )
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


/** The board pinned in Draw together, filling the tile. With nothing drawn on it yet, the 3D drawing board. */
@Composable
private fun DrawMedia(thumb: Bitmap?, waiting: Boolean) {
    if (thumb != null && !thumb.isRecycled) {
        Image(
            bitmap = thumb.asImageBitmap(),
            contentDescription = stringResource(R.string.draw_partner),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(Color.White),
        )
    } else if (waiting) {
        Box(Modifier.fillMaxSize().background(Velvet))
    } else {
        VelvetArt(R.drawable.act_draw, 8.dp)
    }
}
