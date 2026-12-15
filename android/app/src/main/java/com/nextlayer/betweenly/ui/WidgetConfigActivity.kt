package com.nextlayer.betweenly.ui

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import com.nextlayer.betweenly.PetStore
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Settings shown when a widget is placed or reconfigured: the style (with a live mock of each one),
 * the background, and for the countdown, which countdown and days, weeks or months. Saved on this
 * phone only.
 *
 * DATA-FLOW: none.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val cls = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className.orEmpty()
        val isCountdown = cls.endsWith("CountdownWidgetProvider")
        val isTime = cls.endsWith("TimeWidgetProvider")
        val isPet = cls.endsWith("PetWidgetProvider")
        setContent {
            BetweenlyTheme {
                var bg by remember { mutableStateOf(WidgetPrefs.bg(this, id)) }
                var unit by remember { mutableStateOf(WidgetPrefs.unit(this, id)) }
                var cd by remember { mutableStateOf(WidgetPrefs.cd(this, id)) }
                var accent by remember { mutableStateOf(WidgetPrefs.accent(this, id)) }
                var style by remember {
                    // Older style names map to the closest new one.
                    val s = WidgetPrefs.style(this, id)
                    mutableStateOf(
                        if (isCountdown) when (s) { "big" -> "poster"; "split" -> "tiles"; "heavy" -> "classic"; else -> s }
                        else if (isTime) (if (s == "mega") "classic" else s)
                        else s,
                    )
                }
                val entries = remember { if (isCountdown) Countdowns.entries(this@WidgetConfigActivity) else emptyList() }
                val ctx = LocalContext.current
                val pal = WPal.of(bg, accent)
                val countdownData = remember(cd, unit) { if (isCountdown) WidgetsRefresh.countdownData(ctx, cd, unit) else null }
                val timeData = remember { if (isTime) WidgetsRefresh.timeData(ctx) else null }
                val tz = remember { Store.partnerTzMinutes(ctx) }
                val save = {
                    WidgetPrefs.save(this@WidgetConfigActivity, id, bg, unit, cd, style, accent)
                    WidgetsRefresh.all(this@WidgetConfigActivity)
                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                    finish()
                }
                Box(Modifier.fillMaxSize()) {
                    AppBackground(Modifier.fillMaxSize())
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        Text(
                            stringResource(R.string.we_title),
                            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp),
                            style = MaterialTheme.typography.headlineSmall,
                            color = LdColors.colors.ink,
                        )
                        // The live preview stays on screen while you change things below.
                        Box(
                            Modifier
                                .padding(horizontal = 24.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .height(210.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF8C6BB3), Color(0xFF2E2140)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .height(160.dp)
                                    .aspectRatio(1.3f)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(bgBrush(bg)),
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    countdownData != null -> CountdownMock(style, countdownData, pal)
                                    timeData != null -> ClockMock(ctx, style, timeData, tz, pal)
                                    isPet -> androidx.compose.foundation.Image(
                                        androidx.compose.ui.res.painterResource(petRes(PetStore.skin(ctx), false, PetStage.of(PetStore.state(ctx).streak))),
                                        contentDescription = null,
                                        modifier = Modifier.height(120.dp),
                                    )
                                    else -> Text("😊 💞 😍", fontSize = 28.sp)
                                }
                            }
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isCountdown) {
                                Section(R.string.widget_which_cd) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        entries.forEach { e ->
                                            val on = e.key == cd
                                            Text(
                                                e.name,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(if (on) LdColors.primary else Color(0x22808080))
                                                    .clickable { cd = e.key }
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (on) Color.White else LdColors.colors.ink,
                                            )
                                        }
                                    }
                                }
                                Section(R.string.widget_style) {
                                    ChipRow(
                                        listOf(
                                            "classic" to R.string.we_cd_big, "ring" to R.string.we_cd_ring,
                                            "tiles" to R.string.we_cd_tiles, "minimal" to R.string.we_cd_minimal,
                                            "poster" to R.string.we_cd_poster, "heart" to R.string.we_cd_heart,
                                        ),
                                        style,
                                    ) { style = it }
                                }
                                Section(R.string.widget_unit) {
                                    ChipRow(
                                        listOf(
                                            "days" to R.string.widget_unit_days,
                                            "weeks" to R.string.widget_unit_weeks,
                                            "months" to R.string.widget_unit_months,
                                        ),
                                        unit,
                                    ) { unit = it }
                                }
                            }
                            if (isTime) {
                                Section(R.string.widget_style) {
                                    ChipRow(
                                        listOf(
                                            "classic" to R.string.we_t_big, "stack" to R.string.we_t_stack,
                                            "dual" to R.string.we_t_dual, "serif" to R.string.we_t_serif,
                                            "pill" to R.string.we_t_pill, "heavy" to R.string.we_t_bold,
                                        ),
                                        style,
                                    ) { style = it }
                                }
                            }
                            Section(R.string.widget_bg) {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    listOf(
                                        "rose" to R.string.we_bg_rose, "blush" to R.string.we_bg_blush,
                                        "lavender" to R.string.we_bg_lavender, "mint" to R.string.we_bg_mint,
                                        "sunset" to R.string.we_bg_sunset, "night" to R.string.we_bg_night,
                                        "cream" to R.string.we_bg_cream, "half" to R.string.widget_bg_half,
                                        "solid" to R.string.widget_bg_solid, "transparent" to R.string.widget_bg_transparent,
                                    ).forEach { (key, label) ->
                                        Swatch(stringResource(label), key == bg, { bg = key }) {
                                            Box(Modifier.fillMaxSize().background(bgBrush(key)))
                                        }
                                    }
                                }
                            }
                            Section(R.string.we_accent) {
                                Row(
                                    Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Swatch(stringResource(R.string.we_accent_auto), accent == null, { accent = null }) {
                                        Box(Modifier.fillMaxSize().background(Color(0x33808080)), contentAlignment = Alignment.Center) {
                                            Text("A", color = LdColors.colors.ink, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    ACCENTS.forEach { c ->
                                        Swatch(null, accent == c, { accent = c }) {
                                            Box(Modifier.fillMaxSize().background(Color(c)))
                                        }
                                    }
                                }
                            }
                            Box(Modifier.height(8.dp))
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.meet_dialog_cancel),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { finish() }
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                style = MaterialTheme.typography.labelLarge,
                                color = LdColors.colors.ink,
                            )
                            AccentPill(stringResource(R.string.we_save), save, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

private val ACCENTS = listOf(
    0xFFFF4D6D.toInt(), 0xFFFF9A3C.toInt(), 0xFFFFD23F.toInt(), 0xFF3DD6A0.toInt(),
    0xFF4DB8FF.toInt(), 0xFFB388FF.toInt(), 0xFFFFFFFF.toInt(), 0xFF2B2B33.toInt(),
)

@Composable
private fun Section(title: Int, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0x1A808080))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = LdColors.colors.ink)
        content()
    }
}

