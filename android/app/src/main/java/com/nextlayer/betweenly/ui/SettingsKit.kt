package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/*
 * One layout system for Settings, Profile and the Location tab.
 *
 *  - Page padding 16dp, 12dp between sections.
 *  - A section is a small caps header above one glass card.
 *  - Rows are at least 56dp: leading icon tile, title, optional subtitle, trailing control, then the "?" dot.
 *  - Rows inside a card are split by a hairline. Content that is not a row (a field, a picker) gets 12dp around it.
 *  - Fields are outlined with a label. Their button is a trailing pill 12dp below, never touching the field.
 */

/** Small caps header above a glass card. [title] null = no header. */
@Composable
fun SettingsSection(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                title.uppercase(),
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp,
                color = LdColors.colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CompositionLocalProvider(LocalOnGlass provides true) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .ldGlass(RoundedCornerShape(LdRadius.card))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                content = content,
            )
        }
    }
}

/** Hairline between two rows. Starts after the icon tile. */
@Composable
fun SettingsDivider(modifier: Modifier = Modifier, indent: Dp = 48.dp) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(start = indent)
            .height(1.dp)
            .background(surfaceInk(muted = true).copy(alpha = 0.16f)),
    )
}

@Composable
fun SettingsIconTile(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(surfaceInk().copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(icon, contentDescription = null, tint = surfaceInk(), size = 18.dp)
    }
}

@Composable
fun SettingsChevron() {
    LuIcon(Lu.ChevronRight, contentDescription = null, tint = surfaceInk(muted = true), size = 18.dp)
}

/**
 * One 56dp row. [trailing] is a value, chevron or switch. [help] puts the "?" dot at the very
 * trailing edge, with 12dp between it and the control.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    subtitleColor: Color? = null,
    help: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(
                if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            SettingsIconTile(icon, Modifier.alpha(if (enabled) 1f else 0.5f))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).alpha(if (enabled) 1f else 0.5f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = surfaceInk())
            if (subtitle != null) {
                Text(
                    subtitle,
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor ?: surfaceInk(muted = true),
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
        if (help != null) {
            Spacer(Modifier.width(12.dp))
            HelpDot(help)
        }
    }
}

/** A row whose whole surface toggles. The "?" dot sits after the switch, at the trailing edge. */
@Composable
fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    help: String? = null,
    enabled: Boolean = true,
) {
    val onChange = rememberUpdatedState(onCheckedChange)
    SettingsRow(
        title = title,
        icon = icon,
        subtitle = subtitle,
        help = help,
        enabled = true,
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = { onChange.value(it) },
        ),
        trailing = { SettingsSwitch(checked, enabled) },
    )
}

/** Track and thumb. The row owns the click. */
@Composable
fun SettingsSwitch(checked: Boolean, enabled: Boolean = true) {
    val travel by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = Motion.spring<Dp>(),
        label = "switch",
    )
    val track = when {
        !enabled -> if (!LdColors.glassLight) Color.White.copy(alpha = 0.16f) else Color(0xFF5E3A46).copy(alpha = 0.28f)
        checked -> LdColors.primary
        else -> if (!LdColors.glassLight) Color.White.copy(alpha = 0.28f) else Color(0xFF5E3A46).copy(alpha = 0.40f)
    }
    Box(
        Modifier
            .clearAndSetSemantics { }
            .size(width = 52.dp, height = 32.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(LdRadius.chip))
            .background(track)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .graphicsLayer { translationX = travel.toPx() }
                .size(24.dp)
                .clip(CircleShape)
                .background(LdColors.white),
        )
    }
}

/** Outlined text field with its label inside the top edge. */
@Composable
fun SettingsField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    onDone: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val line = if (focused) LdColors.primary else surfaceInk(muted = true).copy(alpha = 0.40f)
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(shape)
            .background(surfaceInk().copy(alpha = 0.06f))
            .border(if (focused) 2.dp else 1.dp, line, shape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = if (focused) LdColors.primary else surfaceInk(muted = true),
            maxLines = 1,
        )
        Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
                Text(
                    placeholder,
                    style = MaterialTheme.typography.bodyLarge,
                    color = surfaceInk(muted = true).copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValue,
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = surfaceInk()),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                cursorBrush = SolidColor(LdColors.primary),
            )
        }
    }
}

/** Compact trailing action. Sits 12dp under its field, right aligned. 48dp tall touch area. */
@Composable
fun SettingsPill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .pressScale(interaction)
                .height(40.dp)
                .clip(RoundedCornerShape(LdRadius.chip))
                .background(if (enabled) LdColors.primary else surfaceInk().copy(alpha = 0.12f))
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LdColors.white)
            } else {
                Text(
                    text,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (enabled) LdColors.white else surfaceInk(muted = true),
                    maxLines = 1,
                )
            }
        }
    }
}

/** A field with its Save pill. 12dp between them. */
@Composable
fun SettingsFieldWithSave(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    saveText: String,
    canSave: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsField(label, value, onValue, placeholder = placeholder, onDone = { if (canSave) onSave() })
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            SettingsPill(saveText, onSave, enabled = canSave)
        }
    }
}

/** Segmented control with a sliding thumb. */
@Composable
fun SettingsSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = selectedIndex.coerceIn(0, options.size - 1)
    var innerPx by remember { mutableIntStateOf(0) }
    var placed by remember { mutableStateOf(false) }
    val shift by animateFloatAsState(
        targetValue = if (innerPx <= 0) 0f else innerPx / options.size.toFloat() * current,
        animationSpec = if (placed) Motion.spring<Float>() else snap<Float>(),
        label = "segment",
    )
    LaunchedEffect(innerPx) { if (innerPx > 0) placed = true }
    val track = RoundedCornerShape(LdRadius.chip)
    Box(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(track)
            .background(surfaceInk().copy(alpha = 0.10f))
            .border(1.dp, surfaceInk(muted = true).copy(alpha = 0.18f), track)
            .padding(4.dp)
            .onSizeChanged { innerPx = it.width },
    ) {
        if (innerPx > 0) {
            Box(
                Modifier
                    .graphicsLayer { translationX = shift }
                    .fillMaxHeight()
                    .fillMaxWidth(1f / options.size)
                    .clip(RoundedCornerShape(LdRadius.chip))
                    .background(LdColors.primary),
            )
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { index, label ->
                val interaction = remember(index) { MutableInteractionSource() }
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pressScale(interaction)
                        .clickable(
                            interactionSource = interaction,
                            indication = LocalIndication.current,
                            role = Role.RadioButton,
                            onClick = { onSelect(index) },
                        )
                        .semantics { selected = index == current },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = if (index == current) LdColors.white else surfaceInk(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
