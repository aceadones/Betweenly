package com.nextlayer.betweenly.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.widget.RemoteViews
import com.nextlayer.betweenly.MainActivity
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.Store
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.temporal.ChronoUnit
import java.util.TimeZone

/**
 * Settings for each home-screen widget: its background, its style and, for the countdown, its unit.
 * Stored on this phone only.
 *
 * DATA-FLOW: none.
 */
object WidgetPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun bg(c: Context, id: Int): String = p(c).getString("bg_$id", "rose") ?: "rose"
    fun unit(c: Context, id: Int): String = p(c).getString("unit_$id", "days") ?: "days"
    /** Which countdown this widget shows: "met", "irl", or a countdown's id. Older widgets show "irl". */
    fun cd(c: Context, id: Int): String = p(c).getString("cd_$id", Countdowns.IRL) ?: Countdowns.IRL
    fun style(c: Context, id: Int): String = p(c).getString("style_$id", "classic") ?: "classic"
    /** The accent colour picked for this widget, or null for the background's own. */
    fun accent(c: Context, id: Int): Int? = p(c).getInt("accent_$id", 0).takeIf { it != 0 }
    fun save(
        c: Context, id: Int, bg: String, unit: String, cd: String = cd(c, id), style: String = style(c, id),
        accent: Int? = accent(c, id),
    ) {
        p(c).edit().putString("bg_$id", bg).putString("unit_$id", unit).putString("cd_$id", cd).putString("style_$id", style)
            .putInt("accent_$id", accent ?: 0).apply()
    }
    fun remove(c: Context, ids: IntArray) {
        val e = p(c).edit()
        ids.forEach { e.remove("bg_$it").remove("unit_$it").remove("cd_$it").remove("style_$it").remove("accent_$it") }
        e.apply()
    }
}

/** Colours for one widget background. [kind] is the background key. */
internal class WPal(val kind: String, val ink: Int, val sub: Int, val accent: Int, val bgRes: Int) {
    val light get() = kind == "blush" || kind == "cream" || kind == "mint"
    fun withAccent(a: Int?): WPal = if (a == null) this else WPal(kind, ink, sub, a, bgRes)
    companion object {
        fun of(bg: String, accent: Int?): WPal = of(bg).withAccent(accent)
        fun of(bg: String): WPal = when (bg) {
            "lavender" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0xFFFFE3F1.toInt(), R.drawable.widget_bg_lavender)
            "mint" -> WPal(bg, 0xFF123A2A.toInt(), 0xFF4F7A68.toInt(), 0xFF1F9E6B.toInt(), R.drawable.widget_bg_mint)
            "sunset" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xDDFFFFFF.toInt(), 0xFFFFE9C2.toInt(), R.drawable.widget_bg_sunset)
            "night" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xBBFFFFFF.toInt(), 0xFFB4C4FF.toInt(), R.drawable.widget_bg_night)
            "cream" -> WPal(bg, 0xFF3B2A14.toInt(), 0xFF8A6D45.toInt(), 0xFFC9722C.toInt(), R.drawable.widget_bg_cream)
            "blush" -> WPal(bg, 0xFF3A1226.toInt(), 0xFF8A5468.toInt(), 0xFFD62448.toInt(), R.drawable.widget_bg_blush)
            "rose" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0xFFFFC9D4.toInt(), R.drawable.widget_bg_rose)
            "half" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0xFFFF6B87.toInt(), R.drawable.widget_bg_half)
            "solid" -> WPal(bg, 0xFFFFFFFF.toInt(), 0xCCFFFFFF.toInt(), 0xFFFF6B87.toInt(), R.drawable.widget_bg_solid)
            else -> WPal("transparent", 0xFFFFFFFF.toInt(), 0xE6FFFFFF.toInt(), 0xFFFF8FA5.toInt(), 0)
        }
    }
}

/**
 * Which size class a widget is in, in dp. 1x1 is about 40 to 70 wide, 2 cells at least 110 and 4 cells
 * at least 250. Every style picks its layout and what to hide from these flags.
 */
internal class WEnv(val w: Int, val h: Int) {
    val narrow = w < 100
    val short = h < 100
    val banner = w >= 250
    val compact = narrow && short
    /** Wide enough to put things side by side: 2x1, 3x1, 4x1, 4x2. */
    val wide = !narrow && (short || banner)

