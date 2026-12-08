package com.nextlayer.betweenly.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A mood and its emoji. The key is what is stored and sent. [label] is 0 for the extra emoji. */
internal class Mood(val key: String, val emoji: String, val label: Int)

internal val moods = listOf(
    Mood("happy", "\uD83D\uDE0A", R.string.mood_happy),
    Mood("love", "\uD83D\uDE0D", R.string.mood_love),
    Mood("cuddly", "\uD83E\uDD70", R.string.mood_cuddly),
    Mood("flirty", "\uD83D\uDE0F", R.string.mood_flirty),
    Mood("horny", "\uD83E\uDD75", R.string.mood_horny),
    Mood("sleepy", "\uD83D\uDE34", R.string.mood_sleepy),
    Mood("bored", "\uD83D\uDE12", R.string.mood_bored),
    Mood("angry", "\uD83D\uDE21", R.string.mood_angry),
    Mood("sad", "\uD83D\uDE22", R.string.mood_sad),
    Mood("anxious", "\uD83D\uDE30", R.string.mood_anxious),
)

/** More emoji behind the plus. Their key is the emoji itself. */
internal val extraEmoji: List<String> = listOf(
    "\uD83D\uDE02", "\uD83E\uDD79", "\uD83D\uDE0E", "\uD83E\uDD17", "\uD83D\uDE18", "\uD83E\uDD12", "\uD83D\uDE2D",
    "\uD83D\uDE44", "\uD83E\uDD14", "\uD83D\uDE24", "\uD83E\uDD71", "\uD83E\uDD29", "\uD83D\uDE0C", "\uD83D\uDE07",
    "\uD83D\uDE2C", "\uD83E\uDD2F", "\uD83E\uDD73", "\uD83D\uDE0B", "\uD83D\uDC94", "\uD83D\uDD25", "\uD83D\uDCA4",
    "\u2615", "\uD83C\uDF55", "\uD83C\uDFAE", "\uD83D\uDCAA", "\uD83C\uDFC3", "\uD83D\uDEC1", "\uD83C\uDF77",
    "\uD83C\uDFAC", "\uD83C\uDF27", "\u2728", "\uD83D\uDE08", "\uD83E\uDEE0", "\uD83D\uDE35", "\uD83E\uDD2D", "\uD83E\uDEF6",
)

internal fun moodOf(key: String?): Mood? {
    if (key.isNullOrBlank()) return null
    // A picture sticker: widgets and month cells show a heart in its place.
    if (MoodStickers.isSticker(key)) return Mood(key, "\uD83D\uDC9E", 0)
    moods.firstOrNull { it.key == key }?.let { return it }
    // Extra emoji are stored as the emoji itself. Anything with plain letters is an unknown word.
    return if (key.none { it in 'a'..'z' || it in 'A'..'Z' }) Mood(key, key, 0) else null
}

/** The emoji for a stored mood word, for widgets and cards. */
fun moodEmoji(key: String?): String? = moodOf(key)?.emoji

/**
 * When a mood record happened, in epoch millis. New records carry "at". Old hourly records carry
 * "day" and "hr" in their owner's local time, so they land half way through that hour.
 */
