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
        MonthGrid(vm, start, weeks, dow, month, selected, today, big = wide) { day ->
            selected = day
            if (YearMonth.from(day) != month) vm.showMonth(YearMonth.from(day))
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

    val view = vm.calendarView
    val week = view == "week"
    val dayMode = view == "day"
    val ws = vm.weekStart
    val title = when {
        dayMode -> fmtDate(vm.day, if (wide) "EEEE, MMMM d, yyyy" else "EEE, MMM d")
        !week -> fmtDate(month.atDay(1), "MMMM yyyy")
        else -> {
            val we = ws.plusDays(6)
            if (ws.month == we.month) "${fmtDate(ws, "MMM d")} – ${we.dayOfMonth}, ${we.year}" else "${fmtDate(ws, "MMM d")} – ${fmtDate(we, "MMM d, yyyy")}"
        }
    }
    val navBtn = Modifier.heightIn(min = 52.dp)
    fun step(n: Long) = when {
        dayMode -> vm.showDay(vm.day.plusDays(n))
        week -> vm.showWeek(ws.plusDays(7 * n))
        else -> vm.showMonth(month.plusMonths(n))
    }
    val unit = when { dayMode -> "day"; week -> "week"; else -> "month" }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        androidx.compose.foundation.layout.FlowRow(
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f).align(Alignment.CenterVertically).widthIn(min = 200.dp))
            ViewToggle(view) { v ->
                // Keep looking at the same part of the calendar when switching.
                val focus = when (view) {
                    "day" -> vm.day
                    "week" -> if (today >= ws && today < ws.plusDays(7)) today else ws
                    else -> selected
                }
                vm.chooseCalendarView(v)
                when (v) {
                    "day" -> vm.showDay(focus)
                    "week" -> vm.showWeek(focus)
                    else -> { selected = focus; if (YearMonth.from(focus) != month) vm.showMonth(YearMonth.from(focus)) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { step(-1) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous $unit", tint = HB.text)
                }
                OutlinedButton(onClick = { selected = today; vm.showMonth(YearMonth.now()); vm.showWeek(today); vm.showDay(today) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Text("Today", color = HB.text)
                }
                OutlinedButton(onClick = { step(1) }, shape = RoundedCornerShape(14.dp), modifier = navBtn) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next $unit", tint = HB.text)
                }
            }
        }
        val openDay: (LocalDate) -> Unit = { d -> vm.chooseCalendarView("day"); vm.showDay(d) }
        when {
            dayMode && wide -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f)) { DayGrid(vm, vm.day, true, openEvent, addEvent) }
                Box(Modifier.width(280.dp)) { MiniMonth(vm.day, today) { vm.showDay(it) } }
            }
            dayMode -> DayGrid(vm, vm.day, false, openEvent, addEvent)
            week && wide -> WeekGrid(vm, ws, openEvent, addEvent, openDay)
            week -> WeekAgenda(vm, ws, openEvent, addEvent)
            wide -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1.7f)) { grid() }
                Box(Modifier.weight(1f)) { dayPanel() }
            }
            else -> { grid(); dayPanel() }
        }
    }
}

