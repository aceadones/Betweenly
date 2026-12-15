package com.nextlayer.betweenly.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/**
 * The reply strip above the input. A dark glass card, so it stays readable over any
 * wallpaper, with an accent bar, the sender, a one-line preview and a close button.
 * It sits in the composer column, so the message list is already padded for it.
 */
@Composable
fun ReplyBar(
    quoted: ChatMessage,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val name = if (quoted.outgoing) {
        stringResource(R.string.you)
    } else {
        Store.partnerName(context).ifBlank { stringResource(R.string.partner_fallback) }
    }
    val preview = replySnippet(quoted).replace('\n', ' ')
    val bar = 3.dp
    val accent = LdColors.primary
    val press = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 56.dp)
            .darkGlass(RoundedCornerShape(18.dp))
            .drawBehind {
                drawRect(color = accent, size = Size(bar.toPx(), size.height))
            }
            .padding(start = bar + 12.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                name,
                color = LdColors.onGlass,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                preview,
                color = LdColors.onGlassMuted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (quoteThumbKind(quoted) != null) {
            Spacer(Modifier.width(8.dp))
            QuoteThumb(quoted)
        }
        Box(
            Modifier
                .size(48.dp)
                .clickable(interactionSource = press, indication = null, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            LuIcon(
                Lu.X,
                contentDescription = stringResource(R.string.chat_reply_cancel),
                tint = LdColors.onGlass,
                size = 20.dp,
            )
        }
    }
}
