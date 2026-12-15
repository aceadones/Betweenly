package com.nextlayer.betweenly.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.nextlayer.betweenly.GameRules
import com.nextlayer.betweenly.GameStats
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Dots and Boxes with your partner on a 4 by 4 grid of boxes. Take turns drawing one line between two
 * dots. Close the fourth side of a box and it is yours, and you go again. Most boxes wins.
 * The person who starts is X. Moves sync like X and O: small encrypted records, nothing else.
 *
 * DATA-FLOW: the line and box letters (about 60 characters) and whose turn it is, encrypted, to the
 * partner via the relay. Same path as X and O.
 */
private fun blankLen(n: Int) = Triple((n + 1) * n, n * (n + 1), n * n)

/** One state of a game: [n] boxes a side, horizontal lines, vertical lines, box owners, and whose turn. */
private class Dab(val n: Int, val h: String, val v: String, val b: String, val turn: String)

private fun blankDab(n: Int): Dab {
    val (hl, vl, bl) = blankLen(n)
    return Dab(n, " ".repeat(hl), " ".repeat(vl), " ".repeat(bl), "X")
}

private class DabPending(val id: String?, val dab: Dab, val mark: String, val ts: Long)

/** A record without "n" is the old 4 by 4 game. */
private fun parseDab(d: JSONObject): Dab {
    val n = GameRules.dabSize(d)
    val (hl, vl, bl) = blankLen(n)
    return Dab(
        n = n,
        h = d.optString("h").padEnd(hl, ' ').take(hl),
        v = d.optString("v").padEnd(vl, ' ').take(vl),
        b = d.optString("b").padEnd(bl, ' ').take(bl),
        turn = d.optString("t", "X"),
    )
}

// "n" is left out for the old 4 by 4, so a partner on an older build still reads the game.
private fun Dab.toJson(): JSONObject = JSONObject().put("h", h).put("v", v).put("b", b).put("t", turn).also { if (n != 4) it.put("n", n) }

private fun Dab.boxCount(mark: Char): Int = b.count { it == mark }

private fun Dab.over(): Boolean = b.none { it == ' ' }

private fun Dab.boxDone(r: Int, c: Int, h: String = this.h, v: String = this.v): Boolean =
    h[r * n + c] != ' ' && h[(r + 1) * n + c] != ' ' && v[r * (n + 1) + c] != ' ' && v[r * (n + 1) + c + 1] != ' '

/** Draws one line for [mark]. Closing a box gives it to [mark] and keeps the turn. */
private fun Dab.play(horizontal: Boolean, index: Int, mark: Char): Dab {
    val nh = StringBuilder(h)
    val nv = StringBuilder(v)
    if (horizontal) nh.setCharAt(index, mark) else nv.setCharAt(index, mark)
    val hs = nh.toString()
    val vs = nv.toString()
    val nb = StringBuilder(b)
    var closed = 0
    for (r in 0 until n) for (c in 0 until n) {
        if (nb[r * n + c] == ' ' && boxDone(r, c, hs, vs)) {
            nb.setCharAt(r * n + c, mark)
            closed++
        }
    }
    val next = if (closed > 0) mark.toString() else if (mark == 'X') "O" else "X"
    return Dab(n, hs, vs, nb.toString(), next)
}