    companion object {
        /** The sizes handed to Android 12+, which picks the closest one that fits as the widget is resized. */
        val classes = listOf(
            SizeF(40f, 40f), SizeF(40f, 110f), SizeF(110f, 40f),
            SizeF(110f, 110f), SizeF(250f, 40f), SizeF(250f, 110f),
        )

        /** Size from the widget's options, for Android 11 and older. Portrait or landscape, whichever is current. */
        fun fromOptions(mgr: AppWidgetManager, id: Int): WEnv {
            val o = mgr.getAppWidgetOptions(id)
            return WEnv(
                o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110),
                o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110),
            )
        }
    }
}

internal class WCd(
    val set: Boolean, val num: String, val unit: String, val cap: String,
    val a: String, val aUnit: String, val b: String, val bUnit: String, val frac: Float,
)

internal class WTm(val name: String, val myName: String, val zone: String?, val diff: String)

/**
 * One low-priority background thread for every widget. Building a widget reads saved data (some of it
 * a Keystore decrypt) and draws bitmaps; none of that may run on the main thread, or the app freezes
 * each time a message changes a widget.
 */
object WidgetWork {
    private val handler: Handler by lazy {
        val thread = android.os.HandlerThread("widgets", android.os.Process.THREAD_PRIORITY_BACKGROUND)
        thread.start()
        Handler(thread.looper)
    }

    fun post(block: () -> Unit) {
        handler.post { try { block() } catch (_: Throwable) { } }
    }

    fun postDelayed(ms: Long, block: () -> Unit) {
        handler.postDelayed({ try { block() } catch (_: Throwable) { } }, ms)
    }

    /** For a widget provider: keeps the broadcast alive until the background build is done. */
    fun async(receiver: android.content.BroadcastReceiver, block: () -> Unit) {
        val result = try { receiver.goAsync() } catch (_: Throwable) { null }
        handler.post {
            try { block() } catch (_: Throwable) { } finally { try { result?.finish() } catch (_: Throwable) { } }
        }
    }
}

/** Draws the widgets. The pet, ring and heart are small bitmaps; the others are plain text. */
object WidgetsRefresh {
    private var pending = false