@Composable
private fun ChipRow(options: List<Pair<String, Int>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            val on = key == selected
            Text(
                stringResource(label),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) LdColors.primary else Color(0x22808080))
                    .clickable { onPick(key) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (on) Color.White else LdColors.colors.ink,
            )
        }
    }
}

/** A round colour sample with an optional label. A ring marks the chosen one. */
@Composable
private fun Swatch(label: String?, on: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .size(48.dp)
                .border(if (on) 3.dp else 1.dp, if (on) LdColors.primary else Color(0x44808080), CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
        ) { content() }
        if (label != null) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = if (on) LdColors.primary else LdColors.colors.ink, maxLines = 1)
        }
    }
}

@Composable
private fun Choices(options: List<Pair<String, Int>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (key, label) ->
            val on = key == selected
            Text(
                stringResource(label),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) LdColors.primary else Color(0x22808080))
                    .clickable { onPick(key) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (on) Color.White else LdColors.colors.ink,
            )
        }
    }
}

// ---- style previews ----

/** Two cards per row. Tapping a card picks its style. */
@Composable
private fun StyleGrid(
    styles: List<Pair<String, Int>>,
    selected: String,
    pal: WPal,
    bg: String,
    onPick: (String) -> Unit,
    mock: @Composable (String, WPal) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        styles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (key, label) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val on = key == selected
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.3f)
                                .clip(RoundedCornerShape(24.dp))
                                .background(bgBrush(bg))
                                .border(if (on) 3.dp else 0.dp, if (on) LdColors.primary else Color.Transparent, RoundedCornerShape(24.dp))
                                .clickable { onPick(key) },
                            contentAlignment = Alignment.Center,
                        ) { mock(key, pal) }
                        Text(
                            stringResource(label),
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (on) LdColors.primary else LdColors.colors.ink,
                        )
                    }
                }
                if (row.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

/** What each background looks like. Transparent and half show a dark wallpaper-like backdrop. */
private fun bgBrush(bg: String): Brush = when (bg) {
    "rose" -> Brush.linearGradient(listOf(Color(0xFFB82A57), Color(0xFF4A1A3D)))
    "lavender" -> Brush.linearGradient(listOf(Color(0xFFB79CED), Color(0xFF6F55A5)))
    "mint" -> Brush.linearGradient(listOf(Color(0xFFD8F5E6), Color(0xFFA6E3C4)))
    "sunset" -> Brush.linearGradient(listOf(Color(0xFFFF9A6B), Color(0xFFD6456E)))
    "night" -> Brush.linearGradient(listOf(Color(0xFF1B1F3B), Color(0xFF0B0D1E)))
    "cream" -> Brush.linearGradient(listOf(Color(0xFFFFF7E8), Color(0xFFFBE7C6)))
    "blush" -> Brush.linearGradient(listOf(Color(0xFFFFEEF1), Color(0xFFFFDCCB)))
    "solid" -> Brush.linearGradient(listOf(Color(0xFF2A0F1C), Color(0xFF2A0F1C)))
    "half" -> Brush.linearGradient(listOf(Color(0xFF3B5272), Color(0xFF22304A)))
    else -> Brush.linearGradient(listOf(Color(0xFF5D7BA8), Color(0xFF2C3E63)))
}

private val Sans = FontFamily.SansSerif
private val Serif = FontFamily.Serif
private val Condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))

