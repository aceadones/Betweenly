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
                    else -> DrawingStudioScreen(onClose = { finish() })
                }
            }
        }
    }
}
