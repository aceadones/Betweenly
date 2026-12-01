package com.nextlayer.betweenly.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.ChatStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val quickEmoji = listOf("\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDC4D", "\uD83D\uDD25", "\uD83D\uDE4F")
private const val HEART = "\u2764\uFE0F"

/** The Moments this phone pinned to the top of its grid (up to three). Kept on this phone only. */
internal object MomentPins {
    private const val FILE = "moment_pins"
    private const val KEY = "ids"
    const val LIMIT = 3
    private val flow = MutableStateFlow<List<String>?>(null)

    fun state(context: android.content.Context): StateFlow<List<String>> {
        if (flow.value == null) flow.value = read(context.applicationContext)
        @Suppress("UNCHECKED_CAST")
        return flow as StateFlow<List<String>>
    }

    /** Pins or unpins [id]. False when three are already pinned. */
    fun toggle(context: android.content.Context, id: String): Boolean {
        val app = context.applicationContext
        val now = flow.value ?: read(app)
        val next = if (id in now) now - id else if (now.size >= LIMIT) return false else listOf(id) + now
        flow.value = next
        try {
            app.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString(",")).apply()
        } catch (_: Exception) {
            // The pin still shows for this session.
        }
        return true
    }

    private fun read(app: android.content.Context): List<String> = try {
        app.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).getString(KEY, "").orEmpty().split(',').filter { it.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

/**
 * Moments: a profile-style page (two avatars, the title, then a three-column grid of photos), tap one to
 * scroll through the posts like a feed, with a heart, comments in a bottom sheet, and download. Hold a photo
 * for more. Photos are ordinary end-to-end encrypted attachments flagged `fr`; comments are small `fcom`
 * messages. They live in the chat store but never show in the chat.
 *
 * DATA-FLOW: the same encrypted paths as chat (file upload plus a message pointer). Nothing else leaves the phone.
 */
@Composable
fun FrameScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val rev by ChatStore.changes.collectAsState()
    var posts by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var comments by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    LaunchedEffect(rev) {
        val all = withContext(Dispatchers.IO) { ChatStore.list(context) }
        posts = all.filter { it.json.optInt("fr") == 1 && it.json.optString("t") == "att" && it.json.optInt("arch") != 1 }
            .sortedByDescending { it.ts }
        comments = all.filter { it.json.optString("t") == "fcom" }.sortedBy { it.ts }
    }
    val pins by remember { MomentPins.state(context) }.collectAsState()
    val ordered = remember(posts, pins) {
        pins.mapNotNull { id -> posts.firstOrNull { it.id == id } } + posts.filter { it.id !in pins }
    }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<ChatMessage?>(null) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) pending = uri
    }
    BackHandler { if (openId != null) openId = null else onBack() }
    val inFeed = openId != null && ordered.any { it.id == openId }
    Box(Modifier.fillMaxSize()) {
        AppBackground(Modifier.fillMaxSize())
        if (inFeed) {
            PostFeed(ordered, openId!!, comments, pins, onBack = { openId = null })
        } else {
            MomentsHome(
                posts = ordered,
                pins = pins,
                onOpen = { openId = it.id },
                onMenu = { menuFor = it },
                onAdd = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            )
        }
        menuFor?.let { post ->
            MomentMenu(post, post.id in pins, onClose = { menuFor = null })
        }
        val uri = pending
        if (uri != null) {
            var caption by remember(uri) { mutableStateOf("") }
            val preview by produceBitmap(uri)
            Box(
                Modifier.fillMaxSize().background(Color(0xE6000000)).clickable { pending = null },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .padding(24.dp)
                        .clip(RoundedCornerShape(LdRadius.card))
                        .background(Color(0xFF1B1015))
                        .clickable(enabled = false) {}
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    preview?.let {
                        Image(
                            it.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    BasicTextField(
                        value = caption,
                        onValueChange = { caption = it.take(500) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                        cursorBrush = SolidColor(Color.White),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x22FFFFFF))
                            .padding(12.dp),
                        decorationBox = { inner ->
                            if (caption.isEmpty()) Text(stringResource(R.string.frame_caption), color = Color(0x99FFFFFF))
                            inner()
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.frame_cancel),
                            modifier = Modifier.clickable { pending = null }.padding(8.dp),
                            color = Color.White,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            stringResource(R.string.frame_post),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(LdColors.primary)
                                .clickable {
                                    com.nextlayer.betweenly.ui.ChatController.sendFramePhoto(context, uri, caption)
                                    pending = null
                                }
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/** The profile-style page: two avatars, the title, then the grid. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MomentsHome(
    posts: List<ChatMessage>,
    pins: List<String>,
    onOpen: (ChatMessage) -> Unit,
    onMenu: (ChatMessage) -> Unit,
    onAdd: () -> Unit,
) {
    val context = LocalContext.current
    val storeRev by Store.changes.collectAsState()
    val me = remember(storeRev) { Store.myName(context).ifBlank { context.getString(R.string.you) } }
    val her = remember(storeRev) { Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) } }
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 18.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.height(104.dp).width(168.dp)) {
                            RoundAvatar(storeRev, { Store.myAvatar(context) }, me, 104.dp, Modifier.align(Alignment.CenterStart))
                            RoundAvatar(storeRev, { Store.partnerAvatar(context) }, her, 104.dp, Modifier.align(Alignment.CenterEnd))
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            stringResource(R.string.moments_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = LdColors.colors.ink,
                        )
                        Text(
                            if (posts.isEmpty()) stringResource(R.string.moments_you_and, her)
                            else if (posts.size == 1) stringResource(R.string.moments_count_one)
                            else stringResource(R.string.moments_count, posts.size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LdColors.colors.inkMuted,
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 14.dp),
                    ) { GlassIconButton(onAdd, Lu.ImagePlus, stringResource(R.string.frame_add)) }
                }
            }
            if (posts.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                    Text(
                        stringResource(R.string.frame_empty),
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        color = LdColors.colors.inkMuted,
                    )
                }
            }
            gridItems(posts, key = { it.id }) { post ->
                Box(
                    Modifier
                        .aspectRatio(0.75f)
                        .background(Color(0x22000000))
                        .combinedClickable(onClick = { onOpen(post) }, onLongClick = { onMenu(post) }),
                ) {
                    FramePhoto(post, Modifier.fillMaxSize(), fixed = true, maxEdge = 540)
                    if (post.id in pins) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center,
                        ) { LuIcon(Lu.Pin, null, tint = Color.White, size = 13.dp) }
                    }
                }
            }
        }
    }
}

/** What a long press on a photo offers. Pin, download, and for my own photos archive and delete. */
@Composable
private fun MomentMenu(post: ChatMessage, pinned: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF1A1A1F) else Color.White
    val ink = if (dark) Color.White else Color(0xFF111318)
    if (confirmDelete) {
        DeleteMomentDialog(onCancel = { confirmDelete = false }, onConfirm = {
            confirmDelete = false
            ChatController.unsend(context, post.id)
            onClose()
        })
        return
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.clip(RoundedCornerShape(20.dp)).background(bg).padding(vertical = 8.dp),
        ) {
            MenuLine(if (pinned) Lu.Pin else Lu.Pin, stringResource(if (pinned) R.string.moment_unpin else R.string.moment_pin), ink) {
                val ok = MomentPins.toggle(context, post.id)
                if (!ok) android.widget.Toast.makeText(context, context.getString(R.string.moment_pin_limit), android.widget.Toast.LENGTH_SHORT).show()
                onClose()
            }
            MenuLine(Lu.Download, stringResource(R.string.frame_download), ink) {
                toastSaved(context, post.id)
                onClose()
            }
            if (post.outgoing) {
                MenuLine(Lu.Archive, stringResource(R.string.frame_archive), ink) {
                    ChatController.setArchived(context, post.id, true)
                    android.widget.Toast.makeText(context, context.getString(R.string.frame_archived_toast), android.widget.Toast.LENGTH_SHORT).show()
                    onClose()
                }
                MenuLine(Lu.Trash2, stringResource(R.string.frame_delete), Color(0xFFFF6B7F)) { confirmDelete = true }
            }
        }
    }
}

@Composable
private fun MenuLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LuIcon(icon, null, tint = color, size = 22.dp)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

@Composable
private fun DeleteMomentDialog(onCancel: () -> Unit, onConfirm: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.frame_delete_title)) },
        text = { Text(stringResource(R.string.frame_delete_text)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onConfirm) { Text(stringResource(R.string.frame_delete), color = Color(0xFFFF6B7F)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.pair_cancel)) } },
    )
}

