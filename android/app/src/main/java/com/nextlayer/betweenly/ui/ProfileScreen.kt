package com.nextlayer.betweenly.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import com.nextlayer.betweenly.ChatMessage
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextlayer.betweenly.BuildConfig
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.DrawSend
import com.nextlayer.betweenly.DrawStore
import com.nextlayer.betweenly.Outbox
import com.nextlayer.betweenly.ProblemReport
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.SavedDrawing
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.UpdateCheck
import com.nextlayer.betweenly.UpdatePrompt
import com.nextlayer.betweenly.Updater
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

/**
 * Profile tab. Name and photo use the existing encrypted profile message.
 * Saved drawings stay on this phone until Send again, which uses [DrawSend].
 *
 * Replaces the old settings screen. Sharing switches stay on the Location tab.
 */
@Composable
fun ProfileScreen(
    onPrivacy: () -> Unit,
    onUnpaired: () -> Unit,
    onSavedDrawings: () -> Unit,
    settings: Boolean = false,
    onBack: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onSeeAllPosts: () -> Unit = {},
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var confirm by rememberSaveable { mutableStateOf(false) }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            modifier = Modifier.ldPopupFrame(),
            shape = MaterialTheme.shapes.extraLarge,
            containerColor = LdColors.glassFill,
            tonalElevation = 0.dp,
            titleContentColor = LdColors.onGlass,
            textContentColor = LdColors.onGlassMuted,
            title = { Text(stringResource(R.string.unpair_title)) },
            text = { Text(stringResource(R.string.unpair_body_v2)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = false
                        val app = context.applicationContext
                        try {
                            ChatStore.wipe(app)
                        } catch (_: Exception) {
                            // Chat data should be gone. Unpair still runs.
                        }
                        try {
                            DrawStore.wipe(app)
                            DrawingWidget.updateAll(app)
                        } catch (_: Exception) {
                            // Drawings are app-private. A failed delete must not skip unpair.
                        }
                        Store.unpair(app)
                        PairSession.reset()
                        BetweenlyWidget.updateAll(app)
                        onUnpaired()
                    },
                ) { Text(stringResource(R.string.unpair_confirm), color = Color(0xFFFFB4AB)) }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(R.string.pair_cancel), color = LdColors.onGlass)
                }
            },
        )
    }

    val scroll = rememberScrollState()
    val collapse by remember { derivedStateOf { (scroll.value / 160f).coerceIn(0f, 1f) } }
    val barTitle = stringResource(if (settings) R.string.settings_title else R.string.profile_title)

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).then(if (settings) Modifier.statusBarsPadding() else Modifier).imePadding()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = if (settings) 16.dp else 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (settings) {
                    SettingsContent(snackbar, onBack, onPrivacy, onRelinked = onUnpaired) { confirm = true }
                } else {
                    ProfileContent(snackbar, onSavedDrawings, onOpenSettings, onSeeAllPosts)
                }
            }
            if (collapse > 0.02f) {
                Text(
                    barTitle,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = collapse
                            val scale = 0.94f + 0.06f * collapse
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0.5f)
                        }
                        .background(LdColors.colors.skyMid.copy(alpha = 0.94f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    style = LdType.PageTitle,
                    color = LdColors.colors.ink,
                )
            }
        }
    }
}

