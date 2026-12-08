package com.nextlayer.betweenly.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.EmojiPacks
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import kotlinx.coroutines.launch

/** Settings > Emoji style: use the phone's own emoji, or download a set, switch to it, or delete it. */
@Composable
fun EmojiStyleSettings(snackbar: SnackbarHostState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    EmojiPacks.init(context)
    val chosen by EmojiPacks.chosen.collectAsState()
    val rev by EmojiPacks.revision.collectAsState()
    val progress by EmojiPacks.progress.collectAsState()
    val scope = rememberCoroutineScope()
    val failedText = stringResource(R.string.emoji_failed)
    val sample = "😀😍🥹👍🔥❤️🎉"

    SettingsSection(stringResource(R.string.emoji_section), modifier) {
        SettingsRow(
            title = stringResource(R.string.emoji_system),
            subtitle = stringResource(R.string.emoji_system_sub),
            icon = Lu.Smile,
            onClick = { EmojiPacks.choose(context, "system") },
            trailing = { if (chosen == "system") LuIcon(Lu.Check, stringResource(R.string.emoji_in_use), tint = LdColors.primary) },
        )
        for (pack in EmojiPacks.packs) {
            SettingsDivider()
            val downloaded = remember(rev) { EmojiPacks.isDownloaded(context, pack.id) }
            val working = progress[pack.id]
            val mb = "%.1f".format(pack.bytes / 1_000_000f)
            SettingsRow(
                title = pack.name,
                subtitle = pack.blurb + " · " + stringResource(R.string.emoji_size, mb),
                icon = Lu.Smile,
                onClick = if (downloaded) ({ EmojiPacks.choose(context, pack.id) }) else null,
                trailing = {
                    when {
                        working != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${(working * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = LdColors.onGlassMuted)
                            CircularProgressIndicator(progress = { working }, modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = LdColors.primary)
                        }
                        downloaded -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (chosen == pack.id) LuIcon(Lu.Check, stringResource(R.string.emoji_in_use), tint = LdColors.primary)
                            Action(stringResource(R.string.emoji_delete)) { EmojiPacks.delete(context, pack.id) }
                        }
                        else -> Action(stringResource(R.string.emoji_download)) {
                            scope.launch {
                                val ok = EmojiPacks.download(context, pack)
                                if (ok) EmojiPacks.choose(context, pack.id) else snackbar.showSnackbar(failedText)
                            }
                        }
                    }
                },
            )
            if (downloaded) {
                val family = remember(rev) { EmojiPacks.typefaceFor(context, pack.id)?.let { FontFamily(Typeface(it)) } }
                Text(
                    emojiStyled(sample, family),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 48.dp, bottom = 8.dp),
                )
            }
        }
        Text(
            stringResource(R.string.emoji_credits),
            style = MaterialTheme.typography.bodySmall,
            color = LdColors.onGlassMuted,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        Text(
            "OpenMoji (CC BY-SA 4.0) · Blobmoji (Apache 2.0)",
            style = MaterialTheme.typography.labelSmall,
            color = LdColors.onGlassMuted,
            modifier = Modifier.padding(bottom = 12.dp),
        )
    }
}

@Composable
private fun Action(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = LdColors.onGlass,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(LdColors.onGlass.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}
