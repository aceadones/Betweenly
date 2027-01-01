package com.nextlayer.betweenly.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.GameStats
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/** One game tile on the lobby. [id] is "xo", "dab", "c4", "hang", "duel" or "dg"; [media] is the animated picture used when the game has no background art. */
internal class LobbyTile(
    val id: String,
    val title: String,
    val subtitle: String,
    val pinned: Boolean,
    val onClick: () -> Unit,
    val onLong: () -> Unit,
    val media: @Composable () -> Unit,
)

/**
 * The Games page as a lobby: a header, the scoreboard of the two of you, then big chunky game tiles with a 3D
 * edge, in shelves that scroll sideways. The pin on a tile (or a hold) puts it on the top shelf and on the Activity rack. DATA-FLOW: none.
 */
@Composable
internal fun GameLobby(onBack: () -> Unit, tiles: List<LobbyTile>, listState: androidx.compose.foundation.lazy.LazyListState) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3B0F22), Color(0xFF7A1E3E), Color(0xFF4A1230))))) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GameIconButton(Lu.ArrowLeft, stringResource(R.string.back), onBack)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.games_lobby_title),
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(stringResource(R.string.games_lobby_sub), color = GameInkMuted, fontSize = 13.sp)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "board") {
                    GameLeaderboard(GameStats.KEYS.filter { k -> k != "dg" || tiles.any { it.id == "dg" } }, Modifier.padding(horizontal = 16.dp))
                }
                val pinned = tiles.filter { it.pinned }
                item(key = "pinned") {
                    if (pinned.isEmpty()) {
                        Text(stringResource(R.string.games_pin_hint), color = GameInkMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                    } else {
                        GameShelf(stringResource(R.string.games_sec_pinned), pinned)
                    }
                }
                for (sec in GameSection.entries) {
                    val group = tiles.filter { gameSection(it.id) == sec }
                    if (group.isNotEmpty()) item(key = sec.name) { GameShelf(stringResource(sec.title), group) }
                }
            }
        }
    }
}

/** The shelves of the Game room, in order. A new game only needs a line in [gameSection]. */
internal enum class GameSection(val title: Int) {
    Arcade(R.string.games_sec_arcade),
    Board(R.string.games_sec_board),
    Words(R.string.games_sec_words),
}

internal fun gameSection(id: String): GameSection = when (id) {
    in com.nextlayer.betweenly.ArcadeCore.IDS -> GameSection.Arcade
    "hang", "duel", "dg" -> GameSection.Words
    else -> GameSection.Board
}

/** One titled row of games that scrolls sideways. */
@Composable
private fun GameShelf(title: String, tiles: List<LobbyTile>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(tiles.size, key = { tiles[it].id }) { LobbyCard(tiles[it], Modifier.size(156.dp, 190.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LobbyCard(t: LobbyTile, modifier: Modifier) {
    val look = remember(t.id) { gameLook(t.id) }
    val bg = rememberDrawableId("bg_game_${t.id}")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) 0.96f else 1f,
        Motion.spring(dampingRatio = 0.5f, stiffness = 600f),
        label = "lobbyPress",
    )
    CandySurface(
        look.accent,
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .combinedClickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = t.onClick, onLongClick = t.onLong),
        radius = 24.dp,
        depth = 7.dp,
        pressed = pressed,
    ) {
        Box(Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(19.dp))) {
            if (bg != 0) {
                Image(painterResource(bg), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                t.media()
            }
            val icon = rememberDrawableId("ic_game_${t.id}")
            if (icon != 0 && bg != 0) {
                Image(
                    painterResource(icon), null, contentScale = ContentScale.Fit,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(104.dp),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color(0xE61A0610)),
                ),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(t.title, color = Color.White, fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2)
                Text(t.subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1)
            }
            val pinLabel = stringResource(if (t.pinned) R.string.games_unpin else R.string.games_pin, t.title)
            Box(
                Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Button, onClickLabel = pinLabel, onClick = t.onLong),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(30.dp).background(if (t.pinned) Color.White else Color.Black.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LuIcon(Lu.Pin, contentDescription = pinLabel, tint = if (t.pinned) CandyCrimson.face else Color.White, size = 15.dp) }
            }
        }
    }
}
