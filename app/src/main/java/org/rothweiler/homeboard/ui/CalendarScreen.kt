package org.rothweiler.homeboard.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.CalendarInfo
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

private val DOW = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun CalendarScreen(vm: HomeViewModel, wide: Boolean, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit) {
    var selected by remember { mutableStateOf(LocalDate.now()) }
    val month = vm.month
    val start = vm.monthGridStart(month)
    @Suppress("UNUSED_VARIABLE") val settingsV = vm.settingsVersion   // redraw when the first weekday changes
    val firstDay = org.rothweiler.homeboard.data.Repo.prefs.monthFirstDay
    val lead = (month.atDay(1).dayOfWeek.value - firstDay + 7) % 7
    val weeks = (lead + month.lengthOfMonth() + 6) / 7
    val dow = (0..6).map { DOW[(firstDay % 7 + it) % 7] }   // DOW is Sunday-first
    val today = LocalDate.now()

    val grid: @Composable () -> Unit = {
        if (!wide) PhoneMonthGrid(vm, start, weeks, dow, month, selected, today) { day ->
            selected = day
            if (YearMonth.from(day) != month) vm.showMonth(YearMonth.from(day))
        }
        else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dow.forEach { Text(it.uppercase(), color = HB.muted, fontSize = 13.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            }
            for (w in 0 until weeks) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in 0 until 7) {
                        val day = start.plusDays((w * 7 + d).toLong())
                        val evs = vm.monthEvents.filter { it.overlaps(day) }
                        DayCell(vm, day, evs, inMonth = YearMonth.from(day) == month, isToday = day == today,
                            isSelected = day == selected, wide = wide, modifier = Modifier.weight(1f)) {
                            selected = day
                            if (YearMonth.from(day) != month) vm.showMonth(YearMonth.from(day))
                        }
                    }
                }
            }
        }
    }
    val dayPanel: @Composable () -> Unit = {
        val evs = vm.monthEvents.filter { it.overlaps(selected) }
        Section(fmtDate(selected, "EEEE, MMM d"), tint = HB.calendar) {
            if (evs.isEmpty()) Empty("No events.")
            evs.forEachIndexed { i, e -> if (i > 0) Divider(); EventRow(vm, e, selected) { openEvent(e) } }
            Spacer(Modifier.height(10.dp))
            PrimaryButton("+ Add event", Modifier.fillMaxWidth()) { addEvent(selected) }
        }
    }

    val week = vm.weekView
    val ws = vm.weekStart
    val title = if (!week) fmtDate(month.atDay(1), "MMMM yyyy") else {
        val we = ws.plusDays(6)
        if (ws.month == we.month) "${fmtDate(ws, "MMM d")} – ${we.dayOfMonth}, ${we.year}" else "${fmtDate(ws, "MMM d")} – ${fmtDate(we, "MMM d, yyyy")}"
    }
    val navBtn = Modifier.heightIn(min = 52.dp)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        androidx.compose.foundation.layout.FlowRow(
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).align(Alignment.CenterVertically).widthIn(min = 200.dp))
            ViewToggle(week) { on ->
                vm.chooseWeekView(on)
                // Keep looking at the same part of the calendar when switching.
                if (on) vm.showWeek(selected) else { if (YearMonth.from(ws) != month) vm.showMonth(YearMonth.from(ws)) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { if (week) vm.showWeek(ws.minusDays(7)) else vm.showMonth(month.minusMonths(1)) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, if (week) "Previous week" else "Previous month", tint = HB.text)
                }
                OutlinedButton(onClick = { selected = today; vm.showMonth(YearMonth.now()); vm.showWeek(today) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Text("Today", color = HB.text)
                }
                OutlinedButton(onClick = { if (week) vm.showWeek(ws.plusDays(7)) else vm.showMonth(month.plusMonths(1)) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, if (week) "Next week" else "Next month", tint = HB.text)
                }
            }
        }
        when {
            week && wide -> WeekGrid(vm, ws, openEvent, addEvent)
            week -> WeekAgenda(vm, ws, openEvent, addEvent)
            wide -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1.7f)) { grid() }
                Box(Modifier.weight(1f)) { dayPanel() }
            }
            else -> { grid(); dayPanel() }
        }
    }
}

/** Month / Week switch. */
@Composable
private fun ViewToggle(week: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(HB.panel2).padding(4.dp)) {
        listOf(false to "Month", true to "Week").forEach { (w, label) ->
            val on = w == week
            Box(
                Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (on) HB.calendar else Color.Transparent)
                    .clickable { if (!on) onChange(w) }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (on) Color.White else HB.muted, fontWeight = FontWeight.SemiBold) }
        }
    }
}