/** The Profile tab: photo and name, my posts, saved drawings, and the way into Settings. */
@Composable
private fun ProfileContent(
    snackbar: SnackbarHostState,
    onSavedDrawings: () -> Unit,
    onOpenSettings: () -> Unit,
    onSeeAllPosts: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawRev by DrawStore.changes.collectAsState()
    // Read in the background: the drawing store can be busy decoding, and this page must not wait for it.
    val drawings by androidx.compose.runtime.produceState(emptyList<com.nextlayer.betweenly.SavedDrawing>(), drawRev) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { DrawStore.list(context) }
    }
    var name by rememberSaveable { mutableStateOf(Store.myName(context)) }
    var nameSaved by remember { mutableStateOf(Store.myName(context)) }

    fun sendProfile() {
        scope.launch {
            val ok = try {
                // DATA-FLOW: my name and photo, encrypted, to my partner, with an empty wake ping.
                Outbox.sendProfile(context, wake = true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            snackbar.showSnackbar(
                context.getString(if (ok) R.string.profile_sent else R.string.profile_failed),
            )
        }
    }

    fun saveName() {
        val clean = name.trim()
        if (clean.isEmpty()) return
        Store.setMyName(context, clean)
        nameSaved = clean
        sendProfile()
    }

    Text(
        stringResource(R.string.profile_title),
        modifier = Modifier.appear(0).padding(start = 4.dp, bottom = 4.dp),
        style = LdType.Lead,
        color = LdColors.colors.ink,
    )

    // Hero: photo, name, and the one field.
    CompositionLocalProvider(LocalOnGlass provides true) {
        Column(
            Modifier
                .appear(0)
                .fillMaxWidth()
                .ldGlass(RoundedCornerShape(LdRadius.card))
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MyPhoto(name.ifBlank { stringResource(R.string.partner_fallback) }) { jpeg ->
                val clean = name.trim()
                if (clean.isNotEmpty()) {
                    Store.setMyName(context, clean)
                    nameSaved = clean
                }
                Store.setMyAvatar(context, jpeg)
                sendProfile()
            }
            Text(
                nameSaved.ifBlank { stringResource(R.string.partner_fallback) },
                modifier = Modifier.padding(top = 16.dp),
                style = MaterialTheme.typography.headlineSmall,
                color = LdColors.onGlass,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            SettingsFieldWithSave(
                label = stringResource(R.string.name_label),
                value = name,
                onValue = { value -> if (value.length <= 80) name = value.replace("\n", " ") },
                saveText = stringResource(R.string.save_name),
                canSave = name.trim().isNotEmpty() && name.trim() != nameSaved.trim(),
                onSave = { saveName() },
                modifier = Modifier.padding(top = 20.dp),
            )
        }
    }

    MyPostsGrid(onSeeAll = onSeeAllPosts)

    SettingsSection(null, Modifier.appear(2)) {
        SettingsRow(
            title = stringResource(R.string.draw_saved_title),
            icon = Lu.Image,
            onClick = onSavedDrawings,
            trailing = {
                Text(
                    stringResource(R.string.draw_saved_count, drawings.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = surfaceInk(muted = true),
                )
                Spacer(Modifier.width(6.dp))
                SettingsChevron()
            },
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.settings_title),
            icon = Lu.Settings,
            onClick = onOpenSettings,
            trailing = { SettingsChevron() },
        )
    }
}

/** Settings page. Sections: Appearance, Notifications, Privacy and security, About and updates, Unpair. */
@Composable
private fun SettingsContent(
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onPrivacy: () -> Unit,
    onRelinked: () -> Unit,
    onUnpair: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.changes.collectAsState()
    val safety = remember(revision) { Store.safetyNumber(context) }
    val animationsOn by Store.animationsFlow(context).collectAsState()
    val saver = Store.glassSaverFlow(context).collectAsState().value != false
    val offer by UpdatePrompt.info.collectAsState()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    Row(Modifier.appear(0).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassIconButton(onClick = onBack, icon = Lu.ArrowLeft, description = stringResource(R.string.back))
        Text(stringResource(R.string.settings_title), style = LdType.Lead, color = LdColors.colors.ink)
    }

    // Appearance
    val styleKeys = listOf("off", "blur", "glass")
    SettingsSection(stringResource(R.string.appearance_section), Modifier.appear(1)) {
        SettingsRow(
            title = stringResource(R.string.app_font),
            icon = Lu.PenLine,
            help = stringResource(R.string.app_font_help),
        )
        SettingsSegmented(
            options = listOf(stringResource(R.string.app_font_modern), stringResource(R.string.app_font_letter)),
            selectedIndex = if (LdFont.letter) 1 else 0,
            onSelect = { Store.setAppFont(context, if (it == 1) "letter" else "modern") },
            modifier = Modifier.padding(bottom = 12.dp),
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.surface_style),
            icon = Lu.Palette,
            help = stringResource(R.string.surface_help),
        )
        SettingsSegmented(
            options = listOf(
                stringResource(R.string.surface_off),
                stringResource(R.string.surface_blur),
                stringResource(R.string.surface_glass),
            ),
            selectedIndex = styleKeys.indexOf(LdColors.surfaceChosen).let { if (it < 0) 2 else it },
            onSelect = { Store.setSurfaceStyle(context, styleKeys[it]) },
            modifier = Modifier.padding(bottom = 12.dp),
        )
        if (LdColors.surfaceChosen == "off") CardColorRow()
        SettingsDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.glass_saver),
            checked = saver,
            onCheckedChange = { Store.setGlassSaver(context, it) },
            icon = Lu.BatteryCharging,
            help = stringResource(R.string.glass_saver_help),
        )
        SettingsDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.reduce_animations),
            checked = !animationsOn,
            onCheckedChange = { reduce -> Store.setAnimationsEnabled(context, !reduce) },
            icon = Lu.Pause,
            help = stringResource(R.string.reduce_animations_help),
        )
    }
    SettingsSection(stringResource(R.string.settings_background_section)) {
        BackgroundColorRow()
        AppBackgroundPicker()
    }

    EmojiStyleSettings(snackbar, Modifier.appear(2))
    ReelSettings(Modifier.appear(2))
    MeetLinkSettings(Modifier.appear(2))
    NotificationSettings(snackbar, Modifier.appear(2))
    AppLockSettings(snackbar, Modifier.appear(2))
    BackupSettings(snackbar, onRelinked = onRelinked, modifier = Modifier.appear(2))

    // Privacy and security
    SettingsSection(stringResource(R.string.settings_privacy_section), Modifier.appear(3)) {
        SettingsRow(
            title = stringResource(R.string.pair_safety_title),
            icon = Lu.ShieldCheck,
            help = stringResource(R.string.safety_help),
        )
        Text(
            safety.ifBlank { stringResource(R.string.safety_missing) },
            modifier = Modifier
                .padding(bottom = 12.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceInk().copy(alpha = 0.08f))
                .padding(horizontal = 14.dp, vertical = 14.dp),
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            color = surfaceInk(),
            textAlign = TextAlign.Center,
        )
        SettingsDivider()
        SettingsRow(
            title = stringResource(R.string.privacy_see),
            icon = Lu.Lock,
            onClick = onPrivacy,
            trailing = { SettingsChevron() },
        )
    }

    // About and updates
    offer?.let { UpdateBanner(it, Modifier.appear(4)) }
    SettingsSection(stringResource(R.string.settings_about_section), Modifier.appear(4)) {
        SettingsRow(
            title = stringResource(R.string.check_updates),
            icon = Lu.RefreshCw,
            subtitle = status ?: stringResource(R.string.version_line, BuildConfig.VERSION_NAME),
            subtitleColor = if (statusError) Color(0xFFFFB4AB) else null,
            enabled = !checking,
            onClick = {
                if (checking) return@SettingsRow
                checking = true
                scope.launch {
                    val result = try {
                        // DATA-FLOW: update metadata from the relay, and from GitHub only when that repo is public. Not encrypted. No pair data.
                        Updater.check(context, force = true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        UpdateCheck.Error
                    }
                    when (result) {
                        is UpdateCheck.Available -> {
                            UpdatePrompt.publish(result.info, dialog = true)
                            status = null
                            statusError = false
                        }
                        UpdateCheck.UpToDate -> {
                            UpdatePrompt.clear()
                            status = context.getString(R.string.update_latest)
                            statusError = false
                        }
                        UpdateCheck.Error -> {
                            status = context.getString(R.string.update_unreachable)
                            statusError = true
                        }
                    }
                    checking = false
                }
            },
            trailing = {
                if (checking) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LdColors.onGlass)
                } else {
                    SettingsChevron()
                }
            },
        )
        if (ProblemReport.last(context).isNotEmpty()) {
            SettingsDivider()
            SettingsRow(
                title = stringResource(R.string.problem_copy),
                icon = Lu.Copy,
                onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Betweenly report", ProblemReport.last(context)))
                    android.widget.Toast.makeText(context, context.getString(R.string.problem_copied), android.widget.Toast.LENGTH_SHORT).show()
                },
                trailing = { SettingsChevron() },
            )
        }
    }

    // Footer
    Column(
        Modifier.appear(5).fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BrandMark(size = 48.dp)
        Text(
            stringResource(R.string.about_body),
            style = MaterialTheme.typography.bodySmall,
            color = LdColors.colors.inkMuted,
            textAlign = TextAlign.Center,
        )
    }

    DestructiveBlock(
        title = stringResource(R.string.unpair),
        icon = Lu.Trash2,
        onClick = onUnpair,
        modifier = Modifier.appear(5),
    )
}

