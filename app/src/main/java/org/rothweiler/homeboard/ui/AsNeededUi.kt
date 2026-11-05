package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.AsNeeded
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.PrnDose
import org.rothweiler.homeboard.core.PrnMed
import org.rothweiler.homeboard.core.PrnStatus
import java.time.LocalDateTime

/** "9:40 AM", "yesterday 8:15 PM", "Tue 6:10 PM" */
fun prnWhen(t: LocalDateTime, now: LocalDateTime): String {
    val d = t.toLocalDate()
    val today = now.toLocalDate()
    val time = fmtTime(t.toLocalTime())
    return when (d) {
        today -> time
        today.minusDays(1) -> "yesterday $time"
        today.plusDays(1) -> "tomorrow $time"
        else -> fmtDate(d, "EEE") + " " + time
    }
}

/** "OK NOW" or "NEXT OK 1:40 PM"; nothing for medicines without limits. */
@Composable
fun PrnPill(s: PrnStatus, now: LocalDateTime) {
    if (!s.limited) return
    val ok = s.okNow
    val color = if (ok) HB.good else HB.warn
    Text(if (ok) "OK NOW" else "NEXT OK " + prnWhen(s.nextOk!!, now).uppercase(), color = color, fontSize = 12.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp))
}

private fun medOf(h: House, d: PrnDose): PrnMed? =
    h.prnMeds.firstOrNull { it.id == d.medId } ?: h.prnMeds.firstOrNull { d.medId == null && it.name.equals(d.name, ignoreCase = true) }

