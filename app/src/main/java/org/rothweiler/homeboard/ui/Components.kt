package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.rothweiler.homeboard.core.DoseStatus
import org.rothweiler.homeboard.core.Member
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
fun fmtTime(t: LocalTime): String = t.format(TIME_FMT)
fun fmtSlot(s: String): String = fmtTime(LocalTime.parse(s))
fun fmtDate(d: LocalDate, pattern: String = "EEEE, MMMM d"): String = d.format(DateTimeFormatter.ofPattern(pattern))

@Composable
fun Section(title: String, modifier: Modifier = Modifier, tint: Color = HB.accent, action: (@Composable RowScope.() -> Unit)? = null,
            content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (HB.dark) Modifier else Modifier.shadow(3.dp, shape, ambientColor = Color(0x22503C1E), spotColor = Color(0x22503C1E)))
            .clip(shape)
            .background(HB.panel)
            .border(1.dp, HB.line, shape)
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(tint))
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)) {
                Text(title.uppercase(), color = tint, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f))
                action?.invoke(this)
            }
            Spacer(Modifier.size(4.dp))
            content()
        }
    }
}

@Composable
fun Empty(text: String) = Text(text, color = HB.faint, modifier = Modifier.padding(vertical = 10.dp))

@Composable
fun Dot(color: Color, size: Int = 12) = Box(Modifier.size(size.dp).clip(CircleShape).background(color))

@Composable
fun MemberTag(m: Member?) {
    if (m == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Dot(hexColor(m.color), 10)
        Text(m.name, color = HB.muted, fontSize = 15.sp)
    }
}

@Composable
fun BigCheck(checked: Boolean, tint: Color = HB.good, ringTint: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) tint else Color.Transparent)
            .border(2.dp, if (checked) tint else if (ringTint) tint.copy(alpha = 0.7f) else HB.faint, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Filled.Check, "Done", tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

@Composable
fun ListRow(onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

@Composable
fun Divider() = HorizontalDivider(color = HB.line)

@Composable
fun StatusPill(s: DoseStatus) {
    val (label, color) = when (s) {
        DoseStatus.TAKEN -> "Taken" to HB.good
        DoseStatus.DUE -> "Due now" to HB.bad
        DoseStatus.MISSED -> "Missed" to HB.bad
        DoseStatus.SKIPPED -> "Skipped" to HB.muted
        DoseStatus.UPCOMING -> "Later" to HB.faint
        DoseStatus.SNOOZED -> "Snoozed" to HB.warn
    }
    val bg = if (s == DoseStatus.UPCOMING) Color.Transparent else color.copy(alpha = if (s == DoseStatus.DUE) 1f else 0.15f)
    val fg = if (s == DoseStatus.DUE) Color.White else color
    Text(label.uppercase(), color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, if (s == DoseStatus.UPCOMING) HB.line else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(14.dp)) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun GoodButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = HB.good, contentColor = HB.goodInk)) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun PlainButton(text: String, modifier: Modifier = Modifier, color: Color = HB.text, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
        Text(text, color = color)
    }

/** A button that needs a second tap within a few seconds — for deletes. */
@Composable
fun ConfirmButton(text: String, onConfirm: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { delay(3500); armed = false } }
    TextButton(onClick = { if (armed) onConfirm() else armed = true }) {
        Text(if (armed) "Tap again to confirm" else text, color = HB.bad)
    }
}

/** A labelled dropdown that shows the current choice on a button. */
@Composable
fun <T> Picker(label: String?, options: List<T>, selected: T, display: (T) -> String, modifier: Modifier = Modifier,
               leading: (@Composable (T) -> Unit)? = null, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label != null) FieldLabel(label)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                if (leading != null) { leading(selected); Spacer(Modifier.width(8.dp)) }
                Text(display(selected), color = HB.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, null, tint = HB.muted)
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                options.forEach { o ->
                    DropdownMenuItem(
                        text = { Text(display(o)) },
                        leadingIcon = if (leading != null) { { leading(o) } } else null,
                        onClick = { open = false; onSelect(o) },
                    )
                }
            }
        }
    }
}

@Composable
fun FieldLabel(text: String) = Text(text, color = HB.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp, top = 4.dp))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String?, value: LocalDate?, modifier: Modifier = Modifier, placeholder: String = "No date",
              onChange: (LocalDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label != null) FieldLabel(label)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
            Text(value?.let { fmtDate(it, "EEE, MMM d, yyyy") } ?: placeholder, color = if (value == null) HB.faint else HB.text,
                modifier = Modifier.weight(1f))
        }
    }
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (value ?: LocalDate.now()).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { open = false; onChange(null) }) { Text("No date") }
                    TextButton(onClick = { open = false }) { Text("Cancel") }
                }
            },
        ) { DatePicker(state) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(label: String?, value: LocalTime, modifier: Modifier = Modifier, onChange: (LocalTime) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label != null) FieldLabel(label)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
            Text(fmtTime(value), color = HB.text, modifier = Modifier.weight(1f))
        }
    }
    if (open) {
        val state = rememberTimePickerState(value.hour, value.minute)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false; onChange(LocalTime.of(state.hour, state.minute)) }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}

@Composable
fun ChipButton(text: String, on: Boolean = false, color: Color? = null, leading: (@Composable () -> Unit)? = null,
               enabled: Boolean = true, onClick: () -> Unit) {
    val bg = when { !enabled -> HB.faint.copy(alpha = 0.12f); on -> color ?: HB.text; color != null -> color.copy(alpha = if (HB.dark) 0.18f else 0.13f); else -> HB.panel }
    val fg = when { !enabled -> HB.faint.copy(alpha = 0.6f); on -> if (color != null) Color.White else HB.bg; color != null -> color; else -> HB.text }
    Row(
        Modifier
            .heightIn(min = 46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(bg)
            .border(1.dp, if (on || color != null || !enabled) Color.Transparent else HB.line, RoundedCornerShape(23.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        Text(text, color = fg, fontWeight = if (color != null) FontWeight.SemiBold else FontWeight.Normal)
    }
}
