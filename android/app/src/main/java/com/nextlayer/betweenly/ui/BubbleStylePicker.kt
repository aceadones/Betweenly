package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.BubbleChoice
import com.nextlayer.betweenly.BubbleStyleSync
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/**
 * Picks the style and colour of MY bubbles. The choice applies here at once and is sent to
 * the partner, whose phone then shows my bubbles in my style. Her style is hers to choose.
 * Call inside a glass card that provides [LocalOnGlass].
 */
@Composable
internal fun BubbleStylePicker(onCustomColor: () -> Unit) {
    val context = LocalContext.current
    val mine = BubbleStyleSync.choices(context).mine
    val style = BubbleStyle.of(mine.style)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.chat_theme_mine),
            style = MaterialTheme.typography.bodyLarge,
            color = LdColors.onGlass,
        )
        Text(
            stringResource(R.string.chat_bubble_style_help),
            style = MaterialTheme.typography.bodySmall,
            color = LdColors.onGlassMuted,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BubbleStyle.entries.forEach { entry ->
                StyleTile(
                    style = entry,
                    color = mine.color,
                    selected = entry == style,
                    // A little animal keeps its own colours until you pick another one.
                    onClick = { BubbleStyleSync.setMine(context, BubbleChoice(entry.id, if (entry.character && entry != style) 0 else mine.color)) },
                )
            }
        }
        if (style.usesColor) {
            ColorRow(
                style = style,
                selected = mine.color,
                onPick = { BubbleStyleSync.setMine(context, BubbleChoice(style.id, it)) },
                onCustom = onCustomColor,
            )
        }
    }
}

@Composable
private fun StyleTile(style: BubbleStyle, color: Int, selected: Boolean, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val spec = previewBubbleSpec(style, color)
    val label = stringResource(style.label)
    Column(
        Modifier
            .width(96.dp)
            .pressScale(press)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) LdColors.onGlass else Color.White.copy(alpha = 0.18f),
                RoundedCornerShape(16.dp),
            )
            .clickable(interactionSource = press, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.height(72.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .bubblePlate(spec, lit = false)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Aa", color = spec.ink, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = LdColors.onGlass,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ColorRow(style: BubbleStyle, selected: Int, onPick: (Int) -> Unit, onCustom: () -> Unit) {
    val presets = remember {
        listOf(
            LdColors.bubbleMineStart.toArgb(),
            LdColors.inkBlue.toArgb(),
            LdColors.inkPurple.toArgb(),
            LdColors.inkGreen.toArgb(),
            LdColors.navy.toArgb(),
            Color.White.toArgb(),
        )
    }
    val customOn = selected != 0 && selected !in presets
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.chat_theme_colors),
            style = MaterialTheme.typography.labelLarge,
            color = LdColors.onGlassMuted,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Dot(style.defaultColor, selected == 0, stringResource(R.string.chat_theme_default)) { onPick(0) }
            presets.forEach { argb ->
                Dot(Color(argb), selected == argb, stringResource(R.string.chat_theme_mine)) { onPick(argb) }
            }
            Dot(
                if (customOn) Color(selected) else LdColors.onGlass.copy(alpha = 0.2f),
                customOn,
                stringResource(R.string.chat_theme_custom),
                onCustom,
            )
        }
    }
}

@Composable
private fun Dot(color: Color, selected: Boolean, label: String, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .pressScale(press)
            .clickable(interactionSource = press, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(color)
                .border(
                    if (selected) 2.dp else 1.dp,
                    if (selected) LdColors.white else Color.White.copy(alpha = 0.35f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                LuIcon(Lu.Check, contentDescription = label, tint = contrastInk(color), size = 16.dp)
            }
        }
    }
}
