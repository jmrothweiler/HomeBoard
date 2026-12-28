package org.rothweiler.homeboard.ui

import android.app.Activity
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.MedExport
import org.rothweiler.homeboard.core.MedExportOptions
import org.rothweiler.homeboard.core.MedExportRow
import java.time.LocalDate

private enum class HistoryRange(val label: String) { WEEK("Last 7 days"), MONTH30("Last 30 days"), THIS_MONTH("This month"), LAST_MONTH("Last month"), CUSTOM("Custom") }

private fun rangeDates(r: HistoryRange, t: LocalDate): Pair<LocalDate, LocalDate> = when (r) {
    HistoryRange.WEEK -> t.minusDays(6) to t
    HistoryRange.MONTH30 -> t.minusDays(29) to t
    HistoryRange.THIS_MONTH -> t.withDayOfMonth(1) to t
    else -> t.withDayOfMonth(1).minusMonths(1) to t.withDayOfMonth(1).minusDays(1)
}

/**
 * The medications given, shown as a page, with Save (PDF or spreadsheet) and Print. Replaces the old Export dialog.
 * Phones show cards grouped by day; tablets show the same table as the printout. Matches the web app.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedHistoryScreen(vm: HomeViewModel, wide: Boolean, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val t = vm.now.toLocalDate()
    var range by remember { mutableStateOf(HistoryRange.WEEK) }
    var from by remember { mutableStateOf(t.minusDays(6)) }
    var to by remember { mutableStateOf(t) }
    var who by remember { mutableStateOf<String?>(null) }
    var scheduled by remember { mutableStateOf(true) }
    var asNeeded by remember { mutableStateOf(true) }
    var missed by remember { mutableStateOf(false) }
    var newestFirst by remember { mutableStateOf(true) }
    var saveMenu by remember { mutableStateOf(false) }
    var pendingCsv by remember { mutableStateOf<String?>(null) }
    val o = MedExportOptions(from, to, who, scheduled, asNeeded, missed, newestFirst)
    val datesOk = !from.isAfter(to)
    val ok = datesOk && (scheduled || asNeeded)
    val rows = if (ok) MedExport.rows(vm.house, o, vm.now) else emptyList()
    val title = "Medications given – ${MedExport.who(vm.house, o)}"
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val text = pendingCsv
        if (uri != null && text != null) {
            val saved = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
            vm.message = if (saved) "Spreadsheet saved" else "Couldn't save the spreadsheet."
        }
        pendingCsv = null
    }
    fun pick(r: HistoryRange) { range = r; if (r != HistoryRange.CUSTOM) rangeDates(r, t).let { (f, e) -> from = f; to = e } }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Medications", tint = HB.meds) }
            Text(if (wide) "Medication history" else "History", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            Box {
                PlainButton("Save ▾", color = HB.meds) { if (ok) saveMenu = true }
                DropdownMenu(saveMenu, onDismissRequest = { saveMenu = false }) {
                    DropdownMenuItem(
                        text = { Column { Text("Save as PDF"); Text("Pick \"Save as PDF\" as the printer", color = HB.muted, fontSize = 13.sp) } },
                        onClick = { saveMenu = false; printHtml(ctx, title, MedExport.html(vm.house, o, rows, vm.now)) },
                    )
                    DropdownMenuItem(
                        text = { Column { Text("Save as spreadsheet"); Text("CSV, opens in Excel", color = HB.muted, fontSize = 13.sp) } },
                        onClick = { saveMenu = false; pendingCsv = MedExport.csv(rows); saver.launch(MedExport.fileName(vm.house, o) + ".csv") },
                    )
                }
            }
            PrimaryButton("Print", enabled = ok) { printHtml(ctx, title, MedExport.html(vm.house, o, rows, vm.now)) }
        }

        // One row of compact dropdowns (two on a phone), like the web app.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterMenu(range.label) { close ->
                HistoryRange.entries.forEach { r -> DropdownMenuItem(text = { Text(r.label, fontWeight = if (r == range) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { close(); pick(r) }) }
            }
            if (vm.house.members.isNotEmpty()) FilterMenu(MedExport.who(vm.house, o), dot = who?.let { vm.house.member(it)?.color?.let { c -> hexColor(c) } }) { close ->
                DropdownMenuItem(text = { Text("Everyone", fontWeight = if (who == null) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { Dot(HB.meds, 10) }, onClick = { close(); who = null })
                vm.house.members.forEach { m -> DropdownMenuItem(text = { Text(m.name, fontWeight = if (who == m.id) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { Dot(hexColor(m.color), 10) }, onClick = { close(); who = m.id }) }
            }
            val include = listOfNotNull(if (scheduled) "Scheduled" else null, if (asNeeded) "As needed" else null, if (missed) "Skipped & missed" else null)
                .joinToString(", ").ifEmpty { "Nothing" }
            FilterMenu(include) { _ ->
                // Stays open so more than one can be ticked.
                listOf(Triple("Scheduled", scheduled) { v: Boolean -> scheduled = v }, Triple("As needed", asNeeded) { v: Boolean -> asNeeded = v },
                    Triple("Skipped & missed", missed) { v: Boolean -> missed = v }).forEach { (label, on, set) ->
                    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Checkbox(on, onCheckedChange = null) }, onClick = { set(!on) })
                }
            }
            FilterButton(if (newestFirst) "↓ Newest" + (if (wide) " first" else "") else "↑ Oldest" + (if (wide) " first" else "")) { newestFirst = !newestFirst }
        }
        if (range == HistoryRange.CUSTOM) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateField("From", from, Modifier.weight(1f)) { d -> if (d != null) from = d }
            DateField("To", to, Modifier.weight(1f)) { d -> if (d != null) to = d }
        }

        Text(when {
            !datesOk -> "The \"From\" date has to be on or before the \"To\" date."
            !ok -> "Choose Scheduled, As needed or both."
            else -> "${rows.size} ${if (rows.size == 1) "dose" else "doses"} · ${MedExport.who(vm.house, o)} · ${MedExport.rangeText(from, to)}"
        }, color = if (datesOk) HB.muted else HB.bad, fontSize = 15.sp)

        if (ok && rows.isEmpty()) Empty("No doses in these dates.")
        val days = rows.groupBy { it.at.toLocalDate() }   // keeps the rows' order
        if (rows.isNotEmpty()) {
            if (wide) HistoryTable(vm, days, everyone = who == null, withStatus = missed)
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                days.forEach { (d, rs) ->
                    Text(fmtDate(d), color = HB.muted, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                    rs.forEach { r -> HistoryCard(vm, r) }
                }
            }
        }
        Text("HomeBoard keeps a year of medication history.", color = HB.faint, fontSize = 13.sp)
    }
}

/** A compact outlined button in the meds color. */
@Composable
private fun FilterButton(text: String, dot: Color? = null, caret: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.heightIn(min = 44.dp).clip(shape).background(HB.panel).border(2.dp, HB.meds, shape).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dot != null) Dot(dot, 10)
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = HB.text)
        if (caret) Icon(Icons.Filled.ArrowDropDown, null, tint = HB.muted)
    }
}