@Composable
private fun T(
    text: String,
    size: Int,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    family: FontFamily = Sans,
    caps: Boolean = false,
    spacing: Double = 0.0,
    italic: Boolean = false,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Center,
) {
    Text(
        if (caps) text.uppercase() else text,
        modifier = modifier,
        color = color,
        fontSize = size.sp,
        fontWeight = weight,
        fontFamily = family,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        letterSpacing = spacing.sp,
        textAlign = align,
        maxLines = 1,
        style = TextStyle(lineHeight = (size * 1.05f).sp),
    )
}

private fun heartPath(w: Float, h: Float) = Path().apply {
    moveTo(.5f * w, .92f * h)
    cubicTo(.08f * w, .64f * h, -.04f * w, .30f * h, .18f * w, .13f * h)
    cubicTo(.34f * w, 0f, .47f * w, .10f * h, .5f * w, .27f * h)
    cubicTo(.53f * w, .10f * h, .66f * w, 0f, .82f * w, .13f * h)
    cubicTo(1.04f * w, .30f * h, .92f * w, .64f * h, .5f * w, .92f * h)
    close()
}

@Composable
private fun CountdownMock(style: String, d: WCd, p: WPal) {
    val ink = Color(p.ink)
    val sub = Color(p.sub)
    val acc = Color(p.accent)
    when (style) {
        "ring" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(74.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(74.dp)) {
                    val sw = size.width * 0.085f
                    val tl = Offset(sw / 2f, sw / 2f)
                    val sz = Size(size.width - sw, size.height - sw)
                    drawArc(ink.copy(alpha = 0.2f), 0f, 360f, false, tl, sz, style = Stroke(sw))
                    drawArc(acc, -90f, 360f * d.frac.coerceIn(0.02f, 1f), false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
                }
                T(d.num, 24, ink, FontWeight.Black)
            }
            T(d.unit, 8, acc, FontWeight.Medium, caps = true, spacing = 1.5)
        }
        "heart" -> Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            val rose = p.kind == "rose"
            Canvas(Modifier.size(84.dp)) {
                drawPath(heartPath(size.width, size.height), if (rose) Color.White else if (p.light) Color(0xFFD62448) else Color(0xFFFF4D6D))
            }
            T(d.num, 24, if (rose) Color(0xFFD62448) else Color.White, FontWeight.Black, modifier = Modifier.padding(bottom = 10.dp))
        }
        "tiles" -> Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            T(d.cap, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(d.a to d.aUnit, d.b to d.bUnit).forEach { (n, u) ->
                    Column(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0x26808080)).padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        T(n, 24, ink, FontWeight.Black)
                        T(u, 7, acc, FontWeight.Medium, caps = true, spacing = 1.2)
                    }
                }
            }
        }
        "minimal" -> Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(22.dp, 3.dp).background(acc))
            T(d.num, 40, ink, FontWeight.Thin, align = TextAlign.Start, modifier = Modifier.padding(top = 4.dp))
            T(d.unit, 8, acc, FontWeight.Medium, caps = true, spacing = 1.5, align = TextAlign.Start)
            T(d.cap, 9, sub, FontWeight.Light, align = TextAlign.Start)
        }
        "poster" -> Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column {
                T(d.num, 52, ink, FontWeight.Black, align = TextAlign.Start, spacing = -2.0)
                T(d.unit, 9, acc, FontWeight.Medium, caps = true, spacing = 1.5, align = TextAlign.Start)
            }
            Text(
                d.cap.uppercase().take(12).map { it.toString() }.joinToString("\n"),
                modifier = Modifier.padding(start = 8.dp),
                color = acc,
                fontSize = 6.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 6.5.sp,
                textAlign = TextAlign.Center,
            )
        }
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(d.cap, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            T(d.num, 46, ink, FontWeight.Black)
            T(d.unit, 9, acc, FontWeight.Medium, caps = true, spacing = 1.8)
        }
    }
}

