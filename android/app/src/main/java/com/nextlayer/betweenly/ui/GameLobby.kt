package com.nextlayer.betweenly.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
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
 * edge, two to a row. Hold a tile to pin it to the Activity rack. DATA-FLOW: none.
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "board") { GameLeaderboard(GameStats.KEYS.filter { k -> k != "dg" || tiles.any { it.id == "dg" } }) }
                items(tiles.chunked(2).size, key = { "row$it" }) { r ->
                    Row(Modifier.fillMaxWidth().height(190.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        for (i in 0 until 2) {
                            val t = tiles.getOrNull(r * 2 + i)
                            if (t == null) Spacer(Modifier.weight(1f)) else LobbyCard(t, Modifier.weight(1f).fillMaxSize())
                        }
                    }
                }
            }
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
            if (icon != 0) {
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
                Text(t.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(t.subtitle, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1)
            }
            if (t.pinned) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape).padding(5.dp),
                ) { LuIcon(Lu.Pin, contentDescription = null, tint = Color.White, size = 13.dp) }
            }
        }
    }
}