private const val HOUR_DP = 44

/** Tablet week view: seven columns on a time grid, all-day events in a strip on top. */
@Composable
private fun WeekGrid(vm: HomeViewModel, ws: LocalDate, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit) {
    val days = (0L..6L).map { ws.plusDays(it) }
    val today = LocalDate.now()
    val evs = vm.weekEvents
    val timed = evs.filter { !it.allDay }
    // Show 7 AM – 9 PM, stretched if something falls outside that.
    val firstHour = minOf(7, timed.filter { it.start.toLocalDate() >= ws }.minOfOrNull { it.start.hour } ?: 7)
    val lastHour = maxOf(21, timed.filter { it.end.toLocalDate() < ws.plusDays(7) }.maxOfOrNull { if (it.end.minute > 0) it.end.hour + 1 else it.end.hour } ?: 21).coerceAtMost(24)
    val hours = lastHour - firstHour
    val shape = RoundedCornerShape(16.dp)

    Column(
        Modifier.fillMaxWidth().clip(shape).background(HB.panel).border(1.dp, HB.line, shape).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)
    ) {
        // Day headers
        Row {
            Spacer(Modifier.width(52.dp))
            days.forEach { d ->
                Column(Modifier.weight(1f).clickable { addEvent(d) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmtDate(d, "EEE").uppercase(), color = HB.muted, fontSize = 13.sp, letterSpacing = 1.sp)
                    Box(Modifier.padding(top = 4.dp).size(36.dp).clip(CircleShape).background(if (d == today) HB.accent else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        Text(d.dayOfMonth.toString(), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = if (d == today) Color.White else HB.text)
                    }
                }
            }
        }
        // All-day strip
        val allDay = evs.filter { it.allDay }
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("all-day", color = HB.muted, fontSize = 12.sp, modifier = Modifier.width(52.dp).padding(top = 6.dp))
            days.forEach { d ->
                Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    allDay.filter { it.overlaps(d) }.forEach { e ->
                        Text(e.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(hexColor(vm.eventColor(e), HB.calendar))
                                .clickable { openEvent(e) }.padding(horizontal = 7.dp, vertical = 4.dp))
                    }
                }
            }
        }
        Divider()
        // Time grid
        Row(Modifier.padding(top = 10.dp).height((hours * HOUR_DP).dp)) {
            Box(Modifier.width(52.dp).fillMaxHeight()) {
                for (h in firstHour until lastHour) {
                    Text(fmtTime(LocalTime.of(h, 0)).replace(":00", ""), color = HB.muted, fontSize = 12.sp,
                        modifier = Modifier.offset(y = ((h - firstHour) * HOUR_DP - 8).dp))
                }
            }
            days.forEach { d ->
                androidx.compose.foundation.layout.BoxWithConstraints(
                    Modifier.weight(1f).fillMaxHeight()
                        .background(if (d == today) HB.accent.copy(alpha = 0.05f) else Color.Transparent)
                        .border(0.5.dp, HB.line)
                        .clickable { addEvent(d) }
                ) {
                    val colW = maxWidth
                    for (h in 0 until hours) Box(Modifier.offset(y = (h * HOUR_DP).dp).fillMaxWidth().height(1.dp).background(HB.line))
                    // Place overlapping events side by side.
                    val dayEvs = timed.filter { it.overlaps(d) }.sortedBy { it.start }
                    val laneEnds = mutableListOf<java.time.LocalDateTime>()
                    val lanes = dayEvs.map { e ->
                        val i = laneEnds.indexOfFirst { it <= e.start }
                        if (i >= 0) { laneEnds[i] = e.end; i } else { laneEnds.add(e.end); laneEnds.size - 1 }
                    }
                    val laneCount = maxOf(1, laneEnds.size)
                    dayEvs.forEachIndexed { idx, e ->
                        val s = maxOf(e.start, d.atTime(firstHour, 0))
                        val en = minOf(e.end, if (lastHour >= 24) d.plusDays(1).atStartOfDay() else d.atTime(lastHour, 0))
                        val top = java.time.Duration.between(d.atTime(firstHour, 0), s).toMinutes() * HOUR_DP / 60f
                        val height = maxOf(22f, java.time.Duration.between(s, en).toMinutes() * HOUR_DP / 60f - 2f)
                        val past = e.end < java.time.LocalDateTime.now()
                        val c = hexColor(vm.eventColor(e), HB.calendar)
                        Column(
                            Modifier.offset(x = colW / laneCount * lanes[idx], y = top.dp)
                                .width(colW / laneCount).height(height.dp).padding(horizontal = 2.dp)
                                .clip(RoundedCornerShape(8.dp)).background(if (past) c.copy(alpha = 0.55f) else c)
                                .clickable { openEvent(e) }.padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Text(e.title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                            if (height > 34) Text(fmtTime(e.start.toLocalTime()), color = Color.White.copy(alpha = 0.9f), fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                    // Current time
                    val now = vm.now
                    if (d == today && now.hour in firstHour until lastHour) {
                        val y = ((now.hour - firstHour) * 60 + now.minute) * HOUR_DP / 60f
                        Box(Modifier.offset(y = (y - 1).dp).fillMaxWidth().height(2.dp).background(HB.bad))
                        Box(Modifier.offset(x = (-4).dp, y = (y - 5).dp).size(10.dp).clip(CircleShape).background(HB.bad))
                    }
                }
            }
        }
    }
}

/** Phone week view: the seven days as a list. */
@Composable
private fun WeekAgenda(vm: HomeViewModel, ws: LocalDate, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    Section("This week", tint = HB.calendar) {
        (0L..6L).map { ws.plusDays(it) }.forEachIndexed { i, d ->
            if (i > 0) Divider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                Text(fmtDate(d, "EEEE, MMM d").uppercase(), color = if (d == today) HB.accent else HB.calendar,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { addEvent(d) }) { Text("+", color = HB.calendar, fontSize = 20.sp) }
            }
            val evs = vm.weekEvents.filter { it.overlaps(d) }
            if (evs.isEmpty()) Text("Nothing scheduled", color = HB.faint, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
            evs.forEach { e -> EventRow(vm, e, d) { openEvent(e) } }
        }
    }
}

@Composable
private fun DayCell(vm: HomeViewModel, day: LocalDate, evs: List<CalEvent>, inMonth: Boolean, isToday: Boolean, isSelected: Boolean,
                    wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .heightIn(min = if (wide) 96.dp else 54.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HB.panel.copy(alpha = if (inMonth) 1f else 0.4f))
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) HB.accent else HB.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(if (isToday) HB.accent else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Text(day.dayOfMonth.toString(), fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                color = if (isToday) HB.accentInk else if (inMonth) HB.text else HB.faint)
        }
        if (wide) {
            evs.take(3).forEach { e ->
                val c = hexColor(vm.eventColor(e), HB.neutral)
                val label = (if (e.allDay || e.start.toLocalDate() != day) "" else fmtTime(e.start.toLocalTime()).replace(":00", "").replace(" ", "").lowercase() + " ") + e.title
                Text(label, fontSize = 12.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(c).padding(horizontal = 5.dp, vertical = 1.dp))
            }
            if (evs.size > 3) Text("+${evs.size - 3} more", fontSize = 12.sp, color = HB.muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 3.dp)) {
                evs.take(4).forEach { e -> Dot(hexColor(vm.eventColor(e), HB.neutral), 7) }
            }
        }
    }
}

