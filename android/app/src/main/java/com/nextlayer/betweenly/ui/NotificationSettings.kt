package com.nextlayer.betweenly.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.NotifEvent
import com.nextlayer.betweenly.NotifMode
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ChatNotifications
import com.nextlayer.betweenly.NoticeMute
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.clipNotifDraft
import com.nextlayer.betweenly.notificationText
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.launch

/**
 * Settings > Notifications. The message control is On / Off / Custom.
 * The drawing switch stays. Alarm wording is a separate disguise on this phone.
 * Layout: one glass card, rows split by hairlines, each field with its own Save pill 8dp under it.
 *
 * DATA-FLOW: nothing leaves the phone. The preview is built locally.
 */
@Composable
fun NotificationSettings(snackbar: SnackbarHostState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.changes.collectAsState()
    val mode = remember(revision) { Store.notifMode(context) }
    val savedCustom = remember(revision) { Store.notifCustom(context) }
    val savedAlarm = remember(revision) { Store.notifAlarmText(context) }
    val notifyDrawings = remember(revision) { Store.notifyDrawings(context) }
    var customDraft by rememberSaveable { mutableStateOf(savedCustom) }
    var alarmDraft by rememberSaveable { mutableStateOf(savedAlarm) }
    val sample = stringResource(R.string.notif_preview_sample)
    val messagePreview = notificationText(
        context,
        event = NotifEvent.Message,
        detail = sample,
        mode = mode,
        custom = customDraft,
    )
    val alarmPreview = notificationText(
        context,
        event = NotifEvent.CallRing,
        alarm = alarmDraft,
    )
    val customClean = clipNotifDraft(customDraft).trim()
    val alarmClean = clipNotifDraft(alarmDraft).trim()
    val customDirty = customClean != savedCustom
    val alarmDirty = alarmClean != savedAlarm
    val help = when (mode) {
        NotifMode.On -> stringResource(R.string.notif_mode_on_help)
        NotifMode.Off -> stringResource(R.string.notif_mode_off_help)
        NotifMode.Custom -> stringResource(R.string.notif_mode_custom_help)
    }

    fun saveCustom() {
        if (!customDirty) return
        customDraft = customClean
        Store.setNotifCustom(context, customClean)
        scope.launch { snackbar.showSnackbar(context.getString(R.string.notif_saved)) }
    }

    fun saveAlarm() {
        if (!alarmDirty) return
        alarmDraft = alarmClean
        Store.setNotifAlarmText(context, alarmClean)
        scope.launch { snackbar.showSnackbar(context.getString(R.string.notif_saved)) }
    }

    val modes = listOf(NotifMode.On, NotifMode.Off, NotifMode.Custom)
    val modeLabels = listOf(
        stringResource(R.string.notif_mode_on),
        stringResource(R.string.notif_mode_off),
        stringResource(R.string.notif_mode_custom),
    )

    NoticeMute.init(context)
    val allUntil by NoticeMute.allUntil.collectAsState()
    var muteNow by remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(allUntil) {
        while (true) {
            muteNow = System.currentTimeMillis()
            kotlinx.coroutines.delay(15_000)
        }
    }
    val allMuted = allUntil > muteNow

    SettingsSection(stringResource(R.string.notif_section), modifier) {
        SettingsRow(
            title = stringResource(R.string.mute_all_title),
            icon = Lu.BellOff,
            subtitle = if (allMuted) stringResource(R.string.mute_all_until, muteEndClock(context, allUntil)) else null,
            help = stringResource(R.string.mute_all_help),
        )
        if (allMuted) {
            LdButton(
                stringResource(R.string.mute_resume),
                { NoticeMute.clearAll(context) },
                Modifier.fillMaxWidth(),
                style = LdButtonStyle.Secondary,
            )
        } else {
            MuteChips(listOf(15, 30, 60), { NoticeMute.muteAll(context, it) })
        }
        SettingsDivider(Modifier.padding(top = 12.dp))
        SettingsRow(
            title = stringResource(R.string.notif_mode_title),
            icon = Lu.Bell,
            help = help,
        )
        SettingsSegmented(
            options = modeLabels,
            selectedIndex = modes.indexOf(mode).let { if (it < 0) 1 else it },
            onSelect = { i -> if (modes[i] != mode) Store.setNotifMode(context, modes[i]) },
        )
        NoticePreview(stringResource(R.string.notif_preview), messagePreview.title, messagePreview.text, Modifier.padding(top = 12.dp))
        AnimatedVisibility(
            visible = mode == NotifMode.Custom,
            enter = fadeIn(Motion.tween(160, Motion.easeOut)) + scaleIn(
                animationSpec = Motion.tween(160, Motion.easeOut),
                initialScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f),
            ),
            exit = fadeOut(Motion.tween(110, Motion.easeOut)) + scaleOut(
                animationSpec = Motion.tween(110, Motion.easeOut),
                targetScale = 0.96f,
                transformOrigin = TransformOrigin(0.5f, 0f),
            ),
        ) {
            SettingsFieldWithSave(
                label = stringResource(R.string.notif_custom_label),
                value = customDraft,
                onValue = { customDraft = clipNotifDraft(it) },
                saveText = stringResource(R.string.notif_save),
                canSave = customDirty,
                onSave = { saveCustom() },
                placeholder = stringResource(R.string.notif_custom_hint),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        SettingsDivider(Modifier.padding(top = 8.dp))
        SettingsRow(
            title = stringResource(R.string.notif_alarm_label),
            icon = Lu.BellRing,
            help = stringResource(R.string.notif_alarm_help),
        )
        SettingsFieldWithSave(
            label = stringResource(R.string.notif_alarm_field),
            value = alarmDraft,
            onValue = { alarmDraft = clipNotifDraft(it) },
            saveText = stringResource(R.string.notif_save),
            canSave = alarmDirty,
            onSave = { saveAlarm() },
            placeholder = stringResource(R.string.notif_alarm_title),
        )
        NoticePreview(stringResource(R.string.notif_preview), alarmPreview.title, alarmPreview.text, Modifier.padding(top = 12.dp, bottom = 12.dp))
        SettingsDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.notif_drawings),
            checked = notifyDrawings,
            onCheckedChange = { Store.setNotifyDrawings(context, it) },
            icon = Lu.Image,
            help = stringResource(R.string.notif_drawings_help_v2),
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.notif_system),
            icon = Lu.Settings,
            onClick = {
                if (!openNotificationSettings(context)) {
                    scope.launch {
                        snackbar.showSnackbar(context.getString(R.string.notif_system_failed))
                    }
                }
            },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.notif_check_test),
            icon = Lu.Send,
            onClick = { ChatNotifications.onTest(context) },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.notif_check_battery_fix),
            icon = Lu.BatteryCharging,
            onClick = {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                            .setData(Uri.parse("package:" + context.packageName))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                } catch (_: Exception) {
                }
            },
            trailing = { SettingsChevron() },
        )
    }
}

@Composable
private fun NoticePreview(label: String, title: String, text: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(surfaceInk().copy(alpha = 0.08f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = surfaceInk(muted = true),
            maxLines = 1,
        )
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = surfaceInk(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (text.isNotEmpty()) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = surfaceInk(muted = true),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Opens this app's system notification settings. False when neither screen can open. */
private fun openNotificationSettings(context: Context): Boolean {
    val pkg = context.packageName
    val primary = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(primary)
        return true
    } catch (_: Exception) {
        // This Android build has no notification-settings screen. The app page is next.
    }
    return try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(Uri.parse("package:$pkg"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (_: Exception) {
        false
    }
}
