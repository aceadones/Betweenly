package com.nextlayer.betweenly.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.SharedItem
import com.nextlayer.betweenly.Store
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.random.Random

private class Sky(val top: Color, val mid: Color, val low: Color, val far: Color, val near: Color, val night: Boolean)

private fun skyAt(hour: Int): Sky = when (hour) {
    in 5..8 -> Sky(Color(0xFF5B4A8A), Color(0xFFC86B8E), Color(0xFFFFB489), Color(0xFF8A4668), Color(0xFF5A2745), false)
    in 9..16 -> Sky(Color(0xFF9A3F6C), Color(0xFFD9607F), Color(0xFFFF9D94), Color(0xFFA83A5C), Color(0xFF7A2444), false)
    in 17..19 -> Sky(Color(0xFF3A2460), Color(0xFF9C3B6B), Color(0xFFFF8A6B), Color(0xFF6A2A4C), Color(0xFF431830), false)
    else -> Sky(Color(0xFF140E33), Color(0xFF3A1B4E), Color(0xFF7A2B55), Color(0xFF331534), Color(0xFF1E0B1E), true)
}

/**
 * The top of the home page: the two of you under the sky of this hour, today's moods beside your faces,
 * and the days you have been together. It moves once, when the page opens, and is still after that.
 *
 * DATA-FLOW: none. Everything shown is already on this phone.
 */
