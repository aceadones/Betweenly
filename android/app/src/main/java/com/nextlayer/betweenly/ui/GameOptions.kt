package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.GameRules
import com.nextlayer.betweenly.GameStats
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The size you picked last for each game, kept on this phone. The sizes themselves travel inside the game record
 * (fields "n", or "c" and "r"), so your partner's phone draws the same board.
 * DATA-FLOW: none. App-private preferences.
 */
internal object GameOptions {
    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("game_opts", Context.MODE_PRIVATE)
    fun xoSize(c: Context): Int = prefs(c).getInt("xo_n", 3).coerceIn(3, 6)
    fun dabSize(c: Context): Int = prefs(c).getInt("dab_n", 4).coerceIn(3, 8)
    /** 0 = 6 by 5, 1 = 7 by 6, 2 = 8 by 7. */
    fun c4Preset(c: Context): Int = prefs(c).getInt("c4_p", 1).coerceIn(0, 2)
    fun set(c: Context, key: String, v: Int) {
        prefs(c).edit().putInt(key, v).apply()
    }
    val C4_COLS = intArrayOf(6, 7, 8)
    val C4_ROWS = intArrayOf(5, 6, 7)
}

@Composable
private fun OptionChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    CandySurface(
        if (selected) CandyRose else CandyWine,
        modifier.height(50.dp).clickable(interactionSource = interaction, indication = null, onClick = onClick),
        radius = 14.dp,
        depth = 5.dp,
        pressed = pressed,
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
    }
}

private fun gameTitleRes(key: String): Int = when (key) {
    "xo" -> R.string.xo_title
    "dab" -> R.string.dab_title
    "c4" -> R.string.c4_title
    "hang" -> R.string.hang_title
    "duel" -> R.string.duel_title
    in com.nextlayer.betweenly.ArcadeCore.IDS -> arcadeTitle(key)
    else -> R.string.game_dg_title
}

/**
 * The scoreboard: you against your partner. With one key it shows that game; with several it shows the total
 * and a line for each game. Counts come from [GameStats], worked out on this phone from the shared game records.
 */
