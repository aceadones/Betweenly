package com.nextlayer.betweenly.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu

/**
 * Settings > Reels: send shared Instagram and TikTok reels to their own tab, and mute only their
 * notices. DATA-FLOW: two switches stored on this phone.
 */
@Composable
fun ReelSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val rev by Store.changes.collectAsState()
    val apart = remember(rev) { Store.reelsTab(context) }
    val notify = remember(rev) { Store.notifyReels(context) }
    SettingsSection(stringResource(R.string.reels_section), modifier) {
        SettingsSwitchRow(
            title = stringResource(R.string.reels_tab_setting),
            checked = apart,
            onCheckedChange = { Store.setReelsTab(context, it) },
            icon = Lu.Play,
            subtitle = stringResource(R.string.reels_tab_sub),
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.reels_notify_setting),
            checked = notify,
            onCheckedChange = { Store.setNotifyReels(context, it) },
            icon = Lu.Bell,
            subtitle = stringResource(R.string.reels_notify_sub),
        )
        Text(
            stringResource(R.string.reels_share_hint),
            style = MaterialTheme.typography.bodySmall,
            color = LdColors.onGlassMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
    }
}