@Composable
private fun ClockMock(ctx: Context, style: String, t: WTm, tzMinutes: Int?, p: WPal) {
    val ink = Color(p.ink)
    val sub = Color(p.sub)
    val acc = Color(p.accent)
    val is24 = DateFormat.is24HourFormat(ctx)
    val zone: ZoneId = if (tzMinutes != null) ZoneOffset.ofTotalSeconds(tzMinutes * 60) else ZoneId.systemDefault()
    val her = remember { ZonedDateTime.now(zone) }
    val me = remember { ZonedDateTime.now() }
    fun hm(z: ZonedDateTime) = z.format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm"))
    val date = her.format(DateTimeFormatter.ofPattern(if (is24) "EEE d MMM" else "EEE d MMM · a"))
    when (style) {
        "stack" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(t.name, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            T(her.format(DateTimeFormatter.ofPattern(if (is24) "HH" else "h")), 36, ink, FontWeight.Black)
            T(her.format(DateTimeFormatter.ofPattern("mm")), 36, acc, FontWeight.Light)
        }
        "dual" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(t.name, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            T(hm(her), 28, ink, FontWeight.Light)
            if (t.diff.isNotEmpty()) {
                T(
                    t.diff, 8, ink, FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x2E808080)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            T(t.myName, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            T(hm(me), 22, sub, FontWeight.Light)
        }
        "serif" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(t.name, 10, sub, family = Serif, italic = true)
            T(hm(her), 38, ink, family = Serif)
            Box(Modifier.padding(vertical = 3.dp).size(22.dp, 2.dp).background(acc))
            T(date, 8, sub, family = Serif)
        }
        "pill" -> Row(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0x2E808080)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T(hm(her), 24, ink, FontWeight.Medium)
            Column(Modifier.padding(start = 8.dp)) {
                T(t.name, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2, align = TextAlign.Start)
                T(her.format(DateTimeFormatter.ofPattern(if (is24) "EEE" else "EEE · a")), 8, sub, FontWeight.Medium, align = TextAlign.Start)
            }
        }
        "heavy" -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(t.name, 8, acc, FontWeight.Medium, caps = true, spacing = 1.5)
            T(hm(her), 42, ink, family = Condensed, weight = FontWeight.Bold)
            T(date, 8, sub, FontWeight.Medium)
        }
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(t.name, 7, sub, FontWeight.Medium, caps = true, spacing = 1.2)
            T(hm(her), 40, ink, FontWeight.Light)
            T(date, 8, sub, FontWeight.Medium)
        }
    }
}
