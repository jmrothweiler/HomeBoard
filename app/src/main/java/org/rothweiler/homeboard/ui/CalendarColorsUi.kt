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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Swatches offered for calendar colours (followed by the usual custom-colour circle). */
internal val CAL_COLORS = listOf("#1e6fd9", "#2d9cdb", "#14b8a6", "#22b573", "#84cc16", "#e8a100", "#ff7a3d", "#d14343", "#ec4899", "#8b5cf6", "#795548")

/**
 * Settings → Calendars to show: each calendar with its colour (tap to change it, saved in Nextcloud) and
 * a switch for whether it shows on this device.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarRows(vm: HomeViewModel) {
    var open by remember { mutableStateOf<String?>(null) }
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
        // Same swatches + custom-colour picker as the person, store and board colours.
        if (isOpen) FlowRow(Modifier.padding(start = 54.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CAL_COLORS.forEach { hex ->
                val on = c.color.equals(hex, ignoreCase = true)
                Box(Modifier.size(48.dp).clip(CircleShape).background(hexColor(hex))
                    .border(3.dp, if (on) HB.text else Color.Transparent, CircleShape)
                    .clickable { open = null; if (!on) vm.setCalendarColor(c, hex) })
            }
            CustomColorSwatch(c.color ?: CAL_COLORS.first(), CAL_COLORS) { hex -> open = null; if (!hex.equals(c.color, ignoreCase = true)) vm.setCalendarColor(c, hex) }
        }
    }
    Text("Which calendars show is saved on this device. Tap a colour to change it; colours are saved in Nextcloud, so they " +
        "match the Nextcloud Calendar app and every device signed in to your account.", color = HB.faint, fontSize = 13.sp,
        modifier = Modifier.padding(top = 8.dp))
}

/**
 * An event's own color: "Calendar" (no color of its own, so it follows its calendar), or the same swatches and
 * custom color as a person's color (Settings → People).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventColorChoices(selected: String?, calendarColor: String?, onPick: (String?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val none = selected == null
        Row(
            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                .border(if (none) 3.dp else 1.dp, if (none) HB.text else HB.line, androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                .clickable { onPick(null) }.padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(hexColor(calendarColor, HB.calendar)))
            Text("Calendar", fontSize = 16.sp)
        }
        // Exactly the person color picker (MemberDialog).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.widthIn(max = 420.dp)) {
            HB.swatches.forEach { c ->
                Box(Modifier.size(48.dp).clip(CircleShape).background(hexColor(c))
                    .border(3.dp, if (c.equals(selected, ignoreCase = true)) HB.text else Color.Transparent, CircleShape)
                    .clickable { onPick(c) })
            }
            CustomColorSwatch(selected ?: HB.swatches.first(), HB.swatches) { onPick(it) }
        }
    }
}
