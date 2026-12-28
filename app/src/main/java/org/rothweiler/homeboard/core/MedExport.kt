package org.rothweiler.homeboard.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** What to put in an export of the medications given. [memberId] null = everyone. */
data class MedExportOptions(
    val from: LocalDate,
    val to: LocalDate,
    val memberId: String?,
    val scheduled: Boolean = true,
    val asNeeded: Boolean = true,
    val skippedAndMissed: Boolean = false,
    /** Newest dose first (true) or oldest first (false). */
    val newestFirst: Boolean = false,
)

/** One dose in an export. [status] is "Given", "Skipped" or "Missed"; [scheduledFor] is "HH:mm" for scheduled doses. */
data class MedExportRow(
    val at: LocalDateTime,
    val memberId: String?,
    val person: String,
    val medicine: String,
    val amount: String?,
    val asNeeded: Boolean,
    val status: String,
    val scheduledFor: String?,
    val note: String?,
    val by: String?,
)

/** The medications-given export: the rows, as a spreadsheet (CSV), or as a printable page (HTML). The web app matches it. */
object MedExport {
    /** How long medication history is kept in the house file (scheduled and as-needed), so exports can reach back a year. */
    const val KEEP_DAYS = 366L

    fun rows(h: House, o: MedExportOptions, now: LocalDateTime): List<MedExportRow> {
        val out = mutableListOf<MedExportRow>()
        fun person(id: String?) = h.member(id)?.name ?: ""
        fun inRange(d: LocalDate) = d >= o.from && d <= o.to
        // "Scheduled" is the scheduled doses given; "Missed" (skippedAndMissed) is the scheduled doses skipped or missed.
        if (o.scheduled || o.skippedAndMissed) {
            for ((k, lg) in h.log) {
                val parts = k.split("|")
                if (parts.size != 3) continue
                val day = runCatching { LocalDate.parse(parts[1]) }.getOrNull() ?: continue
                val slot = runCatching { LocalTime.parse(parts[2]) }.getOrNull() ?: continue
                if (!inRange(day)) continue
                val status = when (lg.state) { DoseState.TAKEN -> "Given"; DoseState.SKIPPED -> "Skipped"; else -> continue }
                if (if (status == "Given") !o.scheduled else !o.skippedAndMissed) continue
                val m = h.meds.firstOrNull { it.id == parts[0] }
                if (o.memberId != null && m?.memberId != o.memberId) continue
                out += MedExportRow(if (status == "Given") lg.at else day.atTime(slot), m?.memberId, person(m?.memberId),
                    m?.name ?: "Removed medicine", m?.dose, false, status, parts[2], null, lg.by)
            }
            if (o.skippedAndMissed) {
                var d = o.from
                while (d <= o.to && d <= now.toLocalDate()) {
                    Doses.forDay(h, d, now).filter { it.status == DoseStatus.MISSED && (o.memberId == null || it.med.memberId == o.memberId) }.forEach {
                        out += MedExportRow(it.at, it.med.memberId, person(it.med.memberId), it.med.name, it.med.dose, false, "Missed", it.slot, null, null)
                    }
                    d = d.plusDays(1)
                }
            }
        }
        if (o.asNeeded) {
            h.prnLog.filter { inRange(it.at.toLocalDate()) && (o.memberId == null || it.memberId == o.memberId) }.forEach {
                out += MedExportRow(it.at, it.memberId, person(it.memberId), it.name, it.amount, true, "Given", null, it.note, it.by)
            }
        }
        val sorted = out.sortedWith(compareBy({ it.at }, { it.person }, { it.medicine }))
        return if (o.newestFirst) sorted.reversed() else sorted
    }

    /** "Leo" / "Everyone" */
    fun who(h: House, o: MedExportOptions) = o.memberId?.let { h.member(it)?.name } ?: "Everyone"

    /** "Nov 1 – Nov 9, 2026" */
    fun rangeText(from: LocalDate, to: LocalDate): String {
        val md = DateTimeFormatter.ofPattern("MMM d")
        return if (from.year == to.year) "${from.format(md)} – ${to.format(md)}, ${to.year}"
        else "${from.format(md)}, ${from.year} – ${to.format(md)}, ${to.year}"
    }

    /** "homeboard-medications-leo-2026-11-01-to-2026-11-09" (no extension) */
    fun fileName(h: House, o: MedExportOptions) =
        "homeboard-medications-" + who(h, o).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') + "-${o.from}-to-${o.to}"

