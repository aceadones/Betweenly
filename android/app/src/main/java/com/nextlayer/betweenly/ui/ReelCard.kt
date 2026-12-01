package com.nextlayer.betweenly.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.ChatMessage
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ReelKind
import com.nextlayer.betweenly.Reels
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon

/**
 * A shared Instagram reel or TikTok as a chat card in the app's own bubble style, laid out like a reel in
 * Instagram's own chats: the cover picture fills the card, the account name sits top-left, a play mark in
 * the middle, and the service's small mark bottom-left. No caption. An Instagram post (a photo) is the
 * same card with its caption underneath. Tapping opens the link, which Android hands to the Instagram
 * or TikTok app when it is installed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReelBody(message: ChatMessage, onLongPress: () -> Unit, onOpenLink: (String) -> Unit) {
    val url = message.json.optString("url")
    val kind = Reels.kindOf(url) ?: return
    val video = Reels.isShortVideo(url)
    val account = message.json.optString("title").ifBlank { Reels.handleOf(url) }.trim().trimStart('@')
    val desc = message.json.optString("desc")
    val img = message.json.optString("img")
    val shape = concentricShape(ChatTheme.bubbleRadius, 14.dp)
    val name = stringResource(if (kind == ReelKind.Instagram) R.string.reel_instagram else R.string.reel_tiktok)
    Column(
        Modifier
            .width(220.dp)
            .combinedClickable(onClick = { if (url.isNotEmpty()) onOpenLink(url) }, onLongClick = onLongPress),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (video) 9f / 14f else 4f / 5f)
                .clip(shape)
                .background(
                    if (kind == ReelKind.Instagram) {
                        Brush.linearGradient(listOf(Color(0xFF8134AF), Color(0xFFDD2A7B), Color(0xFFF58529)))
                    } else {
                        Brush.linearGradient(listOf(Color(0xFF111111), Color(0xFF2B2B2B)))
                    },
                ),
        ) {
            // With no cover picture the plain brand colour stays behind.
            if (img.isNotEmpty()) ThumbImage(img, Modifier.fillMaxSize(), name, ContentScale.Crop)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))),
            )
            Text(
                account.ifBlank { name },
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 10.dp, end = 12.dp),
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (video) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.40f)),
                    contentAlignment = Alignment.Center,
                ) {
                    LuIcon(Lu.Play, contentDescription = null, tint = Color.White, size = 26.dp)
                }
            }
            PlatformBadge(kind, Modifier.align(Alignment.BottomStart).padding(10.dp), size = 30.dp)
        }
        if (!video && desc.isNotBlank()) {
            Spacer(Modifier.size(6.dp))
            Text(desc, style = MaterialTheme.typography.bodySmall, color = ChatTheme.ink(message.outgoing), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The service's mark in a small round badge, for the corner of a card. */
@Composable
internal fun PlatformBadge(kind: ReelKind, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val bg = if (kind == ReelKind.Instagram) {
        Brush.linearGradient(listOf(Color(0xFF8134AF), Color(0xFFDD2A7B), Color(0xFFF58529)))
    } else {
        Brush.linearGradient(listOf(Color(0xFF000000), Color(0xFF000000)))
    }
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        PlatformGlyph(kind, Modifier.size(size * 0.62f))
    }
}

/** A simple drawn mark: Instagram's rounded camera outline, or TikTok's note with its two-colour edge. */
@Composable
internal fun PlatformGlyph(kind: ReelKind, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (kind == ReelKind.Instagram) {
            val sw = w * 0.11f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(sw / 2, sw / 2),
                size = Size(w - sw, h - sw),
                cornerRadius = CornerRadius(w * 0.3f, w * 0.3f),
                style = Stroke(width = sw),
            )
            drawCircle(Color.White, radius = w * 0.2f, center = Offset(w / 2, h / 2), style = Stroke(width = sw))
            drawCircle(Color.White, radius = w * 0.055f, center = Offset(w * 0.75f, h * 0.25f))
        } else {
            fun note(dx: Float, color: Color) {
                val stem = w * 0.13f
                val x = w * 0.58f + dx
                drawLine(color, Offset(x, h * 0.12f), Offset(x, h * 0.68f), strokeWidth = stem, cap = StrokeCap.Round)
                drawCircle(color, radius = w * 0.2f, center = Offset(x - w * 0.15f, h * 0.7f))
                val flag = Path().apply {
                    moveTo(x, h * 0.12f)
                    cubicTo(x + w * 0.02f, h * 0.34f, x + w * 0.2f, h * 0.3f, x + w * 0.3f, h * 0.38f)
                }
                drawPath(flag, color, style = Stroke(width = stem, cap = StrokeCap.Round))
            }
            note(-w * 0.045f, Color(0xFF25F4EE))
            note(w * 0.045f, Color(0xFFFE2C55))
            note(0f, Color.White)
        }
    }
}