/** A dose as a row. [compact] = time only (Today); otherwise the day too, and who gave it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnDoseRow(vm: HomeViewModel, d: PrnDose, compact: Boolean, onClick: () -> Unit) {
    val now = vm.now
    val m = medOf(vm.house, d)
    val status = m?.let { AsNeeded.status(it, d.memberId, vm.house.prnLog, now) }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (compact) fmtTime(d.at.toLocalTime()) else prnWhen(d.at, now).replaceFirstChar { it.uppercase() }.let { if (it.first().isDigit()) "Today $it" else it },
            fontWeight = if (compact) FontWeight.Bold else FontWeight.Normal, color = if (compact) HB.text else HB.muted, fontSize = 16.sp,
            modifier = Modifier.width(if (compact) 84.dp else 110.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.name, fontSize = 18.sp)
                d.amount?.let { Text(" · $it", color = HB.muted, fontSize = 15.sp) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MemberTag(vm.house.member(d.memberId))
                d.note?.let { Text("· $it", color = HB.muted, fontSize = 15.sp) }
                if (!compact) d.by?.let { Text("· by $it", color = HB.faint, fontSize = 15.sp) }
            }
        }
        if (status != null && status.last?.id == d.id) PrnPill(status, now)
    }
}

/** The "As needed" card: each medicine with its status and a Give button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnCard(vm: HomeViewModel, onGive: (PrnMed?) -> Unit, onEditMed: (PrnMed?) -> Unit) {
    val now = vm.now
    val meds = vm.house.prnMeds.filter { it.active }.sortedBy { it.name.lowercase() }
    Section("As needed", tint = HB.meds, action = { TextButton(onClick = { onGive(null) }) { Text("+ Give a dose", color = HB.meds) } }) {
        if (meds.isEmpty()) Empty("No as-needed medicines yet. Add the ones you keep at home, like a fever reducer, so giving a dose is two taps.")
        meds.forEachIndexed { i, m ->
            if (i > 0) Divider()
            val who = AsNeeded.personFor(m, vm.house.prnLog)
            val st = AsNeeded.status(m, who, vm.house.prnLog, now)
            val last = st.last?.let { l ->
                if (m.memberId != null) "Given ${prnWhen(l.at, now)}" + (l.by?.let { " by $it" } ?: "")
                else "${vm.house.member(who)?.name ?: "Last"} had it ${prnWhen(l.at, now)}"
            } ?: "Not given yet"
            ListRow {
                Column(Modifier.weight(1f).clickable { onEditMed(m) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.name, fontSize = 19.sp)
                        m.amount?.let { Text(" · $it", color = HB.muted, fontSize = 16.sp) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (m.memberId != null) MemberTag(vm.house.member(m.memberId)) else Text("Anyone", color = HB.faint, fontSize = 15.sp)
                        AsNeeded.limitsText(m)?.let { Text("· $it", color = HB.muted, fontSize = 15.sp) }
                        Text("· $last", color = HB.faint, fontSize = 15.sp)
                        if ((m.maxPerDay ?: 0) > 0 && st.in24h > 0) Text("· ${st.in24h} of ${m.maxPerDay} in 24 hr", color = HB.muted, fontSize = 15.sp)
                    }
                }
                PrnPill(st, now)
                PlainButton("+ Give", color = HB.meds) { onGive(m) }
            }
        }
        TextButton(onClick = { onEditMed(null) }) { Text("+ Add an as-needed medicine", color = HB.meds) }
    }
}

/** Doses from the last 7 days, newest first, optionally for one person. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnLogCard(vm: HomeViewModel, onEdit: (PrnDose) -> Unit) {
    var who by remember { mutableStateOf<String?>(null) }
    val cut = vm.now.minusDays(7)
    val list = vm.house.prnLog.filter { it.at.isAfter(cut) && (who == null || it.memberId == who) }
    Section("As-needed doses · last 7 days", tint = HB.calendar) {
        if (vm.house.members.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 6.dp)) {
            ChipButton("Everyone", on = who == null, color = HB.calendar) { who = null }
            vm.house.members.forEach { m -> ChipButton(m.name, on = who == m.id, color = hexColor(m.color)) { who = m.id } }
        }
        if (list.isEmpty()) Empty("No as-needed doses in the last 7 days.")
        list.forEachIndexed { i, d -> if (i > 0) Divider(); PrnDoseRow(vm, d, compact = false) { onEdit(d) } }
    }
}

/** Record a new dose, or correct one already recorded. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GiveDoseDialog(vm: HomeViewModel, med: PrnMed?, dose: PrnDose?, onClose: () -> Unit) {
    val h = vm.house
    val members = h.members
    val meds = h.prnMeds.filter { it.active || it.id == dose?.medId }
    val start = if (dose != null) medOf(h, dose) else med
    var medId by remember { mutableStateOf(start?.id ?: if (dose == null && meds.isEmpty()) "other" else null) }
    var other by remember { mutableStateOf(if (dose != null && start == null) dose.name else "") }
    var who by remember { mutableStateOf(dose?.memberId ?: start?.memberId) }
    var amount by remember { mutableStateOf(dose?.amount ?: start?.amount ?: "") }
    var at by remember { mutableStateOf((dose?.at ?: LocalDateTime.now()).withSecond(0).withNano(0)) }
    var note by remember { mutableStateOf(dose?.note ?: "") }
    val chosen = meds.firstOrNull { it.id == medId }
    val isOther = chosen == null && (medId == "other" || other.isNotEmpty())
    val name = chosen?.name ?: other.trim()
    val ruleMed = chosen ?: h.prnMeds.firstOrNull { name.isNotEmpty() && it.name.equals(name, ignoreCase = true) }
    val warning = ruleMed?.let { AsNeeded.warning(it, who, at, h.prnLog, h.member(who)?.name, dose?.id) }
    val future = at.isAfter(LocalDateTime.now().plusMinutes(5))
    val ok = name.isNotEmpty() && !future && (members.isEmpty() || who != null)

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (dose == null) "Give a dose" else "Edit dose") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (members.isNotEmpty()) {
                    FieldLabel("For")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { m -> ChipButton(m.name, on = who == m.id, color = hexColor(m.color)) { who = m.id } }
                    }
                }
                FieldLabel("Medicine")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    meds.forEach { m ->
                        ChipButton(m.name, on = medId == m.id, color = HB.meds) {
                            medId = m.id
                            amount = m.amount ?: ""
                            if (m.memberId != null) who = m.memberId
                        }
                    }
                    ChipButton("+ Other…", on = isOther, color = HB.muted) { medId = "other" }
                }
                if (isOther) OutlinedTextField(other, { other = it }, label = { Text("Medicine name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount, e.g. 5 mL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FieldLabel("Time given")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField(null, at.toLocalDate(), Modifier.weight(1f)) { d -> if (d != null) at = at.with(d) }
                    TimeField(null, at.toLocalTime(), Modifier.weight(1f)) { t -> at = at.with(t) }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note (optional), e.g. fever 101.2°") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (future) Text("That time is in the future.", color = HB.bad, fontWeight = FontWeight.SemiBold)
                warning?.let { Text("⚠ $it", color = HB.warn, fontWeight = FontWeight.SemiBold) }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                vm.savePrnDose(PrnDose(dose?.id ?: House.newId(), chosen?.id, name, amount.trim().ifEmpty { null }, who, at,
                    dose?.by, note.trim().ifEmpty { null }), editing = dose != null)
                onClose()
            }) { Text(if (dose == null) "Save dose" else "Save") }
        },
        dismissButton = {
            Row {
                if (dose != null) ConfirmButton("Delete") { vm.deletePrnDose(dose); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

private val WAITS = listOf<Pair<Int?, String>>(null to "None", 240 to "4 hr", 360 to "6 hr", 480 to "8 hr", 720 to "12 hr", 1440 to "24 hr")

/** Add or edit an as-needed medicine. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnMedDialog(vm: HomeViewModel, med: PrnMed?, onClose: () -> Unit) {
    var name by remember { mutableStateOf(med?.name ?: "") }
    var amount by remember { mutableStateOf(med?.amount ?: "") }
    var who by remember { mutableStateOf(med?.memberId) }
    var wait by remember { mutableStateOf(med?.waitMinutes) }
    var customWait by remember { mutableStateOf(med?.waitMinutes?.takeIf { w -> WAITS.none { it.first == w } }?.let { (it / 60.0).toString().removeSuffix(".0") } ?: "") }
    var max by remember { mutableStateOf(med?.maxPerDay?.toString() ?: "") }
    var active by remember { mutableStateOf(med?.active ?: true) }
    val custom = customWait.trim().replace(',', '.').toDoubleOrNull()?.let { Math.round(it * 60).toInt() }
    val waitMinutes = if (customWait.isNotBlank()) custom else wait
    val maxN = max.trim().toIntOrNull()
    val ok = name.isNotBlank() && (max.isBlank() || (maxN != null && maxN in 1..49)) &&
        (customWait.isBlank() || (custom != null && custom in 1..72 * 60))

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (med == null) "Add an as-needed medicine" else "As-needed medicine") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Medicine, e.g. Children's Tylenol") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(amount, { amount = it }, label = { Text("Usual amount (optional), e.g. 5 mL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FieldLabel("For")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton("Anyone", on = who == null, color = HB.meds) { who = null }
                    vm.house.members.forEach { m -> ChipButton(m.name, on = who == m.id, color = hexColor(m.color)) { who = m.id } }
                }
                FieldLabel("Wait between doses (optional)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WAITS.forEach { (v, l) -> ChipButton(l, on = customWait.isBlank() && wait == v, color = HB.meds) { wait = v; customWait = "" } }
                }
                OutlinedTextField(customWait, { customWait = it }, label = { Text("Other wait, in hours") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(max, { v -> max = v.filter { it.isDigit() }.take(2) }, label = { Text("Most doses in 24 hours (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                Text("Copy these from the package label. HomeBoard only reminds you of what you enter here.", color = HB.faint, fontSize = 14.sp)
                if (med != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Show in the list", modifier = Modifier.weight(1f)); Switch(active, { active = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                vm.savePrnMed(PrnMed(med?.id ?: House.newId(), name.trim(), amount.trim().ifEmpty { null }, who, waitMinutes, maxN, active))
                onClose()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (med != null) ConfirmButton("Remove") { vm.deletePrnMed(med); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}
