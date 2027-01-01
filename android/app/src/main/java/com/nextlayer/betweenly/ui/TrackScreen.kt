package com.nextlayer.betweenly.ui

import androidx.compose.runtime.collectAsState
import android.app.Activity
import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import com.nextlayer.betweenly.SpeedGuard
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import com.nextlayer.betweenly.PartnerLoc
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The location page as a full screen of its own, opened from a notification or a shortcut. */
@Composable
fun TrackScreen(onBack: () -> Unit) {
    LocationPage(onBack, WindowInsets.systemBars.asPaddingValues())
}

/** My side: a request from my partner must be allowed here before any speed is measured or sent. */
@Composable
internal fun SpeedConsentCard() {
    val context = LocalContext.current
    val rev by SpeedGuard.changes.collectAsState()
    val pending = remember(rev) { SpeedGuard.pendingLimit(context) }
    val active = remember(rev) { SpeedGuard.myLimit(context) }
    if (pending <= 0 && active <= 0) return
    Column(
        Modifier.fillMaxWidth().ldGlass(RoundedCornerShape(LdRadius.chip), solid = true).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pending > 0) {
            Text(stringResource(R.string.speed_ask, Store.partnerName(context), pending), style = MaterialTheme.typography.bodyMedium, color = LdColors.onGlass)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.speed_allow),
                    Modifier.clip(RoundedCornerShape(50)).background(LdColors.onGlass).clickable { SpeedGuard.allow(context) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.Black,
                )
                Text(
                    stringResource(R.string.speed_decline),
                    Modifier.clip(RoundedCornerShape(50)).border(1.dp, LdColors.onGlassMuted, RoundedCornerShape(50)).clickable { SpeedGuard.turnOff(context) }.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = LdColors.onGlass,
                )
            }
        } else {
            Text(stringResource(R.string.speed_on_me, Store.partnerName(context), active), style = MaterialTheme.typography.bodyMedium, color = LdColors.onGlass)
            Text(
                stringResource(R.string.speed_turn_off),
                Modifier.clip(RoundedCornerShape(50)).border(1.dp, LdColors.onGlassMuted, RoundedCornerShape(50)).clickable { SpeedGuard.turnOff(context) }.padding(horizontal = 14.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelLarge,
                color = LdColors.onGlass,
            )
        }
    }
}

@Composable
internal fun SpeedLimitRow() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var limit by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(SpeedGuard.partnerLimit(context)) }
    var synced by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(SpeedGuard.synced(context)) }
    androidx.compose.runtime.LaunchedEffect(Unit) { SpeedGuard.resync(context, force = true) }
    val live = SpeedGuard.partnerSpeed(context)
    val answerRev by SpeedGuard.changes.collectAsState()
    val answer = androidx.compose.runtime.remember(answerRev) { SpeedGuard.partnerAnswer(context) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.speed_limit_title),
            style = MaterialTheme.typography.labelLarge,
            color = LdColors.onGlassMuted,
        )
        if (limit > 0 && live >= 0) {
            Text(
                stringResource(R.string.speed_live, live),
                style = MaterialTheme.typography.titleMedium,
                color = LdColors.onGlass,
            )
        }
        if (limit > 0 && synced && answer == -1) {
            Text(stringResource(R.string.speed_waiting), style = MaterialTheme.typography.labelLarge, color = LdColors.onGlassMuted)
        }
        if (limit > 0 && answer == 0) {
            Text(stringResource(R.string.speed_declined), style = MaterialTheme.typography.labelLarge, color = LdColors.onGlassMuted)
        }
        if (limit > 0 && !synced) {
            Text(
                stringResource(R.string.speed_not_sent),
                style = MaterialTheme.typography.labelLarge,
                color = LdColors.onGlassMuted,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SpeedGuard.choices.forEach { v ->
                val on = v == limit
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) LdColors.onGlass else Color.Transparent)
                        .border(1.dp, LdColors.onGlassMuted, RoundedCornerShape(50))
                        .clickable {
                            limit = v
                            synced = false
                            scope.launch { synced = SpeedGuard.setPartnerLimit(context, v) }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        if (v == 0) stringResource(R.string.speed_limit_off) else v.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) Color.Black else LdColors.onGlass,
                    )
                }
            }
        }
    }
}

/** Dark icons on the light scrim, light icons on the navy scrim. */
@Composable
internal fun MapStatusIcons() {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(view, dark) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !dark
        onDispose {
            if (previous != null) controller?.isAppearanceLightStatusBars = previous
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
