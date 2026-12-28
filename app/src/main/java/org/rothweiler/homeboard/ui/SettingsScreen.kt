package org.rothweiler.homeboard.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.Member
import org.rothweiler.homeboard.data.Repo
import org.rothweiler.homeboard.meds.Notifier
import java.time.LocalTime

@Composable
private fun ToggleRow(title: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 18.sp)
            if (sub != null) Text(sub, color = HB.muted, fontSize = 14.sp)
        }
        Switch(checked, onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: HomeViewModel, wide: Boolean, onWallModeChanged: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = Repo.prefs
    @Suppress("UNUSED_VARIABLE") val v = vm.settingsVersion   // re-read prefs when they change
    var editingMember by remember { mutableStateOf<Member?>(null) }
    var addingMember by remember { mutableStateOf(false) }
    var folder by remember { mutableStateOf(prefs.houseFolder) }
    var deviceName by remember { mutableStateOf(prefs.deviceName) }
    var confirmSignOut by remember { mutableStateOf(false) }

    val household: @Composable () -> Unit = {
        Section("Household", tint = HB.meds, action = { TextButton(onClick = { addingMember = true }) { Text("+ Person", color = HB.accent) } }) {
            if (vm.house.members.isEmpty()) Empty("Add the people in your home to color-code tasks and medications.")
            vm.house.members.forEachIndexed { i, m ->
                if (i > 0) Divider()
                ListRow(onClick = { editingMember = m }) {
                    Dot(hexColor(m.color), 24)
                    Text(m.name, fontSize = 19.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }

    val device: @Composable () -> Unit = {
        Section("This device", tint = HB.today) {
            Text("Display size", fontSize = 18.sp, modifier = Modifier.padding(top = 4.dp))
            Text("Makes everything smaller on this device: text, buttons and spacing.", color = HB.muted, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)) {
                listOf("large" to "Large", "medium" to "Medium", "small" to "Small").forEach { (k, l) ->
                    ChipButton(l, on = vm.displaySize == k, color = HB.today) { vm.chooseDisplaySize(k) }
                }
            }
            Divider()
            ToggleRow("Wall display mode",
                "Keeps the screen on, shows full-screen medication alerts for everyone with a chime, and dims at night.",
                prefs.wallMode) { prefs.wallMode = it; vm.settingsChanged(); onWallModeChanged() }
            Divider()
            if (!prefs.wallMode) {
                Text("Medication reminders on this phone for:", fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp))
                if (vm.house.members.isEmpty()) Text("Add people under Household first.", color = HB.faint)
                vm.house.members.forEach { m ->
                    Row(Modifier.fillMaxWidth().clickable {
                        prefs.remindMembers = if (m.id in prefs.remindMembers) prefs.remindMembers - m.id else prefs.remindMembers + m.id
                        vm.settingsChanged()
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(m.id in prefs.remindMembers, null)
                        Dot(hexColor(m.color)); Text("  ${m.name}", fontSize = 17.sp)
                    }
                }
            } else {
                ToggleRow("Dim at night", "${fmtSlot(prefs.nightStart)} – ${fmtSlot(prefs.nightEnd)}. Tap the screen to wake it.", prefs.nightDim) {
                    prefs.nightDim = it; vm.settingsChanged()
                }
                if (prefs.nightDim) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeField("Dim from", LocalTime.parse(prefs.nightStart), Modifier.weight(1f)) { prefs.nightStart = it.toString().take(5); vm.settingsChanged() }
                    TimeField("Until", LocalTime.parse(prefs.nightEnd), Modifier.weight(1f)) { prefs.nightEnd = it.toString().take(5); vm.settingsChanged() }
                }
            }
            Divider()
            val canNotify = Notifier.canNotify(ctx)
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Notifications", fontSize = 18.sp)
                    Text(if (canNotify) "Allowed" else "Turned off — reminders can't appear", color = if (canNotify) HB.good else HB.bad, fontSize = 14.sp)
                }
                TextButton(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Open settings", color = HB.accent) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && prefs.wallMode) {
                val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
                if (!nm.canUseFullScreenIntent()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Allow full-screen alerts so reminders can wake the screen.", color = HB.warn, modifier = Modifier.weight(1f), fontSize = 14.sp)
                    TextButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Allow", color = HB.accent) }
                }
            }
            Divider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                OutlinedTextField(deviceName, { deviceName = it }, label = { Text("Device name (shown in the dose log)") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(enabled = deviceName.isNotBlank() && deviceName != prefs.deviceName, onClick = { prefs.deviceName = deviceName.trim(); vm.settingsChanged() }) {
                    Text("Save")
                }
            }
        }
    }

    val calendars: @Composable () -> Unit = {
        Section("Calendars to show", tint = HB.calendar) {
            FirstDayPicker("Month view starts on", prefs.monthFirstDay) { vm.setFirstDay(true, it) }
            FirstDayPicker("Week view starts on", prefs.weekFirstDay) { vm.setFirstDay(false, it) }
            Text("Week views include the calendar week and the Meals plan. Saved on this device.", color = HB.faint, fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 8.dp))
            Divider()
            CalendarRows(vm)
        }
    }

    val lists: @Composable () -> Unit = {
        Section("Lists", tint = HB.grocery) {
            val taskCals = vm.calendars.filter { it.hasTasks }
            for (kind in ListKind.values()) {
                val current = vm.listCal(kind)
                Picker(if (kind == ListKind.TODO) "To-do list" else "Shopping list", listOf<org.rothweiler.homeboard.core.CalendarInfo?>(null) + taskCals,
                    current, { it?.name ?: "Choose a list…" }, leading = { c -> if (c != null) Dot(hexColor(c.color)) }) { c ->
                    if (c != null) vm.chooseList(kind, c) else vm.clearList(kind)
                }
            }
            if (vm.listsShared()) Text("To-Do and Shopping use the same list, so they show the same items. Pick a different one for one of them.",
                color = HB.bad, fontSize = 14.sp)
            Text("To create a new list, pick \"Choose a list…\", then open To-Do or Shopping.", color = HB.faint, fontSize = 13.sp)
            val evCals = vm.calendars.filter { it.hasEvents && !it.readOnly }
            Picker("Dinner plan calendar", listOf<org.rothweiler.homeboard.core.CalendarInfo?>(null) + evCals, vm.mealsCal(),
                { it?.name ?: "Not set up (Meals tab)" }, leading = { c -> if (c != null) Dot(hexColor(c.color)) }) { c -> if (c != null) vm.chooseMealsCalendar(c) }
            Text("Shared data folder in Nextcloud (holds people, medications and the dose log):", color = HB.muted, fontSize = 14.sp,
                modifier = Modifier.padding(top = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(folder, { folder = it }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(enabled = folder.isNotBlank() && folder.trim('/') != prefs.houseFolder, onClick = { vm.changeFolder(folder) }) { Text("Use") }
            }
        }
    }

    val tabs: @Composable () -> Unit = {
        Section("Tabs", tint = HB.settings) {
            listOf(
                Triple(Screen.WEATHER, "weather", "7-day forecast, and a weather card on Today"),
                Triple(Screen.TODO, "todo", ""), Triple(Screen.GROCERY, "shopping", ""),
                Triple(Screen.MEALS, "meals", "Recipes come from the Cookbook app in Nextcloud"),
                Triple(Screen.CHORES, "chores", "Chore charts with optional stars for kids"),
                Triple(Screen.BOARD, "board", "A family whiteboard for notes and drawings"), Triple(Screen.MEDS, "meds", ""),
            ).forEachIndexed { i, (sc, key, sub) ->
                if (i > 0) Divider()
                Row(Modifier.fillMaxWidth().clickable { vm.setTabVisible(key, !vm.tabVisible(key)) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(sc.icon), null, Modifier.size(30.dp),
                        tint = if (sc.tinted) sc.color else Color.Unspecified)
                    Column(Modifier.weight(1f)) {
                        Text(sc.label, fontSize = 18.sp)
                        if (sub.isNotEmpty()) Text(sub, color = HB.muted, fontSize = 14.sp)
                    }
                    Switch(vm.tabVisible(key), { vm.setTabVisible(key, it) })
                }
            }
            Text("Today, Calendar and Settings are always shown. This is saved for the whole household.",
                color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }

    val weather: @Composable () -> Unit = {
        if (vm.tabVisible("weather")) WeatherSettings(vm)
    }

    val trash: @Composable () -> Unit = {
        val plan = vm.house.trash
        Section("Trash & recycling", tint = HB.settings) {
            PickupEditor("Trash", org.rothweiler.homeboard.R.drawable.ic_trash, HB.settings, plan.trash) { vm.saveTrash(plan.copy(trash = it)) }
            Divider()
            PickupEditor("Recycling", org.rothweiler.homeboard.R.drawable.ic_recycle, HB.today, plan.recycling) { vm.saveTrash(plan.copy(recycling = it)) }
            if (plan.configured) {
                Divider()
                ToggleRow("Remind the evening before", "Shows on Today from 5 PM the night before", plan.eveningBefore) { vm.saveTrash(plan.copy(eveningBefore = it)) }
                ToggleRow("Remind on pickup morning", "Until someone taps \"Bins are out\"", plan.morning) { vm.saveTrash(plan.copy(morning = it)) }
                val d = vm.thisWeeksRegularPickup()
                if (d != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Holiday this week?", fontSize = 18.sp)
                        Text(if (d in plan.delayed) "Pickup moved to ${fmtDate(d.plusDays(1), "EEEE")}" else "Usual pickup: ${fmtDate(d, "EEEE, MMM d")}",
                            color = HB.muted, fontSize = 14.sp)
                    }
                    PlainButton(if (d in plan.delayed) "Undo delay" else "Delay a day") { vm.toggleDelay() }
                }
                plan.nextPickup(java.time.LocalDate.now())?.let { n ->
                    val b = plan.binsOn(n)
                    Text("Next pickup: ${fmtDate(n, "EEEE, MMM d")} · ${listOfNotNull(if (b.trash) "trash" else null, if (b.recycling) "recycling" else null).joinToString(" & ")}",
                        color = HB.faint, fontSize = 13.sp)
                }
            }
        }
    }

    val account: @Composable () -> Unit = {
        Section("Nextcloud", tint = HB.settings) {
            Text(prefs.server ?: "", fontSize = 17.sp)
            Text("Signed in as ${prefs.login}", color = HB.muted)
            Text(vm.lastSync?.let { "Last synced ${fmtTime(it.toLocalTime())}" } ?: "Not synced yet", color = HB.muted)
            vm.problem?.let { Text(it, color = HB.bad) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                PlainButton("Sync now") { vm.refresh(force = true) }
                PlainButton("Sign out", color = HB.bad) { confirmSignOut = true }
            }
            Text("HomeBoard ${appVersion(ctx)}", color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenTitle("Settings")
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { household(); tabs(); device(); if (prefs.wallMode) PhotoSaverSettings(vm) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { weather(); trash(); calendars(); lists(); account(); DevicesCard(vm, wide) }
        } else {
            household(); tabs(); weather(); trash(); device(); if (prefs.wallMode) PhotoSaverSettings(vm); calendars(); lists(); account(); DevicesCard(vm, wide)
        }
    }

    if (addingMember) MemberDialog(vm, null) { addingMember = false }
    editingMember?.let { m -> MemberDialog(vm, m) { editingMember = null } }
    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { Text("Sign out?") },
        text = { Text("This device stops syncing and showing reminders. Nothing is deleted from Nextcloud.") },
        confirmButton = { TextButton(onClick = { confirmSignOut = false; vm.signOut() }) { Text("Sign out", color = HB.bad) } },
        dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
    )
}

private fun appVersion(ctx: android.content.Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberDialog(vm: HomeViewModel, m: Member?, onClose: () -> Unit) {
    var name by remember { mutableStateOf(m?.name ?: "") }
    var color by remember { mutableStateOf(m?.color ?: HB.swatches[vm.house.members.size % HB.swatches.size]) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (m == null) "Add person" else "Edit person") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Tasks are tagged with this name in Nextcloud Tasks.", color = HB.faint, fontSize = 13.sp)
                FieldLabel("Color")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.widthIn(max = 420.dp)) {
                    HB.swatches.forEach { c ->
                        Box(Modifier.size(48.dp).clip(CircleShape).background(hexColor(c))
                            .border(3.dp, if (c == color) HB.text else Color.Transparent, CircleShape)
                            .clickable { color = c })
                    }
                    CustomColorSwatch(color, HB.swatches) { color = it }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                vm.saveMember(Member(m?.id ?: House.newId(), name.trim(), color)); onClose()
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (m != null) ConfirmButton("Remove") { vm.deleteMember(m); onClose() }
                TextButton(onClick = onClose) { Text("Cancel") }
            }
        },
    )
}

/** The first date on or after [from] that falls on ISO weekday [wd]. */
private fun nextOn(wd: Int, from: java.time.LocalDate): java.time.LocalDate {
    var d = from
    while (d.dayOfWeek.value != wd) d = d.plusDays(1)
    return d
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickupEditor(label: String, icon: Int, color: Color, p: org.rothweiler.homeboard.core.Pickup?, set: (org.rothweiler.homeboard.core.Pickup?) -> Unit) {
    val week = listOf(7 to "Sun", 1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(icon), null, Modifier.size(30.dp))
        Text(label, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (p != null) TextButton(onClick = { set(null) }) { Text("None", color = HB.muted) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        week.forEach { (n, l) ->
            ChipButton(l, on = p?.weekday == n, color = color) {
                set((p ?: org.rothweiler.homeboard.core.Pickup(n, false, null)).copy(weekday = n,
                    anchor = p?.anchor?.let { a -> nextOn(n, a) } ?: if (p?.everyOther == true) nextOn(n, java.time.LocalDate.now()) else null))
            }
        }
    }
    if (p != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
            ChipButton("Every week", on = !p.everyOther, color = color) { set(p.copy(everyOther = false)) }
            ChipButton("Every other week", on = p.everyOther, color = color) {
                set(p.copy(everyOther = true, anchor = p.anchor ?: nextOn(p.weekday, java.time.LocalDate.now())))
            }
        }
        if (p.everyOther) DateField("A pickup date (so it knows which weeks)", p.anchor) { d ->
            if (d != null) set(p.copy(anchor = d, weekday = d.dayOfWeek.value))
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirstDayPicker(label: String, current: Int, onPick: (Int) -> Unit) {
    Text(label, fontSize = 17.sp, modifier = Modifier.padding(top = 6.dp, bottom = 6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
        listOf(7 to "Sunday", 1 to "Monday").forEach { (d, l) ->
            ChipButton(l, on = current == d, color = HB.calendar) { onPick(d) }
        }
    }
}

/** Settings → Weather: the household's place (search by ZIP or town) and this device's Today card style. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeatherSettings(vm: HomeViewModel) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<org.rothweiler.homeboard.core.WeatherPlace>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val place = vm.weatherPlace()
    fun search() {
        if (query.isBlank() || busy) return
        busy = true; error = null; found = null
        scope.launch {
            try {
                val r = vm.searchPlaces(query)
                found = r
                if (r.isEmpty()) error = "No places found. Try a ZIP code or \"Town, ST\"."
            } catch (e: Exception) {
                error = e.message ?: "Couldn't search."
            } finally { busy = false }
        }
    }
    Section("Weather", tint = HB.weather) {
        val zip = place.query?.takeIf { it.matches(Regex("\\d{5}")) }?.let { " ($it)" } ?: ""
        Text("Forecast for ${place.name}$zip", fontSize = 18.sp)
        Text("Shared by the whole household." + if (vm.house.weather == null) " This is the starting place." else "", color = HB.muted, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(query, { query = it }, label = { Text("ZIP code or town") }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }))
            PlainButton(if (busy) "Searching…" else "Search") { search() }
        }
        error?.let { Text(it, color = HB.bad, modifier = Modifier.padding(top = 6.dp)) }
        found?.forEach { p ->
            Row(Modifier.fillMaxWidth().clickable { vm.setWeatherPlace(p); found = null; query = "" }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Text("Use", color = HB.weather, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
            Divider()
        }
        Text("Weather card on Today", fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
        Text("Saved on this device.", color = HB.muted, fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf("full" to "Full", "compact" to "Compact").forEach { (k, l) ->
                ChipButton(l, on = vm.weatherCard == k, color = HB.weather) { vm.chooseWeatherCard(k) }
            }
        }
    }
}

/** Every copy of HomeBoard that has checked in: online or when last seen, and its version. Matches the web app. */
@Composable
private fun DevicesCard(vm: HomeViewModel, wide: Boolean) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) { vm.loadDevices(); kotlinx.coroutines.delay(60_000) }
    }
    var confirm by remember { mutableStateOf<org.rothweiler.homeboard.core.DeviceInfo?>(null) }
    val D = org.rothweiler.homeboard.core.Devices
    val list = D.visible(vm.devices ?: emptyList(), vm.now)
    val newest = D.newest(list)
    val myId = Repo.prefs.deviceId
    Section("Devices", tint = HB.settings, action = {
        newest?.let { Text("Newest: ${D.short(it)}", color = HB.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    }) {
        if (vm.devices == null && vm.devicesProblem == null) Text("Loading…", color = HB.muted)
        vm.devicesProblem?.let { Text(it, color = HB.bad) }
        list.forEachIndexed { i, d ->
            if (i > 0) Divider()
            val hint = D.updateHint(d, newest)
            val me = d.id == myId
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (wide) Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(HB.panel2), contentAlignment = Alignment.Center) {
                    Text(when (d.kind) { "tablet" -> "🖥️"; "computer" -> "💻"; else -> "📱" }, fontSize = 20.sp)
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (me) Text("THIS DEVICE", color = HB.muted, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                            modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(6.dp)).background(HB.panel2).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (D.online(d, vm.now)) HB.good else HB.faint, 9)
                        Text("  " + listOf(D.lastSeenText(d, vm.now), if (d.platform == "android") "Android" else "Web app", d.user)
                            .filter { it.isNotEmpty() }.joinToString(" · "), color = HB.muted, fontSize = 14.sp)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(D.short(d.version), color = if (hint != null) HB.warn else HB.good, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(hint ?: "Up to date", color = if (hint != null) HB.warn else HB.good, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                if (!me) TextButton(onClick = { confirm = d }) { Text("✕", color = HB.faint, fontSize = 18.sp) }
            }
        }
        Text("Online = checked in within the last 20 minutes. Names come from each device's Settings. Devices not seen for 60 days drop off.",
            color = HB.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    }
    confirm?.let { d ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Remove ${d.name}?") },
            text = { Text("It's only taken off this list. If it opens HomeBoard again, it comes back.") },
            confirmButton = { TextButton(onClick = { confirm = null; vm.removeDevice(d) }) { Text("Remove", color = HB.bad) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
