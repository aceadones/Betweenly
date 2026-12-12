package com.nextlayer.betweenly

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
                    else -> DrawingStudioScreen(onClose = { finish() })
                }
            }
        }
    }
}
