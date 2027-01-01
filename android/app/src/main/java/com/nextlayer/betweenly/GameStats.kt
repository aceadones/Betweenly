package com.nextlayer.betweenly

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/**
 * Board rules shared by the game screens and the score keeper, so both agree on what "won" means.
 * Pure functions, no storage, no network.
 */
object GameRules {
    const val HANG_MAX = 6
    const val WORD_LEN = 5
    const val DUEL_MAX = 10

    /** X and O board side: 3 to 6. A record without "n" is the old 3 by 3 board. */
    fun xoSize(d: JSONObject): Int = d.optInt("n", 3).coerceIn(3, 6)

    /** Marks in a row to win: 3 on 3 by 3, otherwise 4. */
    fun xoWinLen(n: Int): Int = if (n <= 3) 3 else 4

    /** Dots and Boxes: boxes per side, 3 to 8. A record without "n" is the old 4 by 4. */
    fun dabSize(d: JSONObject): Int = d.optInt("n", 4).coerceIn(3, 8)

    /** Connect Four columns (5 to 9) and rows (4 to 8). A record without them is the old 7 by 6. */
    fun c4Cols(d: JSONObject): Int = d.optInt("c", 7).coerceIn(5, 9)
    fun c4Rows(d: JSONObject): Int = d.optInt("r", 6).coerceIn(4, 8)

    /** The cells of the first line of [k] equal marks on a [cols] by [rows] row-major board, or null. */
    fun lineOf(board: String, cols: Int, rows: Int, k: Int): IntArray? {
        if (board.length < cols * rows) return null
        val dirs = arrayOf(intArrayOf(0, 1), intArrayOf(1, 0), intArrayOf(1, 1), intArrayOf(1, -1))
        for (r in 0 until rows) for (c in 0 until cols) {
            val ch = board[r * cols + c]
            if (ch == ' ') continue
            for (d in dirs) {
                val cells = IntArray(k)
                var ok = true
                for (i in 0 until k) {
                    val rr = r + d[0] * i
                    val cc = c + d[1] * i
                    if (rr !in 0 until rows || cc !in 0 until cols || board[rr * cols + cc] != ch) {
                        ok = false
                        break
                    }
                    cells[i] = rr * cols + cc
                }
                if (ok) return cells
            }
        }
        return null
    }

    fun blankBoard(cols: Int, rows: Int): String = " ".repeat(cols * rows)

    fun wordClean(s: String): String = s.lowercase().filter { it in 'a'..'z' }.take(WORD_LEN)

    fun wordGuesses(d: JSONObject?): List<String> =
        d?.optString("g", "").orEmpty().split(",").map { wordClean(it) }.filter { it.length == WORD_LEN }
}

/**
 * Wins and points for each game and each person: a win is 3 points, a draw 1 for each of you. Counted on each
 * phone by itself from the shared game records, once per game id, so a record that syncs again never counts
 * twice. Nothing extra is sent. Keys: "xo", "dab", "c4", "hang", "duel", "dg", and the arcade ids.
 *
 * DATA-FLOW: none. Counters and the list of counted game ids sit in app-private preferences.
 */
object GameStats {
    enum class Outcome { ME, THEM, DRAW }

    class Tally(val me: Int, val them: Int, val draws: Int) {
        val myPoints: Int get() = me * 3 + draws
        val theirPoints: Int get() = them * 3 + draws
        val games: Int get() = me + them + draws
    }

    val KEYS = listOf("xo", "dab", "c4", "hang", "duel", "dg") + ArcadeCore.IDS
    private const val FILE = "game_stats_v1"
    private const val IDS = "ids"
    private const val MAX_IDS = 1500
    private val lock = Any()
    private val rev = MutableStateFlow(0)

    /** Ticks when a score changes, so screens reload. */
    val changes: StateFlow<Int> get() = rev

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun tally(context: Context, key: String): Tally {
        val p = prefs(context)
        return Tally(p.getInt("$key.me", 0), p.getInt("$key.them", 0), p.getInt("$key.draw", 0))
    }

    fun total(context: Context): Tally {
        var me = 0
        var them = 0
        var draws = 0
        for (k in KEYS) {
            val t = tally(context, k)
            me += t.me
            them += t.them
            draws += t.draws
        }
        return Tally(me, them, draws)
    }

