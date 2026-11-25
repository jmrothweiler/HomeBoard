package org.rothweiler.homeboard.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import org.rothweiler.homeboard.core.PrnDose
import org.rothweiler.homeboard.core.PrnMed
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.DoseStatus
import org.rothweiler.homeboard.core.Doses
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.Med
import org.rothweiler.homeboard.core.Member
import java.time.LocalDate
import java.time.LocalTime

/** Week shown Sunday-first; values are ISO day numbers (1 = Monday ... 7 = Sunday). */
private val WEEK = listOf(7 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")

private fun daysSummary(days: Set<Int>) =
    if (days.size == 7) "Every day" else WEEK.filter { it.first in days }.joinToString(", ") { it.second }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedsScreen(vm: HomeViewModel, wide: Boolean) {
    var editing by remember { mutableStateOf<Med?>(null) }
    var adding by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // As-needed dialogs. The pair's flag just means "open"; the medicine may be null (none chosen / new).
    var giving by remember { mutableStateOf<Pair<PrnMed?, Boolean>?>(null) }
    var editDose by remember { mutableStateOf<PrnDose?>(null) }
    var editPrn by remember { mutableStateOf<Pair<PrnMed?, Boolean>?>(null) }
    val doses = vm.dosesToday()
    val now = vm.now

    val todayCard: @Composable () -> Unit = {
        Section("Today · scheduled", tint = HB.meds) {
            if (doses.isEmpty()) Empty("No doses scheduled today.")
            doses.forEachIndexed { i, d -> if (i > 0) Divider(); DoseRow(vm, d) }
        }
    }
    val history: @Composable () -> Unit = {
        Section("Scheduled · last 7 days", tint = HB.calendar) {
            val rows = (0L..6L).map { now.toLocalDate().minusDays(it) }.map { day -> day to Doses.forDay(vm.house, day, now) }.filter { it.second.isNotEmpty() }
            if (rows.isEmpty()) Empty("No history yet.")
            rows.forEachIndexed { i, (day, list) ->
                if (i > 0) Divider()
                val counted = list.filter { it.status != DoseStatus.UPCOMING }
                val notTaken = list.filter { it.status == DoseStatus.MISSED || it.status == DoseStatus.SKIPPED }
                Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (day == now.toLocalDate()) "Today" else fmtDate(day, "EEE, MMM d"), modifier = Modifier.width(110.dp))
                    Text("${list.count { it.status == DoseStatus.TAKEN }} of ${counted.size}", color = HB.muted, modifier = Modifier.width(60.dp))
                    Text(if (notTaken.isEmpty()) "—" else notTaken.joinToString(", ") {
                        "${it.med.name} ${fmtSlot(it.slot)}" + if (it.status == DoseStatus.SKIPPED) " (skipped)" else ""
                    }, color = if (notTaken.isEmpty()) HB.faint else HB.bad, modifier = Modifier.weight(1f))
                }
            }
        }
    }
    val schedule: @Composable () -> Unit = {
        Section("Schedule", tint = HB.meds) {
            if (vm.house.meds.isEmpty()) Empty("No medications yet. Add one to get reminders.")
            val today = now.toLocalDate()
            val (finished, current) = vm.house.meds.sortedBy { it.name.lowercase() }.partition { it.finished(today) }
            @Composable fun row(m: Med, done: Boolean) {
                ListRow(onClick = { editing = m }) {
                    Column(Modifier.weight(1f).alpha(if (done) 0.55f else 1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(m.name, fontSize = 19.sp, color = if (m.active) HB.text else HB.faint)
                            m.dose?.let { Text(" · $it", color = HB.muted, fontSize = 17.sp) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            MemberTag(vm.house.member(m.memberId))
                            Text(m.times.joinToString(", ") { fmtSlot(it) }, color = HB.muted, fontSize = 15.sp)
                            Text(daysSummary(m.days), color = HB.muted, fontSize = 15.sp)
                            if (!m.active) Text("Paused", color = HB.warn, fontSize = 15.sp)
                        }
                        m.notes?.let { Text(it, color = HB.muted, fontSize = 15.sp) }
                        // On a phone the dates go under the details.
                        if (!wide) Doses.rangeTag(m, today)?.let { Box(Modifier.padding(top = 4.dp)) { RangeTag(it, done) } }
                    }
                    if (wide) Doses.rangeTag(m, today)?.let { RangeTag(it, done) }
                }
            }
            current.forEachIndexed { i, m -> if (i > 0) Divider(); row(m, false) }
            if (finished.isNotEmpty()) {
                Text("FINISHED", color = HB.muted, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                finished.forEachIndexed { i, m -> if (i > 0) Divider(); row(m, true) }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val buttons: @Composable () -> Unit = {
            PlainButton("Export…", color = HB.meds) { exporting = true }
            PlainButton("+ Give from the Medicine Cabinet", color = HB.meds) { giving = null to true }
            PrimaryButton("+ Add medication") { adding = true }
        }
        // On a phone the buttons go on their own row(s) under the title.
        if (wide) ScreenTitle("Medications") { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons() } }
        else {
            ScreenTitle("Medications")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
        val prn: @Composable () -> Unit = { PrnCard(vm, onGive = { giving = it to true }, onEditMed = { editPrn = it to true }) }
        val prnLog: @Composable () -> Unit = { PrnLogCard(vm) { editDose = it } }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(16.dp)) { todayCard(); prn(); history() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { prnLog(); schedule() }
        } else {
            todayCard(); prn(); prnLog(); schedule(); history()
        }
    }
    if (exporting) MedExportDialog(vm) { exporting = false }
    giving?.let { (m, _) -> GiveDoseDialog(vm, m, null) { giving = null } }
    editDose?.let { d -> GiveDoseDialog(vm, null, d) { editDose = null } }
    editPrn?.let { (m, _) -> PrnMedDialog(vm, m) { editPrn = null } }
    if (adding) MedDialog(vm, null) { adding = false }
    editing?.let { m -> MedDialog(vm, m) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MedDialog(vm: HomeViewModel, med: Med?, onClose: () -> Unit) {
    val members = vm.house.members
    var name by remember { mutableStateOf(med?.name ?: "") }
    var dose by remember { mutableStateOf(med?.dose ?: "") }
    var who by remember { mutableStateOf(vm.house.member(med?.memberId) ?: members.firstOrNull()) }
    var times by remember { mutableStateOf(med?.times ?: listOf("08:00")) }
    var days by remember { mutableStateOf(med?.days ?: (1..7).toSet()) }
    var notes by remember { mutableStateOf(med?.notes ?: "") }
    var active by remember { mutableStateOf(med?.active ?: true) }
    var newTime by remember { mutableStateOf(LocalTime.of(20, 0)) }
    var ranged by remember { mutableStateOf(med?.end != null) }
    var start by remember { mutableStateOf(med?.start ?: (med?.takeIf { it.end != null }?.created) ?: LocalDate.now()) }
    var end by remember { mutableStateOf(med?.end ?: LocalDate.now().plusDays(9)) }
    var error by remember { mutableStateOf<String?>(null) }
    val course = if (ranged) Doses.course(start, end, days, times) else null

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (med == null) "Add medication" else "Edit medication") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(dose, { dose = it }, label = { Text("Dose (e.g. 1 tablet, 10 mg)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Picker("For", listOf<Member?>(null) + members, who, { it?.name ?: "Everyone / unassigned" },
                    leading = { m -> if (m != null) Dot(hexColor(m.color)) }) { who = it }
                FieldLabel("Reminder times")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    times.sorted().forEach { t -> ChipButton("${fmtSlot(t)}  ✕", on = true) { times = times - t } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                    TimeField(null, newTime, Modifier.weight(1f)) { newTime = it }
                    PlainButton("+ Add time") {
                        val s = newTime.toString().take(5)
                        if (s !in times) times = times + s
                    }
                }
                FieldLabel("Days")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WEEK.forEach { (n, l) -> ChipButton(l, on = n in days) { days = if (n in days) days - n else days + n } }
                }
                FieldLabel("How long")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton("Ongoing", on = !ranged, color = HB.meds) { ranged = false }
                    ChipButton("Date range", on = ranged, color = HB.meds) { ranged = true }
                }
                if (ranged) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DateField("First day", start, Modifier.weight(1f)) { d -> if (d != null) start = d }
                        DateField("Last day", end, Modifier.weight(1f)) { d -> if (d != null) end = d }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5L, 7L, 10L, 14L, 30L).forEach { n -> ChipButton("$n days", on = end == start.plusDays(n - 1), color = HB.meds) { end = start.plusDays(n - 1) } }
                    }
                    course?.let { c ->
                        if (c.days == 0) Text("The last day has to be on or after the first day.", color = HB.bad, fontSize = 15.sp)
                        else Text("${c.days} ${if (c.days == 1) "day" else "days"} · ${c.doses} ${if (c.doses == 1) "dose" else "doses"}" +
                            (c.last?.let { " · last dose ${fmtDate(it.toLocalDate(), "EEE, MMM d")} at ${fmtTime(it.toLocalTime())}" } ?: ""),
                            color = HB.muted, fontSize = 15.sp)
                    }
                }
                OutlinedTextField(notes, { notes = it }, label = { Text("Instructions (e.g. with food)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (med != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Reminders on", modifier = Modifier.weight(1f)); Switch(active, { active = it })
                }
                error?.let { Text(it, color = HB.bad, fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    name.isBlank() -> "Enter the medication name."
                    times.isEmpty() -> "Add at least one reminder time."
                    days.isEmpty() -> "Pick at least one day."
                    ranged && end < start -> "The last day has to be on or after the first day."
                    else -> null
                }
                if (error == null) {
                    vm.saveMed(Med(
                        id = med?.id ?: House.newId(), memberId = who?.id, name = name.trim(), dose = dose.trim().ifEmpty { null },
                        times = times.distinct().sorted(), days = days, notes = notes.trim().ifEmpty { null }, active = active,
                        created = med?.created ?: LocalDate.now(),
                        start = if (ranged) start else null, end = if (ranged) end else null,
                    ))
                    onClose()
                }
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (med != null) ConfirmButton("Delete") { vm.deleteMed(med); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

/** A medicine's dates on the Schedule ("Nov 9 – Nov 18 · 10 days left"); grey once it's finished. */
@Composable
private fun RangeTag(text: String, done: Boolean) {
    val c = if (done) HB.muted else HB.meds
    Text(text, color = c, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp))
}
