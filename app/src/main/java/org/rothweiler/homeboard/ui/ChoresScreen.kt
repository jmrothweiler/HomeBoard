package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.Chore
import org.rothweiler.homeboard.core.ChoreFreq
import org.rothweiler.homeboard.core.ChoreTask
import org.rothweiler.homeboard.core.Chores
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.Member
import java.time.LocalDate

private val STAR_COLOR = Color(0xFFE8A100)

private fun describe(c: Chore): String {
    val names = listOf(7 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")
    val wd = names.first { it.first == c.start.dayOfWeek.value }.second
    return when (c.freq) {
        ChoreFreq.DAILY -> "Every day"
        ChoreFreq.DAYS -> names.filter { it.first in c.days }.joinToString(", ") { it.second }
        ChoreFreq.WEEKLY -> "$wd · weekly"
        ChoreFreq.BIWEEKLY -> "$wd · every 2 weeks"
        ChoreFreq.MONTHLY -> "Monthly on the ${c.start.dayOfMonth}${suffix(c.start.dayOfMonth)}"
    }
}

private fun suffix(n: Int) = if (n in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoresScreen(vm: HomeViewModel, wide: Boolean) {
    var editing by remember { mutableStateOf<Chore?>(null) }
    var adding by remember { mutableStateOf(false) }
    val today = vm.now.toLocalDate()
    val tasks = vm.choresOn(today)
    val members = vm.house.members

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenTitle("Chores · ${fmtDate(today, "EEEE")}") {
            androidx.compose.material3.Button(onClick = { adding = true }, shape = RoundedCornerShape(14.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = HB.chore, contentColor = Color.White),
                modifier = Modifier.height(52.dp)) { Text("+ Add chore", fontWeight = FontWeight.SemiBold) }
        }
        if (members.isEmpty()) {
            Section("Chores", tint = HB.chore) { Empty("Add the people in your home under Settings → Household first.") }
        } else {
        // One column per person.
        val perRow = if (wide) minOf(4, members.size) else 1
        members.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { m -> Box(Modifier.weight(1f)) { PersonColumn(vm, m, tasks.filter { it.memberId == m.id }, today) } }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // Next six days
        val upcoming = (1L..6L).map { today.plusDays(it) }.flatMap { d -> vm.choresOn(d).map { d to it } }
        Section("Coming up this week", tint = HB.chore) {
            if (upcoming.isEmpty()) Empty("Nothing else scheduled this week.")
            upcoming.forEachIndexed { i, (d, t) ->
                if (i > 0) Divider()
                ListRow {
                    Text(fmtDate(d, "EEE"), color = HB.muted, modifier = Modifier.width(56.dp))
                    Text(t.chore.name, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    MemberTag(vm.house.member(t.memberId))
                }
            }
        }
        }
        // All chores, for editing
        Section("All chores", tint = HB.chore) {
            if (vm.house.chores.isEmpty()) Empty("No chores yet. Tap \"Add chore\".")
            vm.house.chores.sortedBy { it.name.lowercase() }.forEachIndexed { i, c ->
                if (i > 0) Divider()
                ListRow(onClick = { editing = c }) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, fontSize = 18.sp, color = if (c.active) HB.text else HB.faint)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(describe(c), color = HB.muted, fontSize = 14.sp)
                            if (c.rotate && c.memberIds.size > 1) Text("takes turns", color = HB.chore, fontSize = 14.sp)
                            if (c.stars > 0) Text("⭐ ${c.stars}", color = STAR_COLOR, fontSize = 14.sp)
                            if (!c.active) Text("paused", color = HB.warn, fontSize = 14.sp)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        c.memberIds.mapNotNull { vm.house.member(it) }.forEach { m -> Avatar(m, 28) }
                    }
                }
            }
        }
    }
    if (adding) ChoreDialog(vm, null) { adding = false }
    editing?.let { c -> ChoreDialog(vm, c) { editing = null } }
}

@Composable
private fun Avatar(m: Member, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(hexColor(m.color)).border(2.dp, HB.panel, CircleShape), contentAlignment = Alignment.Center) {
        Text(m.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = (size * 0.45).sp)
    }
}

