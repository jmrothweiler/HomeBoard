package org.rothweiler.homeboard.ui

import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.rothweiler.homeboard.core.AsNeeded
import org.rothweiler.homeboard.core.PrnDose
import org.rothweiler.homeboard.core.PrnMed
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.Dose
import org.rothweiler.homeboard.core.DoseState
import org.rothweiler.homeboard.core.DoseStatus
import java.time.LocalDate
import java.time.LocalDateTime

@Composable
fun EventRow(vm: HomeViewModel, e: CalEvent, day: LocalDate, onClick: () -> Unit) {
    val past = e.end < LocalDateTime.now() && !(e.allDay && e.overlaps(LocalDate.now()))
    val cal = vm.calendarFor(e)
    val whenText = when {
        e.allDay -> "All day"
        e.start < day.atStartOfDay() -> "until ${fmtTime(e.end.toLocalTime())}"
        else -> fmtTime(e.start.toLocalTime())
    }
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(hexColor(vm.eventColor(e), HB.neutral)))
        Text(whenText, color = if (past) HB.faint else HB.muted, modifier = Modifier.width(88.dp).padding(top = 2.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, fontSize = 19.sp, color = if (past) HB.faint else HB.text)
            val sub = listOfNotNull(cal?.name, e.location).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = HB.faint, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DoseRow(vm: HomeViewModel, d: Dose, showActions: Boolean = true) {
    val m = vm.house.member(d.med.memberId)
    val canTake = d.status in setOf(DoseStatus.DUE, DoseStatus.MISSED, DoseStatus.SNOOZED, DoseStatus.UPCOMING)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 520.dp) {
            // Phone: two compact lines — time + name, then who · dose · status — with the button at the end.
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmtSlot(d.slot), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = HB.muted)
                        Text("  ${d.med.name}", fontSize = 18.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MemberTag(m)
                        d.med.dose?.let { Text(it, color = HB.muted, fontSize = 14.sp, modifier = Modifier.align(Alignment.CenterVertically)) }
                        Box(Modifier.align(Alignment.CenterVertically)) { StatusPill(d.status) }
                    }
                }
                if (showActions) {
                    if (canTake) GoodButton("Taken") { vm.logDose(d, DoseState.TAKEN) }
                    else TextButton(onClick = { vm.logDose(d, null) }) { Text("Undo", color = HB.accent) }
                }
            }
        } else {
            ListRow {
                Text(fmtSlot(d.slot), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.width(80.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.med.name, fontSize = 18.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MemberTag(m)
                        d.med.dose?.let { Text(it, color = HB.muted, fontSize = 14.sp, maxLines = 1) }
                        if (d.status == DoseStatus.TAKEN && d.log != null) Text("at ${fmtTime(d.log.at.toLocalTime())}", color = HB.faint, fontSize = 14.sp, maxLines = 1)
                    }
                }
                StatusPill(d.status)
                if (showActions) {
                    if (canTake) GoodButton("Taken") { vm.logDose(d, DoseState.TAKEN) }
                    else TextButton(onClick = { vm.logDose(d, null) }) { Text("Undo", color = HB.accent) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(vm: HomeViewModel, wide: Boolean, go: (Screen) -> Unit, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit) {
    val now = vm.now
    val today = now.toLocalDate()
    // Dinners have their own card, so leave the Meals calendar out of the event lists.
    val mealsHref = vm.mealsCal()?.href
    val todays = vm.todayEvents.filter { it.overlaps(today) && it.calendarHref != mealsHref }
    val tomorrows = vm.todayEvents.filter { it.overlaps(today.plusDays(1)) && it.calendarHref != mealsHref }
    val openTodos = vm.todos.filter { !it.done }
    val openGroc = vm.groceries.filter { !it.done }
    val doses = vm.dosesToday()
    val prnToday = AsNeeded.forToday(vm.house.prnMeds, vm.house.prnLog, vm.now)
    val prnMeds = vm.house.prnMeds.any { it.active }
    var giving by remember { mutableStateOf<Pair<PrnMed?, Boolean>?>(null) }
    var editDose by remember { mutableStateOf<PrnDose?>(null) }
    val greet = when (now.hour) { in 0..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }

    val left: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Section("Today", tint = HB.today, action = { TextButton(onClick = { addEvent(today) }) { Text("+ Event", color = HB.today) } }) {
                if (todays.isEmpty()) Empty("Nothing on the calendar today.")
                todays.forEachIndexed { i, e -> if (i > 0) Divider(); EventRow(vm, e, today) { openEvent(e) } }
            }
            Section("Tomorrow", tint = HB.calendar) {
                if (tomorrows.isEmpty()) Empty("Nothing scheduled.")
                tomorrows.forEachIndexed { i, e -> if (i > 0) Divider(); EventRow(vm, e, today.plusDays(1)) { openEvent(e) } }
            }
            if (vm.tabVisible("meals") && vm.mealsCal() != null) Section("Dinner", tint = HB.meal,
                action = { TextButton(onClick = { go(Screen.MEALS) }) { Text("Plan", color = HB.meal) } }) {
                if (vm.todayDinners.isEmpty()) Empty("Nothing planned for tonight.")
                vm.todayDinners.forEach { e ->
                    Row(Modifier.fillMaxWidth().clickable { go(Screen.MEALS) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.width(96.dp)) { RecipePhoto(vm, e.recipeId, e.title, 64.dp) }
                        Text(e.title, fontSize = 19.sp, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (vm.tabVisible("chores") && vm.house.chores.isNotEmpty()) {
                val tasks = vm.choresOn(today)
                val left = tasks.count { it.done == null }
                Section("Chores", tint = HB.chore, action = { TextButton(onClick = { go(Screen.CHORES) }) { Text("All", color = HB.chore) } }) {
                    if (tasks.isEmpty()) Empty("No chores today.") else if (left == 0) Text("All of today's chores are done! 🎉", fontSize = 17.sp)
                    else vm.house.members.forEach { m ->
                        val mine = tasks.filter { it.memberId == m.id && it.done == null }
                        if (mine.isNotEmpty()) Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Dot(hexColor(m.color), 12)
                            Text(m.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(80.dp))
                            Text(mine.joinToString(", ") { it.chore.name }, color = HB.muted, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    val weatherOn = vm.tabVisible("weather")
    val right: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (wide && weatherOn) TodayWeatherCard(vm) { go(Screen.WEATHER) }
            if ((doses.isNotEmpty() || prnToday.isNotEmpty() || prnMeds) && vm.tabVisible("meds")) Section("Medications", tint = HB.meds, action = {
                if (prnMeds) TextButton(onClick = { giving = null to true }) { Text("+ Give", color = HB.meds) }
                TextButton(onClick = { go(Screen.MEDS) }) { Text("All", color = HB.meds) }
            }) {
                doses.forEachIndexed { i, d -> if (i > 0) Divider(); DoseRow(vm, d) }
                if (prnToday.isNotEmpty()) {
                    Text("As needed", color = HB.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = if (doses.isEmpty()) 0.dp else 12.dp, bottom = 2.dp))
                    prnToday.forEachIndexed { i, d -> if (i > 0) Divider(); PrnDoseRow(vm, d, compact = true) { editDose = d } }
                } else if (doses.isEmpty()) Empty("No doses given today.")
            }
            if (vm.tabVisible("board")) {
                val first = vm.boardList().first()
                Section(first.name, tint = HB.board, action = { TextButton(onClick = { go(Screen.BOARD) }) { Text("Open", color = HB.board) } }) {
                    Box(Modifier.clickable { go(Screen.BOARD) }) { BoardPreview(vm, first.id) }
                    vm.boardContents[first.id]?.let { b ->
                        if (b.updatedAt != null) Text("Updated ${fmtTime(b.updatedAt.toLocalTime())}${b.updatedBy?.let { " by $it" } ?: ""}",
                            color = HB.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            if (vm.tabVisible("todo")) Section("To-Do", tint = HB.todo, action = { TextButton(onClick = { go(Screen.TODO) }) { Text("All (${openTodos.size})", color = HB.todo) } }) {
                if (vm.listCal(ListKind.TODO) == null) Empty("No to-do list chosen yet. Open To-Do to set one up.")
                else if (openTodos.isEmpty()) Empty("All caught up.")
                openTodos.take(6).forEachIndexed { i, t -> if (i > 0) Divider(); TodoRow(vm, t, onEdit = { go(Screen.TODO) }) }
            }
            if (vm.tabVisible("shopping")) Section("Shopping", tint = HB.grocery, action = { TextButton(onClick = { go(Screen.GROCERY) }) { Text("Open list (${openGroc.size})", color = HB.grocery) } }) {
                if (openGroc.isEmpty()) Empty("The list is empty.")
                // Grouped by store (Settings order), then items with no store; the store icon is in each heading.
                val groups = openGroc.groupBy { vm.storeOf(it)?.id }
                (vm.house.stores.map { it.id } + listOf<String?>(null)).filter { it in groups }.forEachIndexed { gi, id ->
                    val st = vm.house.stores.firstOrNull { it.id == id }
                    val list = groups.getValue(id)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = if (gi == 0) 4.dp else 14.dp, bottom = 6.dp)) {
                        if (st != null) StoreIcon(vm, st, 22)
                        Text((st?.name ?: "Any store").uppercase(), color = st?.let { hexColor(it.color) } ?: HB.muted,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.sp)
                        Text("· ${list.size}", color = HB.faint, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.forEach { g -> ChipButton(g.summary, color = vm.itemColor(g)) { go(Screen.GROCERY) } }
                    }
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column {
            Text(greet, color = HB.muted, fontSize = 20.sp)
            OneLineText(fmtDate(today), androidx.compose.material3.MaterialTheme.typography.displaySmall)
        }
        vm.trashAlert()?.let { TrashBanner(vm, it) }
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1.2f)) { left() }
                Box(Modifier.weight(1f)) { right() }
            }
        } else {
            if (weatherOn) TodayWeatherCard(vm) { go(Screen.WEATHER) }
            left(); right()
        }
    }
    giving?.let { GiveDoseDialog(vm, null, null) { giving = null } }
    editDose?.let { d -> GiveDoseDialog(vm, null, d) { editDose = null } }
}

/** Shown at the top of the screen when something can't sync. */
@Composable
fun ProblemBanner(text: String, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(HB.bad.copy(alpha = 0.15f)).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = HB.text, modifier = Modifier.weight(1f), fontSize = 15.sp)
        TextButton(onClick = onRetry) { Text("Retry", color = HB.accent) }
    }
}

/** "Trash & recycling day" banner at the top of Today. */
@Composable
fun TrashBanner(vm: HomeViewModel, a: org.rothweiler.homeboard.core.TrashAlert) {
    val what = when {
        a.bins.trash && a.bins.recycling -> "Trash & recycling"
        a.bins.trash -> "Trash"
        else -> "Recycling"
    }
    val title = if (a.tomorrow) "$what pickup tomorrow" else "$what day"
    val sub = if (a.tomorrow) "Take the bins to the curb tonight" else buildString {
        append("Bins go to the curb this morning")
        val t = vm.house.trash
        if (a.bins.trash && !a.bins.recycling && t.recycling != null) append(" · recycling is next week")
    }
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(HB.today.copy(alpha = 0.14f), HB.grocery.copy(alpha = 0.14f))))
            .border(2.dp, HB.today, shape).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row {
            if (a.bins.trash) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(org.rothweiler.homeboard.R.drawable.ic_trash), null, Modifier.size(50.dp))
            if (a.bins.recycling) androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(org.rothweiler.homeboard.R.drawable.ic_recycle), null, Modifier.size(50.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(sub, color = HB.muted, fontSize = 16.sp)
        }
        GoodButton("✓  Bins are out", Modifier.heightIn(min = 56.dp)) { vm.binsOut(a.day) }
    }
}

/** Text that shrinks its font until it fits on a single line (used for the big date). */
@Composable
fun OneLineText(text: String, style: androidx.compose.ui.text.TextStyle, minSize: Float = 18f) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxPx = constraints.maxWidth
        val size = remember(text, maxPx, style) {
            var fs = style.fontSize.value
            while (fs > minSize && measurer.measure(text, style.copy(fontSize = fs.sp), maxLines = 1, softWrap = false).size.width > maxPx) fs -= 1f
            fs
        }
        Text(text, style = style.copy(fontSize = size.sp, letterSpacing = style.letterSpacing), maxLines = 1, softWrap = false)
    }
}
