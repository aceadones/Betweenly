package com.nextlayer.betweenly.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.GameRules
import com.nextlayer.betweenly.GameStats
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private val XColor = Color(0xFFFF5C76)
private val OColor = Color(0xFF7CC8FF)

internal fun markColor(mark: Char): Color = if (mark == 'X') XColor else OColor

/**
 * X and O with your partner. The person who starts a game is X. Moves sync as small encrypted
 * messages; a move pings the other phone so they know it is their turn. While the screen is open
 * it checks the relay every second during your partner's turn (or for 30 seconds after a chat
 * line), and every four seconds otherwise.
 *
 * DATA-FLOW: the board (nine characters) and whose turn it is, encrypted, to the partner via the relay.
 */
/** A move or a new game shown at once on this phone, until the saved record catches up. */
private class Pending(val id: String?, val board: String, val turn: String, val mark: String, val n: Int, val ts: Long)

@Composable
fun GameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val games by rememberShared("xo")
    val game = games.maxByOrNull { it.ts }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val storeRev by Store.changes.collectAsState()
    var pending by remember { mutableStateOf<Pending?>(null) }
    var sheet by remember { mutableStateOf(false) }
    val chatLines by GameChat.lines(context, "xo").collectAsState()

    DisposableEffect(Unit) {
        GameChat.openKey = "xo"
        onDispose { GameChat.openKey = null }
    }
    // A new game, started by either of you, leaves a small centred bubble in the game chat.
    LaunchedEffect(game?.id) { GameChat.noteGame(context, "xo", game?.id, game?.mine == true, her) }
    // Count finished games for the scoreboard, once per game.
    LaunchedEffect(games) { withContext(Dispatchers.IO) { GameStats.scan(context, "xo") } }

    // What is drawn: the pending local state while it is newer than the saved game, else the saved game.
    val p = pending
    val usePending = p != null && p.ts > (game?.ts ?: 0L)
    // The size lives in the record as "n". A record from an older build has none: the old 3 by 3.
    val n = if (usePending) p!!.n else game?.d?.let { GameRules.xoSize(it) } ?: 3
    val k = GameRules.xoWinLen(n)
    val board = if (usePending) p!!.board else game?.d?.optString("b", " ".repeat(n * n))?.padEnd(n * n, ' ')?.take(n * n)
    val turn = if (usePending) p!!.turn else game?.d?.optString("t", "X")
    val myMark = if (usePending) p!!.mark else game?.let { if (it.mine) "X" else "O" }
    val gameId = if (usePending) p!!.id else game?.id

    val win = board?.let { GameRules.lineOf(it, n, n, k) }
    val full = board?.none { it == ' ' } == true
    val over = win != null || full
    val partnerTurn = board != null && !over && turn != null && myMark != null && turn != myMark

    // Poll fast only while it is the partner's turn or a chat line moved in the last 30 s.
    val partnerTurnNow = rememberUpdatedState(partnerTurn)
    val lastChat = rememberUpdatedState(chatLines.lastOrNull()?.ts ?: 0L)
    LaunchedEffect(Unit) {
        while (isActive) {
            try {
                // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. The relay deletes them on read. See Inbox.process.
                Inbox.process(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            val fast = partnerTurnNow.value || System.currentTimeMillis() - lastChat.value < 30_000L
            delay(if (fast) 1_000L else 4_000L)
        }
    }

    fun newGame() {
        val now = System.currentTimeMillis()
        val size = GameOptions.xoSize(context)
        val blank = " ".repeat(size * size)
        pending = Pending(null, blank, "X", "X", size, now)
        val d = JSONObject().put("b", blank).put("t", "X")
        // Left out for the old 3 by 3, so a partner on an older build still reads the game.
        if (size != 3) d.put("n", size)
        AppScope.scope.launch { Shared.put(context, "xo", null, d, wake = true) }
    }

    GameShell("xo", stringResource(R.string.xo_title), onBack, onSettings = { sheet = true }) {
        if (board == null || turn == null || myMark == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.xo_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GameInk,
                )
                GameButton(stringResource(R.string.xo_start), { sheet = true }, Modifier.fillMaxWidth(0.8f), height = 60.dp, fontSize = 20.sp)
            }
        } else {
            val myTurn = !over && turn == myMark
            val iWon = win != null && board[win[0]].toString() == myMark
            val status = when {
                win != null -> if (iWon) stringResource(R.string.xo_you_won) else stringResource(R.string.xo_they_won, her)
                full -> stringResource(R.string.xo_draw)
                myTurn -> stringResource(R.string.xo_your_turn, myMark)
                else -> stringResource(R.string.xo_their_turn, her)
            }
            val tone = when {
                over && iWon -> BannerTone.Win
                over && win != null -> BannerTone.Lose
                over -> BannerTone.Wait
                myTurn -> BannerTone.Mine
                else -> BannerTone.Wait
            }
            // The round score: games of this session of play, from the shared records.
            val scoreMe = remember(games) { games.count { GameStats.outcomeOf("xo", it.d, it.mine) == GameStats.Outcome.ME } }
            val scoreHer = remember(games) { games.count { GameStats.outcomeOf("xo", it.d, it.mine) == GameStats.Outcome.THEM } }
            val herMark = if (myMark == "X") 'O' else 'X'
            val onCell = { i: Int ->
                if (myTurn && board[i] == ' ') {
                    // Show the move now. The save and the send happen in the background.
                    val nb = StringBuilder(board).also { it.setCharAt(i, myMark[0]) }.toString()
                    val next = if (myMark == "X") "O" else "X"
                    pending = Pending(gameId, nb, next, myMark, n, System.currentTimeMillis())
                    val d = JSONObject().put("b", nb).put("t", next)
                    if (n != 3) d.put("n", n)
                    val id = gameId
                    AppScope.scope.launch { Shared.put(context, "xo", id, d, wake = true) }
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlayerChip(
                        name = me,
                        score = scoreMe,
                        mark = myMark[0],
                        active = myTurn,
                        avatarRev = storeRev,
                        load = { Store.myAvatar(context) },
                        modifier = Modifier.weight(1f),
                    )
                    PlayerChip(
                        name = her,
                        score = scoreHer,
                        mark = herMark,
                        active = partnerTurn,
                        avatarRev = storeRev,
                        load = { Store.partnerAvatar(context) },
                        modifier = Modifier.weight(1f),
                    )
                }
                GameBanner(status, tone)
                val boardCd = stringResource(R.string.xo_board_cd)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .semantics { contentDescription = boardCd }
                        .gamePanel(RoundedCornerShape(24.dp))
                        .padding(12.dp),
                ) {
                    Board(board, n, win, myTurn, onCell, Modifier.fillMaxSize())
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    GameButton(stringResource(R.string.game_new_game), { sheet = true }, Modifier.fillMaxWidth(0.7f), candy = if (over) CandyCrimson else CandyWine)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    if (sheet) {
        GameOptionsSheet("xo", inProgress = board != null && !over, onStart = { sheet = false; newGame() }, onDismiss = { sheet = false })
    }
}

/** A player's avatar, name and wins, glowing in their mark's colour while it is their turn. */
@Composable
internal fun PlayerChip(
    name: String,
    score: Int,
    mark: Char,
    active: Boolean,
    avatarRev: Int,
    load: () -> ByteArray?,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(LdRadius.tile)
    val color = markColor(mark)
    val on by animateFloatAsState(if (active) 1f else 0f, Motion.tween(220), label = "chipOn")
    val pulse by rememberInfiniteTransition(label = "chipPulse").animateFloat(
        initialValue = 0.10f,
        targetValue = if (Motion.enabled) 0.30f else 0.10f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "chipPulseK",
    )
    val cd = stringResource(R.string.xo_score_cd, name, score)
    Row(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = cd }
            .gamePanel(shape)
            .drawBehind {
                if (on > 0f) {
                    drawRoundRect(color.copy(alpha = on * pulse), cornerRadius = CornerRadius(20.dp.toPx()))
                }
            }
            .border(2.dp, color.copy(alpha = 0.9f * on), shape)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            RoundAvatar(revision = avatarRev, load = load, name = name, size = 40.dp)
            Box(
                Modifier.size(18.dp).background(color, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(mark.toString(), style = MaterialTheme.typography.labelSmall, color = Color(0xFF1A0A12))
            }
        }
        Text(
            name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = GameInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            score.toString(),
            style = MaterialTheme.typography.headlineSmall,
            color = GameInk,
        )
    }
}

/** The grid, the glowing marks that draw themselves on, and the winning line. [n] is the side of the board. */
@Composable
private fun Board(board: String, n: Int, win: IntArray?, myTurn: Boolean, onCell: (Int) -> Unit, modifier: Modifier) {
    val draw = remember(n) { List(n * n) { i -> Animatable(if (board[i] != ' ') 1f else 0f) } }
    LaunchedEffect(board, n) {
        for (i in 0 until n * n) {
            val a = draw[i]
            if (board[i] == ' ') {
                if (a.value != 0f) a.snapTo(0f)
            } else if (a.targetValue != 1f) {
                launch { a.animateTo(1f, Motion.tween(380)) }
            }
        }
    }
    val winKey = win?.joinToString()
    val line = remember { Animatable(if (win != null) 1f else 0f) }
    LaunchedEffect(winKey) {
        if (winKey == null) {
            line.snapTo(0f)
        } else if (line.value < 1f) {
            delay(260)
            line.animateTo(1f, Motion.tween(460))
        }
    }
    val tap = rememberUpdatedState(onCell)
    val canTap = rememberUpdatedState(myTurn)
    Canvas(
        modifier.pointerInput(n) {
            detectTapGestures { off ->
                if (!canTap.value) return@detectTapGestures
                val cell = size.width / n.toFloat()
                val col = (off.x / cell).toInt().coerceIn(0, n - 1)
                val row = (off.y / cell).toInt().coerceIn(0, n - 1)
                tap.value(row * n + col)
            }
        },
    ) {
        val cell = size.width / n.toFloat()
        // Grid, with a soft glow under it.
        val inset = cell * 0.1f
        for (k in 1 until n) {
            val at = cell * k
            for ((w, a) in listOf(cell * 0.07f to 0.06f, cell * 0.022f to 0.28f)) {
                drawLine(Color.White.copy(alpha = a), Offset(at, inset), Offset(at, size.height - inset), w, StrokeCap.Round)
                drawLine(Color.White.copy(alpha = a), Offset(inset, at), Offset(size.width - inset, at), w, StrokeCap.Round)
            }
        }
        for (i in 0 until n * n) {
            val c = Offset((i % n + 0.5f) * cell, (i / n + 0.5f) * cell)
            val m = board[i]
            when {
                m == 'X' -> drawX(c, cell * 0.25f, cell, draw[i].value, XColor)
                m == 'O' -> drawO(c, cell * 0.27f, cell, draw[i].value, OColor)
                myTurn -> drawCircle(Color.White.copy(alpha = 0.16f), cell * 0.035f, c)
            }
        }
        if (win != null && line.value > 0f) {
            val last = win.size - 1
            val a = Offset((win[0] % n + 0.5f) * cell, (win[0] / n + 0.5f) * cell)
            val b = Offset((win[last] % n + 0.5f) * cell, (win[last] / n + 0.5f) * cell)
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val ext = cell * 0.2f
            val from = Offset(a.x - dx / len * ext, a.y - dy / len * ext)
            val to = Offset(b.x + dx / len * ext, b.y + dy / len * ext)
            val end = Offset(from.x + (to.x - from.x) * line.value, from.y + (to.y - from.y) * line.value)
            val col = markColor(board[win[0]])
            drawLine(col.copy(alpha = 0.22f), from, end, cell * 0.22f, StrokeCap.Round)
            drawLine(col.copy(alpha = 0.55f), from, end, cell * 0.11f, StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.95f), from, end, cell * 0.04f, StrokeCap.Round)
        }
    }
}

