package com.nextlayer.betweenly.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nextlayer.betweenly.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A row of "15 min / 1 hour / 6 hours"-style buttons. [onPick] gets the minutes. */
@Composable
internal fun MuteChips(minutes: List<Int>, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (m in minutes) {
            LdButton(
                stringResource(muteLabel(m)),
                { onPick(m) },
                Modifier.weight(1f),
                style = LdButtonStyle.Secondary,
            )
        }
    }
}

private fun muteLabel(minutes: Int): Int = when (minutes) {
    15 -> R.string.mute_15
    30 -> R.string.mute_30
    60 -> R.string.mute_1h
    else -> R.string.mute_6h
}

/** "3:40 pm" style time of day for when a mute ends. */
internal fun muteEndClock(context: Context, until: Long): String =
    DateTimeFormatter.ofPattern("h:mm a").format(Instant.ofEpochMilli(until).atZone(ZoneId.systemDefault()))