/** A [FilterButton] that opens a menu; the menu gets a function that closes it. */
@Composable
private fun FilterMenu(text: String, dot: Color? = null, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterButton(text, dot, caret = true) { open = true }
        DropdownMenu(open, onDismissRequest = { open = false }) { items { open = false } }
    }
}

@Composable
private fun StatusText(r: MedExportRow) {
    if (r.status != "Given") Text(r.status, color = if (r.status == "Missed") HB.bad else HB.warn, fontWeight = FontWeight.Bold, fontSize = 13.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryCard(vm: HomeViewModel, r: MedExportRow) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(HB.panel).border(1.dp, HB.line, shape).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(fmtTime(r.at.toLocalTime()), color = HB.muted, fontSize = 15.sp, modifier = Modifier.width(76.dp))
        Dot(vm.house.member(r.memberId)?.let { hexColor(it.color) } ?: HB.faint, 10)
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                Text(r.medicine, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                if (r.asNeeded) Text("AS NEEDED", color = HB.meds, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
                StatusText(r)
            }
            val sub = listOfNotNull(r.person.ifBlank { null }, r.amount, r.note, r.by?.let { "by $it" }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, color = HB.muted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun HistoryTable(vm: HomeViewModel, days: Map<LocalDate, List<MedExportRow>>, everyone: Boolean, withStatus: Boolean) {
    Section("Doses", tint = HB.meds) {
        @Composable fun RowScope.cell(text: String?, w: Float, color: Color = HB.text, bold: Boolean = false, size: Int = 16) =
            Text(text.orEmpty(), Modifier.weight(w).padding(end = 8.dp), color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Row(Modifier.padding(vertical = 6.dp)) {
            cell("Time", 1f, HB.muted, true, 13)
            if (everyone) cell("Person", 1f, HB.muted, true, 13)
            cell("Medicine", 1.8f, HB.muted, true, 13); cell("Amount", 1f, HB.muted, true, 13); cell("Type", 1f, HB.muted, true, 13)
            if (withStatus) cell("Status", 0.9f, HB.muted, true, 13)
            cell("Note", 1.4f, HB.muted, true, 13); cell("Given by", 1.2f, HB.muted, true, 13)
        }
        days.forEach { (d, rs) ->
            Box(Modifier.fillMaxWidth().background(HB.panel2).padding(horizontal = 6.dp, vertical = 7.dp)) {
                Text(fmtDate(d), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            rs.forEachIndexed { i, r ->
                if (i > 0) Divider()
                Row(Modifier.padding(vertical = 9.dp, horizontal = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    cell(fmtTime(r.at.toLocalTime()), 1f)
                    if (everyone) cell(r.person, 1f)
                    cell(r.medicine, 1.8f); cell(r.amount, 1f)
                    if (r.asNeeded) cell("As needed", 1f, HB.meds, true, 14) else cell("Scheduled", 1f)
                    if (withStatus) cell(r.status, 0.9f, when (r.status) { "Missed" -> HB.bad; "Skipped" -> HB.warn; else -> HB.text }, r.status != "Given")
                    cell(r.note, 1.4f); cell(r.by, 1.2f)
                }
            }
        }
    }
}

// WebViews waiting to print; held so they aren't garbage-collected before the print screen takes over.
private val printing = mutableListOf<WebView>()

/** Opens Android's print screen for a page; "Save as PDF" is one of its printers. */
fun printHtml(ctx: Context, title: String, html: String) {
    val activity = ctx as? Activity ?: return
    val wv = WebView(activity)
    printing += wv
    wv.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            val pm = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print(title, view.createPrintDocumentAdapter(title), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.NA_LETTER).build())
            view.postDelayed({ printing.remove(view) }, 120_000)
        }
    }
    wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
}
