@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nextlayer.betweenly.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.ui.icons.Lu
import com.nextlayer.betweenly.ui.icons.LuIcon
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One sticker on the timeline: a mood at an exact moment. [minF] is the minute within its hour. */
internal class Sticker(
    val id: String,
    val key: String,
    val at: Long,
    val mine: Boolean,
    val date: LocalDate,
    val hour: Int,
    val minF: Float,
    /** For a picture sticker: the small picture itself (base64), sent inside the record. */
    val img: String = "",
)

internal fun buildStickers(items: List<SharedItem>, partnerMin: Int?, zone: ZoneId): List<Sticker> {
    val out = ArrayList<Sticker>(items.size)
    for (it in items) {
        val key = it.d.optString("m")
        if (moodOf(key) == null) continue
        val at = momentOf(it, partnerMin) ?: continue
        val z = Instant.ofEpochMilli(at).atZone(zone)
        out.add(Sticker(it.id, key, at, it.mine, z.toLocalDate(), z.hour, z.minute + z.second / 60f, it.d.optString("img")))
    }
    out.sortBy { it.at }
    return out
}

private val HOUR_H = 84.dp
private val STICKER = 36.dp
private val AXIS_ME = 44.dp
private val AXIS_HER = 46.dp
private val TEAL = Color(0xFF2DB5A6)

private val meBase get() = LdColors.primary
private val herBase get() = TEAL
private val meText: Color get() = if (LdColors.glassLight) LdColors.primary else LdColors.glow
private val herText: Color get() = if (LdColors.glassLight) Color(0xFF0F766E) else Color(0xFF5EE0CF)

/** A light flat plate for controls that sit on the page, not on a glass card. */
@Composable
private fun Modifier.flatPlate(shape: Shape, selected: Boolean = false): Modifier {
    val light = LdColors.glassLight
    val fill = when {
        selected -> LdColors.primary.copy(alpha = 0.28f)
        light -> Color.White.copy(alpha = 0.62f)
        else -> Color.White.copy(alpha = 0.10f)
    }
    val rim = if (light) Color(0x22D62448) else Color.White.copy(alpha = 0.16f)
    return this.background(fill, shape).border(1.dp, rim, shape)
}

@Composable
private fun NavChip(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(48.dp)
            .pressScale(src)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .flatPlate(CircleShape)
            .clip(CircleShape)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(icon, contentDescription = desc, tint = LdColors.colors.ink, size = 22.dp)
    }
}

/** Arrows around a day chip. The chip opens the month. */
@Composable
internal fun MoodDateBar(
    day: LocalDate,
    today: LocalDate,
    monthOpen: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleMonth: () -> Unit,
) {
    val fmt = remember { DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()) }
    val sub = when (day) {
        today -> stringResource(R.string.mood_today)
        today.minusDays(1) -> stringResource(R.string.mood_yesterday)
        else -> day.year.toString()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        NavChip(Lu.ChevronLeft, stringResource(R.string.mood_prev_day), true, onPrev)
        GlassCardButton(onToggleMonth, Modifier.weight(1f)) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text(day.format(fmt), style = MaterialTheme.typography.titleMedium, color = LdColors.onGlass, maxLines = 1)
                    Text(sub, style = MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted, maxLines = 1)
                }
                LuIcon(
                    Lu.ChevronDown,
                    contentDescription = stringResource(R.string.mood_pick_day),
                    tint = LdColors.onGlass,
                    size = 20.dp,
                    modifier = Modifier.rotate(if (monthOpen) 180f else 0f),
                )
            }
        }
        NavChip(Lu.ChevronRight, stringResource(R.string.mood_next_day), day < today, onNext)
    }
}

