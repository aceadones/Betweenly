package com.nextlayer.betweenly.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A mood and its emoji. The key is what is stored and sent. */
private class Mood(val key: String, val emoji: String, val label: Int)

private val moods = listOf(
    Mood("happy", "😊", R.string.mood_happy),
    Mood("love", "😍", R.string.mood_love),
    Mood("cuddly", "🥰", R.string.mood_cuddly),
    Mood("flirty", "😏", R.string.mood_flirty),
    Mood("horny", "🥵", R.string.mood_horny),
    Mood("sleepy", "😴", R.string.mood_sleepy),
    Mood("bored", "😒", R.string.mood_bored),
    Mood("angry", "😡", R.string.mood_angry),
    Mood("sad", "😢", R.string.mood_sad),
    Mood("anxious", "😰", R.string.mood_anxious),
)

private fun moodOf(key: String?): Mood? = moods.firstOrNull { it.key == key }

/** The emoji for a stored mood word, for widgets and cards. */
fun moodEmoji(key: String?): String? = moodOf(key)?.emoji

/** A stored mood slot: one person, one local day, one hour (0 to 23). */
private fun SharedItem.isSlot() = d.has("hr") && d.has("day")

/** The newest mood a person set on [day], by the hour it belongs to. */
private fun latestOn(items: List<SharedItem>, day: LocalDate, mine: Boolean): String? =
    items.filter { it.mine == mine && it.isSlot() && it.d.optString("day") == day.toString() }
        .maxWithOrNull(compareBy({ it.d.optInt("hr") }, { it.ts }))?.d?.optString("m")

/** The mood for a widget or card: the latest of today. */
fun moodNowKey(items: List<SharedItem>, mine: Boolean): String? = latestOn(items, LocalDate.now(), mine)

/**
 * A mood timeline. Each day runs from 12 am to 12 am in 24 hourly slots, yours and your partner's side
 * by side. Tap an emoji and it is registered in the current hour; choosing another in the same hour
 * replaces it, and you can remove it. The month view shows each day's latest mood for both of you.
 *
 * DATA-FLOW: a day, an hour and a mood word, encrypted, to the partner via the relay.
 */
@Composable
fun MoodScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("mood")
    val today = LocalDate.now()
    var nowHour by remember { mutableStateOf(LocalTime.now().hour) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowHour = LocalTime.now().hour
        }
    }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var picked by remember { mutableStateOf(today) }
    var dayView by remember { mutableStateOf(true) }
    var selHr by remember { mutableStateOf<Int?>(null) }
    val me = Store.myName(context).ifBlank { stringResource(R.string.you) }
    val her = Store.partnerName(context).ifBlank { stringResource(R.string.partner_default) }

    fun slot(day: LocalDate, hr: Int, mine: Boolean): SharedItem? =
        items.filter { it.mine == mine && it.isSlot() && it.d.optString("day") == day.toString() && it.d.optInt("hr") == hr }
            .maxByOrNull { it.ts }

    val effHr = selHr ?: if (picked == today) nowHour else 12
    val canEdit = picked < today || (picked == today && effHr <= nowHour)

    fun setMood(key: String?) {
        if (!canEdit) return
        val existing = slot(picked, effHr, true)
        AppScope.scope.launch {
            if (key == null) {
                items.filter { it.mine && it.isSlot() && it.d.optString("day") == picked.toString() && it.d.optInt("hr") == effHr }
                    .forEach { Shared.remove(context, "mood", it.id) }
            } else {
                val d = JSONObject().put("day", picked.toString()).put("hr", effHr).put("m", key)
                Shared.put(context, "mood", existing?.id, d)
            }
        }
    }

    FeatureScaffold(stringResource(R.string.mood_title), onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to R.string.mood_day, false to R.string.mood_month).forEach { (isDay, label) ->
                    val on = dayView == isDay
                    Text(
                        stringResource(label),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (on) LdColors.primary else Color(0x14808080))
                            .clickable { dayView = isDay }
                            .padding(vertical = 10.dp),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) Color.White else LdColors.colors.ink,
                    )
                }
            }
            if (dayView) {
            val current = slot(picked, effHr, true)?.d?.optString("m")
            Text(
                stringResource(R.string.mood_for_hour, hourLabel(effHr)),
                style = MaterialTheme.typography.titleMedium,
                color = LdColors.colors.ink,
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                moods.forEach { m ->
                    val on = current == m.key
                    val scale by animateFloatAsState(if (on) 1.12f else 1f, Motion.spring(), label = "moodScale")
                    Column(
                        Modifier
                            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (canEdit) 1f else 0.4f }
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (on) Color(0x33D62448) else Color(0x14808080))
                            .then(if (on) Modifier.border(2.dp, LdColors.primary, RoundedCornerShape(16.dp)) else Modifier)
                            .clickable(enabled = canEdit) { setMood(if (on) null else m.key) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(m.emoji, style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(m.label), style = MaterialTheme.typography.labelSmall, color = LdColors.colors.ink)
                    }
                }
            }
            if (current != null && canEdit) {
                Text(
                    stringResource(R.string.mood_remove),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { setMood(null) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = LdColors.primary,
                )
            }
            }
            if (dayView) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "‹",
                        modifier = Modifier.clickable { picked = picked.minusDays(1); selHr = null }.padding(horizontal = 14.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        color = LdColors.colors.ink,
                    )
                    Text(
                        picked.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + ", " + picked.dayOfMonth + " " +
                            picked.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleMedium,
                        color = LdColors.colors.ink,
                    )
                    Text(
                        "›",
                        modifier = Modifier
                            .clickable(enabled = picked < today) { picked = picked.plusDays(1); selHr = null }
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (picked < today) LdColors.colors.ink else LdColors.colors.inkMuted,
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(0.8f))
                    Text(me, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = LdColors.colors.inkMuted, maxLines = 1)
                    Text(her, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge, color = LdColors.colors.inkMuted, maxLines = 1)
                }
                Column(
                    Modifier.fillMaxWidth().ldGlass(RoundedCornerShape(LdRadius.card)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (hr in 0..23) {
                        val future = picked > today || (picked == today && hr > nowHour)
                        val a = moodOf(slot(picked, hr, true)?.d?.optString("m"))
                        val b = moodOf(slot(picked, hr, false)?.d?.optString("m"))
                        val sel = hr == effHr
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) Color(0x26D62448) else Color.Transparent)
                                .then(if (picked == today && hr == nowHour) Modifier.border(1.5.dp, LdColors.primary, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable(enabled = !future) { selHr = hr },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                hourLabel(hr),
                                Modifier.weight(0.8f).padding(start = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (future) LdColors.onGlassMuted.copy(alpha = 0.4f) else LdColors.onGlassMuted,
                            )
                            Text(a?.emoji ?: "·", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge, color = LdColors.onGlass)
                            Text(b?.emoji ?: "·", Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge, color = LdColors.onGlass)
                        }
                    }
                }
                Spacer(Modifier.height(90.dp))
            } else {
                MonthGrid(
                    month = month,
                    today = today,
                    picked = picked,
                    onMonth = { month = it },
                    onPick = { picked = it; selHr = null; dayView = true },
                    mood = { day, mine -> moodOf(latestOn(items, day, mine)) },
                )
                Spacer(Modifier.height(90.dp))
            }
        }
    }
}

