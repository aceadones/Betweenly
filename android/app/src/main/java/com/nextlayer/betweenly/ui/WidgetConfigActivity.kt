package com.nextlayer.betweenly.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R

/**
 * Settings shown when a widget is placed or reconfigured: the background (transparent, half solid
 * or solid) and, for the countdown, days, weeks or months. Saved on this phone only.
 *
 * DATA-FLOW: none.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val cls = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className.orEmpty()
        val isCountdown = cls.endsWith("CountdownWidgetProvider")
        setContent {
            BetweenlyTheme {
                var bg by remember { mutableStateOf(WidgetPrefs.bg(this, id)) }
                var unit by remember { mutableStateOf(WidgetPrefs.unit(this, id)) }
                Box(Modifier.fillMaxSize()) {
                    AppBackground(Modifier.fillMaxSize())
                    Column(
                        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(stringResource(R.string.widget_bg), style = MaterialTheme.typography.titleLarge, color = LdColors.colors.ink)
                        Choices(
                            listOf(
                                "transparent" to R.string.widget_bg_transparent,
                                "half" to R.string.widget_bg_half,
                                "solid" to R.string.widget_bg_solid,
                            ),
                            bg,
                        ) { bg = it }
                        if (isCountdown) {
                            Text(stringResource(R.string.widget_unit), style = MaterialTheme.typography.titleLarge, color = LdColors.colors.ink)
                            Choices(
                                listOf(
                                    "days" to R.string.widget_unit_days,
                                    "weeks" to R.string.widget_unit_weeks,
                                    "months" to R.string.widget_unit_months,
                                ),
                                unit,
                            ) { unit = it }
                        }
                        AccentPill(
                            stringResource(R.string.widget_save),
                            {
                                WidgetPrefs.save(this@WidgetConfigActivity, id, bg, unit)
                                WidgetsRefresh.all(this@WidgetConfigActivity)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                finish()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Choices(options: List<Pair<String, Int>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            val on = key == selected
            Text(
                stringResource(label),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) LdColors.primary else Color(0x22808080))
                    .clickable { onPick(key) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (on) Color.White else LdColors.colors.ink,
            )
        }
    }
}