private fun toastSaved(context: android.content.Context, id: String) {
    val ok = savePostPhoto(context, id)
    android.widget.Toast.makeText(
        context,
        context.getString(if (ok) R.string.partner_photo_saved else R.string.partner_photo_failed),
        android.widget.Toast.LENGTH_SHORT,
    ).show()
}

/** The posts one after another, starting at [startId]. Heart, comment and download sit under each photo. */
@Composable
private fun PostFeed(posts: List<ChatMessage>, startId: String, comments: List<ChatMessage>, pins: List<String>, onBack: () -> Unit) {
    val context = LocalContext.current
    val start = posts.indexOfFirst { it.id == startId }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = start)
    var commentsFor by remember { mutableStateOf<String?>(null) }
    var zoomId by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<ChatMessage?>(null) }
    var deleteFor by remember { mutableStateOf<ChatMessage?>(null) }
    val commentPost = posts.firstOrNull { it.id == commentsFor }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                ScreenHeader(stringResource(R.string.moments_posts), onBack)
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                items(posts, key = { it.id }) { post ->
                    PostItem(
                        post = post,
                        commentCount = comments.count { it.json.optString("p") == post.id },
                        onZoom = { zoomId = post.id },
                        onComments = { commentsFor = post.id },
                        onMenu = { menuFor = post },
                        onDelete = { deleteFor = post },
                    )
                }
            }
        }
        if (commentPost != null) {
            CommentsSheet(commentPost, comments.filter { it.json.optString("p") == commentPost.id }, onClose = { commentsFor = null })
        }
        zoomId?.let { PhotoZoom(it, onClose = { zoomId = null }) }
        menuFor?.let { MomentMenu(it, it.id in pins, onClose = { menuFor = null }) }
        deleteFor?.let { post ->
            DeleteMomentDialog(onCancel = { deleteFor = null }, onConfirm = {
                deleteFor = null
                ChatController.unsend(context, post.id)
            })
        }
    }
}

