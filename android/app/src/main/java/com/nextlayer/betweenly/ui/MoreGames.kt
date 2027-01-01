package com.nextlayer.betweenly.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.border
import com.nextlayer.betweenly.GameRules
import com.nextlayer.betweenly.GameStats
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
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

private val RedDisc = Color(0xFFFF5C76)
private val YellowDisc = Color(0xFFFFC857)

private class C4Pending(val id: String?, val board: String, val turn: String, val mark: String, val cols: Int, val rows: Int, val ts: Long)

/**
 * Connect Four with your partner. The one who starts is red. A move syncs as a small sealed record,
 * the same way X and O does, and pings the other phone. The board is 7 by 6 unless the record says
 * otherwise ("c" columns and "r" rows, left out for the old size).
 *
 * DATA-FLOW: the board (up to 56 characters) and whose turn it is, encrypted, to the partner via the relay.
 */
@Composable
fun ConnectFourScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val games by rememberShared("c4")
    val game = games.maxByOrNull { it.ts }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    var pending by remember { mutableStateOf<C4Pending?>(null) }
    var sheet by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        GameChat.openKey = "c4"
        onDispose { GameChat.openKey = null }
    }
    LaunchedEffect(game?.id) {
        val gid = game?.id
        val mine = game?.mine == true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameChat.noteGame(context, "c4", gid, mine, her) }
    }
    LaunchedEffect(games) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameStats.scan(context, "c4") } }

    val p = pending
    val usePending = p != null && p.ts > (game?.ts ?: 0L)
    val cols = if (usePending) p!!.cols else game?.d?.let { GameRules.c4Cols(it) } ?: 7
    val rows = if (usePending) p!!.rows else game?.d?.let { GameRules.c4Rows(it) } ?: 6
    val empty = " ".repeat(cols * rows)
    val board = if (usePending) p!!.board else game?.d?.optString("b", empty)?.padEnd(empty.length, ' ')?.take(empty.length)
    val turn = if (usePending) p!!.turn else game?.d?.optString("t", "R")
    val myMark = if (usePending) p!!.mark else game?.let { if (it.mine) "R" else "Y" }
    val gameId = if (usePending) p!!.id else game?.id
    val win = board?.let { GameRules.lineOf(it, cols, rows, 4) }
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
        val preset = GameOptions.c4Preset(context)
        val c = GameOptions.C4_COLS[preset]
        val r = GameOptions.C4_ROWS[preset]
        val blank = " ".repeat(c * r)
        pending = C4Pending(null, blank, "R", "R", c, r, now)
        val d = JSONObject().put("b", blank).put("t", "R")
        // Left out for the old 7 by 6, so a partner on an older build still reads the game.
        if (c != 7 || r != 6) d.put("c", c).put("r", r)
        AppScope.scope.launch { Shared.put(context, "c4", null, d, wake = true) }
    }

    GameShell("c4", stringResource(R.string.c4_title), onBack, onSettings = { sheet = true }) {
        if (board == null || turn == null || myMark == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.c4_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GameInk,
                )
                GameButton(stringResource(R.string.c4_start), { sheet = true }, Modifier.fillMaxWidth(0.8f), height = 60.dp, fontSize = 20.sp)
            }
        } else {
            val myTurn = !over && turn == myMark
            val iWon = win != null && board[win[0]].toString() == myMark
            val status = when {
                win != null -> if (iWon) stringResource(R.string.c4_you_won) else stringResource(R.string.c4_they_won, her)
                full -> stringResource(R.string.c4_draw)
                myTurn -> stringResource(R.string.c4_your_turn)
                else -> stringResource(R.string.c4_their_turn, her)
            }
            val tone = when {
                over && iWon -> BannerTone.Win
                over && win != null -> BannerTone.Lose
                over -> BannerTone.Wait
                myTurn -> BannerTone.Mine
                else -> BannerTone.Wait
            }
            fun drop(col: Int) {
                if (!myTurn) return
                var row = -1
                for (r in rows - 1 downTo 0) if (board[r * cols + col] == ' ') {
                    row = r
                    break
                }
                if (row < 0) return
                val nb = StringBuilder(board).also { it.setCharAt(row * cols + col, myMark[0]) }.toString()
                val next = if (myMark == "R") "Y" else "R"
                pending = C4Pending(gameId, nb, next, myMark, cols, rows, System.currentTimeMillis())
                val d = JSONObject().put("b", nb).put("t", next)
                if (cols != 7 || rows != 6) d.put("c", cols).put("r", rows)
                val id = gameId
                AppScope.scope.launch { Shared.put(context, "c4", id, d, wake = true) }
            }
            BoardPage(cols / rows.toFloat(), board = { m ->
                val cd = stringResource(R.string.c4_board_cd)
                val wins = win?.toSet() ?: emptySet()
                Canvas(
                    m
                        .semantics { contentDescription = cd }
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xFF6B1F42))
                        .pointerInput(myTurn, board, cols) {
                            detectTapGestures { at ->
                                val col = (at.x / (size.width / cols.toFloat())).toInt().coerceIn(0, cols - 1)
                                drop(col)
                            }
                        },
                ) {
                    val cell = size.width / cols
                    for (r in 0 until rows) for (c in 0 until cols) {
                        val ch = board[r * cols + c]
                        val center = Offset(c * cell + cell / 2f, r * cell + cell / 2f)
                        val color = when (ch) {
                            'R' -> RedDisc
                            'Y' -> YellowDisc
                            else -> Color(0xFF2A0A18)
                        }
                        drawCircle(Color(0x44FFFFFF), cell * 0.41f, center + Offset(0f, cell * 0.02f))
                        drawCircle(color, cell * 0.38f, center)
                        if (ch != ' ') drawCircle(Color.White.copy(alpha = 0.28f), cell * 0.2f, center + Offset(-cell * 0.09f, -cell * 0.1f))
                        if ((r * cols + c) in wins) {
                            drawCircle(Color.White, cell * 0.38f, center, style = Stroke(width = cell * 0.08f))
                        }
                    }
                }
            }, top = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    DiscKey(RedDisc, if (myMark == "R") stringResource(R.string.you) else her, Modifier.weight(1f), active = turn == "R" && !over)
                    DiscKey(YellowDisc, if (myMark == "Y") stringResource(R.string.you) else her, Modifier.weight(1f), active = turn == "Y" && !over)
                }
                GameBanner(status, tone)
            }, bottom = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    GameButton(stringResource(R.string.game_new_game), { sheet = true }, Modifier.fillMaxWidth(0.7f), candy = if (over) CandyCrimson else CandyWine)
                }
            })
        }
    }
    if (sheet) {
        GameOptionsSheet("c4", inProgress = board != null && !over, onStart = { sheet = false; newGame() }, onDismiss = { sheet = false })
    }
}

