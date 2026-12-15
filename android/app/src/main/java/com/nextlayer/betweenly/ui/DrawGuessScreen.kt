package com.nextlayer.betweenly.ui

import android.content.Context
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.Inbox
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/*
 * Draw & Guess ("dg"). Two of you take turns: one draws a secret word, the other guesses it.
 *
 * Records (feature "dg", each written by ONE phone only, so two phones never overwrite each other):
 *   drawing record, written by the drawer: {"k":"d","r":round,"w":word,"lim":minutes,"st":start ms,"ep":game id,"s":strokes}
 *   guess record, written by the guesser:   {"k":"g","di":drawing id,"r":round,"ep":game id,"gs":[guesses],"win":"g"|"d"}
 * "win" is the winner field of a finished round: "g" = the guesser got it in time, "d" = they did not
 * (out of tries, or time up). It is absent while the round is being played.
 *
 * Strokes "s": base64 of, per stroke, [colour*4+brush][point count][x0][y0] then (count-1) pairs of signed
 * byte steps. Points sit on a 0..255 grid. The whole drawing is capped at about 8 KB of text.
 *
 * DATA-FLOW: one small sealed record per FINISHED stroke (never per touch move), per guess, and per new
 * round, to the partner via the relay, like every other game. No new permission and no other network use.
 */

private const val DG_TRIES = 5
private const val DG_CAP_POINTS = 200
private const val DG_MAX_POINTS = 255
private const val DG_MAX_BYTES = 6000 // about 8000 characters of base64
private const val DG_ERASER = 10
private val DgBrushes = floatArrayOf(5f, 10f, 20f) // widths on the 256 grid

/** Eight rose and wine colours, then black and white. Index 10 is the eraser. */
private val DgPalette = listOf(
    Color(0xFFD62448), Color(0xFFFF5C76), Color(0xFFFF9AAE), Color(0xFFFFC9D3),
    Color(0xFFA31230), Color(0xFF8A4560), Color(0xFF6B2D5C), Color(0xFFC98BA3),
    Color(0xFF1A0A12), Color(0xFFFFFFFF),
)

// ---------------------------------------------------------------- strokes

/** One finished stroke. [pts] is x0, y0, x1, y1 ... on the 0..255 grid. */
internal class DgStroke(val color: Int, val brush: Int, val pts: IntArray) {
    val count: Int get() = pts.size / 2
    val byteSize: Int get() = 4 + (count - 1) * 2
    private var cached: Path? = null
    private var cachedScale = -1f

    fun path(scale: Float): Path {
        val c = cached
        if (c != null && cachedScale == scale) return c
        return buildPath(pts, count, scale).also { cached = it; cachedScale = scale }
    }
}

private fun buildPath(pts: IntArray, k: Int, scale: Float): Path {
    fun x(i: Int) = (pts[i * 2] + 0.5f) * scale
    fun y(i: Int) = (pts[i * 2 + 1] + 0.5f) * scale
    val p = Path()
    p.moveTo(x(0), y(0))
    if (k < 2) return p
    for (i in 1 until k - 1) {
        p.quadraticTo(x(i), y(i), (x(i) + x(i + 1)) / 2f, (y(i) + y(i + 1)) / 2f)
    }
    p.lineTo(x(k - 1), y(k - 1))
    return p
}

