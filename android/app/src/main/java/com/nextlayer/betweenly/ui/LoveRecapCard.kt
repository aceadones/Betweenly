package com.nextlayer.betweenly.ui

import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nextlayer.betweenly.LoveRecap
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Sunday recap card: both pets on top, the week's numbers in tiles, the streak and one warm line.
 * Shown once per week; closing it marks it seen.
 */
@Composable
fun LoveRecapCard(week: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val s = remember(week) { LoveRecap.summary(context, week) }
    val look = remember { PetStore.look(context) }
    val partnerLook = remember { PetStore.partnerLook(context) }
    val stage = PetStage.of(s.streak)
    val range = remember(week) {
        val f = SimpleDateFormat("d MMM", Locale.getDefault())
        // The week ended on Sunday evening; show Monday to Sunday.
        val end = LoveRecap.weekStart(week + 1)
        f.format(Date(end - 6L * 24 * 3_600_000L)) + " – " + f.format(Date(end))
    }
    val pop = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    val quiet = remember { MutableInteractionSource() }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.apply {
                setDimAmount(0f)
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(interactionSource = quiet, indication = null) { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 22.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        alpha = ((pop.value - 0.85f) / 0.15f).coerceIn(0f, 1f)
                    }
                    .darkGlass(RoundedCornerShape(LdRadius.card))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    Modifier.fillMaxWidth().height(96.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Image(
                        painterResource(petRes(look.skin, false, stage)),
                        contentDescription = null,
                        modifier = Modifier.fillMaxHeight(stage.heightScale.coerceAtMost(1f)),
                    )
                    Text("💞", fontSize = 22.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 28.dp))
                    Image(
                        painterResource(petRes(partnerLook.skin, false, stage)),
                        contentDescription = null,
                        modifier = Modifier.fillMaxHeight(stage.heightScale.coerceAtMost(1f)),
                    )
                }
                Text(
                    stringResource(R.string.recap_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = LdColors.onGlass,
                    textAlign = TextAlign.Center,
                )
                Text(range, style = MaterialTheme.typography.labelLarge, color = LdColors.onGlassMuted)
                val tiles = listOf(
                    Triple("💬", s[LoveRecap.MSG], R.plurals.recap_tile_msg),
                    Triple("💓", s[LoveRecap.TOUCH], R.plurals.recap_tile_touch),
                    Triple("💋", s[LoveRecap.KISS], R.plurals.recap_tile_kiss),
                    Triple("🎨", s[LoveRecap.DRAW], R.plurals.recap_tile_draw),
                    Triple("🎲", s[LoveRecap.GAME], R.plurals.recap_tile_game),
                    Triple("💌", s[LoveRecap.LETTER], R.plurals.recap_tile_letter),
                ).filter { it.second > 0 }
                tiles.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (emoji, n, label) ->
                            StatTile(emoji, n, pluralStringResource(label, n), Modifier.weight(1f))
                        }
                        if (row.size == 1) Box(Modifier.weight(1f))
                    }
                }
                if (s.streak > 0) {
                    Text(
                        pluralStringResource(R.plurals.recap_streak, s.streak, s.streak, stringResource(stage.label).lowercase()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = LdColors.onGlass,
                        textAlign = TextAlign.Center,
                    )
                }
                Text(
                    stringResource(
                        when {
                            s.total >= 300 -> R.string.recap_line_huge
                            s.total >= 80 -> R.string.recap_line_big
                            s.total > 0 -> R.string.recap_line_small
                            else -> R.string.recap_line_none
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LdColors.onGlassMuted,
                    textAlign = TextAlign.Center,
                )
                LdButton(
                    text = stringResource(R.string.recap_close),
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun StatTile(emoji: String, n: Int, label: String, modifier: Modifier) {
    Column(
        modifier
            .background(LdColors.onGlass.copy(alpha = 0.07f), RoundedCornerShape(16.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("$emoji $n", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = LdColors.onGlass)
        Text(label, style = MaterialTheme.typography.labelMedium, color = LdColors.onGlassMuted, textAlign = TextAlign.Center)
    }
}