/** A coloured disc and whose it is, glowing while it is that colour's turn. */
@Composable
private fun DiscKey(color: Color, name: String, modifier: Modifier, active: Boolean) {
    Row(
        modifier
            .gamePanel(RoundedCornerShape(16.dp))
            .border(2.dp, if (active) color else Color.Transparent, RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(26.dp).background(color, androidx.compose.foundation.shape.CircleShape))
        Text(name, color = GameInk, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private val HANG_MAX = GameRules.HANG_MAX

private class HangPending(val id: String?, val word: String, val guessed: String, val ts: Long)

private val BalloonAt = listOf(0.26f to 0.27f, 0.74f to 0.27f, 0.42f to 0.15f, 0.58f to 0.15f, 0.36f to 0.36f, 0.64f to 0.36f)

/**
 * One bear on a swing under six heart balloons. Every wrong letter pops one and the bear sinks a little; with
 * none left it lands softly on the ground. Solving the word lets it float up. Moves only when something happened.
 */
@Composable
private fun HangPicture(wrong: Int, win: Boolean, modifier: Modifier = Modifier) {
    val left = (HANG_MAX - wrong).coerceIn(0, HANG_MAX)
    val drop by animateFloatAsState(
        if (win) -0.05f else if (left == 0) 0.17f else wrong * 0.017f,
        if (left == 0) spring(dampingRatio = 0.45f, stiffness = 120f) else spring(dampingRatio = 0.4f, stiffness = 90f),
        label = "bearDrop",
    )
    val sway = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(wrong, win) {
        if (Motion.enabled) {
            sway.snapTo(if (win) 5f else 7f)
            sway.animateTo(0f, spring(dampingRatio = 0.16f, stiffness = 60f))
        }
    }
    // The last balloon in the list pops first, so the bunch thins out from the bottom.
    val alive = BalloonAt.indices.map { i ->
        animateFloatAsState(if (i < left) 1f else 0f, Motion.tween(if (i < left) 260 else 200), label = "balloon")
    }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(24.dp)).background(Brush.verticalGradient(listOf(Color(0xFF241036), Color(0xFF6B2148), Color(0xFFB8506A))))) {
        val w = maxWidth
        val h = maxHeight
        val balloon = h * 0.27f
        val bear = h * 0.44f
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 22) {
                val x = ((i * 73) % 100) / 100f * size.width
                val y = ((i * 41) % 60) / 100f * size.height
                drawCircle(Color.White.copy(alpha = 0.25f + (i % 4) * 0.12f), (1f + i % 3 * 0.5f).dp.toPx(), Offset(x, y))
            }
            drawOval(Color(0xFF3A0F20), Offset(-size.width * 0.15f, size.height * 0.9f), androidx.compose.ui.geometry.Size(size.width * 1.3f, size.height * 0.4f))
            val shade = (0.35f + drop * 3f).coerceIn(0.1f, 0.9f)
            drawOval(Color.Black.copy(alpha = shade * 0.5f), Offset(size.width / 2 - 46.dp.toPx() * shade, size.height * 0.94f), androidx.compose.ui.geometry.Size(92.dp.toPx() * shade, 9.dp.toPx()))
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationY = drop * size.height
                rotationZ = sway.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.1f)
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val hold = Offset(size.width / 2, size.height * 0.52f)
                BalloonAt.forEachIndexed { i, (x, y) ->
                    val a = alive[i].value
                    if (a > 0.02f) {
                        val from = Offset(size.width / 2 + (x - 0.5f) * size.height * 1.05f, y * size.height + balloon.toPx() * 0.46f)
                        drawLine(Color(0xFFE9B872).copy(alpha = a * 0.9f), from, hold, 1.5.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
            BalloonAt.forEachIndexed { i, (x, y) ->
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(R.drawable.hang_balloon), null,
                    Modifier.offset(x = w / 2 + h * 1.05f * (x - 0.5f) - balloon / 2, y = h * y - balloon / 2).size(balloon).graphicsLayer {
                        val a = alive[i].value
                        // Popping: it swells and is gone.
                        val s = if (i < left) a else 1f + (1f - a) * 0.5f
                        scaleX = s; scaleY = s; alpha = a
                    },
                )
            }
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.hang_bear), null,
                Modifier.align(Alignment.TopCenter).offset(y = h * 0.37f).size(bear),
            )
        }
    }
}

