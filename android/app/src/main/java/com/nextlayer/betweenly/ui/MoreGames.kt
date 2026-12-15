package com.nextlayer.betweenly.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val C4_COLS = 7
private const val C4_ROWS = 6
private val RedDisc = Color(0xFFFF5C76)
private val YellowDisc = Color(0xFFFFC857)

/** The four cells of the first line of four, or null. [b] is row-major, row 0 on top. */
private fun fourInRow(b: String): IntArray? {
    val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
    for (r in 0 until C4_ROWS) for (c in 0 until C4_COLS) {
        val ch = b[r * C4_COLS + c]
        if (ch == ' ') continue
        for (d in dirs) {
            val cells = IntArray(4)
            var ok = true
            for (k in 0 until 4) {
                val rr = r + d[0] * k
                val cc = c + d[1] * k
                if (rr !in 0 until C4_ROWS || cc !in 0 until C4_COLS || b[rr * C4_COLS + cc] != ch) {
                    ok = false
                    break
                }
                cells[k] = rr * C4_COLS + cc
            }
            if (ok) return cells
        }
    }
    return null
}

private class C4Pending(val id: String?, val board: String, val turn: String, val mark: String, val ts: Long)

/**
 * Connect Four with your partner. The one who starts is red. A move syncs as a small sealed record,
 * the same way X and O does, and pings the other phone.
 *
 * DATA-FLOW: the board (42 characters) and whose turn it is, encrypted, to the partner via the relay.
 */
@Composable
fun ConnectFourScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val games by rememberShared("c4")
    val game = games.maxByOrNull { it.ts }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    var pending by remember { mutableStateOf<C4Pending?>(null) }

    DisposableEffect(Unit) {
        GameChat.openKey = "c4"
        onDispose { GameChat.openKey = null }
    }
    LaunchedEffect(game?.id) {
        val gid = game?.id
        val mine = game?.mine == true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameChat.noteGame(context, "c4", gid, mine, her) }
    }

    val p = pending
    val usePending = p != null && p.ts > (game?.ts ?: 0L)
    val empty = " ".repeat(C4_COLS * C4_ROWS)
    val board = if (usePending) p!!.board else game?.d?.optString("b", empty)?.padEnd(empty.length, ' ')?.take(empty.length)
    val turn = if (usePending) p!!.turn else game?.d?.optString("t", "R")
    val myMark = if (usePending) p!!.mark else game?.let { if (it.mine) "R" else "Y" }
    val gameId = if (usePending) p!!.id else game?.id
    val win = board?.let { fourInRow(it) }
    val full = board?.none { it == ' ' } == true
    val over = win != null || full
    val partnerTurn = board != null && !over && turn != null && myMark != null && turn != myMark
    val partnerTurnNow = rememberUpdatedState(partnerTurn)
    LaunchedEffect(Unit) {
        while (isActive) {
            try {
                // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                Inbox.process(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(if (partnerTurnNow.value) 1_000L else 4_000L)
        }
    }

    fun newGame() {
        val now = System.currentTimeMillis()
        pending = C4Pending(null, empty, "R", "R", now)
        val d = JSONObject().put("b", empty).put("t", "R")
        AppScope.scope.launch { Shared.put(context, "c4", null, d, wake = true) }
    }

    FeatureScaffold(stringResource(R.string.c4_title), onBack) {
        if (board == null || turn == null || myMark == null) {
            Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.c4_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = LdColors.colors.inkMuted,
                )
                AccentPill(stringResource(R.string.c4_start), { newGame() })
            }
            return@FeatureScaffold
        }
        val myTurn = !over && turn == myMark
        val status = when {
            win != null -> if (board[win[0]].toString() == myMark) stringResource(R.string.c4_you_won) else stringResource(R.string.c4_they_won, her)
            full -> stringResource(R.string.c4_draw)
            myTurn -> stringResource(R.string.c4_your_turn)
            else -> stringResource(R.string.c4_their_turn, her)
        }
        fun drop(col: Int) {
            if (!myTurn) return
            var row = -1
            for (r in C4_ROWS - 1 downTo 0) if (board[r * C4_COLS + col] == ' ') {
                row = r
                break
            }
            if (row < 0) return
            val nb = StringBuilder(board).also { it.setCharAt(row * C4_COLS + col, myMark[0]) }.toString()
            val next = if (myMark == "R") "Y" else "R"
            pending = C4Pending(gameId, nb, next, myMark, System.currentTimeMillis())
            val d = JSONObject().put("b", nb).put("t", next)
            val id = gameId
            AppScope.scope.launch { Shared.put(context, "c4", id, d, wake = true) }
        }
        Column(Modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    Text(
                        status,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (myTurn || win != null && board[win[0]].toString() == myMark) LdColors.glow else LdColors.colors.ink,
                    )
                }
                val cd = stringResource(R.string.c4_board_cd)
                val wins = win?.toSet() ?: emptySet()
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(C4_COLS / C4_ROWS.toFloat())
                        .semantics { contentDescription = cd }
                        .clip(RoundedCornerShape(LdRadius.card))
                        .background(Color(0xFF2A3A8C))
                        .pointerInput(myTurn, board) {
                            detectTapGestures { at ->
                                val col = (at.x / (size.width / C4_COLS.toFloat())).toInt().coerceIn(0, C4_COLS - 1)
                                drop(col)
                            }
                        },
                ) {
                    val cell = size.width / C4_COLS
                    for (r in 0 until C4_ROWS) for (c in 0 until C4_COLS) {
                        val ch = board[r * C4_COLS + c]
                        val center = Offset(c * cell + cell / 2f, r * cell + cell / 2f)
                        val color = when (ch) {
                            'R' -> RedDisc
                            'Y' -> YellowDisc
                            else -> Color(0xFF16205E)
                        }
                        drawCircle(color, cell * 0.38f, center)
                        if ((r * C4_COLS + c) in wins) {
                            drawCircle(Color.White, cell * 0.38f, center, style = Stroke(width = cell * 0.08f))
                        }
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (over) AccentPill(stringResource(R.string.c4_again), { newGame() })
                    else RestartGameButton({ newGame() })
                }
            }
            GameChatBox("c4", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp))
        }
    }
}

