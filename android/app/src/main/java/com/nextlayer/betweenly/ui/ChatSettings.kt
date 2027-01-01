package com.nextlayer.betweenly.ui

import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateContentSize
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.BubbleChoice
import com.nextlayer.betweenly.BubbleStyleSync
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.ChatWallpaperSync
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.SharedWall
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.ui.layout.positionOnScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** Auto-save lives here. The shared background has its own screen. */
@Composable
fun ChatSettings(onBack: () -> Unit) {
    val context = LocalContext.current
    val revision by Store.changes.collectAsState()
    val autoSave = remember(revision) { Store.chatAutoSaveMedia(context) }
    val receipts = remember(revision) { Store.chatReadReceipts(context) }
    val hideActivity = remember(revision) { Store.chatHideActivity(context) }
    val seenNotice = remember(revision) { Store.notifySeen(context) }
    val typingNotice = remember(revision) { Store.notifyTyping(context) }
    val seenSound = remember(revision) { Store.seenSound(context) }
    val typingSound = remember(revision) { Store.typingSound(context) }
    val noticeScope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(onBack = onBack)
    // Opaque page: the chat underneath must not show through the settings.
    Box(Modifier.fillMaxSize()) {
    AppBackground(Modifier.fillMaxSize())
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenHeader(stringResource(R.string.chat_settings), onBack)
            ToggleRow(
                title = stringResource(R.string.chat_autosave),
                help = stringResource(R.string.chat_autosave_help),
                checked = autoSave,
                enabled = true,
                onCheckedChange = { Store.setChatAutoSaveMedia(context, it) },
            )
            ToggleRow(
                title = stringResource(R.string.chat_receipts),
                help = stringResource(R.string.chat_receipts_help),
                checked = receipts,
                enabled = true,
                onCheckedChange = { Store.setChatReadReceipts(context, it) },
            )
            ToggleRow(
                title = stringResource(R.string.chat_hide_activity),
                help = stringResource(R.string.chat_hide_activity_help),
                checked = hideActivity,
                enabled = true,
                onCheckedChange = { Store.setChatHideActivity(context, it) },
            )
            ToggleRow(
                title = stringResource(R.string.chat_seen_notice),
                help = stringResource(R.string.chat_seen_notice_help),
                checked = seenNotice,
                enabled = true,
                onCheckedChange = {
                    Store.setNotifySeen(context, it)
                    noticeScope.launch { com.nextlayer.betweenly.NoticePrefs.publishIfChanged(context) }
                },
            )
            if (seenNotice) ToggleRow(
                title = stringResource(R.string.chat_notice_sound),
                help = stringResource(R.string.chat_notice_sound_help),
                checked = seenSound,
                enabled = true,
                onCheckedChange = { Store.setSeenSound(context, it) },
            )
            ToggleRow(
                title = stringResource(R.string.chat_typing_notice),
                help = stringResource(R.string.chat_typing_notice_help),
                checked = typingNotice,
                enabled = true,
                onCheckedChange = {
                    Store.setNotifyTyping(context, it)
                    noticeScope.launch { com.nextlayer.betweenly.NoticePrefs.publishIfChanged(context) }
                },
            )
            if (typingNotice) ToggleRow(
                title = stringResource(R.string.chat_notice_sound),
                help = stringResource(R.string.chat_notice_sound_help),
                checked = typingSound,
                enabled = true,
                onCheckedChange = { Store.setTypingSound(context, it) },
            )
        }
    }
    }
}

/** Sending the background waits for the person to settle, and never two at once. */
private val wallGate = kotlinx.coroutines.sync.Mutex()

/**
 * The chat theme: the real chat fills the page, so every tap shows at once at full size. The panel under it holds
 * the background both people see and my own bubbles. Nothing waits for the network: the last background chosen is
 * sent by [ChatWallpaperSync] a moment later, also when this page is left.
 */