@Composable
private fun EmojiChip(emoji: String, label: String?, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .pressScale(src)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .flatPlate(shape)
            .clip(shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = if (label != null) 8.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(emoji, fontSize = if (label != null) 28.sp else 24.sp)
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = LdColors.colors.inkMuted, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}

/** A row of large emoji chips plus a plus for more. A tap sticks the emoji at this moment. */
@Composable
internal fun MoodChooser(enabled: Boolean, onPick: (String, String?) -> Unit) {
    var panel by remember { mutableStateOf(0) }
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChooserButton(Lu.Smile, stringResource(R.string.mood_more), selected = panel == 1) {
                panel = if (panel == 1) 0 else 1
            }
            ChooserButton(Lu.Sparkles, stringResource(R.string.mood_stickers), selected = panel == 2) {
                panel = if (panel == 2) 0 else 2
            }
            moods.forEach { m ->
                EmojiChip(m.emoji, context.getString(m.label), enabled, Modifier.width(62.dp)) { onPick(m.key, null) }
            }
        }
        if (panel == 2) {
            Spacer(Modifier.height(8.dp))
            val shape = RoundedCornerShape(24.dp)
            var tab by remember { mutableStateOf(0) }
            // A picked sticker is shrunk to a small picture and travels inside the mood record.
            val send: (ByteArray, String) -> Unit = { bytes, _ ->
                val small = MoodStickers.shrink(bytes)
                if (small != null && enabled) {
                    val img = android.util.Base64.encodeToString(small, android.util.Base64.NO_WRAP)
                    onPick(MoodStickers.IMG + Integer.toHexString(img.hashCode()), img)
                    panel = 0
                }
            }
            Column(Modifier.fillMaxWidth().flatPlate(shape).padding(top = 8.dp)) {
                Row(Modifier.padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.mood_stickers_search, R.string.sticker_tab_fav, R.string.sticker_tab_mine).forEachIndexed { i, label ->
                        val on = tab == i
                        Text(
                            stringResource(label),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) LdColors.primary else Color.Black.copy(alpha = 0.08f))
                                .clickable { tab = i }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (on) Color.White else LdColors.colors.ink,
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(340.dp)) {
                    when (tab) {
                        0 -> GifTab(true, send, Modifier.fillMaxSize(), compact = true)
                        1 -> StickerFavTab(send, Modifier.fillMaxSize())
                        else -> StickerMineTab(send, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
    // The full emoji sheet: every emoji, not a short list.
    EmojiPicker(
        visible = panel == 1,
        recent = emptyList(),
        onPick = { e -> if (enabled) onPick(e, null); panel = 0 },
        onDismiss = { panel = 0 },
    )
}

@Composable
private fun ChooserButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, selected: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .width(54.dp)
            .height(62.dp)
            .pressScale(src)
            .flatPlate(shape, selected = selected)
            .clip(shape)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        LuIcon(icon, contentDescription = desc, tint = LdColors.colors.ink, size = 24.dp)
    }
}

private fun hhmm(totalMin: Int): String {
    val m = Math.floorMod(totalMin, 1440)
    return "%02d:%02d".format(m / 60, m % 60)
}

/** Her local time for my [minuteOfDay], with a +1 or -1 when it falls on another day. */
private fun herLabel(minuteOfDay: Int, diffMin: Int): String {
    val total = minuteOfDay + diffMin
    val shift = Math.floorDiv(total, 1440)
    return hhmm(total) + if (shift > 0) " +1" else if (shift < 0) " -1" else ""
}

private fun stickerInfo(context: android.content.Context, s: Sticker, name: String, zone: ZoneId, diffMin: Int?): String {
    val mood = moodOf(s.key)
    val z = Instant.ofEpochMilli(s.at).atZone(zone)
    val mine = hhmm(z.hour * 60 + z.minute)
    val label = if (mood != null && mood.label != 0) " " + context.getString(mood.label) else ""
    val there = if (diffMin != null) " (" + context.getString(R.string.mood_her_time_fmt, herLabel(z.hour * 60 + z.minute, diffMin)) + ")" else ""
    return "${mood?.emoji ?: ""}$label · $name · $mine$there"
}

private class Placed(val s: Sticker, val dx: Dp, val y: Dp, val rot: Float)

private val clusterX = listOf(0f, -16f, 16f, -30f, 30f)

/** Places one hour's stickers by minute, fanning out those that would overlap, each slightly rotated. */
private fun place(list: List<Sticker>): List<Placed> {
    if (list.isEmpty()) return emptyList()
    val perMin = HOUR_H.value / 60f
    val maxY = HOUR_H.value - STICKER.value
    val out = ArrayList<Placed>(list.size)
    var prev = -100f
    var k = 0
    for (s in list) {
        val y0 = (s.minF * perMin - STICKER.value / 2f).coerceIn(0f, maxY)
        if (y0 - prev < 22f) k++ else k = 0
        prev = y0
        val x = clusterX[k % clusterX.size]
        val y = (y0 + (k / clusterX.size) * 8f).coerceIn(0f, maxY)
        val rot = (Math.floorMod(s.id.hashCode(), 25) - 12).toFloat()
        out.add(Placed(s, x.dp, y.dp, rot))
    }
    return out
}

@Composable
private fun StickerView(
    p: Placed,
    base: Color,
    canDelete: Boolean,
    nowMs: Long,
    onTap: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val fresh = remember { nowMs - p.s.at in 0..2000 }
    val pop = remember { Animatable(if (fresh) 0.3f else 1f) }
    LaunchedEffect(Unit) {
        if (fresh) pop.animateTo(1f, Motion.spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium))
    }
    val emoji = remember(p.s.key) { moodOf(p.s.key)?.emoji ?: "" }
    val isPic = MoodStickers.isSticker(p.s.key)
    // A picture sticker stands on its own, bigger, with no round plate; an emoji keeps its badge.
    val frame = if (isPic) {
        Modifier.size(52.dp)
    } else {
        Modifier.size(STICKER).clip(CircleShape).background(Color.White.copy(alpha = 0.95f)).border(2.dp, base, CircleShape)
    }
    Box(
        modifier
            .offset(x = p.dx, y = p.y)
            .graphicsLayer { rotationZ = p.rot; scaleX = pop.value; scaleY = pop.value }
            .then(frame)
            .combinedClickable(onClick = onTap, onLongClick = if (canDelete) onDelete else null),
        contentAlignment = Alignment.Center,
    ) {
        if (isPic) {
            MoodPic(p.s.id, p.s.key, p.s.img, Modifier.fillMaxSize())
        } else {
            Text(emoji, fontSize = 20.sp, textAlign = TextAlign.Center)
        }
    }
}

/**
 * One day, 12 am to 12 am in my time. A fixed header names the two lanes; only the hours scroll. It opens
 * on the current time (or the last sticker on a past day), and a "Now" pill jumps back when scrolled away.
 */
@Composable
internal fun MoodTimeline(
    day: LocalDate,
    today: LocalDate,
    nowMs: Long,
    zone: ZoneId,
    diffMin: Int?,
    stickers: List<Sticker>,
    meName: String,
    herName: String,
    editable: Boolean,
    onInfo: (String) -> Unit,
    onRemove: (Sticker) -> Unit,
) {
    val context = LocalContext.current
    val isToday = day == today
    val nowMin = remember(nowMs) {
        val z = Instant.ofEpochMilli(nowMs).atZone(zone)
        z.hour * 60 + z.minute
    }
    val rowH = HOUR_H.value
    val nowY: Float? = if (isToday) nowMin / 60f * rowH else null
    val (mineByHour, herByHour) = remember(stickers, day) {
        val a = Array(24) { ArrayList<Sticker>() }
        val b = Array(24) { ArrayList<Sticker>() }
        for (s in stickers) if (s.date == day) (if (s.mine) a else b)[s.hour.coerceIn(0, 23)].add(s)
        a to b
    }
    val lastMe = remember(mineByHour) { mineByHour.lastOrNull { it.isNotEmpty() }?.last() }
    val lastHer = remember(herByHour) { herByHour.lastOrNull { it.isNotEmpty() }?.last() }
    val focusMin = remember(day) {
        if (isToday) nowMin
        else {
            val last = stickers.lastOrNull { it.date == day }
            if (last != null) last.hour * 60 + last.minF.toInt() else 12 * 60
        }
    }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (focusMin / 60 - 3).coerceIn(0, 23))
    val rowPx = with(LocalDensity.current) { HOUR_H.toPx() }
    val scope = rememberCoroutineScope()

    suspend fun centerOn(min: Int, animate: Boolean) {
        val vh = state.layoutInfo.viewportSize.height
        if (vh <= 0) return
        val target = (min / 60f * rowPx - vh / 2f).coerceIn(0f, (24 * rowPx - vh).coerceAtLeast(0f))
        val idx = (target / rowPx).toInt().coerceIn(0, 23)
        val off = (target - idx * rowPx).toInt().coerceAtLeast(0)
        if (animate) state.animateScrollToItem(idx, off) else state.scrollToItem(idx, off)
    }
    LaunchedEffect(day) {
        snapshotFlow { state.layoutInfo.viewportSize.height }.first { it > 0 }
        centerOn(focusMin, false)
    }
    val nowOff by remember(nowMin) {
        derivedStateOf { state.layoutInfo.visibleItemsInfo.none { it.index == nowMin / 60 } }
    }

    val showHer = diffMin != null
    val axisW = AXIS_ME + if (showHer) AXIS_HER else 0.dp
    val shape = RoundedCornerShape(LdRadius.card)
    Box(Modifier.fillMaxSize().ldGlass(shape)) {
        Column(Modifier.fillMaxSize()) {
            // Fixed header: whose time is which, and whose lane is which.
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.width(axisW)) {
                    Text(meName, Modifier.width(AXIS_ME), style = MaterialTheme.typography.labelSmall, color = meText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (showHer) Text(herName, Modifier.width(AXIS_HER), style = MaterialTheme.typography.labelSmall, color = herText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                LaneTitle(meName, meBase, meText, lastMe, Modifier.weight(1f))
                LaneTitle(herName, herBase, herText, lastHer, Modifier.weight(1f))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = state) {
                items24(
                    rowH = rowH,
                    axisW = axisW,
                    showHer = showHer,
                    diffMin = diffMin ?: 0,
                    nowY = nowY,
                    nowLabel = if (isToday) hhmm(nowMin) + (if (diffMin != null) " · " + herLabel(nowMin, diffMin) else "") else null,
                    mineByHour = mineByHour,
                    herByHour = herByHour,
                    editable = editable,
                    nowMs = nowMs,
                    onTap = { s -> onInfo(stickerInfo(context, s, if (s.mine) meName else herName, zone, diffMin)) },
                    onRemove = onRemove,
                )
            }
        }
        AnimatedVisibility(
            visible = isToday && nowOff,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            enter = fadeIn(Motion.tween(Motion.MED)),
            exit = fadeOut(Motion.tween(Motion.FAST)),
        ) {
            AccentPill(stringResource(R.string.mood_now), { scope.launch { centerOn(nowMin, true) } })
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.items24(
    rowH: Float,
    axisW: Dp,
    showHer: Boolean,
    diffMin: Int,
    nowY: Float?,
    nowLabel: String?,
    mineByHour: Array<ArrayList<Sticker>>,
    herByHour: Array<ArrayList<Sticker>>,
    editable: Boolean,
    nowMs: Long,
    onTap: (Sticker) -> Unit,
    onRemove: (Sticker) -> Unit,
) {
    items(24, key = { it }) { h ->
        val top = h * rowH
        val inRow = nowY != null && nowY >= top && nowY < top + rowH
        // The hour label steps aside when the "now" pill would sit on top of it.
        val hide = nowY != null && Math.abs(nowY - (top + 10f)) < 14f
        val lineColor = LdColors.onGlass.copy(alpha = 0.10f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(HOUR_H)
                .drawBehind {
                    drawLine(lineColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                },
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                Row(Modifier.width(axisW).padding(top = 4.dp)) {
                    if (!hide) {
                        Text("%02d:00".format(h), Modifier.width(AXIS_ME), style = MaterialTheme.typography.labelMedium, color = meText, maxLines = 1)
                        if (showHer) Text(herLabel(h * 60, diffMin), Modifier.width(AXIS_HER), style = MaterialTheme.typography.labelSmall, color = herText, maxLines = 1)
                    }
                }
                Lane(mineByHour[h], meBase, editable, true, nowMs, onTap, onRemove, Modifier.weight(1f))
                Spacer(Modifier.width(3.dp))
                Lane(herByHour[h], herBase, editable, false, nowMs, onTap, onRemove, Modifier.weight(1f))
            }
            if (inRow && nowY != null) {
                val y = (nowY - top).dp
                Box(
                    Modifier
                        .padding(start = 10.dp + axisW, end = 10.dp)
                        .fillMaxWidth()
                        .offset(y = y - 1.dp)
                        .height(2.dp)
                        .background(LdColors.primary.copy(alpha = 0.9f), CircleShape),
                )
                Text(
                    nowLabel ?: "",
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .offset(y = y - 9.dp)
                        .width(axisW + 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LdColors.primary)
                        .padding(vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun Lane(
    list: List<Sticker>,
    base: Color,
    editable: Boolean,
    mine: Boolean,
    nowMs: Long,
    onTap: (Sticker) -> Unit,
    onRemove: (Sticker) -> Unit,
    modifier: Modifier,
) {
    val placed = remember(list.size, list.firstOrNull()?.id, list.lastOrNull()?.id) { place(list) }
    Box(modifier.fillMaxHeight().background(base.copy(alpha = 0.07f))) {
        placed.forEach { p ->
            androidx.compose.runtime.key(p.s.id) {
                StickerView(
                    p = p,
                    base = base,
                    canDelete = mine && editable,
                    nowMs = nowMs,
                    onTap = { onTap(p.s) },
                    onDelete = { onRemove(p.s) },
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
private fun LaneTitle(name: String, dot: Color, text: Color, last: Sticker?, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, color = text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (last != null) {
            Spacer(Modifier.width(4.dp))
            if (MoodStickers.isSticker(last.key)) MoodPic(last.id, last.key, last.img, Modifier.size(22.dp), animate = false)
            else Text(moodOf(last.key)?.emoji ?: "", fontSize = 14.sp)
        }
    }
}

/** The month as a glass card. Each day shows the latest sticker of each of you. Future days are locked. */
@Composable
internal fun MoodMonthPanel(
    month: YearMonth,
    today: LocalDate,
    picked: LocalDate,
    stickers: List<Sticker>,
    zone: ZoneId,
    onMonth: (YearMonth) -> Unit,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val last = remember(stickers) {
        val m = HashMap<LocalDate, Array<Sticker?>>()
        for (s in stickers) m.getOrPut(s.date) { arrayOfNulls(2) }[if (s.mine) 0 else 1] = s
        m
    }
    Column(
        modifier
            .ldGlass(RoundedCornerShape(LdRadius.card))
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "‹",
                modifier = Modifier.clickable { onMonth(month.minusMonths(1)) }.padding(horizontal = 14.dp, vertical = 4.dp),
                style = MaterialTheme.typography.headlineMedium,
                color = LdColors.onGlass,
            )
            Text(
                month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + month.year,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium,
                color = LdColors.onGlass,
            )
            val canNext = month < YearMonth.from(today)
            Text(
                "›",
                modifier = Modifier.clickable(enabled = canNext) { onMonth(month.plusMonths(1)) }.padding(horizontal = 14.dp, vertical = 4.dp),
                style = MaterialTheme.typography.headlineMedium,
                color = if (canNext) LdColors.onGlass else LdColors.onGlassMuted.copy(alpha = 0.4f),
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
                    color = LdColors.onGlassMuted,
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
                            val d = month.atDay(n)
                            val future = d > today
                            val pair = last[d]
                            Column(
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(0.72f)
                                    .graphicsLayer { alpha = if (future) 0.35f else 1f }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (d == picked) Color(0x33D62448) else Color(0x14808080))
                                    .then(if (d == today) Modifier.border(1.5.dp, LdColors.primary, RoundedCornerShape(10.dp)) else Modifier)
                                    .clickable(enabled = !future) { onPick(d) }
                                    .padding(vertical = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                Text("$n", style = MaterialTheme.typography.labelSmall, color = LdColors.onGlassMuted)
                                run {
                                    val st = pair?.get(0)
                                    if (st != null && MoodStickers.isSticker(st.key)) MoodPic(st.id, st.key, st.img, Modifier.size(18.dp), animate = false)
                                    else Text(moodOf(st?.key)?.emoji ?: "·", style = MaterialTheme.typography.bodyMedium, color = LdColors.onGlass)
                                }
                                run {
                                    val st = pair?.get(1)
                                    if (st != null && MoodStickers.isSticker(st.key)) MoodPic(st.id, st.key, st.img, Modifier.size(18.dp), animate = false)
                                    else Text(moodOf(st?.key)?.emoji ?: "·", style = MaterialTheme.typography.bodyMedium, color = LdColors.onGlass)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
