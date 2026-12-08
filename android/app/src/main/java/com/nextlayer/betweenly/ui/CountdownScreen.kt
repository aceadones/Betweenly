package com.nextlayer.betweenly.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.AppScope
import com.nextlayer.betweenly.R
import com.nextlayer.betweenly.Shared
import java.time.LocalDate
import java.time.Period
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Two counters both of you can edit: how long since you met online, and how long until you meet
 * in person (or how long since you last did). Dates sync to your partner.
 *
 * DATA-FLOW: two dates, encrypted, to the partner via the relay.
 */
@Composable
fun CountdownScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val items by rememberShared("cd")
    val entries = Countdowns.entries(context, items)
    val met = entries.first { it.key == Countdowns.MET }.date
    val irl = entries.first { it.key == Countdowns.IRL }.date
    val today = LocalDate.now()
    var editing by remember { mutableStateOf<CdEntry?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun save(newMet: LocalDate?, newIrl: LocalDate?) {
        val d = JSONObject().put("met", newMet?.toString() ?: "").put("irl", newIrl?.toString() ?: "")
        AppScope.scope.launch { Shared.put(context, "cd", Shared.COUNTDOWN_ID, d, wake = true) }
    }

    FeatureScaffold(stringResource(R.string.cd_title), onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CountCard(
                modifier = Modifier.appear(0),
                label = stringResource(R.string.cd_since_met),
                date = met,
                today = today,
                futureLabel = stringResource(R.string.cd_not_yet),
                emptyLabel = stringResource(R.string.cd_set_met),
                onEdit = { pickDate(context, met ?: today) { save(it, irl) } },
            )
            CountCard(
                modifier = Modifier.appear(1),
                label = stringResource(R.string.cd_until_meet),
                date = irl,
                today = today,
                futureLabel = stringResource(R.string.cd_until_suffix),
                pastLabel = stringResource(R.string.cd_since_last_meet),
                emptyLabel = stringResource(R.string.cd_set_irl),
                onEdit = { pickDate(context, irl ?: today.plusDays(30)) { save(met, it) } },
            )
            entries.filter { !it.builtin }.forEachIndexed { i, e ->
                CountCard(
                    modifier = Modifier.appear(2 + i),
                    label = e.name,
                    date = e.date,
                    today = today,
                    futureLabel = stringResource(R.string.cd_until_suffix),
                    pastLabel = stringResource(R.string.cd_ago),
                    emptyLabel = stringResource(R.string.cd_set_irl),
                    onEdit = { editing = e },
                )
            }
            AccentPill(stringResource(R.string.cd_add), { adding = true }, modifier = Modifier.fillMaxWidth())
        }
    }

    if (adding) {
        CountdownDialog(
            initial = null,
            onDismiss = { adding = false },
            onSave = { name, date ->
                adding = false
                val d = JSONObject().put("name", name).put("date", date.toString())
                AppScope.scope.launch { Shared.put(context, "cd", null, d, wake = true) }
            },
            onDelete = null,
        )
    }
    editing?.let { e ->
        CountdownDialog(
            initial = e,
            onDismiss = { editing = null },
            onSave = { name, date ->
                editing = null
                val d = JSONObject().put("name", name).put("date", date.toString())
                AppScope.scope.launch { Shared.put(context, "cd", e.key, d, wake = true) }
            },
            onDelete = {
                editing = null
                AppScope.scope.launch { Shared.remove(context, "cd", e.key) }
            },
        )
    }
}

@Composable
private fun CountdownDialog(
    initial: CdEntry?,
    onDismiss: () -> Unit,
    onSave: (String, LocalDate) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var date by remember { mutableStateOf(initial?.date ?: LocalDate.now().plusDays(30)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.cd_add else R.string.cd_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.cd_name_hint)) },
                )
                TextButton(
                    onClick = { pickDate(context, date) { date = it } },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) { Text(date.toString()) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank()) onSave(name.trim(), date) },
                enabled = name.isNotBlank(),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) { Text(stringResource(R.string.widget_save)) }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(R.string.cd_delete)) }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) { Text(stringResource(android.R.string.cancel)) }
            }
        },
    )
}

@Composable
private fun CountCard(
    modifier: Modifier,
    label: String,
    date: LocalDate?,
    today: LocalDate,
    futureLabel: String,
    emptyLabel: String,
    pastLabel: String = "",
    onEdit: () -> Unit,
) {
    GlassCardButton(onEdit, modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp).heightIn(min = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = LdColors.onGlassMuted)
            if (date == null) {
                Text(emptyLabel, style = MaterialTheme.typography.titleLarge, color = LdColors.onGlass)
            } else {
                val future = date.isAfter(today)
                val a = if (future) today else date
                val b = if (future) date else today
                val p = Period.between(a, b)
                val total = ChronoUnit.DAYS.between(a, b)
                Text(
                    spanText(p),
                    style = MaterialTheme.typography.headlineMedium,
                    color = LdColors.onGlass,
                )
                Text(
                    stringResource(R.string.cd_total_days, total) + when {
                        future && pastLabel.isNotEmpty() -> "  ·  $futureLabel"
                        !future && pastLabel.isNotEmpty() -> "  ·  $pastLabel"
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = LdColors.onGlassMuted,
                )
                Text(
                    date.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = LdColors.onGlassMuted,
                )
            }
        }
    }
}

@Composable
private fun spanText(p: Period): String {
    val parts = ArrayList<String>()
    if (p.years > 0) parts.add(pluralStringResource(R.plurals.cd_years, p.years, p.years))
    if (p.months > 0) parts.add(pluralStringResource(R.plurals.cd_months, p.months, p.months))
    if (p.days > 0 || parts.isEmpty()) parts.add(pluralStringResource(R.plurals.cd_days, p.days, p.days))
    return parts.joinToString(", ")
}

@Composable
private fun pluralStringResource(id: Int, count: Int, vararg args: Any): String =
    androidx.compose.ui.res.pluralStringResource(id, count, *args)