/** Month / Week / Day switch. */
@Composable
private fun ViewToggle(view: String, onChange: (String) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(HB.panel2).padding(4.dp)) {
        listOf("month" to "Month", "week" to "Week", "day" to "Day").forEach { (w, label) ->
            val on = w == view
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
private fun WeekGrid(vm: HomeViewModel, ws: LocalDate, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit, openDay: (LocalDate) -> Unit) {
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
                Column(Modifier.weight(1f).clickable { openDay(d) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmtDate(d, "EEE").uppercase(), color = HB.muted, fontSize = 13.sp, letterSpacing = 1.sp)
                    Box(Modifier.padding(top = 4.dp).size(36.dp).clip(CircleShape).background(if (d == today) HB.accent else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        Text(d.dayOfMonth.toString(), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = if (d == today) Color.White else HB.text)
                    }
                }
            }
        }
        // All-day strip: a multi-day event is one bar across its days; the columns line up with the time grid below.
        val allDay = org.rothweiler.homeboard.core.MonthLayout.week(evs.filter { it.allDay }, ws, maxLanes = 4)
        val stripRows = allDay.lanes + (allDay.singles.maxOfOrNull { it.size } ?: 0)
        Row(Modifier.padding(vertical = 6.dp)) {
            Text("all-day", color = HB.muted, fontSize = 12.sp, modifier = Modifier.width(52.dp).padding(top = 6.dp))
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).height((maxOf(1, stripRows) * 29).dp)) {
                val colW = maxWidth / 7
                @Composable fun chip(e: CalEvent, col: Int, cols: Int, row: Int, fromBefore: Boolean, toAfter: Boolean) {
                    val shape = RoundedCornerShape(topStart = if (fromBefore) 0.dp else 7.dp, bottomStart = if (fromBefore) 0.dp else 7.dp,
                        topEnd = if (toAfter) 0.dp else 7.dp, bottomEnd = if (toAfter) 0.dp else 7.dp)
                    val sp = if (fromBefore) 0.dp else 2.dp
                    val ep = if (toAfter) 0.dp else 2.dp
                    Text(e.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.offset(x = colW * col + sp, y = (row * 29).dp).width(colW * cols - sp - ep).height(26.dp)
                            .clip(shape).background(hexColor(vm.eventColor(e), HB.calendar))
                            .clickable { openEvent(e) }.padding(horizontal = 7.dp, vertical = 4.dp))
                }
                allDay.spans.forEach { b -> chip(b.event, b.col, b.cols, b.lane, b.fromBefore, b.toAfter) }
                allDay.singles.forEachIndexed { c, list -> list.forEachIndexed { i, e -> chip(e, c, 1, allDay.lanes + i, false, false) } }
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
                            Text(e.title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = if (height < 38f) 1 else 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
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

/**
 * Day view: one day on a time grid (7 AM – 9 PM, stretched if something falls outside), all-day events on top.
 * Events show their times in full; on a big screen ([wide]) their location too. Tap empty time to add an event.
 */
@Composable
private fun DayGrid(vm: HomeViewModel, d: LocalDate, wide: Boolean, openEvent: (CalEvent) -> Unit, addEvent: (LocalDate) -> Unit) {
    val hourDp = if (wide) 56 else 52
    val evs = vm.dayEvents.filter { it.overlaps(d) }
    val timed = evs.filter { !it.allDay }.sortedBy { it.start }
    val allDay = evs.filter { it.allDay }
    val firstHour = minOf(7, timed.filter { it.start.toLocalDate() == d }.minOfOrNull { it.start.hour } ?: 7)
    val lastHour = maxOf(21, timed.filter { it.end.toLocalDate() == d }.maxOfOrNull { if (it.end.minute > 0) it.end.hour + 1 else it.end.hour } ?: 21)
        .let { if (timed.any { it.end.toLocalDate() > d }) 24 else it }.coerceAtMost(24)
    val hours = lastHour - firstHour
    val today = LocalDate.now()
    val shape = RoundedCornerShape(16.dp)
    val gutter = if (wide) 60.dp else 52.dp
    Column(Modifier.fillMaxWidth().clip(shape).background(HB.panel).border(1.dp, HB.line, shape).padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp)) {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
            Text("all-day", color = HB.muted, fontSize = 12.sp, modifier = Modifier.width(gutter).padding(top = 6.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (allDay.isEmpty()) Spacer(Modifier.height(26.dp))
                allDay.forEach { e ->
                    Text(e.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(hexColor(vm.eventColor(e), HB.calendar))
                            .clickable { openEvent(e) }.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
        }
        Divider()
        Row(Modifier.padding(top = 10.dp).height((hours * hourDp).dp)) {
            Box(Modifier.width(gutter).fillMaxHeight()) {
                for (h in firstHour until lastHour) {
                    Text(fmtTime(LocalTime.of(h, 0)).replace(":00", ""), color = HB.muted, fontSize = 12.sp,
                        modifier = Modifier.offset(y = ((h - firstHour) * hourDp - 8).dp))
                }
            }
            androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier.weight(1f).fillMaxHeight().background(if (d == today) HB.accent.copy(alpha = 0.04f) else Color.Transparent)
                    .clickable { addEvent(d) }
            ) {
                val colW = maxWidth
                for (h in 0 until hours) Box(Modifier.offset(y = (h * hourDp).dp).fillMaxWidth().height(1.dp).background(HB.line))
                // Overlapping events side by side.
                val laneEnds = mutableListOf<java.time.LocalDateTime>()
                val lanes = timed.map { e ->
                    val i = laneEnds.indexOfFirst { it <= e.start }
                    if (i >= 0) { laneEnds[i] = e.end; i } else { laneEnds.add(e.end); laneEnds.size - 1 }
                }
                val laneCount = maxOf(1, laneEnds.size)
                timed.forEachIndexed { idx, e ->
                    val s = maxOf(e.start, d.atTime(firstHour, 0))
                    val en = minOf(e.end, if (lastHour >= 24) d.plusDays(1).atStartOfDay() else d.atTime(lastHour, 0))
                    val top = java.time.Duration.between(d.atTime(firstHour, 0), s).toMinutes() * hourDp / 60f
                    val height = maxOf(24f, java.time.Duration.between(s, en).toMinutes() * hourDp / 60f - 2f)
                    val past = e.end < java.time.LocalDateTime.now()
                    val c = hexColor(vm.eventColor(e), HB.calendar)
                    val times = fmtTime(e.start.toLocalTime()) + " – " + fmtTime(e.end.toLocalTime())
                    val detail = if (wide && e.location != null) "$times · ${e.location}" else times
                    Column(
                        Modifier.offset(x = colW / laneCount * lanes[idx], y = top.dp)
                            .width(colW / laneCount).height(height.dp).padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(8.dp)).background(if (past) c.copy(alpha = 0.55f) else c)
                            .clickable { openEvent(e) }.padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        val oneLine = height < 40f
                        Text(if (oneLine) "${e.title}  ·  ${fmtTime(e.start.toLocalTime())}" else e.title, color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = if (height < 60f) 1 else 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
                        if (!oneLine) Text(detail, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val now = vm.now
                if (d == today && now.hour in firstHour until lastHour) {
                    val y = ((now.hour - firstHour) * 60 + now.minute) * hourDp / 60f
                    Box(Modifier.offset(y = (y - 1).dp).fillMaxWidth().height(2.dp).background(HB.bad))
                    Box(Modifier.offset(x = (-4).dp, y = (y - 5).dp).size(10.dp).clip(CircleShape).background(HB.bad))
                }
            }
        }
    }
}

/** A small month beside the Day view on big screens: tap a day to go to it. */
@Composable
private fun MiniMonth(day: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) {
    var shown by remember(day) { mutableStateOf(YearMonth.from(day)) }
    val firstDay = org.rothweiler.homeboard.data.Repo.prefs.monthFirstDay
    val lead = (shown.atDay(1).dayOfWeek.value - firstDay + 7) % 7
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(HB.panel).border(1.dp, HB.line, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fmtDate(shown.atDay(1), "MMMM yyyy"), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month", tint = HB.muted,
                modifier = Modifier.clip(CircleShape).clickable { shown = shown.minusMonths(1) }.padding(6.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month", tint = HB.muted,
                modifier = Modifier.clip(CircleShape).clickable { shown = shown.plusMonths(1) }.padding(6.dp))
        }
        Row(Modifier.padding(top = 6.dp)) {
            (0..6).forEach { Text(DOW[(firstDay % 7 + it) % 7].take(1), color = HB.muted, fontSize = 12.sp, modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        val cells = lead + shown.lengthOfMonth()
        for (w in 0 until (cells + 6) / 7) {
            Row {
                for (c in 0 until 7) {
                    val n = w * 7 + c - lead + 1
                    Box(Modifier.weight(1f).height(36.dp), contentAlignment = Alignment.Center) {
                        if (n in 1..shown.lengthOfMonth()) {
                            val d = shown.atDay(n)
                            val on = d == day
                            Box(Modifier.size(32.dp).clip(CircleShape).background(if (on) HB.accent else Color.Transparent).clickable { onPick(d) },
                                contentAlignment = Alignment.Center) {
                                Text("$n", fontSize = 14.sp, color = if (on) Color.White else if (d == today) HB.accent else HB.text,
                                    fontWeight = if (on || d == today) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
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


/* ------------------------------------------------------------------ month view */

/** Sizes for the month grid: a phone's, or a tablet's ([big]) with more room. */
private class MonthSizes(big: Boolean) {
    val slots = if (big) 4 else 3                 // labels a day has room for (bars count too)
    val numH = if (big) 30.dp else 24.dp
    val laneH = if (big) 19.dp else 17.dp
    val font = if (big) 12.sp else 10.sp
    val line = if (big) 15.sp else 13.sp
    val numSize = if (big) 26.dp else 20.dp
    val bottom = if (big) 6.dp else 14.dp
    val numFont = if (big) 15.sp else 12.sp
    val pad = if (big) 3.dp else 1.dp
    val showTimes = big
}

/**
 * The month: one joined grid, so names get the full width of each day. Multi-day events are one bar across their
 * days at the top, drawn over the grid lines; each day's own events go below. A day with just one event lets its
 * name wrap onto the free lines. Tap a day for its full list. The web app draws the same (monthLayout.ts).
 */
@Composable
private fun MonthGrid(vm: HomeViewModel, start: LocalDate, weeks: Int, dow: List<String>, month: YearMonth, selected: LocalDate, today: LocalDate,
                      big: Boolean, onSelect: (LocalDate) -> Unit) {
    val z = remember(big) { MonthSizes(big) }
    val shape = RoundedCornerShape(if (big) 16.dp else 12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, HB.line, shape).background(HB.panel)) {
        Row(Modifier.fillMaxWidth().background(HB.panel2).padding(vertical = if (big) 8.dp else 6.dp)) {
            dow.forEach { Text(it.take(3).uppercase(), color = HB.muted, fontSize = if (big) 13.sp else 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        for (w in 0 until weeks) {
            val ws = start.plusDays((w * 7).toLong())
            MonthWeek(vm, ws, org.rothweiler.homeboard.core.MonthLayout.week(vm.monthEvents, ws), month, selected, today, z, onSelect)
        }
    }
}

@Composable
private fun MonthWeek(vm: HomeViewModel, ws: LocalDate, lay: org.rothweiler.homeboard.core.WeekLayout, month: YearMonth, selected: LocalDate,
                      today: LocalDate, z: MonthSizes, onSelect: (LocalDate) -> Unit) {
    val room = maxOf(1, z.slots - lay.lanes)
    val lineColor = HB.line
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cw = maxWidth / 7
        Row(Modifier.fillMaxWidth().height(z.numH + z.laneH * z.slots + z.bottom)) {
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
                        .padding(horizontal = z.pad, vertical = 2.dp)
                        .alpha(if (inMonth) 1f else 0.45f),
                ) {
                    Box(Modifier.height(z.numH - 4.dp), contentAlignment = Alignment.CenterStart) {
                        val isToday = day == today
                        Box(Modifier.padding(start = 1.dp).size(z.numSize).clip(CircleShape).background(if (isToday) HB.accent else Color.Transparent),
                            contentAlignment = Alignment.Center) {
                            Text(day.dayOfMonth.toString(), fontSize = z.numFont, fontWeight = FontWeight.Bold, color = if (isToday) HB.accentInk else HB.text)
                        }
                    }
                    Spacer(Modifier.height(z.laneH * lay.lanes + 2.dp))
                    evs.take(maxOf(0, fits)).forEach { e ->
                        val wrap = evs.size == 1 && more == 0 && room > 1
                        val time = if (z.showTimes && !e.allDay) fmtTime(e.start.toLocalTime()).replace(":00", "").replace(" ", "").lowercase() + " " else ""
                        Text(time + e.title, fontSize = z.font, lineHeight = z.line, color = Color.White, fontWeight = FontWeight.SemiBold,
                            maxLines = if (wrap) room else 1, softWrap = wrap, overflow = if (wrap || z.showTimes) TextOverflow.Ellipsis else TextOverflow.Clip,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).clip(RoundedCornerShape(4.dp))
                                .background(hexColor(vm.eventColor(e), HB.neutral)).padding(horizontal = if (z.showTimes) 5.dp else 2.dp, vertical = 1.dp))
                    }
                    if (more > 0) Text("+$more", fontSize = z.font, color = HB.muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp))
                }
            }
        }
        // Multi-day events: one bar across their days, on top of the grid lines. Taps go through to the day underneath.
        lay.spans.forEach { b ->
            val startPad = if (b.fromBefore) 0.dp else 2.dp
            val endPad = if (b.toAfter) 0.dp else 2.dp
            val bar = RoundedCornerShape(topStart = if (b.fromBefore) 0.dp else 4.dp, bottomStart = if (b.fromBefore) 0.dp else 4.dp,
                topEnd = if (b.toAfter) 0.dp else 4.dp, bottomEnd = if (b.toAfter) 0.dp else 4.dp)
            Text(b.event.title, fontSize = z.font, lineHeight = z.line, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1,
                softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.offset(x = cw * b.col + startPad, y = z.numH + z.laneH * b.lane)
                    .width(cw * b.cols - startPad - endPad).height(z.laneH - 2.dp)
                    .clip(bar).background(hexColor(vm.eventColor(b.event), HB.neutral)).padding(horizontal = if (z.showTimes) 6.dp else 3.dp, vertical = 1.dp))
        }
    }
}