@Composable
fun DotsBoxesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val games by rememberShared("dab")
    val game = games.maxByOrNull { it.ts }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val storeRev by Store.changes.collectAsState()
    var pending by remember { mutableStateOf<DabPending?>(null) }
    var sheet by remember { mutableStateOf(false) }
    val chatLines by GameChat.lines(context, "dab").collectAsState()

    DisposableEffect(Unit) {
        GameChat.openKey = "dab"
        onDispose { GameChat.openKey = null }
    }
    // A new game, started by either of you, leaves a small centred bubble in the game chat.
    LaunchedEffect(game?.id) { GameChat.noteGame(context, "dab", game?.id, game?.mine == true, her) }
    LaunchedEffect(games) { withContext(Dispatchers.IO) { GameStats.scan(context, "dab") } }

    val p = pending
    val usePending = p != null && p.ts > (game?.ts ?: 0L)
    val state = if (usePending) p!!.dab else game?.let { parseDab(it.d) }
    val myMark = if (usePending) p!!.mark else game?.let { if (it.mine) "X" else "O" }
    val gameId = if (usePending) p!!.id else game?.id
    val over = state?.over() == true
    val partnerTurn = state != null && !over && myMark != null && state.turn != myMark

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
        val fresh = blankDab(GameOptions.dabSize(context))
        pending = DabPending(null, fresh, "X", System.currentTimeMillis())
        AppScope.scope.launch { Shared.put(context, "dab", null, fresh.toJson(), wake = true) }
    }

    GameShell("dab", stringResource(R.string.dab_title), onBack, onSettings = { sheet = true }) {
        if (state == null || myMark == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                Text(
                    stringResource(R.string.dab_empty),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = GameInk,
                )
                GameButton(stringResource(R.string.xo_start), { sheet = true }, Modifier.fillMaxWidth(0.8f), height = 60.dp, fontSize = 20.sp)
            }
        } else {
            val myTurn = !over && state.turn == myMark
            val mine = state.boxCount(myMark[0])
            val herMark = if (myMark == "X") 'O' else 'X'
            val theirs = state.boxCount(herMark)
            val status = when {
                over && mine > theirs -> stringResource(R.string.xo_you_won)
                over && theirs > mine -> stringResource(R.string.xo_they_won, her)
                over -> stringResource(R.string.xo_draw)
                myTurn -> stringResource(R.string.dab_your_turn)
                else -> stringResource(R.string.xo_their_turn, her)
            }
            val tone = when {
                over && mine > theirs -> BannerTone.Win
                over && theirs > mine -> BannerTone.Lose
                over -> BannerTone.Wait
                myTurn -> BannerTone.Mine
                else -> BannerTone.Wait
            }
            val onLine = { horizontal: Boolean, index: Int ->
                if (myTurn) {
                    val next = state.play(horizontal, index, myMark[0])
                    pending = DabPending(gameId, next, myMark, System.currentTimeMillis())
                    val id = gameId
                    AppScope.scope.launch { Shared.put(context, "dab", id, next.toJson(), wake = true) }
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PlayerChip(
                        name = me,
                        score = mine,
                        mark = myMark[0],
                        active = myTurn,
                        avatarRev = storeRev,
                        load = { Store.myAvatar(context) },
                        modifier = Modifier.weight(1f),
                    )
                    PlayerChip(
                        name = her,
                        score = theirs,
                        mark = herMark,
                        active = partnerTurn,
                        avatarRev = storeRev,
                        load = { Store.partnerAvatar(context) },
                        modifier = Modifier.weight(1f),
                    )
                }
                GameBanner(status, tone)
                val boardCd = stringResource(R.string.dab_board_cd)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .semantics { contentDescription = boardCd }
                        .gamePanel(RoundedCornerShape(24.dp))
                        .padding(12.dp),
                ) {
                    DabBoard(state, myTurn, myMark[0], onLine, Modifier.fillMaxSize())
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    GameButton(stringResource(R.string.game_new_game), { sheet = true }, Modifier.fillMaxWidth(0.7f), candy = if (over) CandyCrimson else CandyWine)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    if (sheet) {
        GameOptionsSheet("dab", inProgress = state != null && !over, onStart = { sheet = false; newGame() }, onDismiss = { sheet = false })
    }
}

/** The dots, the lines drawn so far, the claimed boxes. Tap near a line to draw it. */
@Composable
private fun DabBoard(state: Dab, myTurn: Boolean, myMark: Char, onLine: (Boolean, Int) -> Unit, modifier: Modifier) {
    val stateNow = rememberUpdatedState(state)
    val turnNow = rememberUpdatedState(myTurn)
    val tap = rememberUpdatedState(onLine)
    val n = state.n
    Canvas(
        modifier.pointerInput(Unit) {
            detectTapGestures { off ->
                if (!turnNow.value) return@detectTapGestures
                val n = stateNow.value.n
                val pad = size.width * 0.06f
                val step = (size.width - pad * 2f) / n
                var best = Float.MAX_VALUE
                var bestH = true
                var bestIdx = -1
                val st = stateNow.value
                for (r in 0..n) for (c in 0 until n) {
                    if (st.h[r * n + c] != ' ') continue
                    val mx = pad + (c + 0.5f) * step
                    val my = pad + r * step
                    val d = (off.x - mx) * (off.x - mx) + (off.y - my) * (off.y - my)
                    if (d < best) { best = d; bestH = true; bestIdx = r * n + c }
                }
                for (r in 0 until n) for (c in 0..n) {
                    if (st.v[r * (n + 1) + c] != ' ') continue
                    val mx = pad + c * step
                    val my = pad + (r + 0.5f) * step
                    val d = (off.x - mx) * (off.x - mx) + (off.y - my) * (off.y - my)
                    if (d < best) { best = d; bestH = false; bestIdx = r * (n + 1) + c }
                }
                val limit = step * 0.5f
                if (bestIdx >= 0 && best <= limit * limit) tap.value(bestH, bestIdx)
            }
        },
    ) {
        val pad = size.width * 0.06f
        val step = (size.width - pad * 2f) / n
        fun dot(r: Int, c: Int) = Offset(pad + c * step, pad + r * step)
        // Claimed boxes first, so lines sit on top.
        for (r in 0 until n) for (c in 0 until n) {
            val owner = state.b[r * n + c]
            if (owner == ' ') continue
            val col = markColor(owner)
            val tl = dot(r, c)
            drawRect(col.copy(alpha = 0.20f), tl + Offset(step * 0.08f, step * 0.08f), androidx.compose.ui.geometry.Size(step * 0.84f, step * 0.84f))
            val center = Offset(tl.x + step / 2f, tl.y + step / 2f)
            if (owner == 'X') drawX(center, step * 0.17f, step, 1f, col) else drawO(center, step * 0.18f, step, 1f, col)
        }
        // Lines. Empty ones are faint; drawn ones glow in their owner's colour.
        fun segment(a: Offset, b: Offset, mark: Char) {
            if (mark == ' ') {
                drawLine(Color.White.copy(alpha = 0.10f), a, b, step * 0.05f, StrokeCap.Round)
            } else {
                val col = markColor(mark)
                drawLine(col.copy(alpha = 0.18f), a, b, step * 0.15f, StrokeCap.Round)
                drawLine(col.copy(alpha = 0.40f), a, b, step * 0.09f, StrokeCap.Round)
                drawLine(col, a, b, step * 0.05f, StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.6f), a, b, step * 0.018f, StrokeCap.Round)
            }
        }
        for (r in 0..n) for (c in 0 until n) segment(dot(r, c), dot(r, c + 1), state.h[r * n + c])
        for (r in 0 until n) for (c in 0..n) segment(dot(r, c), dot(r + 1, c), state.v[r * (n + 1) + c])
        for (r in 0..n) for (c in 0..n) {
            drawCircle(Color.White.copy(alpha = 0.18f), step * 0.10f, dot(r, c))
            drawCircle(Color.White.copy(alpha = 0.92f), step * 0.055f, dot(r, c))
        }
    }
}
