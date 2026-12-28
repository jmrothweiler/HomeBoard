package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.Dose
import org.rothweiler.homeboard.core.DoseState
import org.rothweiler.homeboard.core.DoseStatus
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** "5 hr ago" / "40 min ago" */
fun agoText(from: LocalDateTime, now: LocalDateTime): String {
    val min = ChronoUnit.MINUTES.between(from, now).coerceAtLeast(0)
    return if (min < 60) "$min min ago" else "${min / 60} hr ago"
}

/** What a scheduled dose's status line says, and its color. Matches the web app. */
fun doseStatusText(d: Dose, now: LocalDateTime): Pair<String, Color> = when (d.status) {
    DoseStatus.TAKEN -> ("✓ Given " + (d.log?.let { fmtTime(it.at.toLocalTime()) } ?: "")).trim() to HB.good
    DoseStatus.SKIPPED -> "Skipped" to HB.neutral
    DoseStatus.SNOOZED -> (d.log?.snoozeUntil?.let { "Snoozed until ${fmtTime(it.toLocalTime())}" } ?: "Snoozed") to HB.warn
    DoseStatus.DUE -> "Due now" to HB.bad
    DoseStatus.MISSED -> "⚠ Missed — ${agoText(d.day.atTime(LocalTime.parse(d.slot)), now)}" to HB.bad
    DoseStatus.UPCOMING -> "Later today" to HB.faint
}

/** "1 MISSED" in red for a card's header, or nothing. */
@Composable
fun MissedCount(doses: List<Dose>) {
    val n = doses.count { it.status == DoseStatus.MISSED }
    if (n > 0) Text("$n MISSED", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
        modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(HB.bad).padding(horizontal = 10.dp, vertical = 3.dp))
}

/**
 * One scheduled dose. The status is in the line under the name; the button says what it does:
 * "Give now" when it's due, "Mark given" otherwise (a missed dose first asks when it was given), and "Undo" once it's done.
 * A missed dose's row turns red. Matches the web app.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DoseRow(vm: HomeViewModel, d: Dose, showActions: Boolean = true) {
    val m = vm.house.member(d.med.memberId)
    val (text, color) = doseStatusText(d, vm.now)
    val missed = d.status == DoseStatus.MISSED
    val dueNow = d.status == DoseStatus.DUE || d.status == DoseStatus.SNOOZED
    val done = d.status == DoseStatus.TAKEN || d.status == DoseStatus.SKIPPED
    var asking by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val phone = maxWidth < 520.dp
        val shape = RoundedCornerShape(12.dp)
        Row(
            Modifier.fillMaxWidth().padding(vertical = if (missed) 4.dp else 0.dp).height(IntrinsicSize.Min)
                .then(if (missed) Modifier.clip(shape).background(HB.bad.copy(alpha = 0.11f)) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (missed) Box(Modifier.width(5.dp).fillMaxHeight().background(HB.bad))
            Row(
                Modifier.weight(1f).padding(start = if (missed) 8.dp else 0.dp, end = if (missed) 8.dp else 0.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(fmtSlot(d.slot), fontWeight = FontWeight.Bold, fontSize = if (phone) 15.sp else 17.sp,
                    color = if (missed) HB.bad else HB.text, modifier = Modifier.width(if (phone) 70.dp else 80.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(d.med.name, fontSize = 18.sp, fontWeight = if (missed) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MemberTag(m)
                        d.med.dose?.let { Text(it, color = HB.muted, fontSize = 14.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterVertically)) }
                    }
                    Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                if (showActions) when {
                    done -> TextButton(onClick = { vm.logDose(d, null) }) { Text("Undo", color = HB.muted, textDecoration = TextDecoration.Underline) }
                    dueNow -> GoodButton("Give now") { vm.logDose(d, DoseState.TAKEN) }
                    else -> OutlinedButton(
                        onClick = { if (missed) asking = true else vm.logDose(d, DoseState.TAKEN) },
                        modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                        border = androidx.compose.foundation.BorderStroke(if (missed) 2.dp else 1.dp, if (missed) HB.bad else HB.line),
                    ) { Text("Mark given", color = if (missed) HB.bad else HB.text, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
    if (asking) WhenGivenDialog(vm, d) { asking = false }
}

/** Asks when a missed dose was given: just now, at the scheduled time, or another time that day. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhenGivenDialog(vm: HomeViewModel, d: Dose, onClose: () -> Unit) {
    val slot = LocalTime.parse(d.slot)
    var pick by remember { mutableStateOf(0) }   // 0 just now, 1 at the scheduled time, 2 other
    var other by remember { mutableStateOf(slot) }
    val at = when (pick) { 0 -> null; 1 -> d.day.atTime(slot); else -> d.day.atTime(other) }
    val ok = at == null || !at.isAfter(LocalDateTime.now())
    val m = vm.house.member(d.med.memberId)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Mark ${d.med.name} as given?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOfNotNull(m?.name, d.med.dose, "was due ${fmtSlot(d.slot)}").joinToString(" · "), color = HB.muted)
                FieldLabel("When was it given?")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton("Just now", on = pick == 0, color = HB.meds) { pick = 0 }
                    ChipButton("At ${fmtSlot(d.slot)}", on = pick == 1, color = HB.meds) { pick = 1 }
                    ChipButton("Other time…", on = pick == 2, color = HB.meds) { pick = 2 }
                }
                if (pick == 2) TimeField(null, other) { other = it }
                if (!ok) Text("That time hasn't happened yet.", color = HB.bad, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onClose(); vm.logDose(d, DoseState.TAKEN, at = at) }) { Text("Mark given") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
