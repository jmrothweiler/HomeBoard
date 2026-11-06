package org.rothweiler.homeboard.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.CalendarInfo

/** Swatches offered for calendar colours (the last circle opens "Other colour"). */
private val CAL_COLORS = listOf("#1e6fd9", "#2d9cdb", "#14b8a6", "#22b573", "#84cc16", "#e8a100", "#ff7a3d", "#d14343", "#ec4899", "#8b5cf6", "#795548")

/**
 * Settings → Calendars to show: each calendar with its colour (tap to change it, saved in Nextcloud) and
 * a switch for whether it shows on this device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarRows(vm: HomeViewModel) {
    var open by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf<CalendarInfo?>(null) }
    val evCals = vm.calendars.filter { it.hasEvents }
    if (evCals.isEmpty()) Empty("Loading…")
    evCals.forEachIndexed { i, c ->
        if (i > 0) Divider()
        val col = hexColor(c.color, HB.neutral)
        val isOpen = open == c.href
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { open = if (isOpen) null else c.href }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(30.dp).then(if (isOpen) Modifier.border(3.dp, HB.text, CircleShape) else Modifier).padding(if (isOpen) 4.dp else 0.dp)
                    .clip(CircleShape).background(col))
            }
            Column(Modifier.weight(1f)) {
                Text(c.name, fontSize = 17.sp)
                val sub = listOfNotNull(if (c.subscribed) "subscribed" else null, if (c.readOnly) "read only" else null).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = HB.muted, fontSize = 14.sp)
            }
            Switch(vm.isCalendarVisible(c), { vm.setCalendarVisible(c, it) })
        }
        if (isOpen) FlowRow(Modifier.padding(start = 54.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CAL_COLORS.forEach { hex ->
                val on = c.color.equals(hex, ignoreCase = true)
                Box(Modifier.size(44.dp).then(if (on) Modifier.border(3.dp, HB.text, CircleShape).padding(5.dp) else Modifier)
                    .clip(CircleShape).background(hexColor(hex)).clickable { open = null; if (!on) vm.setCalendarColor(c, hex) },
                    contentAlignment = Alignment.Center) {
                    if (on) Icon(Icons.Filled.Check, "Chosen", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Brush.sweepGradient(RAINBOW)).clickable { open = null; custom = c })
        }
    }
    Text("Which calendars show is saved on this device. Tap a colour to change it; colours are saved in Nextcloud, so they " +
        "match the Nextcloud Calendar app and every device signed in to your account.", color = HB.faint, fontSize = 13.sp,
        modifier = Modifier.padding(top = 8.dp))
    custom?.let { c -> OtherColorDialog(c.name, c.color) { hex -> custom = null; if (hex != null && !hex.equals(c.color, true)) vm.setCalendarColor(c, hex) } }
}

private val RAINBOW = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/** Pick any colour with hue and shade sliders. Calls [onDone] with "#rrggbb", or null when cancelled. */
@Composable
private fun OtherColorDialog(name: String, start: String?, onDone: (String?) -> Unit) {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(runCatching { android.graphics.Color.parseColor(start ?: "#0082c9") }.getOrDefault(0xFF0082C9.toInt()), hsv)
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    // One slider for shade: 0 = pale, 0.5 = full colour, 1 = dark.
    var shade by remember { mutableFloatStateOf(if (hsv[2] < 1f) (0.5f + (1f - hsv[2]) / 1.2f).coerceAtMost(1f) else hsv[1] / 2f) }
    fun current(): Int {
        val s = if (shade <= 0.5f) (shade * 2f).coerceIn(0.15f, 1f) else 1f
        val v = if (shade <= 0.5f) 1f else (1f - (shade - 0.5f) * 1.2f).coerceIn(0.35f, 1f)
        return android.graphics.Color.HSVToColor(floatArrayOf(hue, s, v))
    }
    val c = current()
    val hex = String.format("#%06x", c and 0xFFFFFF)
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Colour for $name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(c)))
                FieldLabel("Colour")
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(RAINBOW)))
                Slider(hue, { hue = it }, valueRange = 0f..359f)
                FieldLabel("Shade")
                Slider(shade, { shade = it })
                Text(hex.uppercase(), color = HB.muted, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(hex) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text("Cancel") } },
    )
}