private fun DrawScope.drawDg(s: DgStroke, scale: Float, progress: Float = 1f) {
    val eraser = s.color == DG_ERASER
    val color = if (eraser) Color.White else DgPalette[s.color.coerceIn(0, DgPalette.lastIndex)]
    val w = DgBrushes[s.brush.coerceIn(0, 2)] * scale * (if (eraser) 2.2f else 1f)
    val n = s.count
    if (n < 1) return
    val k = if (progress >= 1f) n else (1 + ((n - 1) * progress).toInt()).coerceIn(1, n)
    if (k == 1) {
        drawCircle(color, w / 2f, Offset((s.pts[0] + 0.5f) * scale, (s.pts[1] + 0.5f) * scale))
        return
    }
    val path = if (k == n) s.path(scale) else buildPath(s.pts, k, scale)
    drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Turns strokes into the compact base64 text that travels, and back. */
internal object DgCodec {
    /** Sub-divides any step longer than 127 so every step fits one signed byte, and caps the length. */
    fun legalize(pts: IntArray): IntArray {
        if (pts.size < 4) return pts
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        xs.add(pts[0]); ys.add(pts[1])
        for (i in 1 until pts.size / 2) {
            val lx = xs.last(); val ly = ys.last()
            val dx = pts[i * 2] - lx; val dy = pts[i * 2 + 1] - ly
            val steps = (max(abs(dx), abs(dy)) + 126) / 127
            for (s in 1..max(steps, 1)) {
                xs.add(lx + dx * s / max(steps, 1)); ys.add(ly + dy * s / max(steps, 1))
            }
        }
        val n = minOf(xs.size, DG_MAX_POINTS)
        val out = IntArray(n * 2)
        for (i in 0 until n) { out[i * 2] = xs[i]; out[i * 2 + 1] = ys[i] }
        return out
    }

    fun totalBytes(strokes: List<DgStroke>): Int = strokes.sumOf { it.byteSize }

    fun encode(strokes: List<DgStroke>): String {
        if (strokes.isEmpty()) return ""
        val out = ByteArrayOutputStream()
        for (s in strokes) {
            val n = s.count.coerceIn(1, DG_MAX_POINTS)
            out.write((s.color.coerceIn(0, DG_ERASER) shl 2) or s.brush.coerceIn(0, 2))
            out.write(n)
            out.write(s.pts[0].coerceIn(0, 255)); out.write(s.pts[1].coerceIn(0, 255))
            for (i in 1 until n) {
                out.write((s.pts[i * 2] - s.pts[i * 2 - 2]).coerceIn(-127, 127) and 0xff)
                out.write((s.pts[i * 2 + 1] - s.pts[i * 2 - 1]).coerceIn(-127, 127) and 0xff)
            }
        }
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun decode(text: String): List<DgStroke> {
        if (text.isEmpty()) return emptyList()
        val raw = try {
            Base64.decode(text, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return emptyList()
        }
        val out = ArrayList<DgStroke>()
        var i = 0
        while (i + 4 <= raw.size) {
            val h = raw[i].toInt() and 0xff
            val n = raw[i + 1].toInt() and 0xff
            i += 2
            if (n < 1 || i + 2 + (n - 1) * 2 > raw.size) break
            val pts = IntArray(n * 2)
            pts[0] = raw[i].toInt() and 0xff; pts[1] = raw[i + 1].toInt() and 0xff
            i += 2
            for (k in 1 until n) {
                pts[k * 2] = (pts[k * 2 - 2] + raw[i].toInt()).coerceIn(0, 255)
                pts[k * 2 + 1] = (pts[k * 2 - 1] + raw[i + 1].toInt()).coerceIn(0, 255)
                i += 2
            }
            out.add(DgStroke((h shr 2).coerceAtMost(DG_ERASER), (h and 3).coerceAtMost(2), pts))
        }
        return out
    }
}

/** Collects touch points while a finger is down: quantised, de-jittered, steps kept small. */
private class DgCapture {
    private var xs = ArrayList<Int>()
    private var ys = ArrayList<Int>()

    fun add(x: Int, y: Int) {
        if (xs.isEmpty()) { xs.add(x); ys.add(y); return }
        val lx = xs.last(); val ly = ys.last()
        if (abs(x - lx) <= 1 && abs(y - ly) <= 1) return
        xs.add(x); ys.add(y)
        if (xs.size > DG_CAP_POINTS) {
            val nx = ArrayList<Int>(); val ny = ArrayList<Int>()
            for (i in xs.indices) if (i % 2 == 0 || i == xs.lastIndex) { nx.add(xs[i]); ny.add(ys[i]) }
            xs = nx; ys = ny
        }
    }

    fun points(): IntArray {
        val out = IntArray(xs.size * 2)
        for (i in xs.indices) { out[i * 2] = xs[i]; out[i * 2 + 1] = ys[i] }
        return out
    }
}

/** One finger, one stroke. Shows the stroke live through [onLive] and hands over the finished one. */
private fun Modifier.dgDraw(
    enabled: Boolean,
    color: Int,
    brush: Int,
    onLive: (DgStroke?) -> Unit,
    onStroke: (DgStroke) -> Unit,
): Modifier = if (!enabled) this else this.pointerInput(color, brush) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        val cap = DgCapture()
        val w = this.size.width.toFloat().coerceAtLeast(1f)
        val h = this.size.height.toFloat().coerceAtLeast(1f)
        fun take(p: Offset) = cap.add(
            (p.x / w * 256f).toInt().coerceIn(0, 255),
            (p.y / h * 256f).toInt().coerceIn(0, 255),
        )
        take(down.position)
        onLive(DgStroke(color, brush, cap.points()))
        while (true) {
            val ev = awaitPointerEvent()
            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
            if (!ch.pressed) {
                ch.consume()
                break
            }
            take(ch.position)
            ch.consume()
            onLive(DgStroke(color, brush, cap.points()))
        }
        onLive(null)
        onStroke(DgStroke(color, brush, DgCodec.legalize(cap.points())))
    }
}

// ---------------------------------------------------------------- records

private class DgRound(
    val id: String,
    val mine: Boolean,
    val ts: Long,
    val r: Int,
    val word: String,
    val lim: Int,
    val st: Long,
    val ep: Long,
    val s: String,
)

private class DgGuess(val ts: Long, val di: String, val gs: List<String>, val win: String, val ep: Long)

private fun SharedItem.toRound() = DgRound(
    id, mine, ts, d.optInt("r", 1), d.optString("w").lowercase(), d.optInt("lim", 0).coerceIn(0, 3),
    d.optLong("st", ts), d.optLong("ep", 0L), d.optString("s"),
)

private fun SharedItem.toGuess(): DgGuess {
    val a = d.optJSONArray("gs")
    val list = ArrayList<String>()
    if (a != null) for (i in 0 until minOf(a.length(), DG_TRIES)) list.add(a.optString(i).take(32))
    return DgGuess(ts, d.optString("di"), list, d.optString("win"), d.optLong("ep", 0L))
}

/** The guess record of a round has an id made from the drawing's id, so it is the same on both phones. */
private fun guessIdOf(drawId: String): String =
    if (drawId.length == 16 && drawId.all { it in '0'..'9' || it in 'a'..'f' }) {
        drawId.map { Integer.toHexString(15 - it.digitToInt(16))[0] }.joinToString("")
    } else {
        ChatStore.newId()
    }

private fun isDgDrawing(it: SharedItem) = it.d.optString("k") == "d"
private fun isDgGuess(it: SharedItem) = it.d.optString("k") == "g"

// ---------------------------------------------------------------- screen

/**
 * Draw & Guess with your partner. See the notes at the top of this file for what is stored and sent.
 *
 * DATA-FLOW: one sealed record per finished stroke, per guess and per new round, to the partner via the relay.
 */
@Composable
fun DrawGuessScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("dg")
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }
    val prefs = remember { context.getSharedPreferences("dg_ui", Context.MODE_PRIVATE) }
    var lim by remember { mutableIntStateOf(prefs.getInt("lim", 0).coerceIn(0, 3)) }
    var settings by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var pickRestart by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(emptyList<String>()) }
    var pendRound by remember { mutableStateOf<DgRound?>(null) }
    var pendGuess by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var party by remember { mutableStateOf(false) }

    val rounds = remember(items) { items.filter(::isDgDrawing).map { it.toRound() } }
    val order = compareBy<DgRound>({ it.ep }, { it.r }, { it.ts })
    val round: DgRound? = (rounds + listOfNotNull(pendRound)).maxWithOrNull(order)
    val iDraw = round?.mine == true

    val guessRec: DgGuess? = remember(items, round?.id) {
        val id = round?.id
        if (id == null) null else items.filter { isDgGuess(it) && it.d.optString("di") == id }.maxByOrNull { it.ts }?.toGuess()
    }
    val guesses: List<String> = run {
        val pg = pendGuess
        val stored = guessRec?.gs ?: emptyList()
        if (pg != null && pg.first == round?.id && pg.second.size >= stored.size) pg.second else stored
    }
    val solved = round != null && guesses.any { DrawGuessWords.matches(round.word, it) }
    val failed = round != null && !solved && guesses.size >= DG_TRIES

    // The round clock. It ticks only while this screen is on show, and only while a timed round is open.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val endAt = if (round != null && round.lim > 0) round.st + round.lim * 60_000L else 0L
    val nowMs = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val timeUp by remember(endAt) { derivedStateOf { endAt > 0L && nowMs.longValue >= endAt } }
    val ticking = endAt > 0L && !solved && !failed && !timeUp
    LaunchedEffect(lifecycle, ticking, endAt) {
        if (!ticking) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                nowMs.longValue = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }
    val over = solved || failed || (timeUp && endAt > 0L)

    // Pull the partner's records while the screen is on show: quicker during a live round.
    val fast = rememberUpdatedState(round != null && !over)
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                try {
                    // DATA-FLOW: ciphertext blobs from my relay inbox, encrypted. See Inbox.process.
                    Inbox.process(context)
                } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                delay(if (fast.value) 2_000L else 5_000L)
            }
        }
    }

    fun openPicker(restart: Boolean) {
        val used = if (restart || round == null) emptySet() else {
            rounds.filter { it.ep == round.ep }.map { it.word }.toSet() + round.word
        }
        choices = DrawGuessWords.pick(used)
        pickRestart = restart
        picking = true
    }

    fun startRound(word: String) {
        val now = System.currentTimeMillis()
        val fresh = pickRestart || round == null
        val ep = if (fresh) now else round!!.ep
        val r = if (fresh) 1 else round!!.r + 1
        val id = ChatStore.newId()
        pendRound = DgRound(id, true, now, r, word, lim, now, ep, "")
        pendGuess = null
        picking = false
        val d = JSONObject().put("k", "d").put("r", r).put("w", word).put("lim", lim).put("st", now).put("ep", ep).put("s", "")
        // DATA-FLOW: the new round (word, round number, timer), encrypted, to the partner, with a wake ping.
        AppScope.scope.launch { Shared.put(context, "dg", id, d, wake = true) }
    }

    fun saveDrawing(r: DgRound, encoded: String) {
        val d = JSONObject().put("k", "d").put("r", r.r).put("w", r.word).put("lim", r.lim).put("st", r.st).put("ep", r.ep).put("s", encoded)
        // DATA-FLOW: the strokes so far (at most about 8 KB), encrypted, to the partner. No wake ping.
        AppScope.scope.launch { Shared.put(context, "dg", r.id, d, wake = false) }
    }

    fun writeGuess(r: DgRound, list: List<String>, win: String) {
        val d = JSONObject().put("k", "g").put("di", r.id).put("r", r.r).put("ep", r.ep).put("gs", JSONArray(list))
        if (win.isNotEmpty()) d.put("win", win)
        // DATA-FLOW: my guesses (and who won, once it is over), encrypted, to the partner. A wake ping only at the end.
        AppScope.scope.launch { Shared.put(context, "dg", guessIdOf(r.id), d, wake = win.isNotEmpty()) }
    }

    fun submit(text: String) {
        val r = round ?: return
        if (iDraw || over) return
        val t = text.trim().take(32)
        if (t.isEmpty()) return
        val next = guesses + t
        pendGuess = r.id to next
        val ok = DrawGuessWords.matches(r.word, t)
        val win = if (ok) "g" else if (next.size >= DG_TRIES) "d" else ""
        writeGuess(r, next, win)
    }

    // Time ran out: the guesser's phone writes the result, once.
    LaunchedEffect(round?.id, timeUp, guessRec?.win) {
        val r = round ?: return@LaunchedEffect
        if (!iDraw && endAt > 0L && timeUp && !solved && !failed && guessRec?.win.isNullOrEmpty()) writeGuess(r, guesses, "d")
    }

    // A finished round, seen once on this phone: confetti for a win, and the hook for the stats.
    LaunchedEffect(round?.id, over, solved) {
        val r = round ?: return@LaunchedEffect
        if (!over) return@LaunchedEffect
        // TODO(GameStats.onResult): game "dg", round r.r, guessed = solved (win "g" / "d"), I drew = iDraw.
        if (solved && prefs.getString("party", "") != r.id) {
            prefs.edit().putString("party", r.id).apply()
            party = true
            delay(3_000L)
            party = false
        }
    }

    val epochGuessed = round?.let { r -> items.count { isDgGuess(it) && it.d.optLong("ep", 0L) == r.ep && it.d.optString("win") == "g" } } ?: 0

    DgScaffold(
        title = stringResource(R.string.dg_title),
        onBack = { if (picking && round != null) picking = false else onBack() },
        onSettings = { settings = true },
    ) {
        when {
            picking -> DgPicker(
                choices = choices,
                onPick = { startRound(it) },
                onMore = {
                    val used = if (pickRestart || round == null) emptySet() else rounds.filter { it.ep == round.ep }.map { it.word }.toSet()
                    choices = DrawGuessWords.pick(used + choices.toSet())
                },
                onCancel = if (round != null) ({ picking = false }) else null,
            )
            round == null -> DgIntro(onStart = { openPicker(true) })
            else -> Box(Modifier.fillMaxSize()) {
                DgRoundView(
                    round = round,
                    her = her,
                    iDraw = iDraw,
                    guesses = guesses,
                    solved = solved,
                    failed = failed,
                    timeUp = over && !solved && !failed,
                    endAt = endAt,
                    nowMs = nowMs,
                    guessedCount = epochGuessed,
                    onSave = { saveDrawing(round, it) },
                    onSubmit = { submit(it) },
                    onNext = { openPicker(false) },
                )
                // TODO(GameSocial): GameSocialFab(key = "dg", modifier = Modifier.align(Alignment.BottomEnd)) once ui/GameSocial.kt is merged.
                if (party) PartyBurst(Modifier.fillMaxSize(), seed = round.id.hashCode())
            }
        }
    }

    if (settings) {
        AlertDialog(
            onDismissRequest = { settings = false },
            modifier = Modifier.ldPopupFrame(),
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = LdColors.glassFill,
            tonalElevation = 0.dp,
            titleContentColor = LdColors.onGlass,
            textContentColor = LdColors.onGlassMuted,
            title = { Text(stringResource(R.string.dg_settings)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.dg_timer), style = MaterialTheme.typography.titleSmall, color = LdColors.onGlass)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in 0..3) {
                            val on = lim == m
                            Box(
                                Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (on) LdColors.primary else LdColors.primary.copy(alpha = 0.16f))
                                    .clickable {
                                        lim = m
                                        prefs.edit().putInt("lim", m).apply()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (m == 0) stringResource(R.string.dg_timer_off) else stringResource(R.string.dg_timer_min, m),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (on) Color.White else LdColors.onGlass,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(stringResource(R.string.dg_timer_note), style = MaterialTheme.typography.bodySmall)
                    RestartGameButton({ settings = false; openPicker(true) })
                }
            },
            confirmButton = { TextButton(onClick = { settings = false }) { Text(stringResource(R.string.dg_close)) } },
        )
    }
}