@Composable
private fun PostItem(
    post: ChatMessage,
    commentCount: Int,
    onZoom: () -> Unit,
    onComments: () -> Unit,
    onMenu: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val storeRev by Store.changes.collectAsState()
    val name = authorName(context, post.outgoing)
    val ink = LdColors.colors.ink
    val muted = LdColors.colors.inkMuted
    val mx = post.json.optString("mx")
    val rx = post.json.optString("rx")
    val liked = mx == HEART
    val likedBy = buildList {
        if (mx == HEART) add(context.getString(R.string.you))
        if (rx == HEART) add(Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) })
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundAvatar(storeRev, { if (post.outgoing) Store.myAvatar(context) else Store.partnerAvatar(context) }, name, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1)
                Text(lastSeenPhrase(context, post.ts), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onMenu),
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.EllipsisVertical, stringResource(R.string.draw_more), tint = ink, size = 22.dp) }
        }
        FramePhoto(post, Modifier.fillMaxWidth().clickable(onClick = onZoom), natural = true)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ActionIcon(onClick = { ChatController.react(context, post.id, HEART) }) {
                if (liked) Text(HEART, fontSize = 24.sp) else LuIcon(Lu.Heart, stringResource(R.string.frame_react), tint = ink, size = 26.dp)
            }
            ActionIcon(onClick = onComments) {
                LuIcon(Lu.MessageCircle, stringResource(R.string.frame_comment), tint = ink, size = 26.dp)
            }
            ActionIcon(onClick = { toastSaved(context, post.id) }) {
                LuIcon(Lu.Download, stringResource(R.string.frame_download), tint = ink, size = 26.dp)
            }
            Spacer(Modifier.weight(1f))
            if (post.outgoing) {
                ActionIcon(onClick = {
                    ChatController.setArchived(context, post.id, true)
                    android.widget.Toast.makeText(context, context.getString(R.string.frame_archived_toast), android.widget.Toast.LENGTH_SHORT).show()
                }) { LuIcon(Lu.Archive, stringResource(R.string.frame_archive), tint = ink, size = 26.dp) }
                ActionIcon(onClick = onDelete) {
                    LuIcon(Lu.Trash2, stringResource(R.string.frame_delete), tint = Color(0xFFFF6B7F), size = 26.dp)
                }
            }
        }
        if (likedBy.isNotEmpty()) {
            Text(
                stringResource(R.string.moments_liked_by, likedBy.joinToString(" & ")),
                modifier = Modifier.padding(horizontal = 14.dp),
                style = MaterialTheme.typography.titleSmall,
                color = ink,
            )
        }
        val caption = post.json.optString("text")
        if (caption.isNotBlank()) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(name) }
                    append("  ")
                    append(caption)
                },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = ink,
            )
        }
        Text(
            when (commentCount) {
                0 -> stringResource(R.string.moments_add_comment)
                1 -> stringResource(R.string.moments_view_one_comment)
                else -> stringResource(R.string.moments_view_comments, commentCount)
            },
            modifier = Modifier.clickable(onClick = onComments).padding(horizontal = 14.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
        )
    }
}

