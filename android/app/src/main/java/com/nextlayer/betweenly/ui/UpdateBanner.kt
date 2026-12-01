package com.nextlayer.betweenly.ui

import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.UpdateDl
import com.nextlayer.betweenly.UpdateDownload
import com.nextlayer.betweenly.UpdateFailure
import com.nextlayer.betweenly.UpdateInfo
import com.nextlayer.betweenly.Updater
import java.io.File

/** One line for why the last try failed. */
@Composable
private fun failureText(why: UpdateFailure): String = stringResource(
    when (why) {
        UpdateFailure.Network -> R.string.update_reason_network
        UpdateFailure.Server -> R.string.update_reason_server
        UpdateFailure.Hash -> R.string.update_reason_hash
        UpdateFailure.Signer -> R.string.update_reason_signer
    },
)

/** Progress bar and one status line for [UpdateDl.Running]. */
@Composable
private fun RunningStatus(run: UpdateDl.Running) {
    val pct = (run.progress * 100f).toInt()
    LinearProgressIndicator(
        progress = { run.progress.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
        color = LdColors.onGlass,
        trackColor = Color.White.copy(alpha = 0.22f),
    )
    Text(
        when {
            run.verifying -> stringResource(R.string.update_verifying)
            run.attempt > 1 -> stringResource(R.string.update_progress_try, run.attempt, 4)
            else -> stringResource(R.string.update_downloading_pct, pct)
        },
        style = MaterialTheme.typography.bodySmall,
        color = LdColors.onGlassMuted,
    )
}

/**
 * "Update available" with Download and Install. The APK is checked by [Updater] before Install
 * is enabled. The download itself is [UpdateDownload]: one at a time for the whole app, so this
 * banner and the dialog show the same progress and cannot start two.
 *
 * DATA-FLOW: the download is the published APK from the relay or a public GitHub release, not encrypted, no user data.
 */
@Composable
fun UpdateBanner(info: UpdateInfo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val dl by UpdateDownload.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val mine = info.identity()
    val running = (dl as? UpdateDl.Running)?.takeIf { it.identity == mine }
    val failed = (dl as? UpdateDl.Failed)?.takeIf { it.identity == mine }
    val apk = (dl as? UpdateDl.Ready)?.takeIf { it.identity == mine }?.let { File(it.path) }?.takeIf { it.isFile }

    Column(
        modifier = modifier.fillMaxWidth().ldGlass().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.update_available, info.versionName.ifBlank { info.versionCode.toString() }),
            style = MaterialTheme.typography.titleMedium,
            color = LdColors.onGlass,
        )
        if (info.notes.isNotBlank()) {
            Text(
                info.notes,
                style = MaterialTheme.typography.bodySmall,
                color = LdColors.onGlassMuted,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (running != null) RunningStatus(running)
        (error ?: failed?.let { failureText(it.why) })?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB4AB))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LdButton(
                text = stringResource(R.string.update_download),
                loading = running != null,
                enabled = apk == null,
                onClick = {
                    error = null
                    // DATA-FLOW: APK bytes and the published hash, from the relay or GitHub, not encrypted, no user data.
                    UpdateDownload.start(context, info)
                },
            )
            LdButton(
                text = stringResource(R.string.update_install),
                onClick = {
                    val file = apk ?: return@LdButton
                    val opened = Updater.install(context, file)
                    error = if (opened) null else context.getString(R.string.update_allow_install)
                },
                style = LdButtonStyle.Secondary,
                enabled = apk != null,
            )
        }
    }
}

/**
 * Glass "Update available" dialog. [onLater] hides it; a download that has started keeps going.
 * The APK is checked by [Updater] before the system installer opens.
 *
 * DATA-FLOW: the download is the published APK from the relay or a public GitHub
 * release, not encrypted, no user data.
 */
@Composable
fun UpdateAvailableDialog(info: UpdateInfo, onLater: () -> Unit) {
    val context = LocalContext.current
    val dl by UpdateDownload.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var wantInstall by remember { mutableStateOf(false) }
    val mine = info.identity()
    val running = (dl as? UpdateDl.Running)?.takeIf { it.identity == mine }
    val failed = (dl as? UpdateDl.Failed)?.takeIf { it.identity == mine }
    val apk = (dl as? UpdateDl.Ready)?.takeIf { it.identity == mine }?.let { File(it.path) }?.takeIf { it.isFile }
    val quiet = remember { MutableInteractionSource() }

    fun install(file: File) {
        wantInstall = false
        val opened = Updater.install(context, file)
        if (opened) {
            onLater()
        } else {
            error = context.getString(R.string.update_allow_install_again)
        }
    }

    // The person tapped Update while the file was still coming: open the installer as soon as it is ready.
    LaunchedEffect(apk, wantInstall) {
        if (wantInstall && apk != null) install(apk)
    }
    LaunchedEffect(failed) {
        if (failed != null) wantInstall = false
    }

    Dialog(
        onDismissRequest = { onLater() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val dialogView = LocalView.current
        SideEffect {
            (dialogView.parent as? DialogWindowProvider)?.window?.apply {
                setDimAmount(0f)
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(interactionSource = quiet, indication = null) { onLater() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .darkGlass(RoundedCornerShape(LdRadius.card))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    stringResource(R.string.update_dialog_title, info.label()),
                    style = MaterialTheme.typography.titleMedium,
                    color = LdColors.onGlass,
                )
                if (info.notes.isNotBlank()) {
                    Text(
                        info.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LdColors.onGlassMuted,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (running != null) RunningStatus(running)
                (error ?: failed?.let { failureText(it.why) })?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFB4AB))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    LdButton(
                        text = stringResource(R.string.update_later),
                        onClick = { onLater() },
                        style = LdButtonStyle.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                    LdButton(
                        text = stringResource(R.string.update_now),
                        loading = running != null,
                        onClick = {
                            if (running != null) return@LdButton
                            error = null
                            val ready = apk
                            if (ready != null) {
                                install(ready)
                                return@LdButton
                            }
                            wantInstall = true
                            // DATA-FLOW: APK bytes and the published hash, from the relay or GitHub, not encrypted, no user data.
                            UpdateDownload.start(context, info)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
