package com.nextlayer.betweenly.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nextlayer.betweenly.Backup
import com.nextlayer.betweenly.BackupProgress
import com.nextlayer.betweenly.BackupSummary
import com.nextlayer.betweenly.BackupWords
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private enum class WordsMode { Setup, Show }

/** What the next system file picker is for. */
private enum class Pick { Check, Restore }

/**
 * Settings > Backup: back up now, automatic or manual mode, the recovery words, checking a
 * file, restoring, and linking a new phone without losing the shared history.
 *
 * DATA-FLOW: nothing here is sent anywhere except the recovery key to my partner (in [Backup]).
 * The file goes to the place the person picks in Android's file picker.
 */
@Composable
fun BackupSettings(
    snackbar: SnackbarHostState,
    onRelinked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev by Backup.changes.collectAsState()
    val progress by Backup.progress.collectAsState()
    var wordsDialog by remember { mutableStateOf<WordsMode?>(null) }
    var afterSetup by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pending by remember { mutableStateOf<Pair<Pick, Uri>?>(null) }
    var relinkAsk by remember { mutableStateOf(false) }

    val mode = remember(rev) { Backup.mode(context) }
    val hasKey = remember(rev) { Backup.hasKey(context) }
    val confirmed = remember(rev) { Backup.wordsConfirmed(context) }
    val last = remember(rev, progress) { Backup.lastBackupAt(context) }
    val folderName = remember(rev) { Backup.folderName(context) }
    val reminders = remember(rev) { Backup.remindersOn(context) }
    val needsWords = hasKey && !confirmed

    fun needWords(then: () -> Unit): Boolean {
        if (hasKey && confirmed) return false
        Backup.ensureKey(context)
        afterSetup = then
        wordsDialog = WordsMode.Setup
        return true
    }

    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch { Backup.backupTo(context, uri) }
    }
    val tree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                Backup.setFolder(context, uri, displayName(context, uri))
                BackupScheduleHint.armed(context)
            } catch (_: Exception) {
                scope.launch { snackbar.showSnackbar(context.getString(R.string.backup_folder_failed)) }
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val kind = pickKind
        if (uri != null && kind != null) {
            if (kind == Pick.Check && Backup.hasKey(context)) {
                scope.launch { Backup.verify(context, uri, Backup.key(context)!!) }
            } else {
                pending = kind to uri
            }
        }
    }

    fun backUpNow() {
        if (needWords { backUpNow() }) return
        if (mode == Backup.MODE_AUTO && Backup.folder(context) != null) {
            scope.launch { Backup.backupToFolder(context) }
        } else {
            create.launch(Backup.fileName())
        }
    }

    val lastText = if (last <= 0L) {
        stringResource(R.string.backup_never)
    } else {
        val days = ((System.currentTimeMillis() - last) / 86_400_000L).toInt()
        val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(last))
        if (days <= 0) stringResource(R.string.backup_today, whenText) else stringResource(R.string.backup_days_ago, days, whenText)
    }

    SettingsSection(stringResource(R.string.backup_section), modifier) {
        SettingsRow(
            title = stringResource(R.string.backup_last),
            subtitle = lastText,
            icon = Lu.Clock,
        )
        if (needsWords) {
            SettingsDivider()
            SettingsRow(
                title = stringResource(
                    if (Backup.wordsReplaced(context)) R.string.backup_words_replaced else R.string.backup_words_needed,
                ),
                subtitle = stringResource(R.string.backup_words_needed_sub),
                icon = Lu.TriangleAlert,
                onClick = {
                    afterSetup = null
                    wordsDialog = WordsMode.Setup
                },
                trailing = { SettingsChevron() },
            )
        }
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.backup_mode),
            subtitle = stringResource(
                if (mode == Backup.MODE_AUTO) R.string.backup_mode_auto_sub else R.string.backup_mode_manual_sub,
            ),
            icon = Lu.Sliders,
        )
        SettingsSegmented(
            options = listOf(stringResource(R.string.backup_manual), stringResource(R.string.backup_auto)),
            selectedIndex = if (mode == Backup.MODE_AUTO) 1 else 0,
            onSelect = { i ->
                if (i == 0) {
                    Backup.setMode(context, Backup.MODE_MANUAL)
                } else {
                    val go = {
                        Backup.setMode(context, Backup.MODE_AUTO)
                        if (Backup.folder(context) == null) tree.launch(null)
                    }
                    if (!needWords(go)) go()
                }
            },
            modifier = Modifier.padding(bottom = 12.dp),
        )
        if (mode == Backup.MODE_AUTO) {
            SettingsRow(
                title = stringResource(R.string.backup_folder),
                subtitle = folderName.ifEmpty { stringResource(R.string.backup_folder_none) },
                icon = Lu.Archive,
                onClick = { tree.launch(null) },
                trailing = { SettingsChevron() },
            )
            SettingsDivider()
        }
        SettingsRow(
            title = stringResource(R.string.backup_now),
            subtitle = stringResource(R.string.backup_now_sub),
            icon = Lu.Save,
            onClick = { backUpNow() },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.backup_show_words),
            subtitle = stringResource(R.string.backup_show_words_sub),
            icon = Lu.Lock,
            onClick = {
                if (!hasKey) {
                    needWords { }
                } else {
                    wordsDialog = WordsMode.Show
                }
            },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.backup_check),
            subtitle = stringResource(R.string.backup_check_sub),
            icon = Lu.ShieldCheck,
            onClick = {
                pickKind = Pick.Check
                open.launch(arrayOf("*/*"))
            },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.backup_restore),
            subtitle = stringResource(R.string.backup_restore_sub),
            icon = Lu.Download,
            onClick = {
                pickKind = Pick.Restore
                open.launch(arrayOf("*/*"))
            },
            trailing = { SettingsChevron() },
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.backup_remind),
            checked = reminders,
            onCheckedChange = { Backup.setRemindersOn(context, it) },
            icon = Lu.Bell,
            subtitle = stringResource(R.string.backup_remind_sub),
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.backup_relink),
            subtitle = stringResource(R.string.backup_relink_sub),
            icon = Lu.RefreshCw,
            onClick = { relinkAsk = true },
            trailing = { SettingsChevron() },
        )
    }

    wordsDialog?.let { m ->
        WordsDialog(
            mode = m,
            onClose = { wordsDialog = null; afterSetup = null },
            onConfirmed = {
                wordsDialog = null
                Backup.setWordsConfirmed(context)
                val next = afterSetup
                afterSetup = null
                next?.invoke()
            },
        )
    }

    pending?.let { (kind, uri) ->
        RestoreWordsDialog(
            restore = kind == Pick.Restore,
            onCancel = { pending = null },
            onKey = { key ->
                pending = null
                scope.launch {
                    if (kind == Pick.Restore) Backup.restore(context, uri, key) else Backup.verify(context, uri, key)
                }
            },
        )
    }

    if (relinkAsk) {
        BkDialog(
            title = stringResource(R.string.backup_relink),
            onDismiss = { relinkAsk = false },
            confirm = {
                TextButton(onClick = {
                    relinkAsk = false
                    val app = context.applicationContext
                    Backup.setRelinking(app, true)
                    Store.unpair(app, keepHistory = true)
                    com.nextlayer.betweenly.ui.PairSession.reset()
                    BetweenlyWidget.updateAll(app)
                    onRelinked()
                }) { Text(stringResource(R.string.backup_relink_go), color = LdColors.onGlass) }
            },
            dismiss = {
                TextButton(onClick = { relinkAsk = false }) {
                    Text(stringResource(R.string.pair_cancel), color = LdColors.onGlass)
                }
            },
        ) {
            Text(stringResource(R.string.backup_relink_body), color = LdColors.onGlassMuted)
        }
    }

    ProgressDialog(progress, onClose = { Backup.clearProgress() }, onRestart = { restartApp(context) })
}

