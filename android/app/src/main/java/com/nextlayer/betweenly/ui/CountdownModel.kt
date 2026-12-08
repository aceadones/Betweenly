package com.nextlayer.betweenly.ui

import android.content.Context
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import com.nextlayer.betweenly.SharedItem
import java.time.LocalDate

/** One countdown. [key] is "met", "irl", or the id of a countdown you made. */
class CdEntry(val key: String, val name: String, val date: LocalDate?, val builtin: Boolean)

/**
 * The countdowns both of you share: the two built-in ones (since you met, until you meet) and any
 * you add yourselves, like Christmas. Used by the screen and by the widget picker.
 *
 * DATA-FLOW: none of its own. The records are sent by [Shared].
 */
object Countdowns {
    const val MET = "met"
    const val IRL = "irl"

    private fun parse(s: String?): LocalDate? = s.orEmpty().let { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun entries(context: Context, items: List<SharedItem>): List<CdEntry> {
        val legacy = items.firstOrNull { it.id == Shared.COUNTDOWN_ID }
        val out = ArrayList<CdEntry>()
        out.add(CdEntry(MET, context.getString(R.string.cd_since_met), parse(legacy?.d?.optString("met")), true))
        out.add(CdEntry(IRL, context.getString(R.string.cd_until_meet), parse(legacy?.d?.optString("irl")), true))
        items.filter { it.id != Shared.COUNTDOWN_ID }
            .sortedBy { it.ts }
            .forEach { out.add(CdEntry(it.id, it.d.optString("name").ifBlank { context.getString(R.string.cd_unnamed) }, parse(it.d.optString("date")), false)) }
        return out
    }

    fun entries(context: Context): List<CdEntry> = entries(context, Shared.items(context, "cd"))

    fun find(context: Context, key: String): CdEntry? = entries(context).firstOrNull { it.key == key }
}
