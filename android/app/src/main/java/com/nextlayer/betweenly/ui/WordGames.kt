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
import java.time.LocalDate

/*
 * Two word games with the same green and yellow letters.
 *
 * Word Duel ("duel"): each person picks a secret five-letter word, then you take turns guessing the
 * other's word. First to guess it wins. Each phone only ever writes its own record, so the two phones
 * can never overwrite each other. The record whose id equals its round id "r" started the round.
 *
 * Daily Word ("wd"): the same word for both of you each day, six tries each. You see the other's
 * colours, never their letters.
 *
 * DATA-FLOW: the words and guesses, encrypted, to the partner via the relay, like the other games.
 */

private const val WORD_LEN = 5
private const val DUEL_MAX = 10
private const val DAILY_MAX = 6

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
            val bg = when {
                scores != null -> tileColor(scores[i])
                ch != null -> Color.White.copy(alpha = 0.16f)
                else -> Color.White.copy(alpha = 0.06f)
            }
            Box(
                Modifier.size(tile).clip(RoundedCornerShape(8.dp)).background(bg),
                contentAlignment = Alignment.Center,
            ) {
                if (ch != null && !hideLetters) {
                    Text(
                        ch.uppercaseChar().toString(),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = if (tile >= 40.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/** A QWERTY keyboard. Keys take the best colour they have earned in [scored]. */
@Composable
private fun WordKeyboard(scored: List<Pair<String, IntArray>>, enabled: Boolean, onKey: (Char) -> Unit, onDelete: () -> Unit, onEnter: () -> Unit) {
    val best = remember(scored) {
        val m = HashMap<Char, Int>()
        for ((w, s) in scored) for (i in w.indices) m[w[i]] = maxOf(m[w[i]] ?: -1, s.getOrElse(i) { 0 })
        m
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((r, row) in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").withIndex()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (r == 2) Key("⌫", 48.dp, Color.White.copy(alpha = 0.14f), enabled, onDelete)
                for (ch in row) {
                    val s = best[ch]
                    val bg = when (s) {
                        2 -> Green
                        1 -> Yellow
                        0 -> Color.White.copy(alpha = 0.05f)
                        else -> Color.White.copy(alpha = 0.16f)
                    }
                    Key(ch.uppercaseChar().toString(), 30.dp, bg, enabled) { onKey(ch) }
                }
                if (r == 2) Key("↵", 48.dp, LdColors.primary.copy(alpha = 0.7f), enabled, onEnter)
            }
        }
    }
}

@Composable
private fun Key(label: String, width: Dp, bg: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .width(width)
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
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
    // Set when I choose "New game" in the middle of a round: I pick a fresh word and start a new round.
    var restarting by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        GameChat.openKey = "duel"
        onDispose { GameChat.openKey = null }
    }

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
    FeatureScaffold(stringResource(R.string.duel_title), onBack) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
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
                Text(
                    status,
                    modifier = Modifier.padding(top = 8.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (myTurn || (needWord && round != null && !over)) LdColors.glow else LdColors.colors.ink,
                )
                if (myWord.length == WORD_LEN && !over) {
                    Text(stringResource(R.string.duel_your_word, myWord.uppercase()), color = LdColors.colors.inkMuted, style = MaterialTheme.typography.bodyMedium)
                }
                if (needWord) {
                    Text(stringResource(R.string.duel_pick), color = LdColors.colors.inkMuted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    WordRow(draft, null)
                } else if (playing) {
                    Text(stringResource(R.string.duel_your_guesses), color = LdColors.colors.inkMuted, style = MaterialTheme.typography.labelLarge)
                    for (g in myGuesses) WordRow(g, wordScore(g, theirWord), 40.dp)
                    if (myTurn) WordRow(draft, null, 40.dp)
                    if (theirGuesses.isNotEmpty()) {
                        Text(stringResource(R.string.duel_their_guesses, her), color = LdColors.colors.inkMuted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                        for (g in theirGuesses) WordRow(g, wordScore(g, myWord), 30.dp)
                    }
                }
                note?.let { Text(it, color = LdColors.colors.inkMuted, style = MaterialTheme.typography.bodySmall) }
                if (restarting) {
                    TextButton(onClick = { restarting = false; draft = "" }) { Text(stringResource(R.string.game_restart_no)) }
                } else if (round != null && !over) {
                    RestartGameButton({ restarting = true; draft = "" })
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
            GameChatBox("duel", Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp))
        }
    }
}

// ---------------------------------------------------------------- Daily Word

/** Today's word, the same on both phones: one per local calendar day, in a fixed order. */
internal fun dailyAnswer(day: LocalDate): String {
    val n = DAILY_WORDS.size
    val i = ((day.toEpochDay() * 37L) % n + n) % n
    return DAILY_WORDS[i.toInt()]
}

@Composable
fun DailyWordScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("wd")
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val today = remember { LocalDate.now() }
    val day = today.toString()
    val answer = remember(today) { dailyAnswer(today) }
    var local by remember { mutableStateOf<Local?>(null) }
    var draft by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }

    val mineItem = items.firstOrNull { it.mine && it.d.optString("day") == day }
    val myD = when {
        local != null && (mineItem == null || local!!.ts > mineItem.ts) -> local!!.d
        else -> mineItem?.d
    }
    val myId = mineItem?.id ?: local?.id
    val myGuesses = guessList(myD)
    val theirGuesses = guessList(items.firstOrNull { !it.mine && it.d.optString("day") == day }?.d)
    val solved = answer in myGuesses
    val done = solved || myGuesses.size >= DAILY_MAX
    val theySolved = answer in theirGuesses
    val theyDone = theySolved || theirGuesses.size >= DAILY_MAX
    FastInbox(waiting = false)

    fun enter() {
        val g = cleanWord(draft)
        if (done || g.length != WORD_LEN) return
        if (g in myGuesses) {
            note = context.getString(R.string.word_already)
            return
        }
        val id = myId ?: ChatStore.newId()
        val d = JSONObject().put("day", day).put("g", (myGuesses + g).joinToString(","))
        local = Local(id, d, System.currentTimeMillis())
        // Only a finished puzzle pings the other phone, so every guess does not buzz it.
        val finished = g == answer || myGuesses.size + 1 >= DAILY_MAX
        AppScope.scope.launch { Shared.put(context, "wd", id, d, wake = finished) }
        draft = ""
        note = null
    }

    FeatureScaffold(stringResource(R.string.daily_title), onBack) {
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val status = when {
                    solved -> stringResource(R.string.daily_solved, myGuesses.size)
                    done -> stringResource(R.string.daily_failed, answer.uppercase())
                    else -> stringResource(R.string.daily_hint)
                }
                Text(status, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = LdColors.colors.ink)
                for (i in 0 until DAILY_MAX) {
                    val g = myGuesses.getOrNull(i)
                    when {
                        g != null -> WordRow(g, wordScore(g, answer), 44.dp)
                        i == myGuesses.size && !done -> WordRow(draft, null, 44.dp)
                        else -> WordRow("", null, 44.dp)
                    }
                }
                Text(
                    when {
                        theySolved -> stringResource(R.string.daily_they_solved, her, theirGuesses.size)
                        theyDone -> stringResource(R.string.daily_they_failed, her)
                        theirGuesses.isNotEmpty() -> stringResource(R.string.daily_they_playing, her, theirGuesses.size)
                        else -> stringResource(R.string.daily_they_not_yet, her)
                    },
                    color = LdColors.colors.inkMuted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                // Their colours only. Their letters stay hidden until I have finished too.
                for (g in theirGuesses) WordRow(g, wordScore(g, answer), 22.dp, hideLetters = !done)
                note?.let { Text(it, color = LdColors.colors.inkMuted, style = MaterialTheme.typography.bodySmall) }
                Box(Modifier.height(4.dp))
            }
            if (!done) {
                WordKeyboard(
                    scored = myGuesses.map { it to wordScore(it, answer) },
                    enabled = true,
                    onKey = { if (draft.length < WORD_LEN) draft += it },
                    onDelete = { draft = draft.dropLast(1) },
                    onEnter = { enter() },
                )
                Box(Modifier.height(12.dp))
            } else {
                Text(
                    stringResource(R.string.daily_tomorrow),
                    color = LdColors.colors.inkMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
}

/** Everyday five-letter words. Today's word is picked from these. */
private val DAILY_WORDS = arrayOf(
    "about", "above", "actor", "adore", "after", "again", "agree", "alarm", "alive", "angel",
    "anger", "apple", "april", "arrow", "aside", "awake", "award", "baker", "beach", "beard",
    "beast", "begin", "being", "belly", "berry", "birth", "black", "blank", "blaze", "bless",
    "blind", "block", "bloom", "blush", "board", "boost", "brain", "brave", "bread", "break",
    "brick", "bride", "brief", "bring", "broad", "brown", "brush", "build", "bunny", "cabin",
    "cable", "candy", "carry", "catch", "chain", "chair", "charm", "chart", "chase", "cheap",
    "cheek", "cheer", "chess", "chest", "chill", "civic", "claim", "class", "clean", "clear",
    "climb", "clock", "close", "cloud", "coach", "coast", "cocoa", "color", "comet", "coral",
    "couch", "count", "cover", "craft", "crane", "crazy", "cream", "crisp", "crowd", "crown",
    "curly", "cycle", "daily", "dance", "dairy", "dream", "dress", "drink", "drive", "eager",
    "early", "earth", "eight", "elbow", "empty", "enjoy", "equal", "event", "every", "faith",
    "false", "fancy", "feast", "fence", "field", "fight", "final", "flame", "flash", "float",
    "flour", "fluff", "focus", "force", "forty", "frame", "fresh", "front", "frost", "fruit",
    "funny", "giant", "gift", "given", "glass", "globe", "glory", "glove", "grace", "grain",
    "grand", "grape", "grass", "great", "green", "greet", "guess", "guest", "guide", "happy",
    "harsh", "heart", "heavy", "hello", "honey", "horse", "hotel", "house", "human", "humor",
    "ideal", "image", "jelly", "jewel", "joint", "juice", "kiss", "knife", "laugh", "layer",
    "lemon", "level", "light", "lilac", "limit", "lucky", "lunch", "magic", "major", "mango",
    "maple", "march", "match", "maybe", "medal", "melon", "mercy", "metal", "minor", "mirth",
    "model", "money", "month", "moral", "mouse", "mouth", "movie", "music", "night", "noble",
    "noise", "north", "novel", "nurse", "ocean", "offer", "olive", "onion", "orbit", "order",
    "other", "owner", "paint", "panda", "paper", "party", "peace", "peach", "pearl", "phone",
    "photo", "piano", "pilot", "pizza", "place", "plain", "plane", "plant", "plate", "plaza",
    "plush", "poems", "point", "polar", "power", "press", "price", "pride", "prize", "proud",
    "puppy", "queen", "quiet", "quilt", "radio", "raise", "rally", "reach", "ready", "relax",
    "river", "roast", "robin", "rough", "round", "royal", "salad", "sauce", "scarf", "scene",
    "scent", "share", "sheep", "shell", "shine", "shirt", "shore", "short", "shout", "silly",
    "sleep", "slice", "smile", "smoke", "snack", "snake", "solar", "sorry", "sound", "south",
    "space", "spark", "spice", "spoon", "sport", "stage", "stair", "stamp", "stand", "start",
    "steam", "stone", "storm", "story", "sugar", "sunny", "sweet", "swing", "table", "taste",
    "teach", "thank", "think", "tiger", "toast", "today", "tooth", "topic", "touch", "tower",
    "toast", "trace", "train", "treat", "trend", "trust", "truth", "tulip", "uncle", "unity",
    "value", "video", "voice", "waltz", "watch", "water", "whale", "wheat", "while", "white",
    "whole", "woman", "world", "worry", "write", "young", "youth", "zebra",
).filter { it.length == WORD_LEN }.distinct().toTypedArray()