    // Spreadsheet cells: quote when needed, and stop a cell being read as a formula.
    private fun cell(v: String?): String {
        var s = v.orEmpty()
        if (s.isNotEmpty() && s[0] in "=+-@") s = "'$s"
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    /** One row per dose; starts with a byte-order mark so Excel reads it as UTF-8. */
    fun csv(rows: List<MedExportRow>): String {
        val sb = StringBuilder("﻿Date,Time,Person,Medicine,Amount,Type,Status,Scheduled for,Note,Given by\r\n")
        val hm = DateTimeFormatter.ofPattern("HH:mm")
        for (r in rows) {
            sb.append(listOf(r.at.toLocalDate().toString(), r.at.format(hm), r.person, r.medicine, r.amount,
                if (r.asNeeded) "As needed" else "Scheduled", r.status, r.scheduledFor, r.note, r.by).joinToString(",") { cell(it) }).append("\r\n")
        }
        return sb.toString()
    }

    private fun esc(s: String?) = s.orEmpty().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** A plain page grouped by day, for printing or saving as PDF. */
    fun html(h: House, o: MedExportOptions, rows: List<MedExportRow>, now: LocalDateTime): String {
        val everyone = o.memberId == null
        val withStatus = o.skippedAndMissed
        val kinds = listOfNotNull(if (o.scheduled) "scheduled" else null, if (o.asNeeded) "as-needed" else null,
            if (o.skippedAndMissed) "skipped and missed" else null).joinToString(", ")
        val time = DateTimeFormatter.ofPattern("h:mm a")
        val cols = 5 + (if (everyone) 1 else 0) + (if (withStatus) 1 else 0)
        val sb = StringBuilder()
        sb.append("""<!doctype html><html><head><meta charset="utf-8"><title>${esc("Medications given – " + who(h, o))}</title><style>
body{font-family:-apple-system,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;color:#111;margin:28px 32px;font-size:12.5px}
h1{font-size:20px;margin:0}.sub{color:#555;margin:4px 0 14px}
table{border-collapse:collapse;width:100%}th{text-align:left;border-bottom:2px solid #333;padding:5px 6px;font-size:11.5px}
td{border-bottom:1px solid #e3e3e3;padding:5px 6px;vertical-align:top}tr.day td{background:#f4f4f4;font-weight:700;border-bottom:1px solid #ccc}
tr{page-break-inside:avoid}.prn{color:#b4236b;font-weight:600}.Skipped{color:#a15c00;font-weight:600}.Missed{color:#c62828;font-weight:600}
@media print{body{margin:0}tr.day td{-webkit-print-color-adjust:exact;print-color-adjust:exact}}
</style></head><body>""")
        sb.append("<h1>Medications given — ${esc(who(h, o))}</h1>")
        sb.append("<div class=\"sub\">${esc(rangeText(o.from, o.to))} · ${esc(kinds)} · exported ${esc(now.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")))}</div>")
        if (rows.isEmpty()) {
            sb.append("<p>No doses in these dates.</p>")
        } else {
            sb.append("<table><tr><th style=\"width:70px\">Time</th>")
            if (everyone) sb.append("<th>Person</th>")
            sb.append("<th>Medicine</th><th>Amount</th><th>Type</th>")
            if (withStatus) sb.append("<th>Status</th>")
            sb.append("<th>Note</th><th>Given by</th></tr>")
            var day: LocalDate? = null
            for (r in rows) {
                val d = r.at.toLocalDate()
                if (d != day) {
                    day = d
                    sb.append("<tr class=\"day\"><td colspan=\"${cols + 1}\">${esc(d.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")))}</td></tr>")
                }
                sb.append("<tr><td>${esc(r.at.format(time))}</td>")
                if (everyone) sb.append("<td>${esc(r.person)}</td>")
                sb.append("<td>${esc(r.medicine)}</td><td>${esc(r.amount)}</td>")
                sb.append(if (r.asNeeded) "<td class=\"prn\">As needed</td>" else "<td>Scheduled</td>")
                if (withStatus) sb.append("<td class=\"${r.status}\">${esc(r.status)}</td>")
                sb.append("<td>${esc(r.note)}</td><td>${esc(r.by)}</td></tr>")
            }
            sb.append("</table>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }
}
