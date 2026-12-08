package com.nextlayer.betweenly.ui

import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.nextlayer.betweenly.EmojiPacks

/** The chosen emoji font as a Compose family, or null when the phone's own emoji are in use. Redraws on change. */
@Composable
internal fun rememberEmojiFamily(): FontFamily? {
    val context = LocalContext.current
    EmojiPacks.init(context)
    val chosen by EmojiPacks.chosen.collectAsState()
    val rev by EmojiPacks.revision.collectAsState()
    return remember(chosen, rev) {
        EmojiPacks.typeface(context)?.let { FontFamily(Typeface(it)) }
    }
}

/** True for a piece of text that draws as an emoji (one grapheme). */
private fun isEmojiCluster(s: String): Boolean {
    var i = 0
    while (i < s.length) {
        val cp = s.codePointAt(i)
        i += Character.charCount(cp)
        if (cp == 0xFE0F || cp == 0x20E3) return true
        if (cp in 0x1F1E6..0x1F1FF) return true
        if (cp > 0x7F && UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_PRESENTATION)) return true
    }
    return false
}

/** [text] with the emoji in it set in [family]. The rest of the text is left alone. */
internal fun emojiStyled(text: String, family: FontFamily?): AnnotatedString {
    if (family == null || text.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            if (end - start >= 1 && isEmojiCluster(text.substring(start, end))) {
                addStyle(SpanStyle(fontFamily = family), start, end)
            }
            start = end
            end = it.next()
        }
    }
}

/** Text that draws its emoji with the chosen emoji style. Same as Text when the phone's own emoji are used. */
@Composable
internal fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    fontSize: TextUnit = TextUnit.Unspecified,
) {
    val family = rememberEmojiFamily()
    val shown = remember(text, family) { emojiStyled(text, family) }
    Text(
        shown,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        maxLines = maxLines,
        overflow = overflow,
        style = style,
    )
}
