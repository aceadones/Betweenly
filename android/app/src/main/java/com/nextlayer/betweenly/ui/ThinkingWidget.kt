package com.nextlayer.betweenly.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.widget.RemoteViews
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Store

/**
 * "Thinking of you": one tap on the home screen sends a heartbeat to my partner's phone, which buzzes in
 * the same rhythm and shows "is thinking of you". It is sent as a normal Touch message, so a partner on an
 * older build gets it too.
 *
 * BATTERY: no update period. The widget is redrawn only when I send or a heartbeat arrives.
 * DATA-FLOW: the tap goes through [WidgetActionReceiver] and [com.nextlayer.betweenly.Touch.send]: a few
 * numbers, encrypted, to my partner. The widget itself only stores two times on this phone.
 */
class ThinkingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        WidgetWork.async(this) { draw(app, mgr, ids) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        val app = context.applicationContext
        WidgetWork.async(this) { draw(app, mgr, intArrayOf(id)) }
    }

    companion object {
        private const val PREFS = "thinking_widget"
        private const val SENT = "sent"
        private const val GOT = "got"

        /** lub-dub, lub-dub: [gap, press, gap, press, ...] as Touch expects. */
        val HEARTBEAT: List<Long> = listOf(0L, 90L, 110L, 170L, 480L, 90L, 110L, 170L)

        private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        fun lastSent(c: Context): Long = prefs(c).getLong(SENT, 0L)

        fun markSent(context: Context) {
            prefs(context).edit().putLong(SENT, System.currentTimeMillis()).apply()
            updateAll(context)
        }

        /** Called when a heartbeat arrives. Cheap when no Thinking widget is placed. */
        fun markReceived(context: Context) {
            val app = context.applicationContext
            prefs(app).edit().putLong(GOT, System.currentTimeMillis()).apply()
            updateAll(app)
        }

        fun updateAll(context: Context) {
            val app = context.applicationContext
            WidgetWork.post {
                val mgr = AppWidgetManager.getInstance(app)
                val ids = mgr.getAppWidgetIds(ComponentName(app, ThinkingWidget::class.java))
                if (ids.isNotEmpty()) draw(app, mgr, ids)
            }
        }

        private fun draw(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val p = prefs(context)
            val sent = p.getLong(SENT, 0L)
            val got = p.getLong(GOT, 0L)
            val dayAgo = System.currentTimeMillis() - 24 * 60 * 60_000L
            val fmt = DateFormat.getTimeFormat(context)
            val status = when {
                got > sent && got > dayAgo -> {
                    val name = Store.partnerName(context).ifBlank { context.getString(R.string.thinking_partner) }
                    context.getString(R.string.thinking_got, name, fmt.format(java.util.Date(got)))
                }
                sent > dayAgo -> context.getString(R.string.thinking_sent, fmt.format(java.util.Date(sent)))
                else -> context.getString(R.string.thinking_hint)
            }
            val tap = PendingIntent.getBroadcast(
                context,
                41,
                Intent(context, WidgetActionReceiver::class.java).setAction(WidgetActionReceiver.ACTION_THINK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            for (id in ids) {
                // Pick a layout for the size: heart only at 1x1, heart beside text when short and wide.
                val o = mgr.getAppWidgetOptions(id)
                val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110)
                val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
                val layout = when {
                    w < 100 && h < 100 -> R.layout.widget_thinking_small
                    h < 100 -> R.layout.widget_thinking_wide
                    else -> R.layout.widget_thinking
                }
                val views = RemoteViews(context.packageName, layout)
                views.setTextViewText(R.id.thinking_status, status)
                views.setOnClickPendingIntent(R.id.root, tap)
                mgr.updateAppWidget(id, views)
            }
        }
    }
}