@Composable
internal fun UsCard(refresh: Int, onMood: () -> Unit, onDays: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val rev by Store.changes.collectAsState()
    val now = rememberNow()
    val hour = remember(now) { LocalTime.now().hour }
    val sky = remember(hour) { skyAt(hour) }
    val me = remember(rev) { Store.myName(context).trim() }
    val them = remember(rev) { Store.partnerName(context).trim() }.ifEmpty { stringResource(R.string.partner_fallback) }
    val myFace = rememberFace(rev) { Store.myAvatar(context) }
    val theirFace = rememberFace(rev) { Store.partnerAvatar(context) }
    val moods by rememberShared("mood")
    val dates by rememberShared("cd")
    val mine = remember(moods, refresh) { moodNowItem(moods, true) }
    val theirs = remember(moods, refresh) { moodNowItem(moods, false) }
    // Days: what is still to come first, then how long it has been.
    val days = remember(dates, refresh, hour) {
        val today = LocalDate.now()
        val all = Countdowns.entries(context, dates)
        val meet = all.firstOrNull { it.key == Countdowns.IRL }?.date?.takeIf { it.isAfter(today) }
        val met = all.firstOrNull { it.key == Countdowns.MET }?.date?.takeIf { !it.isAfter(today) }
        when {
            meet != null -> ChronoUnit.DAYS.between(today, meet).toInt() to true
            met != null -> ChronoUnit.DAYS.between(met, today).toInt() to false
            else -> null
        }
    }
    val come = remember { Animatable(if (Motion.enabled) 0f else 1f) }
    LaunchedEffect(Unit) { come.animateTo(1f, Motion.tween(900, delayMs = 120)) }
    val beat = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!Motion.enabled) return@LaunchedEffect
        kotlinx.coroutines.delay(780)
        repeat(2) {
            beat.animateTo(1f, tween(150))
            beat.animateTo(0f, tween(260))
        }
    }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(LdRadius.card)).drawWithCache {
            val w = size.width
            val h = size.height
            val air = Brush.verticalGradient(0f to sky.top, 0.55f to sky.mid, 1f to sky.low)
            val rnd = Random(7)
            val stars = List(if (sky.night) 46 else 0) { Triple(rnd.nextFloat() * w, rnd.nextFloat() * h * 0.62f, 0.5f + rnd.nextFloat()) }
            val far = Path().apply {
                moveTo(0f, h * 0.80f); cubicTo(w * 0.22f, h * 0.62f, w * 0.40f, h * 0.86f, w * 0.62f, h * 0.72f)
                cubicTo(w * 0.80f, h * 0.61f, w * 0.92f, h * 0.70f, w, h * 0.74f); lineTo(w, h); lineTo(0f, h); close()
            }
            val near = Path().apply {
                moveTo(0f, h * 0.76f); cubicTo(w * 0.25f, h * 0.88f, w * 0.55f, h * 0.70f, w, h * 0.86f); lineTo(w, h); lineTo(0f, h); close()
            }
            val moon = Offset(w * 0.86f, h * 0.20f)
            val r = 17.dp.toPx()
            val crescent = Path().apply {
                val full = Path().apply { addOval(androidx.compose.ui.geometry.Rect(moon, r)) }
                val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(moon.x - r * 0.52f, moon.y - r * 0.24f), r * 0.88f)) }
                op(full, bite, androidx.compose.ui.graphics.PathOperation.Difference)
            }
            val glow = Brush.radialGradient(listOf(Color(0x55FFE9D0), Color(0x00FFE9D0)), moon, r * 3.4f)
            onDrawBehind {
                drawRect(air)
                for ((x, y, s) in stars) drawCircle(Color.White.copy(alpha = 0.35f + 0.35f * (s - 0.5f)), s * 1.1.dp.toPx(), Offset(x, y))
                drawCircle(glow, r * 3.4f, moon)
                if (sky.night) drawPath(crescent, Color(0xFFFFF0DC)) else drawCircle(Color(0xFFFFF0DC), r, moon)
                drawPath(far, sky.far)
                drawPath(near, sky.near)
            }
        },
    ) {
        Text(
            stringResource(
                when (hour) { in 5..11 -> R.string.act_hi_morning; in 12..16 -> R.string.act_hi_day; in 17..23 -> R.string.act_hi_evening; else -> R.string.act_hi_night },
                me.ifEmpty { stringResource(R.string.act_you) },
            ),
            Modifier.padding(start = 20.dp, end = 84.dp, top = 18.dp),
            style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val their = remember(now, rev) { partnerLocalTime(context, now) }
        Text(
            if (their != null) stringResource(R.string.act_their_time, their, them) else " ",
            Modifier.padding(start = 20.dp, end = 84.dp, top = 2.dp),
            style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.80f), maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onMood),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Top,
        ) {
            Person(myFace, me, stringResource(R.string.act_you), mine, Modifier.graphicsLayer { translationX = -(1f - come.value) * 90.dp.toPx(); alpha = come.value })
            val heart = remember { Path() }
            Spacer(
                Modifier.padding(top = 26.dp).size(width = 52.dp, height = 28.dp).graphicsLayer {
                    val s = come.value * (1f + 0.22f * beat.value)
                    scaleX = s; scaleY = s
                }.drawWithCache {
                    val s = 11.dp.toPx()
                    val c = Offset(size.width / 2, size.height / 2)
                    heart.rewind()
                    heart.moveTo(c.x, c.y + s * 0.95f)
                    heart.cubicTo(c.x - s * 1.8f, c.y - s * 0.2f, c.x - s * 0.8f, c.y - s * 1.35f, c.x, c.y - s * 0.4f)
                    heart.cubicTo(c.x + s * 0.8f, c.y - s * 1.35f, c.x + s * 1.8f, c.y - s * 0.2f, c.x, c.y + s * 0.95f)
                    onDrawBehind { drawPath(heart, Color(0xFFFF5C76)) }
                },
            )
            Person(theirFace, them, them, theirs, Modifier.graphicsLayer { translationX = (1f - come.value) * 90.dp.toPx(); alpha = come.value })
        }
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onDays).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (days != null) {
                Text(days.first.toString(), Modifier.alignByBaseline(), style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"), color = Color.White)
                Text(
                    pluralStringResource(if (days.second) R.plurals.act_days_until else R.plurals.act_days_together, days.first),
                    Modifier.padding(start = 8.dp).alignByBaseline(), style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.88f),
                )
            } else {
                Text(
                    stringResource(R.string.act_set_day),
                    Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 18.dp, vertical = 11.dp),
                    style = MaterialTheme.typography.labelLarge, color = Color.White,
                )
            }
        }
    }
}

/** A face with today's mood in a small bubble at its shoulder. */
@Composable
private fun Person(face: android.graphics.Bitmap?, name: String, label: String, mood: SharedItem?, modifier: Modifier) {
    Column(modifier.width(108.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(width = 96.dp, height = 82.dp), contentAlignment = Alignment.Center) {
            FaceDot(face, initialOf(name), 78.dp, Color.White)
            val key = mood?.d?.optString("m")
            Box(
                Modifier.align(Alignment.BottomEnd).size(36.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                if (mood != null && MoodStickers.isSticker(key)) MoodPic(mood.id, key!!, mood.d.optString("img"), Modifier.size(28.dp))
                else Text(moodEmoji(key) ?: "+", fontSize = 18.sp, color = Color(0xFF7A2444), fontWeight = FontWeight.Bold)
            }
        }
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