/** Remembers which picker is open across the launcher callback. */
private var pickKind: Pick? = null

private object BackupScheduleHint {
    fun armed(context: Context) = com.nextlayer.betweenly.BackupSchedule.schedule(context)
}

private fun displayName(context: Context, tree: Uri): String {
    return try {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else ""
        } ?: ""
    } catch (_: Exception) {
        ""
    }
}

private fun restartApp(context: Context) {
    val app = context.applicationContext
    Backup.clearRestartNeeded(app)
    val launch = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
    app.startActivity(Intent.makeRestartActivityTask(launch.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    Runtime.getRuntime().exit(0)
}

@Composable
private fun BkDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    dismiss: (@Composable () -> Unit)? = null,
    secure: Boolean = false,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.ldPopupFrame(),
        properties = DialogProperties(securePolicy = if (secure) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = LdColors.glassFill,
        tonalElevation = 0.dp,
        titleContentColor = LdColors.onGlass,
        textContentColor = LdColors.onGlassMuted,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        confirmButton = confirm,
        dismissButton = dismiss,
    )
}

@Composable
private fun WordGrid(words: List<String>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in 0 until 6) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0 until 4) {
                    val i = row * 4 + col
                    Text(
                        "%2d  %s".format(i + 1, words[i]),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        color = LdColors.onGlass,
                    )
                }
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = LdColors.onGlass,
    unfocusedTextColor = LdColors.onGlass,
    cursorColor = LdColors.onGlass,
    focusedBorderColor = LdColors.onGlass,
    unfocusedBorderColor = LdColors.onGlassMuted,
)