@Composable
fun EventDetailDialog(vm: HomeViewModel, e: CalEvent, onClose: () -> Unit) {
    val cal = vm.calendarFor(e)
    val whenText = if (e.allDay) {
        val last = e.end.toLocalDate().minusDays(1)
        if (last > e.start.toLocalDate()) "${fmtDate(e.start.toLocalDate())} – ${fmtDate(last)}" else "${fmtDate(e.start.toLocalDate())} · All day"
    } else {
        val endDay = if (e.end.toLocalDate() != e.start.toLocalDate()) fmtDate(e.end.toLocalDate(), "MMM d") + " " else ""
        "${fmtDate(e.start.toLocalDate())} · ${fmtTime(e.start.toLocalTime())} – $endDay${fmtTime(e.end.toLocalTime())}"
    }
    val canDelete = !e.recurring && cal != null && !cal.readOnly
    var color by remember(e.href) { mutableStateOf(e.color) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(e.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(whenText, fontSize = 18.sp)
                if (cal != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Dot(hexColor(cal.color)); Text(cal.name, color = HB.muted)
                }
                e.location?.let { Text(it, color = HB.muted) }
                e.notes?.let { Text(it) }
                if (cal != null && !cal.readOnly) {
                    FieldLabel(if (e.recurring) "Color (every time it repeats)" else "Color")
                    EventColorChoices(color, cal.color) { c -> if (c != color) { color = c; vm.setEventColor(e, c) } }
                }
                if (e.recurring) Text("Repeating event — change its time in your calendar app.", color = HB.faint, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        dismissButton = if (canDelete) { { ConfirmButton("Delete") { vm.deleteEvent(e); onClose() } } } else null,
    )
}


/* ------------------------------------------------------------------ phone month view */

private const val PHONE_SLOTS = 3
private val NUM_H = 24.dp
private val LANE_H = 17.dp

/**
 * The month on a phone: one joined grid, so names get the full width of each day. Multi-day events are one bar across
 * their days at the top, drawn over the grid lines; each day's own events go below. A day with just one event lets its
 * name wrap onto the free lines. Tap a day for its full list below the month.
 */
@Composable
private fun PhoneMonthGrid(vm: HomeViewModel, start: LocalDate, weeks: Int, dow: List<String>, month: YearMonth, selected: LocalDate, today: LocalDate,
                           onSelect: (LocalDate) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, HB.line, shape).background(HB.panel)) {
        Row(Modifier.fillMaxWidth().background(HB.panel2).padding(vertical = 6.dp)) {
            dow.forEach { Text(it.take(3).uppercase(), color = HB.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        for (w in 0 until weeks) {
            val ws = start.plusDays((w * 7).toLong())
            PhoneWeek(vm, ws, org.rothweiler.homeboard.core.MonthLayout.week(vm.monthEvents, ws), month, selected, today, onSelect)
        }
    }
}

@Composable
private fun PhoneWeek(vm: HomeViewModel, ws: LocalDate, lay: org.rothweiler.homeboard.core.WeekLayout, month: YearMonth, selected: LocalDate,
                      today: LocalDate, onSelect: (LocalDate) -> Unit) {
    val room = maxOf(1, PHONE_SLOTS - lay.lanes)
    val lineColor = HB.line
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cw = maxWidth / 7
        Row(Modifier.fillMaxWidth().height(NUM_H + LANE_H * PHONE_SLOTS + 14.dp)) {
            for (c in 0 until 7) {
                val day = ws.plusDays(c.toLong())
                val evs = lay.singles[c]
                val extra = lay.hidden[c]
                val fits = if (evs.size + (if (extra > 0) 1 else 0) <= room) evs.size else room - 1
                val more = evs.size - fits + extra
                val inMonth = YearMonth.from(day) == month
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .drawBehind {
                            val sw = 1.dp.toPx()
                            drawLine(lineColor, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), sw)
                            if (c > 0) drawLine(lineColor, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(0f, size.height), sw)
                        }
                        .then(if (day == selected) Modifier.border(2.dp, HB.accent) else Modifier)
                        .clickable { onSelect(day) }
                        .padding(horizontal = 1.dp, vertical = 2.dp)
                        .alpha(if (inMonth) 1f else 0.45f),
                ) {
                    Box(Modifier.height(NUM_H - 4.dp), contentAlignment = Alignment.CenterStart) {
                        val isToday = day == today
                        Box(Modifier.padding(start = 1.dp).size(20.dp).clip(CircleShape).background(if (isToday) HB.accent else Color.Transparent),
                            contentAlignment = Alignment.Center) {
                            Text(day.dayOfMonth.toString(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (isToday) HB.accentInk else HB.text)
                        }
                    }
                    Spacer(Modifier.height(LANE_H * lay.lanes + 2.dp))
                    evs.take(maxOf(0, fits)).forEach { e ->
                        val wrap = evs.size == 1 && more == 0 && room > 1
                        Text(e.title, fontSize = 10.sp, lineHeight = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold,
                            maxLines = if (wrap) room else 1, softWrap = wrap, overflow = if (wrap) TextOverflow.Ellipsis else TextOverflow.Clip,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).clip(RoundedCornerShape(3.dp))
                                .background(hexColor(vm.eventColor(e), HB.neutral)).padding(horizontal = 2.dp, vertical = 1.dp))
                    }
                    if (more > 0) Text("+$more", fontSize = 10.sp, color = HB.muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
        // Multi-day events: one bar across their days, on top of the grid lines. Taps go through to the day underneath.
        lay.spans.forEach { b ->
            val startPad = if (b.fromBefore) 0.dp else 2.dp
            val endPad = if (b.toAfter) 0.dp else 2.dp
            val bar = RoundedCornerShape(topStart = if (b.fromBefore) 0.dp else 4.dp, bottomStart = if (b.fromBefore) 0.dp else 4.dp,
                topEnd = if (b.toAfter) 0.dp else 4.dp, bottomEnd = if (b.toAfter) 0.dp else 4.dp)
            Text(b.event.title, fontSize = 10.sp, lineHeight = 13.sp, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1,
                softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.offset(x = cw * b.col + startPad, y = NUM_H + LANE_H * b.lane)
                    .width(cw * b.cols - startPad - endPad).height(LANE_H - 2.dp)
                    .clip(bar).background(hexColor(vm.eventColor(b.event), HB.neutral)).padding(horizontal = 3.dp, vertical = 1.dp))
        }
    }
}