    /**
     * Counts one finished game. With a [gameId] it counts once only, however many times it is reported.
     * Draw and Guess calls this when a round ends. Does nothing for an unknown [gameKey].
     */
    fun onResult(context: Context, gameKey: String, outcome: Outcome, gameId: String? = null) {
        if (gameKey !in KEYS) return
        synchronized(lock) {
            val p = prefs(context)
            val e = p.edit()
            if (gameId != null) {
                val ids = p.getString(IDS, "").orEmpty()
                val token = "$gameKey:$gameId"
                if (ids.split(',').contains(token)) return
                val list = if (ids.isEmpty()) token else "$ids,$token"
                e.putString(IDS, trim(list))
            }
            val field = when (outcome) {
                Outcome.ME -> "me"
                Outcome.THEM -> "them"
                Outcome.DRAW -> "draw"
            }
            e.putInt("$gameKey.$field", p.getInt("$gameKey.$field", 0) + 1)
            e.apply()
        }
        rev.value = rev.value + 1
    }

    private fun trim(list: String): String {
        var out = list
        while (out.count { it == ',' } >= MAX_IDS) out = out.substringAfter(',')
        return out
    }

    /** The outcome of a finished shared record, or null while it is still going. [mine] is true when I made the record. */
    fun outcomeOf(key: String, d: JSONObject, mine: Boolean): Outcome? = when (key) {
        "xo" -> {
            val n = GameRules.xoSize(d)
            val b = d.optString("b").padEnd(n * n, ' ').take(n * n)
            val win = GameRules.lineOf(b, n, n, GameRules.xoWinLen(n))
            when {
                win != null -> if (b[win[0]] == (if (mine) 'X' else 'O')) Outcome.ME else Outcome.THEM
                b.none { it == ' ' } -> Outcome.DRAW
                else -> null
            }
        }
        "dab" -> {
            val n = GameRules.dabSize(d)
            val b = d.optString("b").padEnd(n * n, ' ').take(n * n)
            if (b.any { it == ' ' }) {
                null
            } else {
                val my = b.count { it == (if (mine) 'X' else 'O') }
                val their = b.length - my
                if (my > their) Outcome.ME else if (their > my) Outcome.THEM else Outcome.DRAW
            }
        }
        "c4" -> {
            val c = GameRules.c4Cols(d)
            val r = GameRules.c4Rows(d)
            val b = d.optString("b").padEnd(c * r, ' ').take(c * r)
            val win = GameRules.lineOf(b, c, r, 4)
            when {
                win != null -> if (b[win[0]] == (if (mine) 'R' else 'Y')) Outcome.ME else Outcome.THEM
                b.none { it == ' ' } -> Outcome.DRAW
                else -> null
            }
        }
        "hang" -> {
            val word = d.optString("w").lowercase()
            val guessed = d.optString("g").lowercase()
            if (word.isEmpty()) {
                null
            } else if (word.all { it in guessed }) {
                // The guesser solved it. The one who made the record picked the word.
                if (mine) Outcome.THEM else Outcome.ME
            } else if (guessed.count { it !in word } >= GameRules.HANG_MAX) {
                if (mine) Outcome.ME else Outcome.THEM
            } else {
                null
            }
        }
        else -> null
    }

    /** Looks at every saved game record and counts the finished games not counted yet. Call from a background thread. */
    fun scan(context: Context, only: String? = null) {
        for (key in listOf("xo", "dab", "c4", "hang")) {
            if (only != null && only != key) continue
            for (item in Shared.items(context, key)) {
                val o = outcomeOf(key, item.d, item.mine) ?: continue
                onResult(context, key, o, item.id)
            }
        }
        if (only == null || only == "duel") scanDuel(context)
    }

    private fun scanDuel(context: Context) {
        val all = Shared.items(context, "duel")
        for (starter in all.filter { it.d.optString("r") == it.id }) {
            val round = starter.id
            val mine = all.firstOrNull { it.mine && it.d.optString("r") == round } ?: continue
            val theirs = all.firstOrNull { !it.mine && it.d.optString("r") == round } ?: continue
            val myWord = mine.d.optString("w")
            val theirWord = theirs.d.optString("w")
            if (myWord.length != GameRules.WORD_LEN || theirWord.length != GameRules.WORD_LEN) continue
            val myG = GameRules.wordGuesses(mine.d)
            val theirG = GameRules.wordGuesses(theirs.d)
            val o = when {
                theirWord in myG -> Outcome.ME
                myWord in theirG -> Outcome.THEM
                myG.size >= GameRules.DUEL_MAX && theirG.size >= GameRules.DUEL_MAX -> Outcome.DRAW
                else -> null
            } ?: continue
            onResult(context, "duel", o, round)
        }
    }

    /** Removes every score, when the pair is removed. */
    fun wipe(context: Context) {
        synchronized(lock) { prefs(context).edit().clear().apply() }
        rev.value = rev.value + 1
    }
}
