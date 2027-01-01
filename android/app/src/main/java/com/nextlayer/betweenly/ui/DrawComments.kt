package com.nextlayer.betweenly.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nextlayer.betweenly.DrawNotes
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.launch

/**
 * Comments on one drawing, as a sheet from the bottom. [drawKey] says which drawing (see [DrawNotes]):
 * the shared page (comments go to and come from your partner) or a saved drawing (private notes).
 * Hold one of your own comments to delete it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DrawCommentsSheet(drawKey: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rev by DrawNotes.changes.collectAsState()
    val notes = remember(rev, drawKey) { DrawNotes.list(context, drawKey) }
    var text by remember { mutableStateOf("") }
    val shared = DrawNotes.isShared(drawKey)
    val list = rememberLazyListState()
    LaunchedEffect(notes.size) { if (notes.isNotEmpty()) list.animateScrollToItem(notes.size - 1) }
    fun send() {
        val t = text
        if (t.isBlank()) return
        text = ""
        scope.launch { DrawNotes.add(context, drawKey, t) }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(MutableInteractionSource(), indication = null, onClick = onClose),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .imePadding()
                    .clickable(MutableInteractionSource(), indication = null, onClick = {}),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = LdColors.colors.menu,
                contentColor = LdColors.colors.ink,
            ) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.draw_comments), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(if (shared) R.string.draw_comments_hint_shared else R.string.draw_comments_hint_private),
                        style = MaterialTheme.typography.bodySmall,
                        color = LdColors.colors.inkMuted,
                    )
                    if (notes.isEmpty()) {
                        Text(
                            stringResource(R.string.draw_comments_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LdColors.colors.inkMuted,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    } else {
                        LazyColumn(
                            state = list,
                            modifier = Modifier.weight(1f, fill = false).heightIn(max = 300.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(notes, key = { it.id }) { n ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (n.mine) Arrangement.End else Arrangement.Start) {
                                    Text(
                                        n.text,
                                        modifier = Modifier
                                            .widthIn(max = 280.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (n.mine) LdColors.primary else LdColors.colors.ink.copy(alpha = 0.10f))
                                            .then(
                                                if (n.mine) Modifier.combinedClickable(onClick = {}, onLongClick = { DrawNotes.delete(context, drawKey, n.id) }) else Modifier,
                                            )
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        color = if (n.mine) Color.White else LdColors.colors.ink,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicTextField(
                            value = text,
                            onValueChange = { text = it.take(DrawNotes.MAX_TEXT) },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = LdColors.colors.ink),
                            cursorBrush = SolidColor(LdColors.colors.ink),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(LdColors.colors.ink.copy(alpha = 0.08f))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            decorationBox = { inner ->
                                if (text.isEmpty()) Text(stringResource(R.string.draw_comment_hint), color = LdColors.colors.inkMuted)
                                inner()
                            },
                        )
                        Box(
                            Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(LdColors.primary)
                                .clickable(onClick = { send() }),
                            contentAlignment = Alignment.Center,
                        ) {
                            LuIcon(Lu.Send, contentDescription = stringResource(R.string.draw_comment_send), tint = Color.White, size = 20.dp)
                        }
                    }
                    Spacer(Modifier.size(2.dp))
                }
            }
        }
    }
}
