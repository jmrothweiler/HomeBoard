package org.rothweiler.homeboard.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.CalendarInfo
import org.rothweiler.homeboard.core.Repeat
import org.rothweiler.homeboard.core.RepeatFreq
import org.rothweiler.homeboard.core.Repeats
import java.time.LocalDate
import java.time.LocalTime

private val LENGTHS = listOf(15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hr", 90 to "1½ hr", 120 to "2 hr", 180 to "3 hr")
private val WEEK_CHIPS = listOf(7 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")
private enum class RepeatKind(val label: String) { NONE("Doesn't repeat"), DAILY("Daily"), WEEKLY("Weekly"), MONTHLY("Monthly"), YEARLY("Yearly"), CUSTOM("Custom…") }
private enum class Ends { NEVER, UNTIL, COUNT }
private val UNITS = listOf(RepeatFreq.DAILY to "day", RepeatFreq.WEEKLY to "week", RepeatFreq.MONTHLY to "month", RepeatFreq.YEARLY to "year")

private fun minutes(t: LocalTime) = t.hour * 60 + t.minute
private fun ordinal(n: Int) = n.toString() + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }

/** New event: a start time and length (or end time), and how it repeats. Matches the web app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddEventDialog(vm: HomeViewModel, day: LocalDate, onClose: () -> Unit) {
    val cals = vm.writableEventCalendars()
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(day) }
    var allDay by remember { mutableStateOf(false) }
    val nextHour = LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
    var start by remember { mutableStateOf(nextHour) }
    var end by remember { mutableStateOf(nextHour.plusHours(1)) }
    var location by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var cal by remember { mutableStateOf<CalendarInfo?>(cals.firstOrNull { !Regex("meal|dinner", RegexOption.IGNORE_CASE).containsMatchIn(it.name) } ?: cals.firstOrNull()) }
    var kind by remember { mutableStateOf(RepeatKind.NONE) }
    var every by remember { mutableStateOf("1") }
    var unit by remember { mutableStateOf(RepeatFreq.WEEKLY) }
    var weekdays by remember { mutableStateOf(setOf<Int>()) }
    var byWeekday by remember { mutableStateOf(false) }
    var ends by remember { mutableStateOf(Ends.NEVER) }
    var until by remember { mutableStateOf(day.plusDays(30)) }
    var count by remember { mutableStateOf("10") }
    var color by remember { mutableStateOf<String?>(null) }   // null = the calendar's color

    val length = ((minutes(end) - minutes(start)) % 1440 + 1440) % 1440
    val freq = when (kind) {
        RepeatKind.NONE -> null; RepeatKind.CUSTOM -> unit; RepeatKind.DAILY -> RepeatFreq.DAILY
        RepeatKind.WEEKLY -> RepeatFreq.WEEKLY; RepeatKind.MONTHLY -> RepeatFreq.MONTHLY; RepeatKind.YEARLY -> RepeatFreq.YEARLY
    }
    val interval = if (kind == RepeatKind.CUSTOM) (every.toIntOrNull() ?: 1).coerceIn(1, 99) else 1
    val repeat = freq?.let {
        Repeat(it, interval, if (it == RepeatFreq.WEEKLY) weekdays else emptySet(), it == RepeatFreq.MONTHLY && byWeekday,
            if (ends == Ends.UNTIL) until else null, if (ends == Ends.COUNT) (count.toIntOrNull() ?: 1).coerceIn(1, 999) else null)
    }
    val untilBad = repeat != null && ends == Ends.UNTIL && until < date
    val timeText = if (allDay) "all day" else "${fmtTime(start)}–${fmtTime(end)}"

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("New event") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cals.isEmpty()) {
                    Text("None of your Nextcloud calendars can be written to from this account.", color = HB.bad)
                } else {
                    OutlinedTextField(title, { title = it }, label = { Text("What is it?") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    DateField("Date", date) { if (it != null) date = it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("All day", modifier = Modifier.weight(1f)); Switch(allDay, { allDay = it })
                    }
                    if (!allDay) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Changing the start keeps the length.
                            TimeField("Starts", start, Modifier.weight(1f)) { start = it; end = it.plusMinutes((if (length == 0) 60 else length).toLong()) }
                            TimeField("Ends", end, Modifier.weight(1f)) { end = it }
                        }
                        FieldLabel("Length")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            LENGTHS.forEach { (m, l) -> ChipButton(l, on = length == m, color = HB.calendar) { end = start.plusMinutes(m.toLong()) } }
                        }
                    }
                    FieldLabel("Repeat")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        RepeatKind.entries.forEach { k -> ChipButton(k.label, on = kind == k, color = HB.calendar) { kind = k } }
                    }
                    if (repeat != null) Column(
                        Modifier.fillMaxWidth().border(1.dp, HB.line, RoundedCornerShape(14.dp)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (kind == RepeatKind.CUSTOM) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Every", fontSize = 16.sp)
                                OutlinedTextField(every, { v -> every = v.filter { it.isDigit() }.take(2) }, singleLine = true, modifier = Modifier.width(76.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                UNITS.forEach { (u, l) -> ChipButton(if (interval == 1) l else l + "s", on = unit == u, color = HB.calendar) { unit = u } }
                            }
                        }
                        if (freq == RepeatFreq.WEEKLY) {
                            FieldLabel("On")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                // The event's own weekday is always on.
                                WEEK_CHIPS.forEach { (n, l) ->
                                    val own = n == date.dayOfWeek.value
                                    ChipButton(l, on = own || n in weekdays, color = HB.calendar) { if (!own) weekdays = if (n in weekdays) weekdays - n else weekdays + n }
                                }
                            }
                        }
                        if (freq == RepeatFreq.MONTHLY) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val n = Repeats.nth(date)
                            ChipButton("On the ${ordinal(date.dayOfMonth)}", on = !byWeekday, color = HB.calendar) { byWeekday = false }
                            ChipButton("On the ${if (n == -1) "last" else ordinal(n)} ${fmtDate(date, "EEEE")}", on = byWeekday, color = HB.calendar) { byWeekday = true }
                        }
                        FieldLabel("Ends")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChipButton("Never", on = ends == Ends.NEVER, color = HB.calendar) { ends = Ends.NEVER }
                            ChipButton("On a date", on = ends == Ends.UNTIL, color = HB.calendar) { ends = Ends.UNTIL }
                            ChipButton("After…", on = ends == Ends.COUNT, color = HB.calendar) { ends = Ends.COUNT }
                        }
                        if (ends == Ends.UNTIL) DateField("Last day", until) { if (it != null) until = it }
                        if (ends == Ends.COUNT) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(count, { v -> count = v.filter { it.isDigit() }.take(3) }, singleLine = true, modifier = Modifier.width(90.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                            Text("times", fontSize = 16.sp)
                        }
                    }
                    if (repeat != null) Text(
                        if (untilBad) "The last day has to be on or after the first one."
                        else Repeats.describe(repeat, date).replaceFirst(Regex("^([^,]*)"), "$1, $timeText"),
                        color = if (untilBad) HB.bad else HB.muted, fontSize = 15.sp)
                    Picker("Calendar", cals, cal ?: cals.first(), { it.name }, leading = { Dot(hexColor(it.color)) }) { cal = it }
                    FieldLabel("Color")
                    EventColorChoices(color, cal?.color) { color = it }
                    OutlinedTextField(location, { location = it }, label = { Text("Where (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && cal != null && !untilBad, onClick = {
                val s = if (allDay) date.atStartOfDay() else date.atTime(start)
                val e = when {
                    allDay -> date.plusDays(1).atStartOfDay()
                    end <= start -> date.plusDays(1).atTime(end)    // runs past midnight
                    else -> date.atTime(end)
                }
                vm.addEvent(cal!!, title, s, e, allDay, location, notes, repeat, color)
                onClose()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