private fun hourLabel(hr: Int): String = "%02d:00".format(hr)

@Composable
private fun MonthGrid(
    month: YearMonth,
    today: LocalDate,
    picked: LocalDate,
    onMonth: (YearMonth) -> Unit,
    onPick: (LocalDate) -> Unit,
    mood: (LocalDate, Boolean) -> Mood?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "‹",
            modifier = Modifier.clickable { onMonth(month.minusMonths(1)) }.padding(horizontal = 14.dp, vertical = 4.dp),
            style = MaterialTheme.typography.headlineMedium,
            color = LdColors.colors.ink,
        )
        Text(
            month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            color = LdColors.colors.ink,
        )
        Text(
            "›",
            modifier = Modifier.clickable { onMonth(month.plusMonths(1)) }.padding(horizontal = 14.dp, vertical = 4.dp),
            style = MaterialTheme.typography.headlineMedium,
            color = LdColors.colors.ink,
        )
    }
    Row(Modifier.fillMaxWidth()) {
        for (i in 0..6) {
            val dow = java.time.DayOfWeek.of((i + 6) % 7 + 1)
            Text(
                dow.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                color = LdColors.colors.inkMuted,
            )
        }
    }
    val lead = month.atDay(1).dayOfWeek.value % 7 // Sunday first
    val rows = (lead + month.lengthOfMonth() + 6) / 7
    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (c in 0..6) {
                    val n = r * 7 + c - lead + 1
                    if (n < 1 || n > month.lengthOfMonth()) {
                        Box(Modifier.weight(1f).aspectRatio(0.72f))
                    } else {
                        val day = month.atDay(n)
                        Column(
                            Modifier
                                .weight(1f)
                                .aspectRatio(0.72f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (day == picked) Color(0x33D62448) else Color(0x10808080))
                                .then(if (day == today) Modifier.border(1.5.dp, LdColors.primary, RoundedCornerShape(10.dp)) else Modifier)
                                .clickable { onPick(day) }
                                .padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            Text("$n", style = MaterialTheme.typography.labelSmall, color = LdColors.colors.inkMuted)
                            Text(mood(day, true)?.emoji ?: "·", style = MaterialTheme.typography.bodyMedium)
                            Text(mood(day, false)?.emoji ?: "·", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