internal fun momentOf(item: SharedItem, partnerMin: Int?): Long? {
    val at = item.d.optLong("at", 0L)
    if (at > 0L) return at
    val day = item.d.optString("day")
    if (day.isEmpty() || !item.d.has("hr")) return null
    val zone: ZoneId = if (!item.mine && partnerMin != null) ZoneOffset.ofTotalSeconds(partnerMin * 60) else ZoneId.systemDefault()
    return try {
        LocalDate.parse(day).atTime(item.d.optInt("hr").coerceIn(0, 23), 30).atZone(zone).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}

/** The mood for a widget or card: the latest one of today. Data format is unchanged for old readers. */
fun moodNowKey(items: List<SharedItem>, mine: Boolean): String? {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var best = Long.MIN_VALUE
    var key: String? = null
    for (it in items) {
        if (it.mine != mine) continue
        val m = it.d.optString("m")
        if (m.isEmpty()) continue
        val at = momentOf(it, null) ?: continue
        if (Instant.ofEpochMilli(at).atZone(zone).toLocalDate() != today) continue
        if (at >= best) { best = at; key = m }
    }
    return key
}

/** Like [moodNowKey], but the whole record, so a sticker's picture can be shown. */
fun moodNowItem(items: List<SharedItem>, mine: Boolean): SharedItem? {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var best = Long.MIN_VALUE
    var out: SharedItem? = null
    for (it in items) {
        if (it.mine != mine) continue
        if (it.d.optString("m").isEmpty()) continue
        val at = momentOf(it, null) ?: continue
        if (Instant.ofEpochMilli(at).atZone(zone).toLocalDate() != today) continue
        if (at >= best) { best = at; out = it }
    }
    return out
}

/** The previous day stays editable until 2 am of the next day. */
private fun canEditDay(day: LocalDate, today: LocalDate, hourNow: Int): Boolean =
    day == today || (day == today.minusDays(1) && hourNow < 2)

/**
 * The mood timeline. One day runs from 12 am to 12 am in my time, with her local time beside it. Each
 * tap on an emoji sticks a sticker at the exact moment; your stickers sit in your lane and hers in hers.
 * Swipe or use the arrows to change day. Today is the newest day, and the day before stays editable
 * until 2 am. Only the timeline card scrolls, and it opens on the current time.
 *
 * DATA-FLOW: a mood word and a timestamp (plus the old day and hour fields), encrypted, to the partner via the relay.
 */
@Composable
fun MoodScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val items by rememberShared("mood")
    val zone = remember { ZoneId.systemDefault() }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowMs = System.currentTimeMillis()
        }
    }
    val nowZ = Instant.ofEpochMilli(nowMs).atZone(zone)
    val today = nowZ.toLocalDate()
    val partnerMin = remember(nowMs / 60_000) { Store.partnerTzMinutes(context) }
    // Minutes her clock is ahead of mine (negative when behind). Null until her time zone is known.
    val diffMin: Int? = partnerMin?.let { it - zone.rules.getOffset(Instant.ofEpochMilli(nowMs)).totalSeconds / 60 }

    var picked by remember { mutableStateOf(today) }
    var monthOpen by remember { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var info by remember { mutableStateOf<String?>(null) }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }

    val stickers = remember(items, partnerMin) { buildStickers(items, partnerMin, zone) }
    val editable = canEditDay(picked, today, nowZ.hour)

    fun go(day: LocalDate) {
        if (day > today || day == picked) return
        picked = day
        info = null
    }
    val goUpdated = rememberUpdatedState<(Int) -> Unit> { step -> go(picked.plusDays(step.toLong())) }

    fun add(key: String, img: String? = null) {
        if (!editable) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val at = if (picked == today) System.currentTimeMillis()
        else picked.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 60_000L
        val z = Instant.ofEpochMilli(at).atZone(zone)
        val d = JSONObject().put("m", key).put("at", at).put("day", z.toLocalDate().toString()).put("hr", z.hour)
        if (img != null) d.put("img", img)
        AppScope.scope.launch { Shared.put(context, "mood", null, d) }
    }

    fun remove(s: Sticker) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        info = null
        AppScope.scope.launch { Shared.remove(context, "mood", s.id) }
    }

    FeatureScaffold(stringResource(R.string.mood_title), onBack) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MoodDateBar(
                day = picked,
                today = today,
                monthOpen = monthOpen,
                onPrev = { go(picked.minusDays(1)) },
                onNext = { go(picked.plusDays(1)) },
                onToggleMonth = { month = YearMonth.from(picked); monthOpen = !monthOpen },
            )
            MoodChooser(enabled = editable, onPick = { k, img -> add(k, img) })
            Text(
                info ?: stringResource(if (editable) R.string.mood_hint else R.string.mood_read_only),
                style = MaterialTheme.typography.labelMedium,
                color = LdColors.colors.inkMuted,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
            if (monthOpen) {
                MoodMonthPanel(
                    month = month,
                    today = today,
                    picked = picked,
                    stickers = stickers,
                    zone = zone,
                    onMonth = { month = it },
                    onPick = { go(it); monthOpen = false },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            } else {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            var acc = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { acc = 0f },
                                onDragEnd = {
                                    if (acc > 90f) goUpdated.value(-1) else if (acc < -90f) goUpdated.value(1)
                                    acc = 0f
                                },
                                onDragCancel = { acc = 0f },
                            ) { _, dx -> acc += dx }
                        },
                ) {
                    AnimatedContent(
                        targetState = picked,
                        transitionSpec = {
                            val d = if (targetState > initialState) 1 else -1
                            (slideInHorizontally(tween<IntOffset>(Motion.MED)) { it / 6 * d } + fadeIn(tween(Motion.MED))) togetherWith
                                (slideOutHorizontally(tween<IntOffset>(Motion.FAST)) { -it / 6 * d } + fadeOut(tween(Motion.FAST)))
                        },
                        label = "moodDay",
                    ) { day ->
                        MoodTimeline(
                            day = day,
                            today = today,
                            nowMs = nowMs,
                            zone = zone,
                            diffMin = diffMin,
                            stickers = stickers,
                            meName = me,
                            herName = her,
                            editable = canEditDay(day, today, nowZ.hour),
                            onInfo = { info = it },
                            onRemove = { remove(it) },
                        )
                    }
                }
            }
            Box(Modifier.padding(bottom = 8.dp))
        }
    }
}