@Composable
internal fun GameLeaderboard(keys: List<String>, modifier: Modifier = Modifier, perGame: Boolean = keys.size > 1) {
    val context = LocalContext.current
    val rev by GameStats.changes.collectAsState()
    var data by remember { mutableStateOf<List<Pair<String, GameStats.Tally>>>(emptyList()) }
    LaunchedEffect(rev, keys) {
        data = withContext(Dispatchers.IO) {
            if (rev == 0) keys.forEach { GameStats.scan(context, it) }
            keys.map { it to GameStats.tally(context, it) }
        }
    }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val myPts = data.sumOf { it.second.myPoints }
    val herPts = data.sumOf { it.second.theirPoints }
    val myWins = data.sumOf { it.second.me }
    val herWins = data.sumOf { it.second.them }
    val storeRev by Store.changes.collectAsState()
    val myFace = rememberFace(storeRev) { Store.myAvatar(context) }
    val herFace = rememberFace(storeRev) { Store.partnerAvatar(context) }
    val played = data.filter { it.second.games > 0 }
    val part by androidx.compose.animation.core.animateFloatAsState(
        if (myPts + herPts == 0) 0.5f else (myPts.toFloat() / (myPts + herPts)).coerceIn(0.06f, 0.94f), Motion.tween(700), label = "lead",
    )
    Column(modifier.fillMaxWidth().gamePanel(RoundedCornerShape(24.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BoardSide(me, myFace, myPts, myWins, LeadRose, myPts > herPts, Modifier.weight(1f))
            Text(
                when {
                    myPts == herPts -> stringResource(R.string.game_lb_level)
                    myPts > herPts -> stringResource(R.string.game_lb_lead_you)
                    else -> stringResource(R.string.game_lb_lead_them, her)
                },
                modifier = Modifier.weight(0.7f),
                color = LeadGold,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            BoardSide(her, herFace, herPts, herWins, LeadBlue, herPts > myPts, Modifier.weight(1f))
        }
        // One bar shared by both: whoever has more points takes more of it.
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
            val gap = 3.dp.toPx()
            val x = size.width * part
            drawRoundRect(LeadRose, size = androidx.compose.ui.geometry.Size(x - gap / 2, size.height), cornerRadius = r)
            drawRoundRect(LeadBlue, androidx.compose.ui.geometry.Offset(x + gap / 2, 0f), androidx.compose.ui.geometry.Size(size.width - x - gap / 2, size.height), r)
        }
        if (perGame && played.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(played.size, key = { played[it].first }) { i ->
                    val (k, t) = played[i]
                    val icon = rememberDrawableId("ic_game_$k")
                    val title = stringResource(gameTitleRes(k))
                    Row(
                        Modifier.background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp)).padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (icon != 0) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(icon), title, Modifier.size(30.dp))
                        Text("${t.me} : ${t.them}", color = GameInk, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
        Text(
            stringResource(if (played.isEmpty()) R.string.game_lb_empty else R.string.game_lb_hint),
            color = GameInkMuted, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
    }
}

private val LeadRose = Color(0xFFFF5C76)
private val LeadBlue = Color(0xFF6FB1F2)
private val LeadGold = Color(0xFFFFC857)

/** One player on the scoreboard. The one in front wears a gold ring. */
@Composable
private fun BoardSide(name: String, face: android.graphics.Bitmap?, points: Int, wins: Int, color: Color, leads: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FaceDot(face, initialOf(name), 54.dp, if (leads) LeadGold else color)
        Text(name, color = GameInkMuted, fontSize = 13.sp, maxLines = 1)
        Text(stringResource(R.string.game_lb_points, points), color = GameInk, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(stringResource(R.string.game_lb_wins, wins), color = GameInkMuted, fontSize = 12.sp)
    }
}

/**
 * The new-game sheet, opened by the cog and by "New game". Shows the scoreboard, lets you pick the board size
 * (the choice is remembered), then starts. If a game is going, starting asks first because it replaces the
 * current one for both of you. [onStart] is called after the sizes are saved in [GameOptions].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GameOptionsSheet(game: String, inProgress: Boolean, onStart: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var xoN by remember { mutableIntStateOf(GameOptions.xoSize(context)) }
    var dabN by remember { mutableIntStateOf(GameOptions.dabSize(context)) }
    var c4P by remember { mutableIntStateOf(GameOptions.c4Preset(context)) }
    var ask by remember { mutableStateOf(false) }
    val wide = isWide()
    val choices: @Composable () -> Unit = {
        when (game) {
            "xo" -> {
                Text(stringResource(R.string.game_board_size), color = GameInkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (n in 3..6) OptionChip("$n×$n", xoN == n, { xoN = n; GameOptions.set(context, "xo_n", n) }, Modifier.weight(1f))
                }
                Text(stringResource(R.string.game_win_len, GameRules.xoWinLen(xoN)), color = GameInkMuted, fontSize = 12.sp)
            }
            "dab" -> {
                Text(stringResource(R.string.game_boxes_hint), color = GameInkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                for (rowN in listOf(3..5, 6..8)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (n in rowN) OptionChip("$n×$n", dabN == n, { dabN = n; GameOptions.set(context, "dab_n", n) }, Modifier.weight(1f))
                    }
                }
            }
            "c4" -> {
                Text(stringResource(R.string.game_board_c4), color = GameInkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (i in 0..2) {
                        OptionChip("${GameOptions.C4_COLS[i]}×${GameOptions.C4_ROWS[i]}", c4P == i, { c4P = i; GameOptions.set(context, "c4_p", i) }, Modifier.weight(1f))
                    }
                }
            }
            else -> Text(stringResource(R.string.game_no_options), color = GameInkMuted, fontSize = 13.sp)
        }
        GameButton(
            stringResource(R.string.game_start),
            { if (inProgress) ask = true else onStart() },
            Modifier.fillMaxWidth(),
            candy = CandyCrimson,
            height = 60.dp,
            fontSize = 20.sp,
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // Lying down there is room for the scores and the choices next to each other.
        sheetMaxWidth = if (wide) 780.dp else androidx.compose.material3.BottomSheetDefaults.SheetMaxWidth,
        containerColor = Color(0xFF2A0A18),
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 18.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(gameTitleRes(game)), color = GameInk, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            if (wide) Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { GameLeaderboard(listOf(game)) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { choices() }
            } else {
                GameLeaderboard(listOf(game))
                choices()
            }
        }
    }
    if (ask) {
        AlertDialog(
            onDismissRequest = { ask = false },
            modifier = Modifier.ldPopupFrame(),
            shape = androidx.compose.material3.MaterialTheme.shapes.extraLarge,
            containerColor = LdColors.glassFill,
            tonalElevation = 0.dp,
            titleContentColor = LdColors.onGlass,
            textContentColor = LdColors.onGlassMuted,
            title = { Text(stringResource(R.string.game_restart_title)) },
            text = { Text(stringResource(R.string.game_restart_body)) },
            confirmButton = { TextButton(onClick = { ask = false; onStart() }) { Text(stringResource(R.string.game_restart_yes)) } },
            dismissButton = { TextButton(onClick = { ask = false }) { Text(stringResource(R.string.game_restart_no)) } },
        )
    }
}
