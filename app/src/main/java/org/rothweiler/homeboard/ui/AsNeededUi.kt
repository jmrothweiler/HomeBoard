package org.rothweiler.homeboard.ui

import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import org.rothweiler.homeboard.core.PrnAmount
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
    val showPill = status != null && status.last?.id == d.id && status.limited
    // On a phone the "NEXT OK …" tag goes under the dose, so it doesn't squeeze the medicine's name.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val narrow = maxWidth < 520.dp
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Compact (Today): just the time, with the day above it for a dose from before today.
        val dayWord = when (d.at.toLocalDate()) {
            now.toLocalDate() -> null
            now.toLocalDate().minusDays(1) -> "Yesterday"
            else -> fmtDate(d.at.toLocalDate(), "EEE")
        }
        Text(if (compact) (dayWord?.let { "$it\n" } ?: "") + fmtTime(d.at.toLocalTime()) else prnWhen(d.at, now).replaceFirstChar { it.uppercase() }.let { if (it.first().isDigit()) "Today $it" else it },
            fontWeight = if (compact) FontWeight.Bold else FontWeight.Normal, color = if (compact) HB.text else HB.muted, fontSize = 16.sp,
            modifier = Modifier.width(if (compact) 84.dp else 110.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // Name and amount as one piece of text, so a long name wraps instead of squeezing the amount.
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append(d.name)
                d.amount?.let {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = HB.muted, fontSize = 15.sp)) { append(" · $it") }
                }
            }, fontSize = 18.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                MemberTag(vm.house.member(d.memberId))
                d.note?.let { Text("· $it", color = HB.muted, fontSize = 15.sp) }
                if (!compact) d.by?.let { Text("· by $it", color = HB.faint, fontSize = 15.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
            }
            if (showPill && narrow) androidx.compose.foundation.layout.Box(Modifier.padding(top = 4.dp)) { PrnPill(status!!, now) }
        }
        if (showPill && !narrow) PrnPill(status!!, now)
    }
    }
}

