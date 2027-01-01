package com.nextlayer.betweenly

import android.os.Bundle
import com.nextlayer.betweenly.ui.forCore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nextlayer.betweenly.ui.BetweenlyTheme
import com.nextlayer.betweenly.ui.ActivityScreen
import com.nextlayer.betweenly.ui.DrawingStudioScreen

/** Debug builds only. `adb shell am start -n com.nextlayer.betweenly/.DebugScreenActivity` opens the drawing studio; add `--es screen activity` for the Activity tab. */
class DebugScreenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val which = intent.getStringExtra("screen")
        setContent {
            BetweenlyTheme {
                when (which) {
                    "activity" -> ActivityScreen(onOpenDrawing = {})
                    // Arcade games: --es id kart|hop|snow|tanks|tower. --ei side 1|2 pairs two emulators with a made-up key.
                    // The Hangout. --ei sky 0..3 fixes the sky, --ef x / --ef z puts me there (--ez up true: upstairs), --ef yaw turns the camera, --ef wind / --ef rain fix the weather, --ei skin picks the pet.
                    "hangout" -> {
                        if (intent.hasExtra("skin")) PetStore.chooseSkin(this, intent.getIntExtra("skin", 0))
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            while (ArcadeCore.ask(0, 0f, 0f) < 0) kotlinx.coroutines.delay(50)
                            if (intent.hasExtra("place")) ArcadeCore.ask(10, intent.getIntExtra("place", 0).toFloat(), 0f)
                            ArcadeCore.ask(6, intent.getIntExtra("sky", 0).toFloat(), 0f)
                            if (intent.hasExtra("x")) ArcadeCore.ask(if (intent.getBooleanExtra("up", false)) 8 else 7, intent.getFloatExtra("x", 0f), intent.getFloatExtra("z", 0f))
                            if (intent.hasExtra("y")) ArcadeCore.ask(26, intent.getFloatExtra("y", 0f), 0f)
                            if (intent.hasExtra("room")) ArcadeCore.ask(25, intent.getIntExtra("room", 0).toFloat(), 0f)
                            if (intent.hasExtra("carx")) ArcadeCore.ask(22, intent.getFloatExtra("carx", 0f), intent.getFloatExtra("carz", 0f))
                            if (intent.hasExtra("drive")) ArcadeCore.ask(23, intent.getIntExtra("drive", 0).toFloat(), 0f)
                            if (intent.hasExtra("seat")) ArcadeCore.ask(18, 0f, 0f)
                            if (intent.hasExtra("wind")) ArcadeCore.ask(9, intent.getFloatExtra("wind", 0f), intent.getFloatExtra("rain", 0f))
                            ArcadeCore.ask(1, intent.getFloatExtra("yaw", 0f), intent.getFloatExtra("pitch", 0f))
                            if (intent.hasExtra("fire")) repeat(3) { ArcadeCore.ask(12, 0f, 0f); kotlinx.coroutines.delay(500) }
                            while (true) {
                                runCatching { Inbox.process(this@DebugScreenActivity) }
                                kotlinx.coroutines.delay(1_000)
                            }
                        }
                        // --ez voice true: a made-up voice instead of the microphone. The other phone logs how loud it hears it.
                        if (intent.hasExtra("voice")) {
                            var n = 0
                            Voice.fake = { b -> for (i in b.indices) { b[i] = if (n / 16_000 % 4 < 2) (kotlin.math.sin(n * 0.12) * 9_000 * (0.6 + 0.4 * kotlin.math.sin(n * 0.0016))).toInt().toShort() else 20; n++ } }
                        }
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            while (true) {
                                kotlinx.coroutines.delay(500)
                                if (Voice.theirs.value > 0 || Voice.on.value) android.util.Log.i("DebugVoice", "mine=${Voice.on.value} theirs=${Voice.theirs.value} level=${Voice.level}")
                            }
                        }
                        var game by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Pair<String, Boolean>?>(null) }
                        val g = game
                        // --ez clean true: only the picture, without buttons.
                        if (intent.hasExtra("clean")) {
                            androidx.compose.runtime.remember { ArcadeCore.hangout(PetStore.look(this).forCore(com.nextlayer.betweenly.ui.PetStage.ADULT, false), intent.getIntExtra("place", 0)) }
                            androidx.compose.ui.viewinterop.AndroidView(factory = { com.nextlayer.betweenly.ui.ArcadeSurface(it, 3) })
                        } else if (g == null) com.nextlayer.betweenly.ui.HangoutScreen(onBack = { finish() }, onPlay = { id, now -> game = id to now })
                        else com.nextlayer.betweenly.ui.ArcadeScreen(g.first, now = g.second, onBack = { Voice.keep(); game = null })
                    }
                    "arcade" -> {
                        androidx.compose.runtime.remember {
                            if (!Store.isPaired(this)) Store.setSession(this, ByteArray(Core.SESSION_LEN) { 7 })
                            0
                        }
                        // The main screen fetches messages by itself; this test page has to ask.
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            while (true) {
                                runCatching { Inbox.process(this@DebugScreenActivity) }
                                kotlinx.coroutines.delay(1_000)
                            }
                        }
                        com.nextlayer.betweenly.ui.ArcadeScreen(intent.getStringExtra("id") ?: "kart", onBack = { finish() })
                    }
                    "themes" -> androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.statusBarsPadding().verticalScroll(rememberScrollState()),
                    ) { com.nextlayer.betweenly.ui.BubbleStylePicker(onCustomColor = {}) }
                    "thinking" -> androidx.compose.foundation.layout.Row(
                        androidx.compose.ui.Modifier.statusBarsPadding().padding(24.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                    ) {
                        for ((w, h, txt) in listOf(Triple(150, 150, null), Triple(70, 70, "x"), Triple(150, 70, "Anu · 3:40 pm 💞"))) {
                            androidx.compose.ui.viewinterop.AndroidView(
                                factory = { ctx ->
                                    val rv = android.widget.RemoteViews(ctx.packageName, if (h < 100 && w < 100) R.layout.widget_thinking_small else if (h < 100) R.layout.widget_thinking_wide else R.layout.widget_thinking)
                                    if (txt != null) rv.setTextViewText(R.id.thinking_status, txt)
                                    rv.apply(ctx, android.widget.FrameLayout(ctx))
                                },
                                modifier = androidx.compose.ui.Modifier.size(w.dp, h.dp),
                            )
                        }
                    }
                    "recap" -> {
                        val w = LoveRecap.week() - 1
                        getSharedPreferences("love_recap", MODE_PRIVATE).edit()
                            .putInt("w${w}_msg", 214).putInt("w${w}_touch", 23).putInt("w${w}_kiss", 9)
                            .putInt("w${w}_draw", 3).putInt("w${w}_game", 41).apply()
                        getSharedPreferences("pet_v1", MODE_PRIVATE).edit().putInt("day_ver", 2).putInt("streak", 12)
                            .putLong("streak_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L))).apply()
                        com.nextlayer.betweenly.ui.LoveRecapCard(w, onClose = { finish() })
                    }
                    "petscreen" -> {
                        androidx.compose.runtime.remember {
                            if (!Store.isPaired(this)) Store.setSession(this, ByteArray(Core.SESSION_LEN) { 7 })
                            intent.getStringExtra("wear")?.split(",")?.forEachIndexed { i, v -> v.toIntOrNull()?.takeIf { it >= 0 && PetStore.look(this).outfit[i] != it }?.let { PetStore.toggleItem(this, i, it) } }
                            0
                        }
                        getSharedPreferences("pet_v1", MODE_PRIVATE).edit().putInt("day_ver", 2).putInt("streak", intent.getIntExtra("streak", 12))
                            .putLong("streak_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L))).putLong("mine_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L)))
                            .putLong("theirs_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L))).apply()
                        com.nextlayer.betweenly.ui.PetScreen(onBack = { finish() })
                    }
                    "growth" -> {
                        getSharedPreferences("pet_growth", MODE_PRIVATE).edit().putInt("celebrated", 0).apply()
                        getSharedPreferences("pet_v1", MODE_PRIVATE).edit().putInt("day_ver", 2).putInt("streak", intent.getIntExtra("streak", 15))
                            .putLong("streak_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L))).apply()
                        com.nextlayer.betweenly.ui.PetGrowthCelebration()
                    }
                    "overlay" -> {
                        getSharedPreferences("pet_v1", MODE_PRIVATE).edit().putInt("day_ver", 2).putInt("streak", intent.getIntExtra("streak", 15))
                            .putLong("streak_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L)))
                            .putLong("mine_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L)))
                            .putLong("theirs_day", (Math.floorDiv(System.currentTimeMillis() + 28_800_000L, 86_400_000L))).apply()
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.statusBarsPadding()) {
                            com.nextlayer.betweenly.ui.PetOverlay(onOpen = {})
                        }
                    }
                    "textchat" -> androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.statusBarsPadding().padding(16.dp)) {
                        for (out in listOf(true, false)) {
                            com.nextlayer.betweenly.ui.ChatBubble(
                                message = ChatMessage("x$out", System.currentTimeMillis(), out, "read",
                                    org.json.JSONObject().put("t", "chat").put("text", "Good morning! Did you sleep well? I dreamt we were at the beach again 🌊😽")),
                                ready = true, downloadFailed = false, progress = null,
                                onLongPress = { _, _ -> }, onOpenVisual = {}, onOpenExternal = {}, onOpenLink = {},
                                onRetryDownload = {}, onToggleReaction = {}, onDoubleTap = {},
                            )
                        }
                    }
                    "meetchat" -> androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.statusBarsPadding().padding(16.dp)) {
                        for (out in listOf(true, false)) {
                            com.nextlayer.betweenly.ui.ChatBubble(
                                message = ChatMessage("m$out", System.currentTimeMillis(), out, "read",
                                    org.json.JSONObject().put("t", "chat").put("text", "Can we Google Meet? 💕\nhttps://meet.google.com/abc-defg-hij").put("meet", "https://meet.google.com/abc-defg-hij")),
                                ready = true, downloadFailed = false, progress = null,
                                onLongPress = { _, _ -> }, onOpenVisual = {}, onOpenExternal = {}, onOpenLink = {},
                                onRetryDownload = {}, onToggleReaction = {},
                                onDoubleTap = { android.widget.Toast.makeText(this@DebugScreenActivity, "DOUBLE TAP", android.widget.Toast.LENGTH_SHORT).show() },
                            )
                        }
                        com.nextlayer.betweenly.ui.MeetLinkSettings()
                    }
                    "widgetcfg" -> androidx.compose.runtime.LaunchedEffect(Unit) {
                        startActivity(
                            android.content.Intent(this@DebugScreenActivity, com.nextlayer.betweenly.ui.WidgetConfigActivity::class.java)
                                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 9999),
                        )
                    }
                    "serifclock" -> androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            val rv = android.widget.RemoteViews(ctx.packageName, if (intent.getStringExtra("l") == "min") R.layout.widget_countdown_minimal else R.layout.widget_time_serif)
                            rv.setTextViewText(R.id.time_name, "Anu")
                            rv.apply(ctx, android.widget.FrameLayout(ctx)).also { it.setBackgroundColor(0xFF442233.toInt()) }
                        },
                        modifier = androidx.compose.ui.Modifier.statusBarsPadding().padding(24.dp).size(170.dp, 170.dp),
                    )
                    "gamekit" -> androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Column(
                            androidx.compose.ui.Modifier.statusBarsPadding().padding(12.dp),
                            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        ) {
                            androidx.compose.material3.Text("\uD83C\uDF89 Anu got it")
                            com.nextlayer.betweenly.ui.HangWord("kitten", "kiten", showAll = true, over = true, solved = true)
                            com.nextlayer.betweenly.ui.HangWord("kitten", "ke", showAll = true, over = false, solved = false)
                            com.nextlayer.betweenly.ui.TriedStrip(listOf('a', 'k', 'e', 'o', 'i'), "kitten")
                            com.nextlayer.betweenly.ui.GameKeyboard(
                                mapOf('k' to 2, 'a' to 0, 'e' to 2, 'o' to 0, 'i' to 1), enabled = true, onKey = {},
                                lockUsed = true, missRed = true,
                            )
                            com.nextlayer.betweenly.ui.GameKeyboard(mapOf('c' to 2, 'r' to 1, 'a' to 0), enabled = true, onKey = {}, onDelete = {}, onEnter = {})
                        }
                        com.nextlayer.betweenly.ui.PartyBurst(androidx.compose.ui.Modifier.fillMaxSize(), seed = 5)
                    }
                    "lettersown" -> {
                        if (!Store.isPaired(this)) Store.setSession(this, ByteArray(Core.SESSION_LEN) { 7 })
                        com.nextlayer.betweenly.ui.LettersScreen(onBack = { finish() })
                    }
                    // Really pairs two emulators over a local relay: pairA writes the code to the log, pairB takes it with --es code.
                    "pairA", "pairB" -> androidx.compose.runtime.LaunchedEffect(Unit) {
                        val c = this@DebugScreenActivity
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            Store.setMyName(c, if (which == "pairA") "Sam" else "Alex")
                            com.nextlayer.betweenly.ui.UiFlags.setOnboardingDone(c)
                            val r = if (which == "pairA") Pairing.startAsInitiator(c) { android.util.Log.i("DebugPair", "code=$it") }
                            else Pairing.joinWithCode(c, intent.getStringExtra("code").orEmpty())
                            android.util.Log.i("DebugPair", "result=${r::class.simpleName}")
                        }
                    }
                    "chattheme" -> com.nextlayer.betweenly.ui.ChatBackground(onBack = { finish() })
                    "newyear", "letters" -> {
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { seedGame("newyear"); if (which == "letters") seedGame("moreletters") }
                        }
                        if (which == "letters") com.nextlayer.betweenly.ui.LettersScreen(onBack = { finish() })
                        else com.nextlayer.betweenly.ui.NewYearLetterGate()
                    }
                    // Location screens with a made-up place, the Eiffel Tower. Build with -Prelay.url=https://127.0.0.1:9 so nothing leaves the emulator.
                    "track", "home" -> {
                        androidx.compose.runtime.remember {
                            if (!Store.isPaired(this)) Store.setSession(this, ByteArray(Core.SESSION_LEN) { 7 })
                            val now = System.currentTimeMillis()
                            Store.setPartnerLoc(this, PartnerLoc(48.8584, 2.2945, 12f, 76, true, now, intent.getBooleanExtra("live", true), now - 60_000L, now - 60_000L))
                            Store.setPartnerSharing(this, intent.getBooleanExtra("sharing", true))
                            0
                        }
                        if (which == "track") com.nextlayer.betweenly.ui.TrackScreen(onBack = { finish() })
                        else com.nextlayer.betweenly.ui.HomeScreen(androidx.compose.foundation.layout.PaddingValues(top = 48.dp, bottom = 96.dp))
                    }
                    // Made-up people and dates, then the real app. Build with -Prelay.url=https://127.0.0.1:9.
                    "seed" -> androidx.compose.runtime.LaunchedEffect(Unit) {
                        val c = this@DebugScreenActivity
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (!Store.isPaired(c)) Store.setSession(c, ByteArray(Core.SESSION_LEN) { 7 })
                            val now = System.currentTimeMillis()
                            Store.setMyName(c, "Sam")
                            Store.setPartnerName(c, "Alex")
                            Store.setPartnerLoc(c, PartnerLoc(48.8584, 2.2945, 12f, 76, true, now, true, now - 60_000L, now - 60_000L))
                            Store.setPartnerSharing(c, true)
                            fun put(id: String, f: String, mine: Boolean, d: org.json.JSONObject) {
                                val j = org.json.JSONObject().put("t", "sd").put("id", id).put("f", f).put("ts", now).put("d", d).put("del", 0)
                                if (ChatStore.get(c, id) == null) ChatStore.insert(c, ChatMessage(id, now, outgoing = mine, status = "received", json = j))
                            }
                            put(Shared.COUNTDOWN_ID, "cd", true, org.json.JSONObject().put("met", java.time.LocalDate.now().minusDays(412).toString()))
                            put("aa00000000000001", "mood", true, org.json.JSONObject().put("m", "love").put("at", now))
                            put("aa00000000000002", "mood", false, org.json.JSONObject().put("m", "cuddly").put("at", now))
                            com.nextlayer.betweenly.ui.UiFlags.setOnboardingDone(c)
                        }
                        if (intent.getBooleanExtra("stress", false)) DebugStress.start(applicationContext)
                        startActivity(android.content.Intent(c, MainActivity::class.java))
                        finish()
                    }
                    "settings" -> com.nextlayer.betweenly.ui.ProfileScreen(onPrivacy = {}, onUnpaired = {}, onSavedDrawings = {}, settings = true)
                    "games" -> com.nextlayer.betweenly.ui.GamesScreen(onBack = { finish() }, onOpen = {})
                    "duel" -> com.nextlayer.betweenly.ui.WordDuelScreen(onBack = { finish() })
                    "dg" -> com.nextlayer.betweenly.ui.DrawGuessScreen(onBack = { finish() })
                    // Seeded games for screenshots: --es screen xo|xo5|dab|dab6|c4|c48|duelplay|hangwin|hanglose
                    "xo", "xo5", "dab", "dab6", "c4", "c48", "duelplay", "duelpick", "hanglose" -> {
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { seedGame(which) }
                        }
                        when (which) {
                            "xo", "xo5" -> com.nextlayer.betweenly.ui.GameScreen(onBack = { finish() })
                            "dab", "dab6" -> com.nextlayer.betweenly.ui.DotsBoxesScreen(onBack = { finish() })
                            "c4", "c48" -> com.nextlayer.betweenly.ui.ConnectFourScreen(onBack = { finish() })
                            "hanglose" -> com.nextlayer.betweenly.ui.HangmanScreen(onBack = { finish() })
                            else -> com.nextlayer.betweenly.ui.WordDuelScreen(onBack = { finish() })
                        }
                    }
                    "hang", "hangset", "hangwin" -> {
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                val g = if (which == "hangwin") "kiten" else "aeo"
                                if (which == "hang") {
                                    val j = org.json.JSONObject().put("t", "sd").put("id", com.nextlayer.betweenly.ChatStore.newId()).put("f", "hang")
                                        .put("ts", System.currentTimeMillis()).put("d", org.json.JSONObject().put("w", "kitten").put("g", g)).put("del", 0)
                                    com.nextlayer.betweenly.Shared.onIncoming(this@DebugScreenActivity, j)
                                } else {
                                    com.nextlayer.betweenly.Shared.put(this@DebugScreenActivity, "hang", null, org.json.JSONObject().put("w", "kitten").put("g", g))
                                }
                            }
                        }
                        com.nextlayer.betweenly.ui.HangmanScreen(onBack = { finish() })
                    }
                    else -> DrawingStudioScreen(onClose = { finish() })
                }
            }
        }
    }

    /** Seeds an incoming record from the "partner" so a game screen has something to show. Debug only. */
    private fun seedGame(which: String) {
        // The emulator is not paired: a throwaway local session lets the shared records be stored. Debug only.
        if (!Store.isPaired(this)) Store.setSession(this, ByteArray(Core.SESSION_LEN) { 7 })
        fun incoming(f: String, d: org.json.JSONObject, id: String = ChatStore.newId()) {
            val j = org.json.JSONObject().put("t", "sd").put("id", id).put("f", f)
                .put("ts", System.currentTimeMillis()).put("d", d).put("del", 0)
            Shared.onIncoming(this, j)
        }
        when (which) {
            "newyear" -> if (Shared.items(this, "letter").isEmpty()) {
                Store.setPartnerName(this, "Amal")
                incoming("letter", org.json.JSONObject().put("sp", 1).put("on", java.time.LocalDate.now().toString()).put("title", "Happy New Year")
                    .put("body", intent.getStringExtra("body64")?.let { String(android.util.Base64.decode(it, 0)) } ?: "This is a sample letter, only here to check how it looks.\n\nYour own words will go in this space, with the same line breaks you type. A long letter scrolls, and the comments sit under it.\n\nThis is the last sample paragraph."))
            }
            "moreletters" -> if (Shared.items(this, "letter").size < 3) {
                incoming("letter", org.json.JSONObject().put("on", java.time.LocalDate.now().minusDays(1).toString()).put("title", "For a rainy day").put("body", "Sample text of an ordinary letter.\n\nIt opens the same way now."))
                incoming("letter", org.json.JSONObject().put("on", java.time.LocalDate.now().plusDays(43).toString()).put("title", "x").put("body", "x"))
            }
            "xo" -> incoming("xo", org.json.JSONObject().put("b", "XO  X    ").put("t", "O"))
            "xo5" -> incoming("xo", org.json.JSONObject().put("n", 5).put("b", "XO  O" + "  X  " + " OX  " + "     " + "X    ").put("t", "O"))
            "dab" -> incoming("dab", org.json.JSONObject().put("h", "XO  O    X    O    ").put("v", "X  O O   X   O    ").put("b", "                ").put("t", "O"))
            "dab6" -> {
                val n = 6
                incoming("dab", org.json.JSONObject().put("n", n).put("h", "X".repeat(5) + " ".repeat((n + 1) * n - 5))
                    .put("v", "O".repeat(4) + " ".repeat(n * (n + 1) - 4)).put("b", " ".repeat(n * n)).put("t", "O"))
            }
            "c4" -> incoming("c4", org.json.JSONObject().put("b", " ".repeat(35) + "RY" + " ".repeat(0) + "").put("t", "Y"))
            "c48" -> incoming("c4", org.json.JSONObject().put("c", 8).put("r", 7).put("b", " ".repeat(48) + "RY RR YY ").put("t", "Y"))
            "hanglose" -> incoming("hang", org.json.JSONObject().put("w", "kitten").put("g", "zxqjvw"))
            "duelpick" -> { val id = ChatStore.newId(); incoming("duel", org.json.JSONObject().put("r", id).put("w", "crane").put("g", "slate,irate"), id) }
            "duelplay" -> {
                val id = ChatStore.newId()
                incoming("duel", org.json.JSONObject().put("r", id).put("w", "crane").put("g", "slate,irate"), id)
                kotlinx.coroutines.runBlocking {
                    Shared.put(this@DebugScreenActivity, "duel", null, org.json.JSONObject().put("r", id).put("w", "piano").put("g", "audio,crown"))
                }
            }
        }
    }
}