@Composable
private fun PersonColumn(vm: HomeViewModel, m: Member, tasks: List<ChoreTask>, today: LocalDate) {
    val c = hexColor(m.color)
    val left = tasks.count { it.done == null }
    val stars = Chores.starsThisWeek(vm.house, m.id, today)
    val starChores = vm.house.chores.any { it.stars > 0 && m.id in it.memberIds }
    Section(m.name, tint = c, action = {
        if (starChores) Text("⭐ $stars this week", color = STAR_COLOR, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(STAR_COLOR.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 4.dp))
    }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Avatar(m, 36)
            Text(if (tasks.isEmpty()) "Nothing today" else if (left == 0) "All done! 🎉" else "$left left today", color = HB.muted)
        }
        tasks.forEachIndexed { i, t ->
            if (i > 0) Divider()
            ListRow(onClick = { vm.toggleChore(t) }) {
                BigCheck(t.done != null, HB.chore) { vm.toggleChore(t) }
                Column(Modifier.weight(1f)) {
                    Text(t.chore.name, fontSize = 18.sp, color = if (t.done != null) HB.faint else HB.text,
                        textDecoration = if (t.done != null) TextDecoration.LineThrough else null)
                    val meta = listOfNotNull(
                        if (t.chore.stars > 0) "⭐ ${t.chore.stars}" else null,
                        if (t.chore.rotate && t.chore.memberIds.size > 1) "takes turns" else null,
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, color = HB.muted, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChoreDialog(vm: HomeViewModel, chore: Chore?, onClose: () -> Unit) {
    val members = vm.house.members
    var name by remember { mutableStateOf(chore?.name ?: "") }
    var who by remember { mutableStateOf(chore?.memberIds?.toSet() ?: emptySet()) }
    var rotate by remember { mutableStateOf(chore?.rotate ?: false) }
    var freq by remember { mutableStateOf(chore?.freq ?: ChoreFreq.DAILY) }
    var days by remember { mutableStateOf(chore?.days ?: setOf(1, 3, 5)) }
    var start by remember { mutableStateOf(chore?.start ?: LocalDate.now()) }
    var stars by remember { mutableStateOf(chore?.stars ?: 0) }
    var active by remember { mutableStateOf(chore?.active ?: true) }
    val week = listOf(7 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (chore == null) "Add chore" else "Edit chore") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Chore") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FieldLabel("Who")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    members.forEach { m -> ChipButton(m.name, on = m.id in who, color = hexColor(m.color)) { who = if (m.id in who) who - m.id else who + m.id } }
                }
                if (who.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Take turns (rotates each time it's due)", modifier = Modifier.weight(1f)); Switch(rotate, { rotate = it })
                }
                FieldLabel("How often")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(ChoreFreq.DAILY to "Every day", ChoreFreq.DAYS to "Some days", ChoreFreq.WEEKLY to "Weekly",
                        ChoreFreq.BIWEEKLY to "Every 2 weeks", ChoreFreq.MONTHLY to "Monthly").forEach { (f, l) ->
                        ChipButton(l, on = freq == f, color = HB.chore) { freq = f }
                    }
                }
                when (freq) {
                    ChoreFreq.DAYS -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        week.forEach { (n, l) -> ChipButton(l, on = n in days, color = HB.chore) { days = if (n in days) days - n else days + n } }
                    }
                    ChoreFreq.WEEKLY, ChoreFreq.BIWEEKLY -> DateField("First time (sets the weekday)", start) { if (it != null) start = it }
                    ChoreFreq.MONTHLY -> DateField("First time (sets the day of the month)", start) { if (it != null) start = it }
                    ChoreFreq.DAILY -> {}
                }
                FieldLabel("Stars (optional, for kids)")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (0..3).forEach { n -> ChipButton(if (n == 0) "None" else "⭐".repeat(n), on = stars == n, color = STAR_COLOR) { stars = n } }
                }
                if (chore != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Active", modifier = Modifier.weight(1f)); Switch(active, { active = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && who.isNotEmpty() && (freq != ChoreFreq.DAYS || days.isNotEmpty()), onClick = {
                // Daily / some-days chores count turns from today; the others from the chosen first date.
                val s = if (freq == ChoreFreq.DAILY || freq == ChoreFreq.DAYS) (chore?.start?.takeIf { chore.freq == freq } ?: LocalDate.now()) else start
                vm.saveChore(Chore(chore?.id ?: House.newId(), name.trim(), members.map { it.id }.filter { it in who }, rotate && who.size > 1,
                    freq, if (freq == ChoreFreq.DAYS) days else emptySet(), s, stars, active))
                onClose()
            }) { Text("Save", color = HB.chore) }
        },
        dismissButton = {
            Row {
                if (chore != null) ConfirmButton("Delete") { vm.deleteChore(chore); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}