/** Shows the 24 words. In setup it then asks for three of them back to prove they were written down. */
@Composable
private fun WordsDialog(mode: WordsMode, onClose: () -> Unit, onConfirmed: () -> Unit) {
    val context = LocalContext.current
    val words = remember { Backup.words(context) }
    if (words == null) {
        onClose()
        return
    }
    var step by remember { mutableStateOf(0) }
    val ask = remember { (1..BackupWords.COUNT).shuffled().take(3).sorted() }
    val typed = remember { mutableStateOf(listOf("", "", "")) }
    var wrong by remember { mutableStateOf(false) }

    if (mode == WordsMode.Show || step == 0) {
        BkDialog(
            title = stringResource(R.string.backup_words_title),
            onDismiss = onClose,
            secure = true,
            confirm = {
                TextButton(onClick = { if (mode == WordsMode.Show) onClose() else step = 1 }) {
                    Text(
                        stringResource(if (mode == WordsMode.Show) R.string.backup_words_done else R.string.backup_words_written),
                        color = LdColors.onGlass,
                    )
                }
            },
            dismiss = if (mode == WordsMode.Setup) ({
                TextButton(onClick = onClose) { Text(stringResource(R.string.pair_cancel), color = LdColors.onGlass) }
            }) else null,
        ) {
            Text(stringResource(R.string.backup_words_body))
            WordGrid(words)
            Text(stringResource(R.string.backup_words_warn), style = MaterialTheme.typography.bodySmall)
        }
    } else {
        BkDialog(
            title = stringResource(R.string.backup_words_prove),
            onDismiss = onClose,
            secure = true,
            confirm = {
                TextButton(onClick = {
                    val ok = ask.indices.all { typed.value[it].trim().lowercase() == words[ask[it] - 1] }
                    if (ok) onConfirmed() else wrong = true
                }) { Text(stringResource(R.string.backup_words_confirm), color = LdColors.onGlass) }
            },
            dismiss = {
                TextButton(onClick = { step = 0; wrong = false }) {
                    Text(stringResource(R.string.backup_words_back), color = LdColors.onGlass)
                }
            },
        ) {
            Text(stringResource(R.string.backup_words_prove_body))
            for ((n, position) in ask.withIndex()) {
                OutlinedTextField(
                    value = typed.value[n],
                    onValueChange = { v ->
                        typed.value = typed.value.toMutableList().also { it[n] = v }
                        wrong = false
                    },
                    label = { Text(stringResource(R.string.backup_words_nth, position)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                    ),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
            if (wrong) {
                Text(
                    stringResource(R.string.backup_words_wrong),
                    color = LdColors.onGlass,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** Asks for the 24 words that open the chosen file. */
@Composable
private fun RestoreWordsDialog(restore: Boolean, onCancel: () -> Unit, onKey: (ByteArray) -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val countFmt = stringResource(R.string.backup_type_count)
    val badFmt = stringResource(R.string.backup_type_bad)
    val sumText = stringResource(R.string.backup_type_checksum)
    BkDialog(
        title = stringResource(if (restore) R.string.backup_restore else R.string.backup_check),
        onDismiss = onCancel,
        secure = true,
        confirm = {
            TextButton(onClick = {
                when (val d = BackupWords.decode(text)) {
                    is BackupWords.Decoded.Ok -> onKey(d.key)
                    is BackupWords.Decoded.WrongCount -> error = countFmt.format(d.found)
                    is BackupWords.Decoded.BadWord -> error = badFmt.format(d.position)
                    BackupWords.Decoded.BadChecksum -> error = sumText
                }
            }) { Text(stringResource(if (restore) R.string.backup_restore_go else R.string.backup_check_go), color = LdColors.onGlass) }
        },
        dismiss = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.pair_cancel), color = LdColors.onGlass) }
        },
    ) {
        Text(stringResource(R.string.backup_type_body))
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; error = null },
            minLines = 5,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
            ),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        error?.let {
            Text(it, color = LdColors.onGlass, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
        if (restore) {
            Text(
                stringResource(R.string.backup_restore_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ProgressDialog(progress: BackupProgress, onClose: () -> Unit, onRestart: () -> Unit) {
    when (progress) {
        BackupProgress.Idle -> Unit
        is BackupProgress.Working -> BkDialog(
            title = stringResource(progress.label),
            onDismiss = {},
            confirm = {},
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = LdColors.onGlass)
                Text(stringResource(R.string.backup_wait))
            }
        }
        is BackupProgress.Done -> {
            val restore = progress.label == R.string.backup_done_restore
            BkDialog(
                title = stringResource(progress.label),
                onDismiss = onClose,
                confirm = {
                    TextButton(onClick = if (restore) onRestart else onClose) {
                        Text(stringResource(if (restore) R.string.backup_restart else R.string.backup_ok), color = LdColors.onGlass)
                    }
                },
            ) {
                progress.summary?.let { Text(summaryText(it)) }
                if (restore) {
                    Text(stringResource(R.string.backup_restart_note), modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        is BackupProgress.Failed -> BkDialog(
            title = stringResource(R.string.backup_failed),
            onDismiss = onClose,
            confirm = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.backup_ok), color = LdColors.onGlass) }
            },
        ) {
            Text(stringResource(progress.label))
            if (progress.detail.isNotEmpty()) {
                Text(progress.detail, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun summaryText(s: BackupSummary): String {
    val base = stringResource(R.string.backup_summary, s.messages, s.files, s.drawings)
    return if (s.skipped > 0) base + "\n" + stringResource(R.string.backup_skipped, s.skipped) else base
}
