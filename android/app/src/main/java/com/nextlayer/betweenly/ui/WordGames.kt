package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.GameStats
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.GameChat
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Word Duel ("duel"): each person picks a secret five-letter word, then you take turns guessing the
 * other's word. First to guess it wins. Each phone only ever writes its own record, so the two phones
 * can never overwrite each other. The record whose id equals its round id "r" started the round.
 * (Daily Word, "wd", was removed. Old "wd" records are simply ignored.)
 *
 * DATA-FLOW: the words and guesses, encrypted, to the partner via the relay, like the other games.
 */

private const val WORD_LEN = 5
private const val DUEL_MAX = 10

private val Green = Color(0xFF3DBE6B)
private val Yellow = Color(0xFFE8B931)
private val Grey = Color(0xFF5B5868)

/** 2 = right letter in the right place, 1 = in the word elsewhere, 0 = not in the word. Repeated letters count once each. */
internal fun wordScore(guess: String, answer: String): IntArray {
    val out = IntArray(WORD_LEN)
    if (guess.length != WORD_LEN || answer.length != WORD_LEN) return out
    val left = IntArray(26)
    for (i in 0 until WORD_LEN) {
        if (guess[i] == answer[i]) out[i] = 2 else left[answer[i] - 'a']++
    }
    for (i in 0 until WORD_LEN) {
        if (out[i] == 2) continue
        val k = guess[i] - 'a'
        if (k in 0..25 && left[k] > 0) {
            out[i] = 1
            left[k]--
        }
    }
    return out
}

private fun cleanWord(s: String): String = s.lowercase().filter { it in 'a'..'z' }.take(WORD_LEN)

private fun guessList(d: JSONObject?): List<String> =
    d?.optString("g", "").orEmpty().split(",").map { cleanWord(it) }.filter { it.length == WORD_LEN }

private fun tileColor(score: Int): Color = when (score) {
    2 -> Green
    1 -> Yellow
    else -> Grey
}

@Composable
private fun WordRow(word: String, scores: IntArray?, tile: Dp = 46.dp, hideLetters: Boolean = false) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 0 until WORD_LEN) {
            val ch = word.getOrNull(i)
            val letter: @Composable () -> Unit = {
                if (ch != null && !hideLetters) {
                    Text(
                        ch.uppercaseChar().toString(),
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        style = if (tile >= 40.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelMedium,
                    )
                }
            }
            if (scores != null) {
                CandySurface(candyForScore(scores[i]), Modifier.size(tile), radius = 9.dp, depth = if (tile >= 40.dp) 4.dp else 3.dp) { letter() }
            } else {
                Box(
                    Modifier.size(tile).clip(RoundedCornerShape(9.dp))
                        .background(if (ch != null) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f)),
                    contentAlignment = Alignment.Center,
                ) { letter() }
            }
        }
    }
}

/** The word games' keyboard: colourful 3D keys, centred. Keys take the best colour they have earned in [scored]. */
@Composable
private fun WordKeyboard(scored: List<Pair<String, IntArray>>, enabled: Boolean, onKey: (Char) -> Unit, onDelete: () -> Unit, onEnter: () -> Unit) {
    val best = remember(scored) {
        val m = HashMap<Char, Int>()
        for ((w, s) in scored) for (i in w.indices) m[w[i]] = maxOf(m[w[i]] ?: -1, s.getOrElse(i) { 0 })
        m
    }
    GameKeyboard(marks = best, enabled = enabled, onKey = onKey, onDelete = onDelete, onEnter = onEnter)
}

