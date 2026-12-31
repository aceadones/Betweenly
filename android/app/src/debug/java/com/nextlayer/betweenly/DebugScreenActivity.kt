package com.nextlayer.betweenly

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
                    "newyear", "letters" -> {
                        androidx.compose.runtime.LaunchedEffect(Unit) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { seedGame("newyear") }
                        }
                        if (which == "letters") com.nextlayer.betweenly.ui.LettersScreen(onBack = { finish() })
                        else com.nextlayer.betweenly.ui.NewYearLetterGate()
                    }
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
                    "pets", "pets2" -> com.nextlayer.betweenly.ui.DebugPetStages(intent.getIntExtra("outfit", 0))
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