/** The "As needed" card: each medicine with a line per person (their dose and status) and a Give button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnCard(vm: HomeViewModel, onGive: (PrnMed?) -> Unit, onEditMed: (PrnMed?) -> Unit) {
    val now = vm.now
    val h = vm.house
    val meds = h.prnMeds.filter { it.active }.sortedBy { it.name.lowercase() }
    Section("Medicine Cabinet", tint = HB.meds, action = { TextButton(onClick = { onGive(null) }) { Text("+ Give a dose", color = HB.meds) } }) {
        if (meds.isEmpty()) Empty("No as-needed medicines yet. Add the ones you keep at home, like a fever reducer, so giving a dose is two taps.")
        meds.forEachIndexed { i, m ->
            if (i > 0) Divider()
            ListRow {
                Column(Modifier.weight(1f).clickable { onEditMed(m) }) {
                    Text(m.name, fontSize = 19.sp)
                    AsNeeded.limitsText(m)?.let { Text(it, color = HB.muted, fontSize = 15.sp) }
                    val order = h.members.map { it.id }
                    // One line per person; someone in more than one dose shows them all ("5 mL or 7.5 mL").
                    m.people.sortedBy { id -> order.indexOf(id).let { x -> if (x < 0) 99 else x } }.forEach { id ->
                        PrnPersonLine(vm, m, id, amounts(m.doses.filter { id in it.memberIds }), anyone = false)
                    }
                    val anyone = m.doses.filter { it.memberIds.isEmpty() }
                    if (anyone.isNotEmpty()) {
                        val who = h.prnLog.filter { AsNeeded.matches(it, m) && it.memberId !in m.people }.maxByOrNull { it.at }?.memberId
                        PrnPersonLine(vm, m, who, amounts(anyone), anyone = true)
                    }
                }
                PlainButton("+ Give", color = HB.meds) { onGive(m) }
            }
        }
        TextButton(onClick = { onEditMed(null) }) { Text("+ Add an as-needed medicine", color = HB.meds) }
    }
}

private fun amounts(l: List<PrnAmount>) = l.mapNotNull { it.amount }.joinToString(" or ").ifEmpty { null }

/** "● Leo   5 mL · had it 11:40 AM   NEXT OK 3:40 PM" */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrnPersonLine(vm: HomeViewModel, m: PrnMed, who: String?, amount: String?, anyone: Boolean) {
    val now = vm.now
    val member = vm.house.member(who)
    val st = AsNeeded.status(m, who, vm.house.prnLog, now)
    val last = st.last?.let { "${if (anyone && member != null) member.name + " had" else "had"} it ${prnWhen(it.at, now)}" } ?: "not given lately"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
        Row(Modifier.width(96.dp).align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
            if (anyone) Text("Anyone", color = HB.faint, fontSize = 15.sp) else MemberTag(member)
        }
        Text(listOfNotNull(amount, last).joinToString(" · "), color = HB.muted, fontSize = 15.sp, modifier = Modifier.align(Alignment.CenterVertically))
        if (st.last != null || (m.maxPerDay ?: 0) > 0 && st.in24h > 0) PrnPill(st, now)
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


/**
 * Record a new dose, or correct one already recorded. Choosing a medicine greys out the people it isn't set up
 * for; choosing a person greys out the medicines and doses that aren't theirs. Tap a chosen chip to clear it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GiveDoseDialog(vm: HomeViewModel, med: PrnMed?, dose: PrnDose?, onClose: () -> Unit) {
    val h = vm.house
    val members = h.members
    val meds = h.prnMeds.filter { it.active || it.id == dose?.medId }
    val start = if (dose != null) medOf(h, dose) else med
    val startWho = dose?.memberId ?: start?.let { m -> m.people.singleOrNull()?.takeIf { !m.forAnyone } }
    var medId by remember { mutableStateOf(start?.id ?: if (dose == null && meds.isEmpty()) "other" else null) }
    var other by remember { mutableStateOf(if (dose != null && start == null) dose.name else "") }
    var who by remember { mutableStateOf(startWho) }
    var amount by remember { mutableStateOf(dose?.amount ?: start?.let { AsNeeded.doseFor(it, startWho)?.amount } ?: "") }
    var otherAmount by remember { mutableStateOf(dose?.amount != null && start != null && start.doses.none { it.amount == dose?.amount }) }
    var at by remember { mutableStateOf((dose?.at ?: LocalDateTime.now()).withSecond(0).withNano(0)) }
    var note by remember { mutableStateOf(dose?.note ?: "") }
    val chosen = meds.firstOrNull { it.id == medId }
    val isOther = chosen == null && (medId == "other" || other.isNotEmpty())
    val name = chosen?.name ?: other.trim()
    val ruleMed = chosen ?: h.prnMeds.firstOrNull { name.isNotEmpty() && it.name.equals(name, ignoreCase = true) }
    val warning = ruleMed?.let { AsNeeded.warning(it, who, at, h.prnLog, h.member(who)?.name, dose?.id) }
    val future = at.isAfter(LocalDateTime.now().plusMinutes(5))
    val ok = name.isNotEmpty() && !future && (members.isEmpty() || who != null)

    fun pickMed(m: PrnMed?) {
        if (m == null) { medId = if (isOther) null else "other"; otherAmount = false; return }
        if (medId == m.id) { medId = null; amount = ""; otherAmount = false; return }
        medId = m.id
        otherAmount = false
        if (who == null) who = m.people.singleOrNull()?.takeIf { !m.forAnyone }
        amount = AsNeeded.doseFor(m, who)?.amount ?: ""
    }
    fun pickWho(id: String) {
        who = if (who == id) null else id
        if (chosen != null && !otherAmount) amount = AsNeeded.doseFor(chosen, who)?.amount ?: ""
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (dose == null) "Give a dose" else "Edit dose") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (members.isNotEmpty()) {
                    FieldLabel("For")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { m ->
                            ChipButton(m.name, on = who == m.id, color = hexColor(m.color),
                                enabled = who == m.id || chosen == null || AsNeeded.canGive(chosen, m.id)) { pickWho(m.id) }
                        }
                    }
                }
                FieldLabel("Medicine")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    meds.forEach { m ->
                        ChipButton(m.name, on = medId == m.id, color = HB.meds, enabled = medId == m.id || AsNeeded.canGive(m, who)) { pickMed(m) }
                    }
                    ChipButton("+ Other…", on = isOther, color = HB.muted) { pickMed(null) }
                }
                if (isOther) OutlinedTextField(other, { other = it }, label = { Text("Medicine name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (chosen != null && chosen.doses.any { it.amount != null }) {
                    FieldLabel("Dose")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        chosen.doses.filter { it.amount != null }.forEach { d ->
                            val forWho = if (d.memberIds.isEmpty()) "anyone" else d.memberIds.mapNotNull { h.member(it)?.name }.joinToString(", ")
                            val on = !otherAmount && amount == d.amount
                            ChipButton("${d.amount} · $forWho", on = on, color = HB.meds,
                                enabled = on || d in AsNeeded.dosesFor(chosen, who)) {
                                amount = d.amount ?: ""
                                otherAmount = false
                                if (who == null && d.memberIds.size == 1) who = d.memberIds[0]
                            }
                        }
                        ChipButton("Other amount…", on = otherAmount, color = HB.muted) { otherAmount = true }
                    }
                } else if (chosen == null && !isOther) Text(if (who != null) "Pick a medicine to see ${h.member(who)?.name ?: "their"}'s dose." else "Pick a person or a medicine.",
                    color = HB.faint, fontSize = 14.sp)
                if (isOther || otherAmount || (chosen != null && chosen.doses.none { it.amount != null }))
                    OutlinedTextField(amount, { amount = it }, label = { Text("Amount, e.g. 5 mL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (chosen != null && who != null && warning == null && !future) {
                    val st = AsNeeded.status(chosen, who, h.prnLog, at, dose?.id)
                    st.last?.let { l -> Text("✓ OK — ${h.member(who)?.name ?: "They"} last had it ${prnWhen(l.at, vm.now)}", color = HB.good, fontWeight = FontWeight.SemiBold) }
                }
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

/** Add or edit an as-needed medicine: its doses (amount + who gets it) and the limits from the label. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrnMedDialog(vm: HomeViewModel, med: PrnMed?, onClose: () -> Unit) {
    var name by remember { mutableStateOf(med?.name ?: "") }
    var doses by remember { mutableStateOf(med?.doses?.ifEmpty { null } ?: listOf(PrnAmount(null))) }
    var wait by remember { mutableStateOf(med?.waitMinutes) }
    var customWait by remember { mutableStateOf(med?.waitMinutes?.takeIf { w -> WAITS.none { it.first == w } }?.let { (it / 60.0).toString().removeSuffix(".0") } ?: "") }
    var max by remember { mutableStateOf(med?.maxPerDay?.toString() ?: "") }
    var active by remember { mutableStateOf(med?.active ?: true) }
    val custom = customWait.trim().replace(',', '.').toDoubleOrNull()?.let { Math.round(it * 60).toInt() }
    val waitMinutes = if (customWait.isNotBlank()) custom else wait
    val maxN = max.trim().toIntOrNull()
    val ok = name.isNotBlank() && (max.isBlank() || (maxN != null && maxN in 1..49)) &&
        (customWait.isBlank() || (custom != null && custom in 1..72 * 60))
    fun setDose(i: Int, d: PrnAmount) { doses = doses.toMutableList().also { it[i] = d } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (med == null) "Add an as-needed medicine" else "As-needed medicine") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Medicine, e.g. Children's Tylenol") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FieldLabel("Doses")
                doses.forEachIndexed { i, d ->
                    Column(Modifier.fillMaxWidth().border(1.dp, HB.line, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(d.amount ?: "", { v -> setDose(i, d.copy(amount = v.ifEmpty { null })) }, label = { Text("Amount, e.g. 5 mL") },
                                singleLine = true, modifier = Modifier.weight(1f))
                            if (doses.size > 1) TextButton(onClick = { doses = doses.filterIndexed { j, _ -> j != i } }) { Text("✕", color = HB.faint) }
                        }
                        if (vm.house.members.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            vm.house.members.forEach { m ->
                                val on = m.id in d.memberIds
                                ChipButton(m.name, on = on, color = hexColor(m.color)) {
                                    setDose(i, d.copy(memberIds = if (on) d.memberIds - m.id else d.memberIds + m.id))
                                }
                            }
                        }
                        if (d.memberIds.isEmpty() && vm.house.members.isNotEmpty()) Text("Nobody picked = anyone", color = HB.faint, fontSize = 13.sp)
                    }
                }
                TextButton(onClick = { doses = doses + PrnAmount(null) }) { Text("+ Add another dose", color = HB.meds) }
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
                val kept = doses.map { it.copy(amount = it.amount?.trim()?.ifEmpty { null }) }
                    .filter { it.amount != null || it.memberIds.isNotEmpty() }.ifEmpty { listOf(PrnAmount(null)) }
                vm.savePrnMed(PrnMed(med?.id ?: House.newId(), name.trim(), kept, waitMinutes, maxN, active))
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