private const val HANG_MAX = 7

private class HangPending(val id: String?, val word: String, val guessed: String, val ts: Long)

/**
 * Hangman with your partner. The one who starts picks a secret word, the other guesses letters.
 * Either of you can start a new round by picking a word.
 *
 * DATA-FLOW: the secret word and the letters guessed so far, encrypted, to the partner via the relay.
 */
@Composable
fun HangmanScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val games by rememberShared("hang")
    val game = games.maxByOrNull { it.ts }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    var pending by remember { mutableStateOf<HangPending?>(null) }
    var typing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }

    DisposableEffect(Unit) {
        GameChat.openKey = "hang"
        onDispose { GameChat.openKey = null }
    }
    LaunchedEffect(game?.id) {
        val gid = game?.id
        val mine = game?.mine == true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameChat.noteGame(context, "hang", gid, mine, her) }
    }

    val p = pending
    val usePending = p != null && p.ts > (game?.ts ?: 0L)
    val word = if (usePending) p!!.word else game?.d?.optString("w", "")?.lowercase().orEmpty()
    val guessed = if (usePending) p!!.guessed else game?.d?.optString("g", "")?.lowercase().orEmpty()
    val gameId = if (usePending) p!!.id else game?.id
    // The phone that made the record picked the word. A guess updates the same record, so this stays fixed.
    val iSet = if (usePending && p!!.id == null) true else game?.mine ?: true
    val wrong = guessed.count { it !in word }
    val solved = word.isNotEmpty() && word.all { it in guessed }
    val lost = wrong >= HANG_MAX
    val over = solved || lost
    val myGuessTurn = !iSet && !over && word.isNotEmpty()
    val guessing = rememberUpdatedState(iSet && !over && word.isNotEmpty())
    LaunchedEffect(Unit) {
        while (isActive) {
            try {
                // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                Inbox.process(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(if (guessing.value) 1_000L else 4_000L)
        }
    }

    // Confetti once per solved word, for whoever has the screen open when it is solved (or opens it first).
    var party by remember { mutableStateOf(false) }
    LaunchedEffect(gameId, solved) {
        if (solved && gameId != null) {
            val prefs = context.getSharedPreferences("game_chat", android.content.Context.MODE_PRIVATE)
            if (prefs.getString("party_hang", "") != gameId) {
                prefs.edit().putString("party_hang", gameId).apply()
                party = true
                delay(3000)
                party = false
            }
        }
    }

    fun sendWord(w: String) {
        val clean = w.lowercase().filter { it in 'a'..'z' }.take(16)
        if (clean.length < 2) return
        // A new round is a new record, so whoever sends the word is the setter.
        val d = JSONObject().put("w", clean).put("g", "")
        pending = HangPending(null, clean, "", System.currentTimeMillis())
        AppScope.scope.launch { Shared.put(context, "hang", null, d, wake = true) }
        typing = false
        draft = ""
    }

    fun guess(letter: Char) {
        if (!myGuessTurn || letter in guessed) return
        val ng = guessed + letter
        pending = HangPending(gameId, word, ng, System.currentTimeMillis())
        val d = JSONObject().put("w", word).put("g", ng)
        val id = gameId
        AppScope.scope.launch { Shared.put(context, "hang", id, d, wake = true) }
    }

    FeatureScaffold(stringResource(R.string.hang_title), onBack) {
        if (word.isEmpty() || typing) {
            Column(
                Modifier.fillMaxSize().padding(16.dp).imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.hang_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = LdColors.colors.inkMuted,
                )
                if (typing || word.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .ldGlass(RoundedCornerShape(LdRadius.card))
                            .padding(16.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.lowercase().filter { c -> c in 'a'..'z' }.take(16) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.headlineSmall.copy(color = LdColors.colors.ink, textAlign = TextAlign.Center),
                            cursorBrush = SolidColor(LdColors.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.isEmpty()) {
                            Text(
                                stringResource(R.string.hang_word_hint),
                                modifier = Modifier.align(Alignment.Center),
                                color = LdColors.colors.inkMuted,
                            )
                        }
                    }
                    AccentPill(stringResource(R.string.hang_set), { sendWord(draft) }, enabled = draft.length >= 2)
                    if (word.isNotEmpty()) {
                        TextButton(onClick = { typing = false; draft = "" }) { Text(stringResource(R.string.game_restart_no)) }
                    }
                } else {
                    AccentPill(stringResource(R.string.hang_start), { typing = true })
                }
            }
            return@FeatureScaffold
        }
        val tried = guessed.filter { it in 'a'..'z' }.toList().distinct()
        val last = tried.lastOrNull()
        val status = when {
            solved -> "\uD83C\uDF89 " + if (iSet) stringResource(R.string.hang_they_won, her) else stringResource(R.string.hang_you_won)
            lost -> if (iSet) stringResource(R.string.hang_they_lost, her) else stringResource(R.string.hang_you_lost, word)
            iSet && last != null && last in word -> stringResource(R.string.hang_last_hit, her, last.uppercaseChar().toString())
            iSet && last != null -> stringResource(R.string.hang_last_miss, her, last.uppercaseChar().toString())
            iSet -> stringResource(R.string.hang_they_guess, her)
            else -> stringResource(R.string.hang_you_guess)
        }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        status,
                        modifier = Modifier.padding(top = 8.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (myGuessTurn || solved || (iSet && last != null && !over)) LdColors.glow else LdColors.colors.ink,
                    )
                Canvas(Modifier.size(150.dp)) {
                    val ink = Color(0xFFB9B6C9)
                    val w = size.width
                    val sw = 5.dp.toPx()
                    drawLine(ink, Offset(w * 0.1f, w * 0.95f), Offset(w * 0.9f, w * 0.95f), sw, StrokeCap.Round)
                    drawLine(ink, Offset(w * 0.25f, w * 0.95f), Offset(w * 0.25f, w * 0.05f), sw, StrokeCap.Round)
                    drawLine(ink, Offset(w * 0.25f, w * 0.05f), Offset(w * 0.65f, w * 0.05f), sw, StrokeCap.Round)
                    drawLine(ink, Offset(w * 0.65f, w * 0.05f), Offset(w * 0.65f, w * 0.17f), sw, StrokeCap.Round)
                    val body = RedDisc
                    if (wrong >= 1) drawCircle(body, w * 0.07f, Offset(w * 0.65f, w * 0.24f), style = Stroke(sw))
                    if (wrong >= 2) drawLine(body, Offset(w * 0.65f, w * 0.31f), Offset(w * 0.65f, w * 0.55f), sw, StrokeCap.Round)
                    if (wrong >= 3) drawLine(body, Offset(w * 0.65f, w * 0.37f), Offset(w * 0.54f, w * 0.48f), sw, StrokeCap.Round)
                    if (wrong >= 4) drawLine(body, Offset(w * 0.65f, w * 0.37f), Offset(w * 0.76f, w * 0.48f), sw, StrokeCap.Round)
                    if (wrong >= 5) drawLine(body, Offset(w * 0.65f, w * 0.55f), Offset(w * 0.55f, w * 0.72f), sw, StrokeCap.Round)
                    if (wrong >= 6) drawLine(body, Offset(w * 0.65f, w * 0.55f), Offset(w * 0.75f, w * 0.72f), sw, StrokeCap.Round)
                    if (wrong >= 7) {
                        drawLine(body, Offset(w * 0.61f, w * 0.22f), Offset(w * 0.64f, w * 0.25f), sw)
                        drawLine(body, Offset(w * 0.66f, w * 0.22f), Offset(w * 0.69f, w * 0.25f), sw)
                    }
                }
                    HangWord(word, guessed, showAll = iSet || over, over = over, solved = solved)
                    Text(
                        stringResource(R.string.hang_wrong, wrong, HANG_MAX),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LdColors.colors.inkMuted,
                    )
                    if (iSet || over) TriedStrip(tried, word)
                    if (!iSet && !over) {
                        val marks = tried.associateWith { if (it in word) KEY_HIT else KEY_MISS }
                        GameKeyboard(marks, enabled = myGuessTurn, onKey = { guess(it) }, lockUsed = true, missRed = true)
                    }
                    if (over) AccentPill(stringResource(R.string.hang_again), { typing = true })
                    else RestartGameButton({ typing = true })
                    Box(Modifier.height(4.dp))
                }
                GameChatBox("hang", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp))
            }
            if (party) PartyBurst(Modifier.fillMaxSize(), seed = gameId.hashCode())
        }
    }
}

