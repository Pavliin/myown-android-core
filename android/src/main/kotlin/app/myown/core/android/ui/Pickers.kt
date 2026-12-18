package app.myown.core.android.ui

import app.myown.core.android.util.Tr
import app.myown.core.android.util.tr
import app.myown.core.android.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.myown.core.android.util.Dates
import app.myown.core.ical.ICalDate
import app.myown.core.ical.RRule
import app.myown.core.text.RRuleText
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerModal(initial: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = (initial ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.core_cancel)) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerModal(initial: LocalTime?, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val t = initial ?: LocalTime.of(9, 0)
    val state = rememberTimePickerState(t.hour, t.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.core_cancel)) } },
        text = { TimePicker(state) },
    )
}

private data class Preset(val label: String, val rule: RRule?)

/**
 * Choix de la récurrence : préréglages courants, ou règle personnalisée (intervalle, jours de la
 * semaine, fin). Toute règle déjà présente et non reconnue est gardée telle quelle.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecurrenceDialog(current: RRule?, start: LocalDate, onDismiss: () -> Unit, onPick: (RRule?) -> Unit) {
    val dow = start.dayOfWeek
    val presets = listOf(
        Preset(tr(R.string.core_does_not_repeat), null),
        Preset(tr(R.string.core_every_day), RRule(RRule.Freq.DAILY)),
        Preset(tr(R.string.core_every_weekday), RRule(RRule.Freq.WEEKLY, byDay = DayOfWeek.entries.take(5).map { RRule.WeekdayNum(0, it) })),
        Preset(tr(R.string.core_every_week_x, Dates.weekdayShort(dow).let { if (Tr.french) it.lowercase() else it }), RRule(RRule.Freq.WEEKLY, byDay = listOf(RRule.WeekdayNum(0, dow)))),
        Preset(tr(R.string.core_every_month_on_the_x, start.dayOfMonth), RRule(RRule.Freq.MONTHLY)),
        Preset(tr(R.string.core_every_year_on_x_x, start.dayOfMonth, start.monthValue), RRule(RRule.Freq.YEARLY)),
    )
    var custom by remember { mutableStateOf(current != null && presets.none { it.rule == current }) }
    var freq by remember { mutableStateOf(current?.freq?.takeIf { it >= RRule.Freq.DAILY } ?: RRule.Freq.WEEKLY) }
    var interval by remember { mutableStateOf((current?.interval ?: 1).toString()) }
    var days by remember { mutableStateOf(current?.byDay?.map { it.day }?.toSet()?.ifEmpty { null } ?: setOf(dow)) }
    var endMode by remember { mutableIntStateOf(if (current?.count != null) 2 else if (current?.until != null) 1 else 0) }
    var count by remember { mutableStateOf((current?.count ?: 10).toString()) }
    var until by remember { mutableStateOf(current?.until?.localDate() ?: start.plusMonths(3)) }
    var pickUntil by remember { mutableStateOf(false) }

    fun customRule(): RRule = RRule(
        freq = freq,
        interval = interval.toIntOrNull()?.coerceIn(1, 999) ?: 1,
        byDay = if (freq == RRule.Freq.WEEKLY) DayOfWeek.entries.filter { it in days }.map { RRule.WeekdayNum(0, it) } else emptyList(),
        count = if (endMode == 2) count.toIntOrNull()?.coerceAtLeast(1) else null,
        until = if (endMode == 1) ICalDate.Day(until) else null,
        extra = current?.extra ?: emptyMap(),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.core_repeat)) },
        confirmButton = { if (custom) TextButton(onClick = { onPick(customRule()); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.core_cancel)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                presets.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().selectable(!custom && current == p.rule, role = Role.RadioButton) { onPick(p.rule); onDismiss() }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(!custom && current == p.rule, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(p.label)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().selectable(custom, role = Role.RadioButton) { custom = true }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(custom, onClick = null)
                    Spacer(Modifier.width(12.dp))
                    Text(tr(R.string.core_custom))
                }
                if (custom) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr(R.string.core_every))
                        OutlinedTextField(interval, { interval = it.filter(Char::isDigit).take(3) }, Modifier.width(72.dp), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        var open by remember { mutableStateOf(false) }
                        ExposedDropdownMenuBox(open, { open = it }) {
                            OutlinedTextField(
                                FREQ_LABELS.getValue(freq), {}, readOnly = true, singleLine = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).width(140.dp),
                            )
                            ExposedDropdownMenu(open, { open = false }) {
                                FREQ_LABELS.forEach { (f, l) -> DropdownMenuItem(text = { Text(l) }, onClick = { freq = f; open = false }) }
                            }
                        }
                    }
                    if (freq == RRule.Freq.WEEKLY) {
                        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            DayOfWeek.entries.forEach { d ->
                                FilterChip(d in days, { days = if (d in days && days.size > 1) days - d else days + d }, label = { Text(Dates.weekdayShort(d)) })
                            }
                        }
                    }
                    Text(tr(R.string.core_ends), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                    listOf(tr(R.string.core_never), tr(R.string.core_on), tr(R.string.core_after)).forEachIndexed { i, label ->
                        Row(Modifier.fillMaxWidth().selectable(endMode == i, role = Role.RadioButton) { endMode = i }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(endMode == i, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label)
                            Spacer(Modifier.width(8.dp))
                            if (i == 1) Text(Dates.short(until), color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { endMode = 1; pickUntil = true }.padding(8.dp))
                            if (i == 2) {
                                OutlinedTextField(count, { count = it.filter(Char::isDigit).take(3); endMode = 2 }, Modifier.width(72.dp), singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                Text(tr(R.string.core_times))
                            }
                        }
                    }
                    Text(RRuleText.describe(customRule()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
    )
    if (pickUntil) DatePickerModal(until, { pickUntil = false }) { until = it }
}

private val FREQ_LABELS get() = linkedMapOf(
    RRule.Freq.DAILY to tr(R.string.core_freq_days), RRule.Freq.WEEKLY to tr(R.string.core_freq_weeks),
    RRule.Freq.MONTHLY to tr(R.string.core_freq_months), RRule.Freq.YEARLY to tr(R.string.core_freq_years),
)

fun describeRule(r: RRule?): String = r?.let { RRuleText.describe(it, Tr.french) } ?: tr(R.string.core_does_not_repeat)