    /** Redraws every widget soon. Safe to call often: calls within half a second join into one. */
    fun later(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (pending) return
            pending = true
        }
        WidgetWork.postDelayed(500) {
            synchronized(this) { pending = false }
            try {
                allNow(app)
            } catch (_: Exception) {
                // A launcher that is busy skips this pass; the 30-minute update catches up.
            }
        }
    }

    /** Redraws every widget now, on the widget thread. */
    fun all(context: Context) {
        val app = context.applicationContext
        WidgetWork.post { allNow(app) }
    }

    private fun allNow(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        for (cls in listOf(PetWidgetProvider::class.java, CountdownWidgetProvider::class.java, MoodWidgetProvider::class.java, TimeWidgetProvider::class.java)) {
            val ids = mgr.getAppWidgetIds(ComponentName(context, cls))
            if (ids.isNotEmpty()) update(context, mgr, cls.name, ids)
        }
    }

    fun update(context: Context, mgr: AppWidgetManager, className: String, ids: IntArray) {
        for (id in ids) {
            try {
                val p = WPal.of(WidgetPrefs.bg(context, id), WidgetPrefs.accent(context, id))
                // Data and bitmaps are made once; each size class only picks a layout and hides parts.
                val build: (WEnv) -> RemoteViews = when (className) {
                    PetWidgetProvider::class.java.name -> petBuilder(context, p)
                    CountdownWidgetProvider::class.java.name -> countdownBuilder(context, id, p)
                    TimeWidgetProvider::class.java.name -> timeBuilder(context, id, p)
                    else -> moodBuilder(context, p)
                }
                val open = PendingIntent.getActivity(
                    context,
                    9000 + id,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(MainActivity.EXTRA_OPEN, "activity"),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                fun one(env: WEnv): RemoteViews = build(env).also {
                    it.setOnClickPendingIntent(R.id.root, open)
                }
                val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RemoteViews(WEnv.classes.associateWith { one(WEnv(it.width.toInt(), it.height.toInt())) })
                } else {
                    one(WEnv.fromOptions(mgr, id))
                }
                mgr.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
    }

    // ---- shared helpers ----

    private fun dp(context: Context, v: Int) = (v * context.resources.displayMetrics.density).toInt()

    /** Background, padding and the three text colours. Ids missing from a layout are skipped by Android. */
    private fun skin(context: Context, v: RemoteViews, p: WPal, env: WEnv, vararg extraAccent: Int) {
        v.setInt(R.id.root, "setBackgroundResource", p.bgRes)
        val side = dp(context, if (env.compact) 8 else 14)
        val vert = dp(context, if (env.compact) 8 else if (env.short) 8 else 14)
        v.setViewPadding(R.id.root, side, vert, side, vert)
        for (i in intArrayOf(R.id.cd_num, R.id.cd_num2, R.id.time_clock, R.id.pet_title, R.id.time_diff)) v.setTextColor(i, p.ink)
        for (i in intArrayOf(R.id.cd_cap, R.id.time_name, R.id.time_name2, R.id.time_date, R.id.time_clock2, R.id.mood_me_name, R.id.mood_her_name)) v.setTextColor(i, p.sub)
        for (i in intArrayOf(R.id.cd_unit, R.id.cd_unit2, R.id.cd_vert, R.id.time_min, R.id.pet_streak, R.id.mood_mid) + extraAccent) v.setTextColor(i, p.accent)
        for (i in intArrayOf(R.id.cd_bar, R.id.time_bar)) v.setInt(i, "setBackgroundColor", p.accent)
    }

    private fun show(v: RemoteViews, on: Boolean, vararg ids: Int) {
        for (i in ids) v.setViewVisibility(i, if (on) android.view.View.VISIBLE else android.view.View.GONE)
    }

    // ---- pet ----

    private fun petBuilder(context: Context, p: WPal): (WEnv) -> RemoteViews {
        val bmp = renderPet(context, 360)
        val state = PetStore.state(context)
        val name = PetStore.look(context).name.ifBlank { context.getString(R.string.widget_pet_name) }
        val streak = when {
            state.streak <= 0 -> ""
            state.streak == 1 -> context.getString(R.string.pet_streak_one)
            else -> context.getString(R.string.pet_streak_n, state.streak)
        }
        return { env ->
            val v = RemoteViews(context.packageName, if (env.wide) R.layout.widget_pet_h else R.layout.widget_pet)
            skin(context, v, p, env)
            if (!env.wide) {
                val pad = dp(context, if (env.compact) 4 else 6)
                v.setViewPadding(R.id.root, pad, pad, pad, pad)
            }
            v.setImageViewBitmap(R.id.pet_img, bmp)
            v.setTextViewText(R.id.pet_title, name)
            v.setTextViewText(R.id.pet_streak, streak)
            show(v, streak.isNotEmpty(), R.id.pet_streak)
            v
        }
    }

    // ---- mood ----

    private fun moodBuilder(context: Context, p: WPal): (WEnv) -> RemoteViews {
        val items = Shared.items(context, "mood")
        fun emoji(mine: Boolean): String = moodEmoji(moodNowKey(items, mine)) ?: "·"
        val me = emoji(true)
        val her = emoji(false)
        // A sticker mood shows as its picture (still, a widget cannot animate), never as an emoji.
        val meImg = MoodStickers.stillFor(context, moodNowItem(items, true))
        val herImg = MoodStickers.stillFor(context, moodNowItem(items, false))
        val myName = Store.myName(context).ifBlank { context.getString(R.string.you) }
        val herName = Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) }
        return { env ->
            val v = RemoteViews(context.packageName, if (env.narrow && !env.short) R.layout.widget_mood_v else R.layout.widget_mood)
            skin(context, v, p, env)
            v.setTextViewText(R.id.mood_me, me)
            v.setTextViewText(R.id.mood_her, her)
            for ((img, imgId, textId) in listOf(Triple(meImg, R.id.mood_me_img, R.id.mood_me), Triple(herImg, R.id.mood_her_img, R.id.mood_her))) {
                if (img != null) {
                    v.setImageViewBitmap(imgId, img)
                    v.setViewVisibility(imgId, android.view.View.VISIBLE)
                    v.setViewVisibility(textId, android.view.View.GONE)
                } else {
                    v.setViewVisibility(imgId, android.view.View.GONE)
                    v.setViewVisibility(textId, android.view.View.VISIBLE)
                }
            }
            v.setTextViewText(R.id.mood_me_name, myName)
            v.setTextViewText(R.id.mood_her_name, herName)
            show(v, !env.compact, R.id.mood_me_name, R.id.mood_her_name, R.id.mood_mid)
            v
        }
    }

    // ---- countdown ----

    /** The countdown's numbers for one entry and unit. Also feeds the previews in the settings screen. */
    internal fun countdownData(context: Context, key: String, unitKey: String): WCd {
        val entry = Countdowns.find(context, key)
        val date = entry?.date
        if (entry == null || date == null) {
            return WCd(false, "--", context.getString(R.string.widget_cd_set), entry?.name.orEmpty(), "--", "", "--", "", 0f)
        }
        val res = context.resources
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val future = date.isAfter(today)
        val from = if (future) today else date
        val to = if (future) date else today
        val days = ChronoUnit.DAYS.between(from, to)
        val per = Period.between(from, to)
        val months = per.years * 12L + per.months
        val (n, label) = when (unitKey) {
            "weeks" -> days / 7 to res.getQuantityString(R.plurals.cd_weeks_label, (days / 7).toInt())
            "months" -> months to res.getQuantityString(R.plurals.cd_months_label, months.toInt())
            else -> days to res.getQuantityString(R.plurals.cd_days_label, days.toInt())
        }
        // The tile style splits the exact time to (or since) midnight on that day.
        val start = date.atStartOfDay()
        val dur = if (future) Duration.between(now, start) else Duration.between(start, now)
        fun dl(x: Long) = res.getQuantityString(R.plurals.cd_days_label, x.toInt())
        val tiles: List<Pair<Long, String>> = when (unitKey) {
            "weeks" -> listOf(days / 7 to res.getQuantityString(R.plurals.cd_weeks_label, (days / 7).toInt()), days % 7 to dl(days % 7))
            "months" -> listOf(months to res.getQuantityString(R.plurals.cd_months_label, months.toInt()), per.days.toLong() to dl(per.days.toLong()))
            else -> listOf(dur.toDays() to dl(dur.toDays()), dur.toHours() % 24 to context.getString(R.string.we_hours))
        }
        val caption = when (entry.key) {
            Countdowns.MET -> context.getString(R.string.widget_cd_since_met)
            Countdowns.IRL ->
                if (future) context.getString(R.string.widget_cd_caption) else context.getString(R.string.cd_since_last_meet)
            else -> context.getString(if (future) R.string.widget_cd_until_x else R.string.widget_cd_since_x, entry.name)
        }
        // The ring is how close you are within a year (or how far into the year you are since).
        val frac = if (future) 1f - (days.coerceAtMost(365L) / 365f) else ((days % 365L) / 365f)
        return WCd(true, n.toString(), label, caption, tiles[0].first.toString(), tiles[0].second, tiles[1].first.toString(), tiles[1].second, frac)
    }

    private fun countdownBuilder(context: Context, id: Int, p: WPal): (WEnv) -> RemoteViews {
        val style = when (val s = WidgetPrefs.style(context, id)) {
            "big" -> "poster"
            "split" -> "tiles"
            "heavy" -> "classic"
            else -> s
        }
        val d = countdownData(context, WidgetPrefs.cd(context, id), WidgetPrefs.unit(context, id))
        val bmp = when (style) {
            "ring" -> renderRing(256, d.num, d.frac, p)
            "heart" -> renderHeart(256, d.num, p)
            else -> null
        }
        // One letter per line, spaces kept as gaps, for the poster's side label.
        val vert = d.cap.uppercase().take(18).map { it.toString() }.joinToString("\n")
        return { env ->
            val layout = when (style) {
                "ring", "heart" -> if (env.wide) R.layout.widget_countdown_img_h else R.layout.widget_countdown_img
                "tiles" -> R.layout.widget_countdown_tiles
                "minimal" -> R.layout.widget_countdown_minimal
                "poster" -> R.layout.widget_countdown_poster
                else -> R.layout.widget_countdown
            }
            val v = RemoteViews(context.packageName, layout)
            skin(context, v, p, env)
            v.setTextViewText(R.id.cd_num, if (style == "tiles") d.a else d.num)
            v.setTextViewText(R.id.cd_unit, if (style == "tiles") d.aUnit else d.unit)
            v.setTextViewText(R.id.cd_cap, d.cap)
            when (style) {
                "tiles" -> {
                    v.setTextViewText(R.id.cd_num2, d.b)
                    v.setTextViewText(R.id.cd_unit2, d.bUnit)
                    show(v, !env.narrow, R.id.cd_tile2)
                    show(v, !env.short, R.id.cd_cap)
                }
                "minimal" -> {
                    show(v, !env.short, R.id.cd_bar)
                    show(v, !env.short, R.id.cd_cap)
                }
                "poster" -> {
                    v.setTextViewText(R.id.cd_vert, vert)
                    show(v, !env.narrow, R.id.cd_vert)
                }
                "ring", "heart" -> {
                    v.setImageViewBitmap(R.id.cd_img, bmp)
                    v.setContentDescription(R.id.cd_img, d.num + " " + d.unit)
                    if (!env.wide) show(v, !env.short && !env.narrow, R.id.cd_cap)
                }
                else -> show(v, !env.short, R.id.cd_cap)
            }
            v
        }
    }

    private fun fit(paint: Paint, text: String, maxW: Float, maxSize: Float) {
        paint.textSize = maxSize
        val w = paint.measureText(text)
        if (w > maxW) paint.textSize = maxSize * maxW / w
    }

    private fun renderRing(px: Int, num: String, frac: Float, p: WPal): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val sw = px * 0.085f
        val r = RectF(sw, sw, px - sw, px - sw)
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = sw; color = (p.ink and 0x00FFFFFF) or 0x33000000
        }
        c.drawOval(r, track)
        val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = sw; strokeCap = Paint.Cap.ROUND; color = p.accent
        }
        c.drawArc(r, -90f, 360f * frac.coerceIn(0.02f, 1f), false, arc)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = p.ink; typeface = Typeface.create("sans-serif-black", Typeface.NORMAL); textAlign = Paint.Align.CENTER
        }
        fit(t, num, px * 0.56f, px * 0.42f)
        c.drawText(num, px / 2f, px / 2f - (t.ascent() + t.descent()) / 2f, t)
        return out
    }

    private fun renderHeart(px: Int, num: String, p: WPal): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val s = px.toFloat()
        val path = Path().apply {
            moveTo(.5f * s, .92f * s)
            cubicTo(.08f * s, .64f * s, -.04f * s, .30f * s, .18f * s, .13f * s)
            cubicTo(.34f * s, 0f, .47f * s, .10f * s, .5f * s, .27f * s)
            cubicTo(.53f * s, .10f * s, .66f * s, 0f, .82f * s, .13f * s)
            cubicTo(1.04f * s, .30f * s, .92f * s, .64f * s, .5f * s, .92f * s)
            close()
        }
        val rose = p.kind == "rose"
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (rose) 0xFFFFFFFF.toInt() else if (p.light) 0xFFD62448.toInt() else 0xFFFF4D6D.toInt()
        })
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (rose) 0xFFD62448.toInt() else 0xFFFFFFFF.toInt()
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL); textAlign = Paint.Align.CENTER
        }
        fit(t, num, s * 0.46f, s * 0.36f)
        c.drawText(num, s / 2f, s * 0.46f - (t.ascent() + t.descent()) / 2f, t)
        return out
    }

    // ---- partner's clock ----

    /** The partner's name, time zone and the difference to this phone's zone. Also feeds the previews. */
    internal fun timeData(context: Context): WTm {
        val name = Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) }
        val my = Store.myName(context).ifBlank { context.getString(R.string.you) }
        val minutes = Store.partnerTzMinutes(context) ?: return WTm(name, my, null, "")
        val sign = if (minutes < 0) "-" else "+"
        val abs = Math.abs(minutes)
        val zone = "GMT%s%02d:%02d".format(sign, abs / 60, abs % 60)
        val mine = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000
        val d = minutes - mine
        val diff = if (d == 0) context.getString(R.string.we_same_time)
        else "%s%d:%02d".format(if (d < 0) "-" else "+", Math.abs(d) / 60, Math.abs(d) % 60)
        return WTm(name, my, zone, diff)
    }

    private fun timeBuilder(context: Context, id: Int, p: WPal): (WEnv) -> RemoteViews {
        val style = when (val s = WidgetPrefs.style(context, id)) {
            "mega" -> "classic"
            else -> s
        }
        val d = timeData(context)
        return { env ->
            val layout = when (style) {
                "heavy" -> R.layout.widget_time_heavy
                "serif" -> R.layout.widget_time_serif
                "pill" -> R.layout.widget_time_pill
                "stack" -> if (env.wide) R.layout.widget_time_stack_h else R.layout.widget_time_stack
                "dual" -> if (env.wide) R.layout.widget_time_dual_h else R.layout.widget_time_dual
                else -> R.layout.widget_time
            }
            val v = RemoteViews(context.packageName, layout)
            skin(context, v, p, env, *(if (style == "heavy") intArrayOf(R.id.time_name) else intArrayOf()))
            v.setTextViewText(R.id.time_name, d.name)
            v.setTextViewText(R.id.time_name2, d.myName)
            v.setTextViewText(R.id.time_diff, d.diff)
            if (d.zone != null) {
                for (i in intArrayOf(R.id.time_clock, R.id.time_min, R.id.time_date)) v.setString(i, "setTimeZone", d.zone)
            }
            // Short widgets drop the date line, so the clock carries am/pm itself.
            val ampmInClock = (env.short && style != "stack" && style != "dual" && style != "pill") || (style == "pill" && env.compact)
            v.setCharSequence(R.id.time_clock, "setFormat12Hour", if (style == "stack") "h" else if (ampmInClock) "h:mm a" else "h:mm")
            val shortDate = env.compact || (env.wide && (style == "stack" || style == "pill"))
            v.setCharSequence(R.id.time_date, "setFormat12Hour", if (shortDate) "EEE \u00B7 a" else "EEE d MMM \u00B7 a")
            v.setCharSequence(R.id.time_date, "setFormat24Hour", if (shortDate) "EEE" else "EEE d MMM")
            when (style) {
                "dual" -> {
                    show(v, !env.compact, R.id.time_sec2)
                    if (env.short) {
                        // No room for the difference pill: put it after her name.
                        show(v, false, R.id.time_diff_row)
                        if (d.diff.isNotEmpty()) v.setTextViewText(R.id.time_name, d.name + "  " + d.diff)
                    } else {
                        show(v, d.diff.isNotEmpty(), R.id.time_diff_row)
                    }
                }
                "stack" -> {
                    if (env.wide) {
                        show(v, !env.compact, R.id.time_name, R.id.time_date)
                    } else {
                        show(v, !env.compact, R.id.time_name)
                        show(v, !env.short || env.compact, R.id.time_date)
                    }
                }
                "pill" -> show(v, !env.compact, R.id.time_texts)
                "serif" -> {
                    show(v, !env.compact, R.id.time_name)
                    show(v, !env.short, R.id.time_date, R.id.time_bar)
                }
                else -> {
                    show(v, !env.compact, R.id.time_name)
                    show(v, !env.short, R.id.time_date)
                }
            }
            v
        }
    }

    /** The pet with its outfit and the streak badge, on a transparent square. */
    fun renderPet(context: Context, px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val state = PetStore.state(context)
        val look = PetStore.look(context)
        val sad = petIsSad(state)
        val stage = PetStage.of(state.streak)
        val res = petRes(look.skin, sad, stage)
        val pet = BitmapFactory.decodeResource(context.resources, res) ?: return out
        val h = px * 0.92f * petHeightFactor(look.skin, sad, stage).coerceIn(0.4f, 1.15f).coerceAtMost(1f / 0.92f * 0.98f)
        val w = h * pet.width / pet.height
        val left = (px - w) / 2f
        val top = px * 0.98f - h
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun outfit(behind: Boolean) {
            for (slot in 0..3) {
                val item = petItems.firstOrNull { it.id == look.outfit.getOrNull(slot) } ?: continue
                if (petBehind(item) != behind) continue
                val bmp = BitmapFactory.decodeResource(context.resources, item.res) ?: continue
                val spot = mapSpot(spotFor(item, look.skin), look.skin, sad, stage)
                val iw = spot.width * w
                val ih = iw * bmp.height / bmp.width
                val cx = left + spot.cx * w
                val cy = top + spot.cyW * w
                val y0 = if (item.slot == 0) cy - ih else cy - ih / 2f
                c.save()
                c.rotate(spot.rotate, cx, cy)
                c.drawBitmap(bmp, null, RectF(cx - iw / 2f, y0, cx + iw / 2f, y0 + ih), paint)
                c.restore()
                bmp.recycle()
            }
        }
        outfit(true)
        c.drawBitmap(pet, null, RectF(left, top, left + w, top + h), paint)
        pet.recycle()
        outfit(false)
        if (state.streak > 0) drawBadge(c, px, state.streak)
        return out
    }

    private fun drawBadge(c: Canvas, px: Int, streak: Int) {
        val bw = px * 0.34f
        val bh = px * 0.17f
        val r = RectF(px - bw - px * 0.02f, px * 0.02f, px - px * 0.02f, px * 0.02f + bh)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC2A0F1C.toInt() }
        c.drawRoundRect(r, bh / 2f, bh / 2f, bg)
        drawFlame(c, r.left + bh * 0.1f, r.top + bh * 0.08f, bh * 0.84f)
        val t = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = bh * 0.6f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.LEFT
        }
        c.drawText(streak.toString(), r.left + bh * 1.0f, r.centerY() + t.textSize * 0.35f, t)
    }

    private fun drawFlame(c: Canvas, x: Float, y: Float, s: Float) {
        fun p(build: Path.() -> Unit) = Path().apply(build)
        fun Path.cb(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
            cubicTo(x + x1 * s, y + y1 * s, x + x2 * s, y + y2 * s, x + x3 * s, y + y3 * s)
        val outer = p {
            moveTo(x + 0.52f * s, y + 0.02f * s)
            cb(0.60f, 0.22f, 0.90f, 0.38f, 0.88f, 0.65f)
            cb(0.87f, 0.86f, 0.70f, 0.99f, 0.50f, 0.99f)
            cb(0.30f, 0.99f, 0.13f, 0.86f, 0.12f, 0.65f)
            cb(0.11f, 0.50f, 0.20f, 0.40f, 0.29f, 0.31f)
            cb(0.30f, 0.44f, 0.38f, 0.50f, 0.44f, 0.48f)
            cb(0.40f, 0.30f, 0.43f, 0.14f, 0.52f, 0.02f)
            close()
        }
        val inner = p {
            moveTo(x + 0.50f * s, y + 0.58f * s)
            cb(0.57f, 0.68f, 0.66f, 0.76f, 0.64f, 0.88f)
            cb(0.62f, 0.97f, 0.56f, 0.99f, 0.50f, 0.99f)
            cb(0.44f, 0.99f, 0.38f, 0.97f, 0.36f, 0.88f)
            cb(0.34f, 0.76f, 0.43f, 0.68f, 0.50f, 0.58f)
            close()
        }
        val a = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, y, 0f, y + s, intArrayOf(0xFFE5282A.toInt(), 0xFFFF6A00.toInt(), 0xFFFF9A00.toInt()), null, Shader.TileMode.CLAMP)
        }
        c.drawPath(outer, a)
        val b = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, y + 0.5f * s, 0f, y + s, 0xFFFFE27A.toInt(), 0xFFFFF7D6.toInt(), Shader.TileMode.CLAMP)
        }
        c.drawPath(inner, b)
    }
}


class PetWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, PetWidgetProvider::class.java.name, ids) }
    }
    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, PetWidgetProvider::class.java.name, intArrayOf(id)) }
    }
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}

class TimeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, TimeWidgetProvider::class.java.name, ids) }
    }
    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, TimeWidgetProvider::class.java.name, intArrayOf(id)) }
    }
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}

class CountdownWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, CountdownWidgetProvider::class.java.name, ids) }
    }
    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, CountdownWidgetProvider::class.java.name, intArrayOf(id)) }
    }
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}

class MoodWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, MoodWidgetProvider::class.java.name, ids) }
    }
    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        val app = context.applicationContext
        WidgetWork.async(this) { WidgetsRefresh.update(app, mgr, MoodWidgetProvider::class.java.name, intArrayOf(id)) }
    }
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}