// ---------------------------------------------------------------- frame

/** Page, header and room for content. Uses the arcade backdrop `bg_game_dg` when the app has one, else a rose gradient. */
@Composable
private fun DgScaffold(title: String, onBack: () -> Unit, onSettings: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize()) {
        DgBackdrop(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassIconButton(onClick = onBack, icon = Lu.ArrowLeft, description = stringResource(R.string.back))
                Box(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .ldGlass(RoundedCornerShape(50))
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = LdColors.onGlass, maxLines = 1)
                }
                GlassIconButton(onClick = onSettings, icon = Lu.Settings, description = stringResource(R.string.dg_settings))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun DgBackdrop(modifier: Modifier) {
    val context = LocalContext.current
    val light = LdColors.glassLight
    val drawable = remember {
        val id = context.resources.getIdentifier("bg_game_dg", "drawable", context.packageName)
        if (id == 0) null else ContextCompat.getDrawable(context, id)?.mutate()
    }
    Box(
        modifier.drawBehind {
            if (drawable == null) {
                val brush = if (light) {
                    Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xFF4A1A2E), Color(0xFF1E0E18)))
                }
                drawRect(brush)
            } else {
                val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: size.width.toInt()
                val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: size.height.toInt()
                val k = max(size.width / iw, size.height / ih)
                val w = iw * k
                val h = ih * k
                val l = (size.width - w) / 2f
                val t = (size.height - h) / 2f
                clipRect {
                    drawIntoCanvas { c ->
                        drawable.setBounds(l.toInt(), t.toInt(), (l + w).toInt(), (t + h).toInt())
                        drawable.draw(c.nativeCanvas)
                    }
                }
            }
        },
    )
}

