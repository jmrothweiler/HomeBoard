package org.rothweiler.homeboard.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
            val evCals = vm.calendars.filter { it.hasEvents }
            if (evCals.isEmpty()) Empty("Loading…")
            evCals.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { vm.setCalendarVisible(c, !vm.isCalendarVisible(c)) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(vm.isCalendarVisible(c), null)
                    Dot(hexColor(c.color)); Text("  ${c.name}", fontSize = 17.sp, modifier = Modifier.weight(1f))
                    if (c.readOnly) Text("read only", color = HB.faint, fontSize = 14.sp)
                }
            }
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
            Text("To create a new list, pick \"Choose a list…\", then open To-Do or Shopping.", color = HB.faint, fontSize = 13.sp)
            Text("Shared data folder in Nextcloud (holds people, medications and the dose log):", color = HB.muted, fontSize = 14.sp,
                modifier = Modifier.padding(top = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(folder, { folder = it }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(enabled = folder.isNotBlank() && folder.trim('/') != prefs.houseFolder, onClick = { vm.changeFolder(folder) }) { Text("Use") }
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
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { household(); device() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { calendars(); lists(); account() }
        } else {
            household(); device(); calendars(); lists(); account()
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
