package com.nextlayer.betweenly

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.unit.dp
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
                    "pets", "pets2" -> com.nextlayer.betweenly.ui.DebugPetStages(intent.getIntExtra("outfit", 0))
                    else -> DrawingStudioScreen(onClose = { finish() })
                }
            }
        }
    }
}