@Composable
private fun DgPill(text: String, modifier: Modifier = Modifier, strong: Boolean = false) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .ldGlass(RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = LdColors.onGlass,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------- intro and word choice

@Composable
private fun DgIntro(onStart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.size(width = 240.dp, height = 170.dp).clip(RoundedCornerShape(LdRadius.card))) { DrawGuessArt() }
        DgPill(stringResource(R.string.dg_empty), Modifier.fillMaxWidth())
        AccentPill(stringResource(R.string.dg_start), onStart)
    }
}

@Composable
private fun DgPicker(choices: List<String>, onPick: (String) -> Unit, onMore: () -> Unit, onCancel: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
    ) {
        DgPill(stringResource(R.string.dg_pick_title), Modifier.fillMaxWidth(), strong = true)
        for ((i, w) in choices.withIndex()) {
            val candy = when (i % 3) { 0 -> CandyCrimson; 1 -> CandyRose; else -> CandyWine }
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            CandySurface(
                candy,
                Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .clickable(interactionSource = interaction, indication = null) { onPick(w) },
                radius = 18.dp,
                depth = 6.dp,
                pressed = pressed,
            ) {
                Text(
                    w.uppercase(),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 24.sp,
                    letterSpacing = 2.sp,
                    maxLines = 1,
                )
            }
        }
        Text(
            stringResource(R.string.dg_pick_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = LdColors.onGlass,
            textAlign = TextAlign.Center,
            modifier = Modifier.ldGlass(RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AccentPill(stringResource(R.string.dg_pick_more), onMore)
            if (onCancel != null) TextButton(onClick = onCancel) { Text(stringResource(R.string.dg_pick_cancel), color = LdColors.onGlass) }
        }
    }
}

// ---------------------------------------------------------------- the round

@Composable
private fun DgRoundView(
    round: DgRound,
    her: String,
    iDraw: Boolean,
    guesses: List<String>,
    solved: Boolean,
    failed: Boolean,
    timeUp: Boolean,
    endAt: Long,
    nowMs: State<Long>,
    guessedCount: Int,
    onSave: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onNext: () -> Unit,
) {
    val over = solved || failed || timeUp
    val letters = round.word.count { it != ' ' }
    val status = when {
        solved -> if (iDraw) stringResource(R.string.dg_they_got_it, her) else stringResource(R.string.dg_you_got_it)
        failed -> if (iDraw) stringResource(R.string.dg_they_failed, her, round.word.uppercase()) else stringResource(R.string.dg_you_failed, round.word.uppercase())
        timeUp -> stringResource(R.string.dg_time_up, round.word.uppercase())
        iDraw -> stringResource(R.string.dg_guessing_now, her)
        else -> stringResource(R.string.dg_drawing_now, her)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val side = minOf(maxWidth - 32.dp, maxHeight * 0.42f).coerceAtLeast(160.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                DgPill(status, Modifier.weight(1f), strong = over)
                if (endAt > 0L && !over) DgTimerPill(nowMs, endAt)
            }
            if (iDraw && !over) {
                // The word to draw, big, only for the drawer.
                DgPill(stringResource(R.string.dg_draw_this, round.word.uppercase()), Modifier.fillMaxWidth(), strong = true)
            }
            if (iDraw) {
                DgDrawerBoard(round, side, over, onSave)
            } else {
                DgGuesserBoard(round, side)
            }
            // The word as slots: the guesser types into them, the drawer just sees the shape.
            var typed by remember(round.id, guesses.size) { mutableStateOf("") }
            DgSlots(
                word = round.word,
                typed = typed,
                reveal = if (solved) 1 else if (failed || timeUp) 2 else 0,
                showAll = iDraw,
            )
            if (!over) DgTries(DG_TRIES - guesses.size)
            DgGuessChips(guesses, round.word)
            if (!iDraw && !over) {
                GameKeyboard(
                    marks = emptyMap(),
                    enabled = true,
                    onKey = { ch -> if (typed.length < letters) typed += ch },
                    onDelete = { typed = typed.dropLast(1) },
                    onEnter = { if (typed.isNotEmpty()) onSubmit(typed) },
                )
            }
            if (over) {
                if (!iDraw) AccentPill(stringResource(R.string.dg_your_turn_draw), onNext)
                else DgPill(stringResource(R.string.dg_next_they_draw, her))
            }
            if (round.r > 1 || guessedCount > 0) {
                Text(
                    stringResource(R.string.dg_round_line, round.r, guessedCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = LdColors.onGlass,
                    modifier = Modifier.ldGlass(RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DgTimerPill(nowMs: State<Long>, endAt: Long) {
    val left = ((endAt - nowMs.value).coerceAtLeast(0L) / 1000L).toInt()
    val text = "%d:%02d".format(left / 60, left % 60)
    val cd = stringResource(R.string.dg_timer_cd, text)
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 72.dp)
            .semantics { contentDescription = cd }
            .clip(RoundedCornerShape(50))
            .background(if (left <= 10) LdColors.primary else LdColors.deep)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
    }
}

/** The white page. [content] draws on it; the rounded frame and white paper are here. */
@Composable
private fun DgPaper(side: Dp, modifier: Modifier = Modifier, content: DrawScope.(scale: Float) -> Unit) {
    val cd = stringResource(R.string.dg_canvas_cd)
    Canvas(
        modifier
            .size(side)
            .semantics { contentDescription = cd }
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White)
            .border(3.dp, LdColors.primary.copy(alpha = 0.35f), RoundedCornerShape(22.dp)),
    ) {
        content(size.width / 256f)
    }
}

@Composable
private fun DgGuesserBoard(round: DgRound, side: Dp) {
    val all = remember(round.s) { DgCodec.decode(round.s) }
    // Strokes that were already there when the screen opened show at once. New ones are drawn in, one by one.
    var done by remember(round.id) { mutableIntStateOf(all.size) }
    var animating by remember(round.id) { mutableStateOf(false) }
    val progress = remember(round.id) { Animatable(1f) }
    LaunchedEffect(round.id, all.size) {
        if (all.size < done) {
            done = all.size
            animating = false
        }
        while (done < all.size) {
            if (Motion.enabled) {
                val s = all[done]
                animating = true
                progress.snapTo(0f)
                progress.animateTo(1f, tween((140 + s.count * 9).coerceAtMost(650), easing = LinearEasing))
                animating = false
            }
            done++
        }
    }
    DgPaper(side) { scale ->
        val shown = minOf(done, all.size)
        for (i in 0 until shown) drawDg(all[i], scale)
        if (animating && done < all.size) drawDg(all[done], scale, progress.value)
    }
}

@Composable
private fun DgDrawerBoard(round: DgRound, side: Dp, over: Boolean, onSave: (String) -> Unit) {
    val strokes = remember(round.id) { mutableStateListOf<DgStroke>().also { it.addAll(DgCodec.decode(round.s)) } }
    var live by remember { mutableStateOf<DgStroke?>(null) }
    var color by rememberSaveable { mutableIntStateOf(0) }
    var brush by rememberSaveable { mutableIntStateOf(1) }
    var full by remember { mutableStateOf(false) }
    val paint = color
    LaunchedEffect(full) {
        if (full) {
            delay(2_200L)
            full = false
        }
    }
    val canDraw = !over
    Box(contentAlignment = Alignment.BottomCenter) {
        DgPaper(
            side,
            Modifier.dgDraw(
                enabled = canDraw,
                color = paint,
                brush = brush,
                onLive = { live = it },
                onStroke = { s ->
                    if (DgCodec.totalBytes(strokes) + s.byteSize > DG_MAX_BYTES) {
                        full = true
                    } else {
                        strokes.add(s)
                        onSave(DgCodec.encode(strokes))
                    }
                },
            ),
        ) { scale ->
            for (s in strokes) drawDg(s, scale)
            live?.let { drawDg(it, scale) }
        }
        if (full) {
            Text(
                stringResource(R.string.dg_full),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(LdColors.deep)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
    if (canDraw) {
        DgTools(
            color = color,
            onColor = { color = it },
            brush = brush,
            onBrush = { brush = it },
            canUndo = strokes.isNotEmpty(),
            onUndo = {
                if (strokes.isNotEmpty()) {
                    strokes.removeAt(strokes.lastIndex)
                    onSave(DgCodec.encode(strokes))
                }
            },
            onClear = {
                if (strokes.isNotEmpty()) {
                    strokes.clear()
                    onSave("")
                }
            },
        )
    }
}

@Composable
private fun DgTools(
    color: Int,
    onColor: (Int) -> Unit,
    brush: Int,
    onBrush: (Int) -> Unit,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().ldGlass(RoundedCornerShape(22.dp)).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 4.dp
            val sw = minOf(36.dp, (maxWidth - gap * (DgPalette.size - 1)) / DgPalette.size)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                for ((i, c) in DgPalette.withIndex()) {
                    val on = color == i
                    val scale by animateFloatAsState(if (on) 1.2f else 1f, Motion.spring<Float>(0.5f, 500f), label = "dgSwatch")
                    val desc = stringResource(R.string.dg_color_cd, i + 1)
                    Box(
                        Modifier
                            .size(sw)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .semantics { contentDescription = desc }
                            .clip(CircleShape)
                            .background(c)
                            .border(if (on) 3.dp else 1.dp, if (on) LdColors.onGlass else Color.Black.copy(alpha = 0.25f), CircleShape)
                            .clickable { onColor(i) },
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            for (b in 0..2) {
                val dot = (8 + b * 7).dp
                val desc = stringResource(R.string.dg_size_cd, b + 1)
                DgToolButton(if (brush == b) CandyCrimson else CandyWine, desc, onClick = { onBrush(b) }) {
                    Box(Modifier.size(dot).clip(CircleShape).background(Color.White))
                }
            }
            val eraserOn = color == DG_ERASER
            DgToolButton(if (eraserOn) CandyCrimson else CandyRose, stringResource(R.string.dg_eraser), onClick = { onColor(DG_ERASER) }) {
                LuIcon(Lu.Eraser, null, tint = Color.White, size = 22.dp)
            }
            DgToolButton(CandyRose, stringResource(R.string.dg_undo), enabled = canUndo, onClick = onUndo) {
                LuIcon(Lu.Undo2, null, tint = Color.White, size = 22.dp)
            }
            DgToolButton(CandyWine, stringResource(R.string.dg_clear), enabled = canUndo, onClick = onClear) {
                LuIcon(Lu.Trash2, null, tint = Color.White, size = 22.dp)
            }
        }
    }
}

@Composable
private fun DgToolButton(
    candy: Candy,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    CandySurface(
        candy,
        Modifier
            .size(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        radius = 14.dp,
        pressed = pressed,
    ) { content() }
}

// ---------------------------------------------------------------- word slots, tries, guesses

/** One slot per letter, spaces shown as gaps. [reveal]: 0 hidden, 1 solved (green), 2 not solved (red). */
@Composable
private fun DgSlots(word: String, typed: String, reveal: Int, showAll: Boolean) {
    val cd = stringResource(R.string.dg_slots_cd, word.count { it != ' ' })
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { contentDescription = cd }, contentAlignment = Alignment.Center) {
        val gap = 5.dp
        val spaces = word.count { it == ' ' }
        val letters = word.length - spaces
        val units = letters + spaces * 0.5f
        val tile = ((maxWidth - gap * (word.length - 1)) / units.coerceAtLeast(1f)).coerceIn(18.dp, 44.dp)
        var li = 0
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (ch in word) {
                if (ch == ' ') {
                    Spacer(Modifier.width(tile * 0.5f))
                    continue
                }
                val typedCh = typed.getOrNull(li)
                li++
                val shown: Char? = when {
                    reveal != 0 || showAll -> ch
                    typedCh != null -> typedCh
                    else -> null
                }
                val scale by animateFloatAsState(if (shown != null) 1f else 0.94f, Motion.spring<Float>(0.4f, 400f), label = "dgSlot")
                val mod = Modifier.size(tile, tile * 1.2f).graphicsLayer { scaleX = scale; scaleY = scale }
                val fs = (tile.value * 0.55f).sp
                if (shown != null) {
                    val candy = when {
                        reveal == 1 -> CandyGreen
                        reveal == 2 -> CandyRed
                        showAll -> CandyWine
                        else -> CandyRose
                    }
                    CandySurface(candy, mod, radius = 9.dp) {
                        Text(shown.uppercaseChar().toString(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = fs)
                    }
                } else {
                    Box(
                        mod
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.White.copy(alpha = 0.22f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(9.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun DgTries(left: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until DG_TRIES) {
                Box(
                    Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (i < left) LdColors.glow else Color.White.copy(alpha = 0.28f)),
                )
            }
        }
        Text(
            stringResource(R.string.dg_tries_left, left.coerceAtLeast(0), DG_TRIES),
            style = MaterialTheme.typography.labelMedium,
            color = LdColors.onGlass,
            modifier = Modifier.ldGlass(RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 3.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DgGuessChips(guesses: List<String>, word: String) {
    if (guesses.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (g in guesses) {
            val ok = DrawGuessWords.matches(word, g)
            CandySurface(if (ok) CandyGreen else CandyRed, Modifier.height(36.dp).widthIn(min = 44.dp), radius = 10.dp, depth = 3.dp) {
                Text(
                    g.uppercase(),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- tile art

/**
 * The picture on the Draw & Guess tile: a sketch on paper with a pencil, and blank letter slots below.
 * Drawn once in code. It never animates, so it costs no battery.
 */
@Composable
internal fun DrawGuessArt() {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFFFFE3E7), Color(0xFFFF9FB0))))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val u = minOf(w, h)
            // The paper, tilted a little.
            val pw = u * 0.78f
            val ph = u * 0.56f
            val pc = Offset(w * 0.5f, h * 0.4f)
            rotate(-5f, pc) {
                drawRoundRect(
                    Color(0x33000000), Offset(pc.x - pw / 2f + u * 0.015f, pc.y - ph / 2f + u * 0.025f), Size(pw, ph),
                    androidx.compose.ui.geometry.CornerRadius(u * 0.06f),
                )
                drawRoundRect(Color.White, Offset(pc.x - pw / 2f, pc.y - ph / 2f), Size(pw, ph), androidx.compose.ui.geometry.CornerRadius(u * 0.06f))
                // A little house and a sun, in crimson and gold-rose.
                val ox = pc.x - pw / 2f
                val oy = pc.y - ph / 2f
                val line = Stroke(u * 0.032f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val roof = Path().apply {
                    moveTo(ox + pw * 0.2f, oy + ph * 0.55f); lineTo(ox + pw * 0.38f, oy + ph * 0.25f); lineTo(ox + pw * 0.56f, oy + ph * 0.55f)
                    close()
                }
                drawPath(roof, Color(0xFFD62448), style = line)
                drawRect(Color(0xFFD62448), Offset(ox + pw * 0.25f, oy + ph * 0.55f), Size(pw * 0.26f, ph * 0.28f), style = line)
                drawCircle(Color(0xFFFF9AAE), u * 0.075f, Offset(ox + pw * 0.78f, oy + ph * 0.28f))
                val wave = Path().apply {
                    moveTo(ox + pw * 0.58f, oy + ph * 0.8f)
                    quadraticTo(ox + pw * 0.68f, oy + ph * 0.66f, ox + pw * 0.78f, oy + ph * 0.8f)
                    quadraticTo(ox + pw * 0.86f, oy + ph * 0.9f, ox + pw * 0.92f, oy + ph * 0.76f)
                }
                drawPath(wave, Color(0xFF8A4560), style = Stroke(u * 0.026f, cap = StrokeCap.Round))
            }
            // The pencil, lower right.
            val tip = Offset(w * 0.7f, h * 0.55f)
            rotate(-38f, tip) {
                val len = u * 0.42f
                val bw = u * 0.085f
                drawRoundRect(
                    Color(0xFFF0B545), Offset(tip.x + u * 0.07f, tip.y - bw / 2f), Size(len, bw),
                    androidx.compose.ui.geometry.CornerRadius(bw * 0.2f),
                )
                drawRoundRect(
                    Color(0xFFFF5C76), Offset(tip.x + u * 0.07f + len, tip.y - bw / 2f), Size(bw * 0.7f, bw),
                    androidx.compose.ui.geometry.CornerRadius(bw * 0.3f),
                )
                val cone = Path().apply {
                    moveTo(tip.x, tip.y); lineTo(tip.x + u * 0.07f, tip.y - bw / 2f); lineTo(tip.x + u * 0.07f, tip.y + bw / 2f); close()
                }
                drawPath(cone, Color(0xFFFFD9B0))
                drawCircle(Color(0xFF2A0F18), bw * 0.14f, tip.copy(x = tip.x + bw * 0.1f))
            }
            // Blank letter slots.
            val n = 5
            val tile = u * 0.1f
            val gap = tile * 0.22f
            val x0 = (w - (n * tile + (n - 1) * gap)) / 2f
            val y0 = h * 0.8f
            for (i in 0 until n) {
                val on = i == 1 || i == 3
                drawRoundRect(
                    if (on) Color(0xFFD62448) else Color.White.copy(alpha = 0.85f),
                    Offset(x0 + i * (tile + gap), y0), Size(tile, tile * 1.15f), androidx.compose.ui.geometry.CornerRadius(tile * 0.28f),
                )
            }
        }
    }
}