@Composable
private fun ActionIcon(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Comments in a sheet that rises from the bottom, like Instagram. Solid and dark in dark mode so it stays readable. */
@Composable
private fun CommentsSheet(post: ChatMessage, comments: List<ChatMessage>, onClose: () -> Unit) {
    val context = LocalContext.current
    val storeRev by Store.changes.collectAsState()
    val dark = isSystemInDarkTheme()
    val bg = if (dark) Color(0xFF17171C) else Color.White
    val ink = if (dark) Color.White else Color(0xFF111318)
    val muted = if (dark) Color(0xFFA6A6B0) else Color(0xFF6B6B76)
    val field = if (dark) Color(0xFF2A2A31) else Color(0xFFF0F0F3)
    var replyTo by remember { mutableStateOf<ChatMessage?>(null) }
    var draft by remember { mutableStateOf("") }
    var stickerOpen by remember { mutableStateOf(false) }
    // The floating pet would sit on top of the sheet, so it steps aside while the sheet is open.
    androidx.compose.runtime.DisposableEffect(Unit) {
        PetOverlayGate.hidden = true
        onDispose { PetOverlayGate.hidden = false }
    }
    val byId = comments.associateBy { it.id }
    fun root(c: ChatMessage): String {
        var cur = c
        var guard = 0
        while (guard++ < 20) cur = byId[cur.json.optString("r")] ?: break
        return cur.id
    }
    val tops = comments.filter { byId[it.json.optString("r")] == null }
    val replies = comments.filter { byId[it.json.optString("r")] != null }.groupBy { root(it) }
    val postName = authorName(context, post.outgoing)
    fun send() {
        if (draft.isBlank()) return
        ChatController.sendComment(context, post.id, replyTo?.id, draft)
        draft = ""
        replyTo = null
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x99000000))
                .clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { onClose() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .imePadding()
                .fillMaxWidth()
                .fillMaxHeight(0.72f)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(bg)
                .clickable(enabled = false) {},
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(44.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(muted.copy(alpha = 0.5f)))
            }
            Text(
                stringResource(R.string.moments_comments),
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = ink,
            )
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (comments.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.moments_no_comments),
                            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                            color = muted,
                        )
                    }
                }
                tops.forEach { c ->
                    item(key = c.id) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            SheetComment(c, 0, ink, muted, storeRev) { replyTo = c }
                            replies[c.id].orEmpty().forEach { r -> SheetComment(r, 1, ink, muted, storeRev) { replyTo = r } }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                quickEmoji.forEach { e ->
                    Text(e, modifier = Modifier.clip(CircleShape).clickable { draft = (draft + e).take(500) }.padding(6.dp), fontSize = 26.sp)
                }
            }
            replyTo?.let { target ->
                Row(
                    Modifier.fillMaxWidth().background(field).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.frame_replying, authorName(context, target.outgoing)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        color = muted,
                    )
                    Text("\u2715", modifier = Modifier.clickable { replyTo = null }.padding(4.dp), color = muted)
                }
            }
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoundAvatar(storeRev, { Store.myAvatar(context) }, Store.myName(context).ifBlank { context.getString(R.string.you) }, 40.dp)
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(field)
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it.take(500) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
                        cursorBrush = SolidColor(ink),
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (draft.isEmpty()) Text(stringResource(R.string.moments_comment_hint, postName), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            inner()
                        },
                    )
                    if (draft.isBlank()) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable { stickerOpen = true },
                            contentAlignment = Alignment.Center,
                        ) { LuIcon(Lu.Sparkles, stringResource(R.string.mood_stickers), tint = ink, size = 22.dp) }
                    } else {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(LdColors.primary).clickable { send() },
                            contentAlignment = Alignment.Center,
                        ) { LuIcon(Lu.Send, stringResource(R.string.chat_send), tint = Color.White, size = 18.dp) }
                    }
                }
            }
        }
        if (stickerOpen) {
            StickerSheet(
                onPick = { img ->
                    ChatController.sendStickerComment(context, post.id, replyTo?.id, img)
                    replyTo = null
                    stickerOpen = false
                },
                onClose = { stickerOpen = false },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Composable
private fun SheetComment(c: ChatMessage, depth: Int, ink: Color, muted: Color, storeRev: Int, onReply: () -> Unit) {
    val context = LocalContext.current
    val name = authorName(context, c.outgoing)
    val mx = c.json.optString("mx")
    val rx = c.json.optString("rx")
    val liked = mx == HEART || rx == HEART
    Row(
        Modifier.fillMaxWidth().padding(start = (depth * 40).dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoundAvatar(storeRev, { if (c.outgoing) Store.myAvatar(context) else Store.partnerAvatar(context) }, name, if (depth == 0) 40.dp else 30.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = ink)
                Text(lastSeenPhrase(context, c.ts), style = MaterialTheme.typography.labelSmall, color = muted)
            }
            val stk = c.json.optString("img")
            if (stk.isNotEmpty()) MoodPic(c.id, MoodStickers.IMG + "c", stk, Modifier.size(96.dp))
            else Text(c.json.optString("text"), style = MaterialTheme.typography.bodyLarge, color = ink)
            Text(
                stringResource(R.string.frame_reply),
                modifier = Modifier.clickable(onClick = onReply).padding(vertical = 2.dp),
                style = MaterialTheme.typography.labelLarge,
                color = muted,
            )
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable { ChatController.react(context, c.id, HEART) },
            contentAlignment = Alignment.Center,
        ) {
            if (liked) Text(HEART, fontSize = 18.sp) else LuIcon(Lu.Heart, null, tint = muted, size = 20.dp)
        }
    }
}

/** Decodes a small preview of [uri] off the main thread. */
@Composable
private fun produceBitmap(uri: Uri): androidx.compose.runtime.State<Bitmap?> {
    val context = LocalContext.current
    return androidx.compose.runtime.produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            try {
                sampleUri(context, uri, 720)
            } catch (_: Exception) {
                null
            }
        }
    }
}