/** A neon X. Its two strokes draw on one after the other. */
internal fun DrawScope.drawX(c: Offset, r: Float, cell: Float, t: Float, color: Color) {
    if (t <= 0f) return
    val p1 = (t * 2f).coerceIn(0f, 1f)
    val p2 = (t * 2f - 1f).coerceIn(0f, 1f)
    fun stroke(from: Offset, to: Offset, p: Float) {
        if (p <= 0f) return
        val end = Offset(from.x + (to.x - from.x) * p, from.y + (to.y - from.y) * p)
        drawLine(color.copy(alpha = 0.16f), from, end, cell * 0.17f, StrokeCap.Round)
        drawLine(color.copy(alpha = 0.34f), from, end, cell * 0.105f, StrokeCap.Round)
        drawLine(color, from, end, cell * 0.06f, StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.6f), from, end, cell * 0.02f, StrokeCap.Round)
    }
    stroke(Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), p1)
    stroke(Offset(c.x + r, c.y - r), Offset(c.x - r, c.y + r), p2)
}

/** A neon O. The ring sweeps round from the top. */
internal fun DrawScope.drawO(c: Offset, r: Float, cell: Float, t: Float, color: Color) {
    if (t <= 0f) return
    val sweep = 360f * t
    val tl = Offset(c.x - r, c.y - r)
    val sz = Size(r * 2f, r * 2f)
    for ((w, a) in listOf(cell * 0.17f to 0.16f, cell * 0.105f to 0.34f)) {
        drawArc(color.copy(alpha = a), -90f, sweep, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
    }
    drawArc(color, -90f, sweep, false, tl, sz, style = Stroke(cell * 0.06f, cap = StrokeCap.Round))
    drawArc(Color.White.copy(alpha = 0.6f), -90f, sweep, false, tl, sz, style = Stroke(cell * 0.02f, cap = StrokeCap.Round))
}

/** The small chat under the board. Kept on this phone for each game; new games leave a centred bubble. */
@Composable
internal fun GameChatBox(key: String, modifier: Modifier, listHeight: androidx.compose.ui.unit.Dp = 116.dp, plain: Boolean = false) {
    val context = LocalContext.current
    val msgs by GameChat.lines(context, key).collectAsState()
    var draft by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.lastIndex)
    }
    fun send() {
        val t = draft.trim()
        if (t.isEmpty()) return
        draft = ""
        AppScope.scope.launch { GameChat.send(context, key, t) }
    }
    Column(
        (if (plain) modifier.fillMaxWidth() else modifier.fillMaxWidth().ldGlass(RoundedCornerShape(LdRadius.card)).padding(12.dp)),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(listHeight)) {
            if (msgs.isEmpty()) {
                Text(
                    stringResource(R.string.xo_chat_empty),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = GameInkMuted,
                )
            }
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(msgs.size) { idx ->
                    val line = msgs[idx]
                    if (line.note) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                line.text,
                                modifier = Modifier
                                    .background(Color(0x33FFFFFF), RoundedCornerShape(50))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = GameInk,
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start) {
                            ChatSampleBubble(line.text, line.mine)
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .background(Color(0x22FFFFFF), RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text(stringResource(R.string.xo_chat_hint), style = MaterialTheme.typography.bodyMedium, color = GameInkMuted)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(200) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = GameInk),
                    cursorBrush = SolidColor(GameInk),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AccentPill(stringResource(R.string.xo_chat_send), { send() }, enabled = draft.isNotBlank())
        }
    }
}