/**
 * Hangman with your partner. The one who starts picks a secret word, the other guesses letters.
 * Either of you can start a new round by picking a word. Six wrong guesses lose.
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
    var sheet by remember { mutableStateOf(false) }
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
    LaunchedEffect(games) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameStats.scan(context, "hang") } }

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

    GameShell("hang", stringResource(R.string.hang_title), onBack, onSettings = { sheet = true }) {
        if (word.isEmpty() || typing) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                // With the keyboard up the bear steps aside, so the word and the button always fit.
                if (!rememberKeyboardUp()) HangPicture(0, win = false, modifier = Modifier.fillMaxWidth().height(if (isWide()) 110.dp else 230.dp))
                Text(
                    stringResource(R.string.hang_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GameInk,
                )
                if (typing || word.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .gamePanel(RoundedCornerShape(20.dp))
                            .padding(18.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.lowercase().filter { c -> c in 'a'..'z' }.take(16) },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.headlineSmall.copy(color = GameInk, textAlign = TextAlign.Center, letterSpacing = 4.sp),
                            cursorBrush = SolidColor(Color(0xFFFFC857)),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (draft.isEmpty()) {
                            Text(
                                stringResource(R.string.hang_word_hint),
                                modifier = Modifier.align(Alignment.Center),
                                color = GameInkMuted,
                            )
                        }
                    }
                    GameButton(stringResource(R.string.hang_set), { sendWord(draft) }, Modifier.fillMaxWidth(), enabled = draft.length >= 2, height = 58.dp)
                    if (word.isNotEmpty()) {
                        TextButton(onClick = { typing = false; draft = "" }) { Text(stringResource(R.string.game_restart_no), color = GameInk) }
                    }
                } else {
                    GameButton(stringResource(R.string.hang_start), { typing = true }, Modifier.fillMaxWidth(0.8f), height = 60.dp, fontSize = 20.sp)
                }
            }
            return@GameShell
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
        val tone = when {
            solved -> if (iSet) BannerTone.Lose else BannerTone.Win
            lost -> if (iSet) BannerTone.Win else BannerTone.Lose
            myGuessTurn -> BannerTone.Mine
            else -> BannerTone.Wait
        }
        val sub = when {
            over -> null
            iSet -> stringResource(R.string.hang_you_set, her)
            else -> stringResource(R.string.hang_you_pick, her)
        }
        Box(Modifier.fillMaxSize()) {
            val picture: @Composable (Modifier) -> Unit = { m ->
                Box(m) {
                    HangPicture(wrong, win = solved, modifier = Modifier.fillMaxSize())
                    if (!over) {
                        Text(
                            androidx.compose.ui.res.pluralStringResource(R.plurals.hang_left, HANG_MAX - wrong, HANG_MAX - wrong),
                            Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0x99200A16), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            val word2: @Composable () -> Unit = {
                Text(
                    if (iSet) stringResource(R.string.hang_your_word_label) else stringResource(R.string.hang_their_word_label),
                    color = GameInkMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.sp,
                )
                HangWord(word, guessed, showAll = iSet || over, over = over, solved = solved)
                if (iSet || over) TriedStrip(tried, word)
                if (!iSet && !over) {
                    val marks = tried.associateWith { if (it in word) KEY_HIT else KEY_MISS }
                    GameKeyboard(marks, enabled = myGuessTurn, onKey = { guess(it) }, lockUsed = true, missRed = true)
                }
                // While a round is on, a new one starts from the cog, so the letters are the only thing to press.
                if (over) GameButton(stringResource(R.string.hang_again), { typing = true }, Modifier.fillMaxWidth(), height = 60.dp, fontSize = 20.sp)
            }
            if (isWide()) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    picture(Modifier.weight(0.75f).fillMaxHeight())
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        GameBanner(status, tone, sub = sub)
                        word2()
                    }
                }
            } else Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GameBanner(status, tone, sub = sub)
                picture(Modifier.fillMaxWidth().height(286.dp))
                word2()
                Box(Modifier.height(12.dp))
            }
            if (party) PartyBurst(Modifier.fillMaxSize(), seed = gameId.hashCode())
        }
    }
    if (sheet) {
        GameOptionsSheet("hang", inProgress = word.isNotEmpty() && !over, onStart = { sheet = false; typing = true }, onDismiss = { sheet = false })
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
                            Text(ch.uppercaseChar().toString(), color = GameInkMuted, fontWeight = FontWeight.Bold, fontSize = fs)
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
        Text(stringResource(R.string.hang_tried), style = MaterialTheme.typography.labelLarge, color = GameInkMuted)
        for (line in tried.chunked(8)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (ch in line) CandyLetter(ch, if (ch in word) CandyGreen else CandyRed, Modifier.size(36.dp))
            }
        }
    }
}