@Composable
internal fun FramePhoto(post: ChatMessage, modifier: Modifier, fixed: Boolean = false, natural: Boolean = false, maxEdge: Int = 1080) {
    val context = LocalContext.current
    val w = post.json.optInt("w")
    val h = post.json.optInt("h")
    val ratio = if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).let { if (natural) it.coerceIn(0.2f, 5f) else it.coerceIn(0.75f, 1.5f) } else 1f
    val fit = if (natural) ContentScale.FillWidth else ContentScale.Crop
    LaunchedEffect(post.id) {
        val has = withContext(Dispatchers.IO) { ChatStore.hasAttachment(context, post.id) }
        if (!has && !post.outgoing) ChatStore.fetch(context, post.id)
    }
    var thumb by remember(post.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(post.id) {
        val b64 = post.json.optString("thumb")
        thumb = if (b64.isEmpty()) null else withContext(Dispatchers.IO) {
            try {
                ChatMedia.decodeForDisplay(Base64.decode(b64, Base64.DEFAULT), 480)
            } catch (_: Exception) {
                null
            }
        }
    }
    Box((if (fixed) modifier else modifier.aspectRatio(ratio)).background(Color(0x22000000))) {
        thumb?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = fit)
        }
        ChatFrame(post.id, false, maxEdge, Modifier.fillMaxSize(), stringResource(R.string.moments_photo_cd), fit)
    }
}

