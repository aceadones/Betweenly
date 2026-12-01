package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/**
 * A row of plain colour dots (the default first, a few presets, then "any colour" with the wheel).
 * [selected] is 0 for the default. Looks only; nothing is sent.
 */
@Composable
internal fun ColorChoiceRow(
    title: String,
    selected: Int,
    defaultColor: Color,
    presets: List<Int>,
    onPick: (Int) -> Unit,
) {
    var wheel by remember { mutableStateOf(false) }
    val customOn = selected != 0 && presets.none { (it or 0xFF000000.toInt()) == selected }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = surfaceInk())
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatch(defaultColor, selected == 0, stringResource(R.string.chat_theme_default)) { onPick(0) }
            presets.forEach { c ->
                val argb = c or 0xFF000000.toInt()
                Swatch(Color(argb), selected == argb, title) { onPick(argb) }
            }
            Swatch(
                if (customOn) Color(selected) else Color(0x33808080),
                customOn,
                stringResource(R.string.chat_theme_custom),
            ) { wheel = true }
        }
    }
    if (wheel) {
        val argb = if (selected != 0) selected else defaultColor.toArgb()
        Dialog(onDismissRequest = { wheel = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            CompositionLocalProvider(LocalOnGlass provides true) {
                Column(Modifier.padding(24.dp).fillMaxWidth().darkGlass(RoundedCornerShape(LdRadius.card))) {
                    DrawWheelBody(colorArgb = argb, onColor = { onPick(it) }, onDone = { wheel = false })
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(color)
                .border(if (selected) 2.dp else 1.dp, if (selected) LdColors.white else Color.White.copy(alpha = 0.35f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) LuIcon(Lu.Check, contentDescription = label, tint = contrastInk(color), size = 16.dp)
        }
    }
}

private val cardPresets = listOf(0x2D1A25, 0x1B1B22, 0x14202B, 0x1D2A22, 0x3A1F2E, 0xFFFFFF, 0xFFF1F4, 0xF3E8FF)
private val pagePresets = listOf(0x1E0E18, 0x101018, 0x0F1A24, 0x13221B, 0x2A1230, 0xFBEFF2, 0xFFFFFF, 0xEEF3FF)

/** Solid card colour, shown when Card style is Off. */
@Composable
internal fun CardColorRow() {
    val context = LocalContext.current
    val cur by Store.cardColorFlow(context).collectAsState()
    ColorChoiceRow(
        title = stringResource(R.string.card_color),
        selected = cur,
        defaultColor = if (LdColors.glassLight) Color.White else Color(0xFF2D1A25),
        presets = cardPresets,
        onPick = { Store.setCardColor(context, it) },
    )
}

/** Plain page colour, used when there is no background photo. */
@Composable
internal fun BackgroundColorRow() {
    val context = LocalContext.current
    val cur by Store.bgColorFlow(context).collectAsState()
    ColorChoiceRow(
        title = stringResource(R.string.page_color),
        selected = cur,
        defaultColor = LdColors.defaultPage,
        presets = pagePresets,
        onPick = { Store.setBgColor(context, it) },
    )
}