/** Pulls the inbox while a game screen is open: every second while the other person's move is awaited. */
@Composable
private fun FastInbox(waiting: Boolean) {
    val context = LocalContext.current
    val wait = rememberUpdatedState(waiting)
    LaunchedEffect(Unit) {
        while (isActive) {
            try {
                // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                Inbox.process(context)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(if (wait.value) 1_000L else 4_000L)
        }
    }
}

/** A locally written record, shown until the synced copy catches up. */
private class Local(val id: String, val d: JSONObject, val ts: Long)

private fun SharedItem.withLocal(local: Local?): JSONObject = if (local != null && local.id == id && local.ts > ts) local.d else d

// ---------------------------------------------------------------- Word Duel

@Composable
fun WordDuelScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("duel")
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    var local by remember { mutableStateOf<Local?>(null) }
    var draft by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var sheet by remember { mutableStateOf(false) }
    // Set when I choose "New game" in the middle of a round: I pick a fresh word and start a new round.
    var restarting by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        GameChat.openKey = "duel"
        onDispose { GameChat.openKey = null }
    }
    LaunchedEffect(items) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameStats.scan(context, "duel") } }

    // Records as seen now, with my newest local write in place of its synced copy.
    val records: List<Pair<SharedItem, JSONObject>> = remember(items, local) {
        val l = local
        val list = items.map { it to it.withLocal(l) }.toMutableList()
        if (l != null && list.none { it.first.id == l.id }) {
            list.add(SharedItem(l.id, l.ts, true, l.d) to l.d)
        }
        list
    }
    val starter = records.filter { (it, d) -> d.optString("r") == it.id }.maxByOrNull { it.first.ts }
    val round = starter?.first?.id
    val mine = records.firstOrNull { (it, d) -> it.mine && d.optString("r") == round }
    val theirs = records.firstOrNull { (it, d) -> !it.mine && d.optString("r") == round }
    val myWord = mine?.second?.optString("w").orEmpty()
    val theirWord = theirs?.second?.optString("w").orEmpty()
    val myGuesses = guessList(mine?.second)
    val theirGuesses = guessList(theirs?.second)
    val iStarted = starter?.first?.mine == true
    val playing = myWord.length == WORD_LEN && theirWord.length == WORD_LEN
    val iWon = playing && theirWord in myGuesses
    val theyWon = playing && myWord in theirGuesses
    val outOfTries = playing && myGuesses.size >= DUEL_MAX && theirGuesses.size >= DUEL_MAX
    val over = iWon || theyWon || outOfTries
    val myTurn = playing && !over && myGuesses.size < DUEL_MAX &&
        (if (iStarted) myGuesses.size <= theirGuesses.size else myGuesses.size < theirGuesses.size || theirGuesses.size >= DUEL_MAX)
    FastInbox(waiting = round != null && !over && !myTurn)

    fun write(id: String, d: JSONObject) {
        val now = System.currentTimeMillis()
        local = Local(id, d, now)
        AppScope.scope.launch { Shared.put(context, "duel", id, d, wake = true) }
    }

    /** Starts a round, or joins the one the other person started. */
    fun setWord() {
        val w = cleanWord(draft)
        if (w.length != WORD_LEN) return
        val joining = !restarting && round != null && mine == null && !iStarted && !over
        if (joining) {
            write(ChatStore.newId(), JSONObject().put("r", round).put("w", w).put("g", ""))
        } else {
            val id = ChatStore.newId()
            write(id, JSONObject().put("r", id).put("w", w).put("g", ""))
        }
        draft = ""
        restarting = false
    }

    fun guess() {
        val g = cleanWord(draft)
        val rec = mine ?: return
        if (!myTurn || g.length != WORD_LEN) return
        if (g in myGuesses) {
            note = context.getString(R.string.word_already)
            return
        }
        val next = (myGuesses + g).joinToString(",")
        write(rec.first.id, JSONObject(rec.second.toString()).put("g", next))
        draft = ""
        note = null
    }

    val needWord = restarting || round == null || over || (mine == null && !iStarted)
    GameShell("duel", stringResource(R.string.duel_title), onBack, onSettings = { sheet = true }) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val status = when {
                    round == null || restarting -> stringResource(R.string.duel_empty)
                    iWon -> stringResource(R.string.duel_you_won, theirWord.uppercase())
                    theyWon -> stringResource(R.string.duel_they_won, her, theirWord.uppercase())
                    outOfTries -> stringResource(R.string.duel_nobody, theirWord.uppercase())
                    mine == null && !iStarted -> stringResource(R.string.duel_join, her)
                    theirs == null -> stringResource(R.string.duel_waiting, her)
                    myTurn -> stringResource(R.string.duel_your_turn)
                    else -> stringResource(R.string.duel_their_turn, her)
                }
                val tone = when {
                    iWon -> BannerTone.Win
                    theyWon -> BannerTone.Lose
                    outOfTries -> BannerTone.Wait
                    myTurn || (needWord && round != null && !over) -> BannerTone.Mine
                    else -> BannerTone.Wait
                }
                if (round != null && !restarting || over) {
                    GameBanner(status, tone)
                } else {
                    Text(status, color = GameInk, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp))
                }
                if (needWord) {
                    if (!over) {
                        WordPanel(stringResource(R.string.duel_label_yours)) {
                            Text(stringResource(R.string.duel_pick), color = GameInkMuted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            WordRow(draft, null, 48.dp)
                        }
                    }
                } else if (playing) {
                    // Their word: hidden until the round ends. My guesses at it, with colours.
                    WordPanel(stringResource(R.string.duel_label_theirs), accent = true) {
                        Text(
                            if (over) theirWord.uppercase() else stringResource(R.string.duel_hidden),
                            color = GameInkMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(stringResource(R.string.duel_your_guesses), color = GameInkMuted, style = MaterialTheme.typography.labelLarge)
                        for (g in myGuesses) WordRow(g, wordScore(g, theirWord), 40.dp)
                        if (myTurn) WordRow(draft, null, 40.dp)
                    }
                    // My word, always visible to me, and how close they are to it.
                    WordPanel(stringResource(R.string.duel_label_yours)) {
                        WordRow(myWord, IntArray(WORD_LEN) { 3 }, 40.dp)
                        if (theirGuesses.isNotEmpty()) {
                            Text(stringResource(R.string.duel_their_guesses, her), color = GameInkMuted, style = MaterialTheme.typography.labelLarge)
                            for (g in theirGuesses) WordRow(g, wordScore(g, myWord), 30.dp)
                        } else if (!over) {
                            Text(stringResource(R.string.duel_their_turn, her), color = GameInkMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (myWord.length == WORD_LEN) {
                    WordPanel(stringResource(R.string.duel_label_yours)) {
                        WordRow(myWord, IntArray(WORD_LEN) { 3 }, 44.dp)
                    }
                }
                note?.let { Text(it, color = GameInkMuted, style = MaterialTheme.typography.bodySmall) }
                if (restarting) {
                    TextButton(onClick = { restarting = false; draft = "" }) { Text(stringResource(R.string.game_restart_no), color = GameInk) }
                } else if (round != null) {
                    GameButton(stringResource(R.string.game_new_game), { sheet = true }, Modifier.fillMaxWidth(0.7f), candy = if (over) CandyCrimson else CandyWine)
                }
                Box(Modifier.height(4.dp))
            }
            val canType = needWord || myTurn
            if (canType) {
                WordKeyboard(
                    scored = myGuesses.map { it to wordScore(it, theirWord) }.takeIf { playing && !needWord }.orEmpty(),
                    enabled = true,
                    onKey = { if (draft.length < WORD_LEN) draft += it },
                    onDelete = { draft = draft.dropLast(1) },
                    onEnter = { if (needWord) setWord() else guess() },
                )
            }
        }
    }
    if (sheet) {
        GameOptionsSheet(
            "duel",
            inProgress = round != null && !over,
            onStart = { sheet = false; restarting = true; draft = "" },
            onDismiss = { sheet = false },
        )
    }
}

/** A dark panel with a small label on top: "YOUR WORD" or "THEIR WORD". */
@Composable
private fun WordPanel(label: String, accent: Boolean = false, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().gamePanel(RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            color = if (accent) Color(0xFFFFC857) else GameInkMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 2.sp,
        )
        content()
    }
}