@Composable
fun ChatBackground(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wall by ChatWallpaperSync.wall.collectAsState()
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<SharedWall?>(null) }
    var pickedJpeg by remember { mutableStateOf<ByteArray?>(null) }
    var tab by remember { mutableIntStateOf(0) }
    val turn = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    val shown = picked ?: wall

    fun choose(kind: String, color: Int, jpeg: ByteArray?) {
        val mine = turn.incrementAndGet()
        failed = false
        pickedJpeg = jpeg
        picked = SharedWall(kind, color, wall.ts, wall.revision + mine)
        val app = context.applicationContext
        com.nextlayer.betweenly.AppScope.scope.launch {
            kotlinx.coroutines.delay(500)
            wallGate.withLock {
                if (turn.get() != mine) return@withLock
                val ok = try {
                    when (kind) {
                        "color" -> ChatWallpaperSync.publishColor(app, color)
                        "image" -> jpeg != null && ChatWallpaperSync.publishImage(app, jpeg)
                        else -> ChatWallpaperSync.publishDefault(app)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (turn.get() == mine) {
                    failed = !ok
                    picked = null
                    pickedJpeg = null
                }
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        loading = true
        failed = false
        scope.launch {
            val jpeg = try {
                withContext(Dispatchers.IO) { ChatMedia.shareWallpaperJpeg(context, uri) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            loading = false
            if (jpeg == null) failed = true else choose("image", 0, jpeg)
        }
    }
    var wheel by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)
    val swatch = if (shown.kind == "color") ChatTheme.wallpapers.getOrNull(shown.color) else null
    val dim = wallScrim(shown.kind, swatch)
    val mineChoice = BubbleStyleSync.choices(context).mine
    Box(Modifier.fillMaxSize()) {
        AppBackground(Modifier.fillMaxSize())
        ChatWallBackdrop(wall = shown, modifier = Modifier.fillMaxSize(), previewJpeg = pickedJpeg)
        if (dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.padding(horizontal = 16.dp)) { ScreenHeader(stringResource(R.string.chat_theme), onBack) }
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                ChatSampleBubble(stringResource(R.string.chat_theme_sample_theirs), outgoing = false, Modifier.align(Alignment.Start))
                ChatSampleBubble(stringResource(R.string.chat_theme_sample_mine), outgoing = true, Modifier.align(Alignment.End))
            }
            Column(
                Modifier.padding(10.dp).fillMaxWidth()
                    .darkGlass(RoundedCornerShape(30.dp), fill = LdColors.glassFill.copy(alpha = 0.94f))
                    .animateContentSize(Motion.spring(dampingRatio = 0.9f, stiffness = 500f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CompositionLocalProvider(LocalOnGlass provides true) {
                    Row(Modifier.fillMaxWidth().clip(CircleShape).background(LdColors.onGlass.copy(alpha = 0.08f)).padding(4.dp)) {
                        listOf(R.string.chat_theme_background, R.string.chat_theme_bubbles).forEachIndexed { i, label ->
                            val on = tab == i
                            val fill by androidx.compose.animation.animateColorAsState(if (on) LdColors.primary else LdColors.primary.copy(alpha = 0f), Motion.tween(Motion.MED), label = "tab")
                            Box(
                                Modifier.weight(1f).height(44.dp).clip(CircleShape).background(fill).clickable { tab = i },
                                contentAlignment = Alignment.Center,
                            ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else LdColors.onGlassMuted) }
                        }
                    }
                    if (tab == 0) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WallCard(stringResource(R.string.chat_wallpaper_photo_short), shown.kind == "image", {
                                failed = false
                                try {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                } catch (_: Exception) {
                                    failed = true
                                }
                            }) {
                                Box(Modifier.fillMaxSize().background(LdColors.onGlass.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                                    if (loading) CircularProgressIndicator(Modifier.size(24.dp), color = LdColors.onGlass, strokeWidth = 2.dp)
                                    else LuIcon(Lu.Image, contentDescription = null, tint = LdColors.onGlass, size = 26.dp)
                                }
                            }
                            WallCard(stringResource(R.string.chat_wallpaper_sky), shown.kind == "default", { choose("default", 0, null) }) { AppBackground(Modifier.fillMaxSize()) }
                            (ChatTheme.wallpapers.indices.drop(5) + (0..4)).forEach { index ->
                                val color = ChatTheme.wallpapers[index]
                                WallCard(null, shown.kind == "color" && shown.color == index, { choose("color", index, null) }, stringResource(R.string.chat_wallpaper_color, index + 1)) {
                                    Box(Modifier.fillMaxSize().background(color))
                                }
                            }
                        }
                        Text(
                            stringResource(if (failed) R.string.chat_wall_failed else R.string.chat_theme_both),
                            color = if (failed) Color(0xFFFFB4AB) else LdColors.onGlassMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            BubbleStylePicker(onCustomColor = { wheel = true })
                        }
                    }
                }
            }
        }
    }
    if (wheel) {
        val style = BubbleStyle.of(mineChoice.style)
        val argb = if (mineChoice.color != 0) mineChoice.color else style.defaultColor.toArgb()
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { wheel = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            CompositionLocalProvider(LocalOnGlass provides true) {
                Column(
                    Modifier
                        .padding(24.dp)
                        .fillMaxWidth()
                        .darkGlass(RoundedCornerShape(LdRadius.card)),
                ) {
                    DrawWheelBody(
                        colorArgb = argb,
                        onColor = { value ->
                            BubbleStyleSync.setMine(context, BubbleChoice(mineChoice.style, value))
                        },
                        onDone = { wheel = false },
                    )
                }
            }
        }
    }
}

/** One background to choose, shaped like a small phone. The chosen one grows a little and gets a ring. */
@Composable
private fun WallCard(label: String?, selected: Boolean, onClick: () -> Unit, spoken: String = label.orEmpty(), content: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val grow by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0.92f, Motion.spring(dampingRatio = 0.6f, stiffness = 500f), label = "wall")
    val shape = RoundedCornerShape(18.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.size(width = 68.dp, height = 104.dp)
                .graphicsLayer { scaleX = grow; scaleY = grow }
                .pressScale(press)
                .clip(shape)
                .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else LdColors.onGlass.copy(alpha = 0.2f), shape)
                .clickable(interactionSource = press, indication = null, onClickLabel = spoken, onClick = onClick),
        ) { content() }
        if (label != null) Text(label, style = MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted, maxLines = 1)
    }
}