/** The secret word as tiles. Guessed letters pop in green. The setter sees every letter, dimmed until it is guessed. */
@Composable
internal fun HangWord(word: String, guessed: String, showAll: Boolean, over: Boolean, solved: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val gap = 6.dp
        val n = word.length.coerceAtLeast(1)
        val tile = ((maxWidth - gap * (n - 1)) / n).coerceAtMost(46.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (ch in word) {
                val got = ch in guessed
                val scale by animateFloatAsState(if (got) 1f else 0.94f, spring(dampingRatio = 0.4f, stiffness = 400f), label = "hangPop")
                val mod = Modifier.size(tile, tile * 1.2f).graphicsLayer { scaleX = scale; scaleY = scale }
                val fs = (tile.value * 0.55f).sp
                when {
                    got || (over && !solved) -> CandySurface(if (got) CandyGreen else CandyRed, mod, radius = 9.dp) {
                        Text(ch.uppercaseChar().toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = fs)
                    }
                    else -> Box(
                        mod.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (showAll) {
                            Text(ch.uppercaseChar().toString(), color = LdColors.colors.inkMuted, fontWeight = FontWeight.Bold, fontSize = fs)
                        }
                    }
                }
            }
        }
    }
}

/** The letters tried so far: green when in the word, red when not. The newest one is last. */
@Composable
internal fun TriedStrip(tried: List<Char>, word: String) {
    if (tried.isEmpty()) return
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.hang_tried), style = MaterialTheme.typography.labelLarge, color = LdColors.colors.inkMuted)
        for (line in tried.chunked(8)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (ch in line) CandyLetter(ch, if (ch in word) CandyGreen else CandyRed, Modifier.size(36.dp))
            }
        }
    }
}