@Composable
private fun MyPhoto(name: String, onPicked: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by Store.changes.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        failed = false
        scope.launch {
            val jpeg = AvatarJpeg.fromUri(context, uri)
            busy = false
            if (jpeg == null) failed = true else onPicked(jpeg)
        }
    }
    fun launch() {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: Exception) {
            failed = true
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(128.dp)
                .clickable(
                    enabled = !busy,
                    onClickLabel = stringResource(R.string.profile_edit_photo),
                    role = Role.Button,
                    onClick = ::launch,
                ),
            contentAlignment = Alignment.Center,
        ) {
            RoundAvatar(
                revision = revision,
                load = { Store.myAvatar(context) },
                name = name,
                size = 116.dp,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(40.dp)
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(LdColors.colors.pill),
                contentAlignment = Alignment.Center,
            ) {
                LuIcon(
                    Lu.Camera,
                    contentDescription = null,
                    tint = LdColors.colors.onPill,
                    size = 20.dp,
                )
            }
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 8.dp).size(18.dp), strokeWidth = 2.dp)
        }
        if (failed) {
            Text(
                stringResource(R.string.photo_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}



/** My latest nine photo-frame posts in a 3 by 3 grid, and a row to see them all. */
@Composable
private fun MyPostsGrid(onSeeAll: () -> Unit) {
    val context = LocalContext.current
    val rev by ChatStore.changes.collectAsState()
    var mine by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var archivedOpen by remember { mutableStateOf(false) }
    LaunchedEffect(rev) {
        mine = withContext(Dispatchers.IO) {
            ChatStore.list(context)
                .filter { it.outgoing && it.json.optInt("fr") == 1 && it.json.optString("t") == "att" && it.json.optInt("arch") != 1 }
                .sortedByDescending { it.ts }
                .take(9)
        }
    }
    SettingsSection(stringResource(R.string.profile_posts), Modifier.appear(1)) {
        if (mine.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LuIcon(Lu.ImagePlus, contentDescription = null, tint = surfaceInk(muted = true), size = 28.dp)
                Text(
                    stringResource(R.string.profile_posts_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = surfaceInk(muted = true),
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                mine.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { post ->
                            FramePhoto(post, Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)), fixed = true)
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        SettingsDivider(indent = 0.dp)
        SettingsRow(
            title = stringResource(R.string.profile_see_all_posts),
            onClick = onSeeAll,
            trailing = { SettingsChevron() },
        )
        SettingsDivider(indent = 0.dp)
        SettingsRow(
            title = stringResource(R.string.frame_archived_title),
            icon = Lu.Archive,
            onClick = { archivedOpen = true },
            trailing = { SettingsChevron() },
        )
    }
    if (archivedOpen) ArchivedPosts(onClose = { archivedOpen = false })
}
