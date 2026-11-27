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
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import com.nextlayer.betweenly.MainActivity
import com.nextlayer.betweenly.PetStore
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.Store
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit

/**
 * Settings for each home-screen widget: its background and, for the countdown, its unit.
 * Stored on this phone only.
 *
 * DATA-FLOW: none.
 */
object WidgetPrefs {
    private fun p(c: Context) = c.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    fun bg(c: Context, id: Int): String = p(c).getString("bg_$id", "transparent") ?: "transparent"
    fun unit(c: Context, id: Int): String = p(c).getString("unit_$id", "days") ?: "days"
    fun save(c: Context, id: Int, bg: String, unit: String) {
        p(c).edit().putString("bg_$id", bg).putString("unit_$id", unit).apply()
    }
    fun remove(c: Context, ids: IntArray) {
        val e = p(c).edit()
        ids.forEach { e.remove("bg_$it").remove("unit_$it") }
        e.apply()
    }
}

/** Draws the three widgets. The pet is drawn into a small bitmap; the others are plain text. */
object WidgetsRefresh {
    private val main = Handler(Looper.getMainLooper())
    private var pending = false

    /** Redraws every widget soon. Safe to call often: calls within half a second join into one. */
    fun later(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (pending) return
            pending = true
        }
        main.postDelayed({
            synchronized(this) { pending = false }
            try {
                all(app)
            } catch (_: Exception) {
                // A launcher that is busy skips this pass; the 30-minute update catches up.
            }
        }, 500)
    }

    fun all(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        for (cls in listOf(PetWidgetProvider::class.java, CountdownWidgetProvider::class.java, MoodWidgetProvider::class.java)) {
            val ids = mgr.getAppWidgetIds(ComponentName(context, cls))
            if (ids.isNotEmpty()) update(context, mgr, cls.name, ids)
        }
    }

    fun update(context: Context, mgr: AppWidgetManager, className: String, ids: IntArray) {
        for (id in ids) {
            val views = when (className) {
                PetWidgetProvider::class.java.name -> petViews(context, id)
                CountdownWidgetProvider::class.java.name -> countdownViews(context, id)
                else -> moodViews(context, id)
            }
            val open = PendingIntent.getActivity(
                context,
                9000 + id,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN, "activity"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.root, open)
            try {
                mgr.updateAppWidget(id, views)
            } catch (_: Exception) {
            }
        }
    }

    private fun background(context: Context, views: RemoteViews, id: Int) {
        val res = when (WidgetPrefs.bg(context, id)) {
            "half" -> R.drawable.widget_bg_half
            "solid" -> R.drawable.widget_bg_solid
            else -> 0
        }
        views.setInt(R.id.root, "setBackgroundResource", res)
    }

    private fun petViews(context: Context, id: Int): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_pet)
        background(context, v, id)
        v.setImageViewBitmap(R.id.pet_img, renderPet(context, 360))
        return v
    }

    private fun countdownViews(context: Context, id: Int): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_countdown)
        background(context, v, id)
        val rec = Shared.item(context, Shared.COUNTDOWN_ID)
        val irl = rec?.d?.optString("irl").orEmpty().let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (irl == null) {
            v.setTextViewText(R.id.cd_num, "--")
            v.setTextViewText(R.id.cd_unit, context.getString(R.string.widget_cd_set))
            v.setTextViewText(R.id.cd_cap, "")
        } else {
            val today = LocalDate.now()
            val future = irl.isAfter(today)
            val a = if (future) today else irl
            val b = if (future) irl else today
            val days = ChronoUnit.DAYS.between(a, b)
            val p = Period.between(a, b)
            val unit = WidgetPrefs.unit(context, id)
            val (n, label) = when (unit) {
                "weeks" -> days / 7 to context.resources.getQuantityString(R.plurals.cd_weeks_label, (days / 7).toInt())
                "months" -> (p.years * 12L + p.months) to context.resources.getQuantityString(R.plurals.cd_months_label, (p.years * 12 + p.months))
                else -> days to context.resources.getQuantityString(R.plurals.cd_days_label, days.toInt())
            }
            v.setTextViewText(R.id.cd_num, n.toString())
            v.setTextViewText(R.id.cd_unit, label)
            v.setTextViewText(
                R.id.cd_cap,
                if (future) context.getString(R.string.widget_cd_caption) else context.getString(R.string.cd_since_last_meet),
            )
        }
        return v
    }

    private fun moodViews(context: Context, id: Int): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_mood)
        background(context, v, id)
        val today = LocalDate.now().toString()
        val items = Shared.items(context, "mood").filter { it.d.optString("day") == today }
        fun emoji(mine: Boolean): String {
            val key = items.filter { it.mine == mine }.maxByOrNull { it.ts }?.d?.optString("m")
            return moodEmoji(key) ?: "\u00B7"
        }
        v.setTextViewText(R.id.mood_me, emoji(true))
        v.setTextViewText(R.id.mood_her, emoji(false))
        v.setTextViewText(R.id.mood_me_name, Store.myName(context).ifBlank { context.getString(R.string.you) })
        v.setTextViewText(R.id.mood_her_name, Store.partnerName(context).ifBlank { context.getString(R.string.partner_default) })
        return v
    }

    /** The pet with its outfit and the streak badge, on a transparent square. */
    fun renderPet(context: Context, px: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val state = PetStore.state(context)
        val look = PetStore.look(context)
        val sad = petIsSad(state)
        val res = petRes(look.skin, sad)
        val pet = BitmapFactory.decodeResource(context.resources, res) ?: return out
        val h = px * 0.92f
        val w = h * pet.width / pet.height
        val left = (px - w) / 2f
        val top = px * 0.06f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(pet, null, RectF(left, top, left + w, top + h), paint)
        pet.recycle()
        if (!sad) {
            for (slot in 0..3) {
                val item = petItems.firstOrNull { it.id == look.outfit.getOrNull(slot) } ?: continue
                val bmp = BitmapFactory.decodeResource(context.resources, item.res) ?: continue
                val spot = spotFor(item, look.skin)
                val iw = spot.width * w
                val ih = iw * bmp.height / bmp.width
                val cx = left + spot.cx * w
                val cy = top + spot.cy * h
                val y0 = if (item.slot == 0) cy - ih else cy - ih / 2f
                c.save()
                c.rotate(spot.rotate, cx, cy)
                c.drawBitmap(bmp, null, RectF(cx - iw / 2f, y0, cx + iw / 2f, y0 + ih), paint)
                c.restore()
                bmp.recycle()
            }
        }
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
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) =
        WidgetsRefresh.update(context, mgr, PetWidgetProvider::class.java.name, ids)
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}

class CountdownWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) =
        WidgetsRefresh.update(context, mgr, CountdownWidgetProvider::class.java.name, ids)
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}

class MoodWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) =
        WidgetsRefresh.update(context, mgr, MoodWidgetProvider::class.java.name, ids)
    override fun onDeleted(context: Context, ids: IntArray) = WidgetPrefs.remove(context, ids)
}
