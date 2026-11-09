package org.rothweiler.homeboard.ui

import android.app.Activity
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.core.MedExport
import org.rothweiler.homeboard.core.MedExportOptions
import java.time.LocalDate

private enum class ExportRange(val label: String) { WEEK("Last 7 days"), MONTH30("Last 30 days"), THIS_MONTH("This month"), LAST_MONTH("Last month"), CUSTOM("Custom") }

private fun rangeDates(r: ExportRange, t: LocalDate): Pair<LocalDate, LocalDate> = when (r) {
    ExportRange.WEEK -> t.minusDays(6) to t
    ExportRange.MONTH30 -> t.minusDays(29) to t
    ExportRange.THIS_MONTH -> t.withDayOfMonth(1) to t
    else -> t.withDayOfMonth(1).minusMonths(1) to t.withDayOfMonth(1).minusDays(1)
}

/** Export the medications given, as a printable page (print or save as PDF) or a spreadsheet (CSV). Matches the web app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MedExportDialog(vm: HomeViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val t = vm.now.toLocalDate()
    var range by remember { mutableStateOf(ExportRange.WEEK) }
    var from by remember { mutableStateOf(t.minusDays(6)) }
    var to by remember { mutableStateOf(t) }
    var who by remember { mutableStateOf<String?>(null) }
    var scheduled by remember { mutableStateOf(true) }
    var asNeeded by remember { mutableStateOf(true) }
    var missed by remember { mutableStateOf(false) }
    var csv by remember { mutableStateOf(false) }
    var pendingCsv by remember { mutableStateOf<String?>(null) }
    val o = MedExportOptions(from, to, who, scheduled, asNeeded, missed)
    val datesOk = !from.isAfter(to)
    val rows = if (datesOk) MedExport.rows(vm.house, o, vm.now) else emptyList()
    val ok = datesOk && (scheduled || asNeeded)
    // The dialog stays open while the "save as" screen is up, so its result comes back here.
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val text = pendingCsv
        if (uri != null && text != null) {
            val saved = runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null }.getOrDefault(false)
            vm.message = if (saved) "Spreadsheet saved" else "Couldn't save the spreadsheet."
        }
        pendingCsv = null
        if (uri != null) onClose()
    }
    fun pick(r: ExportRange) { range = r; if (r != ExportRange.CUSTOM) rangeDates(r, t).let { (f, e) -> from = f; to = e } }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Export medications given") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FieldLabel("Dates")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportRange.entries.forEach { r -> ChipButton(r.label, on = range == r, color = HB.meds) { pick(r) } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateField("From", from, Modifier.weight(1f)) { d -> if (d != null) { from = d; range = ExportRange.CUSTOM } }
                    DateField("To", to, Modifier.weight(1f)) { d -> if (d != null) { to = d; range = ExportRange.CUSTOM } }
                }
                if (vm.house.members.isNotEmpty()) {
                    FieldLabel("Who")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChipButton("Everyone", on = who == null, color = HB.meds) { who = null }
                        vm.house.members.forEach { m -> ChipButton(m.name, on = who == m.id, color = hexColor(m.color)) { who = m.id } }
                    }
                }
                FieldLabel("Include")
                SwitchRow("Scheduled medications", scheduled) { scheduled = it }
                SwitchRow("As-needed doses", asNeeded) { asNeeded = it }
                SwitchRow("Skipped and missed doses", missed) { missed = it }
                FieldLabel("Format")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipButton("Printable / PDF", on = !csv, color = HB.meds) { csv = false }
                    ChipButton("Spreadsheet (CSV)", on = csv, color = HB.meds) { csv = true }
                }
                Text(if (!datesOk) "The \"From\" date has to be on or before the \"To\" date."
                    else "${rows.size} ${if (rows.size == 1) "dose" else "doses"} for ${MedExport.who(vm.house, o)}, ${MedExport.rangeText(from, to)}",
                    color = if (datesOk) HB.muted else HB.bad, fontSize = 15.sp)
                Text("HomeBoard keeps a year of medication history.", color = HB.faint, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = {
                if (csv) {
                    pendingCsv = MedExport.csv(rows)
                    saver.launch(MedExport.fileName(vm.house, o) + ".csv")
                } else {
                    printHtml(ctx, "Medications given – ${MedExport.who(vm.house, o)}", MedExport.html(vm.house, o, rows, vm.now))
                    onClose()
                }
            }) { Text("Export") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun SwitchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 16.sp)
        Switch(on, onChange)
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