private fun authorName(context: android.content.Context, mine: Boolean): String =
    if (mine) Store.myName(context).ifBlank { context.getString(R.string.you) }
    else Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) }

/** Saves the original photo of a Moments post to Pictures/Betweenly. This phone only. */
private fun savePostPhoto(context: android.content.Context, id: String): Boolean = try {
    val bytes = ChatStore.readAttachment(context, id) ?: return false
    val jpeg = bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    val (ext, mime) = if (jpeg) "jpg" to "image/jpeg" else when (sniffImageMime(bytes)) { "image/webp" -> "webp" to "image/webp"; "image/gif" -> "gif" to "image/gif"; else -> "png" to "image/png" }
    val file = "Betweenly-${System.currentTimeMillis()}.$ext"
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, file)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, mime)
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Betweenly")
        }
        val uri = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) false else context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
    } else {
        val dir = context.getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES)
        if (dir == null) false else { java.io.File(dir, file).writeBytes(bytes); true }
    }
} catch (_: Exception) {
    false
}

/** The photo on its own, full screen. Pinch to zoom, drag to move, double tap to zoom in and out. */
@Composable
internal fun PhotoZoom(id: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val bmp by androidx.compose.runtime.produceState<Bitmap?>(null, id) {
        value = withContext(Dispatchers.IO) {
            try { ChatStore.readAttachment(context, id)?.let { ChatMedia.decodeForDisplay(it, 2560) } } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
        }
    }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val shown = bmp
            if (shown != null) {
                Image(
                    shown.asImageBitmap(), null,
                    Modifier
                        .fillMaxSize()
                        .androidx_pointer(
                            onTransform = { zoom, pan ->
                                val next = (scale * zoom).coerceIn(1f, 8f)
                                scale = next
                                offset = if (next <= 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
                            },
                            onDouble = {
                                if (scale > 1f) { scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero } else scale = 3f
                            },
                        )
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                    contentScale = ContentScale.Fit,
                )
            }
            Box(
                Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(12.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0x66000000))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { LuIcon(Lu.X, stringResource(R.string.back), tint = Color.White, size = 22.dp) }
        }
    }
}

private fun Modifier.androidx_pointer(onTransform: (Float, androidx.compose.ui.geometry.Offset) -> Unit, onDouble: () -> Unit): Modifier =
    this
        .pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> onTransform(zoom, pan) } }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDouble() }) }

/** My archived Moments posts: bring one back to the feed, or delete it. Opened from the Profile. */
@Composable
internal fun ArchivedPosts(onClose: () -> Unit) {
    val context = LocalContext.current
    val rev by ChatStore.changes.collectAsState()
    var posts by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    LaunchedEffect(rev) {
        posts = withContext(Dispatchers.IO) {
            ChatStore.list(context)
                .filter { it.outgoing && it.json.optInt("fr") == 1 && it.json.optString("t") == "att" && it.json.optInt("arch") == 1 }
                .sortedByDescending { it.ts }
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF2140A10)).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.frame_archived_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color(0x33FFFFFF)).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { LuIcon(Lu.X, stringResource(R.string.back), tint = Color.White, size = 22.dp) }
            }
            if (posts.isEmpty()) {
                Text(stringResource(R.string.frame_archived_empty), color = Color.White.copy(alpha = 0.7f))
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(posts, key = { it.id }) { post ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FramePhoto(post, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)), natural = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.frame_restore),
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(LdColors.primary).clickable { ChatController.setArchived(context, post.id, false) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                color = Color.White, style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                stringResource(R.string.frame_delete),
                                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).clickable { ChatController.unsend(context, post.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                color = Color(0xFFFF6B7F), style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}