/**
 * How much black sits on a wallpaper so controls stay readable without hiding it.
 * Default (the sky) needs none. Photos get a very light dim.
 */
fun wallScrim(kind: String, swatch: Color?): Float = when (kind) {
    "image" -> 0.08f
    "color" -> {
        val tone = swatch?.let { it.red * 0.2126f + it.green * 0.7152f + it.blue * 0.0722f } ?: 0.5f
        if (tone > 0.72f) 0.06f else 0f
    }
    else -> 0f
}

/**
 * The shared background behind the messages. Default is transparent so the
 * sky shows through. The chat and the picker add [wallScrim] themselves.
 */
@Composable
fun ChatWallBackdrop(
    wall: SharedWall,
    modifier: Modifier = Modifier,
    previewJpeg: ByteArray? = null,
) {
    val token = remember(wall.kind, wall.color, wall.revision, previewJpeg) {
        WallToken(wall.kind, wall.color, wall.revision, previewJpeg)
    }
    Crossfade(
        targetState = token,
        animationSpec = Motion.tween(220, Motion.easeInOut),
        modifier = modifier,
        label = "wall",
    ) { frame ->
        WallPaint(frame)
    }
}

private class WallToken(
    val kind: String,
    val color: Int,
    val revision: Int,
    val preview: ByteArray?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WallToken) return false
        return kind == other.kind && color == other.color && revision == other.revision && preview === other.preview
    }

    override fun hashCode(): Int {
        var result = kind.hashCode()
        result = 31 * result + color
        result = 31 * result + revision
        result = 31 * result + System.identityHashCode(preview)
        return result
    }
}

@Composable
private fun WallPaint(token: WallToken) {
    val context = LocalContext.current
    var bitmap by remember(token.kind, token.revision, token.preview) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(token.kind, token.revision, token.preview) {
        if (token.kind != "image") {
            bitmap = null
            return@LaunchedEffect
        }
        val bytes = token.preview ?: withContext(Dispatchers.IO) {
            try {
                ChatStore.readWallpaper(context)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        bitmap = if (bytes == null || bytes.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    ChatMedia.decodeForDisplay(bytes, 1080)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
        }
    }
    val swatch = ChatTheme.wallpapers.getOrNull(token.color) ?: Color.Transparent
    Box(
        Modifier
            .fillMaxSize()
            .background(if (token.kind == "color") swatch else Color.Transparent),
    ) {
        val shown = bitmap
        if (token.kind == "image" && shown != null) {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            WallGlassSource(shown)
        }
    }
}

/**
 * Publishes a very small, blurred copy of the wallpaper, placed where it sits in the window, so
 * glass cards in the chat show the photo frosted behind them. Cleared when the wallpaper leaves.
 *
 * The copy is made once per wallpaper size on a background thread ([AppBgEngine.wallCopy]), never
 * while composing, and the position is only the rectangle, so scrolling or the keyboard moving the
 * screen never rebuilds it.
 */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
private fun WallGlassSource(photo: Bitmap) {
    var at by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val mine = remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(photo) {
        androidx.compose.runtime.snapshotFlow { box }
            .filter { it.width >= 8 && it.height >= 8 }
            .distinctUntilChanged()
            .debounce(150)
            .collectLatest { size ->
                val made = withContext(Dispatchers.Default) {
                    try {
                        AppBgEngine.wallCopy(photo, size.width, size.height).asImageBitmap()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                }
                if (made != null) {
                    mine.value = made
                    Backdrop.wall = made
                }
            }
    }
    LaunchedEffect(at, box) {
        if (box.width >= 8 && box.height >= 8) {
            Backdrop.wallRect = androidx.compose.ui.geometry.Rect(at.x, at.y, at.x + box.width, at.y + box.height)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            if (Backdrop.wall === mine.value) {
                Backdrop.wall = null
                Backdrop.wallRect = androidx.compose.ui.geometry.Rect.Zero
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                at = it.positionOnScreen() - Backdrop.origin
                box = it.size
            },
    )
}
