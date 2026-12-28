// The medications-given export: the rows, as a spreadsheet (CSV), or as a printable page (HTML).
// Matches the Android app's MedExport.
import { addDays, atTime, clock, hhmm, monthShort, dayOfMonth, ymd, type LocalDate, dayName, monthName } from './dates'
import { dosesForDay, memberById, type House } from './house'

/** What to put in an export. memberId null = everyone. */
export interface MedExportOptions {
  from: LocalDate; to: LocalDate; memberId: string | null
  scheduled: boolean; asNeeded: boolean; skippedAndMissed: boolean
  /** Newest dose first (true) or oldest first (false, the default). */
  newestFirst?: boolean
}

/** One dose. status is "Given", "Skipped" or "Missed"; scheduledFor is "HH:mm" for scheduled doses. */
export interface MedExportRow {
  at: Date; memberId: string | null; person: string; medicine: string; amount: string | null
  asNeeded: boolean; status: 'Given' | 'Skipped' | 'Missed'; scheduledFor: string | null; note: string | null; by: string | null
}

export function exportRows(h: House, o: MedExportOptions, now: Date): MedExportRow[] {
  const out: MedExportRow[] = []
  const person = (id: string | null) => memberById(h, id)?.name ?? ''
  const inRange = (d: LocalDate) => d >= o.from && d <= o.to
  // "Scheduled" is the scheduled doses given; "Missed" (skippedAndMissed) is the scheduled doses skipped or missed.
  if (o.scheduled || o.skippedAndMissed) {
    for (const [k, lg] of Object.entries(h.log)) {
      const [medId, day, slot] = k.split('|')
      if (!day || !slot || !inRange(day)) continue
      const status = lg.state === 'taken' ? 'Given' : lg.state === 'skipped' ? 'Skipped' : null
      if (!status || (status === 'Given' ? !o.scheduled : !o.skippedAndMissed)) continue
      const m = h.meds.find(x => x.id === medId)
      if (o.memberId != null && m?.memberId !== o.memberId) continue
      out.push({ at: status === 'Given' ? lg.at : atTime(day, slot), memberId: m?.memberId ?? null, person: person(m?.memberId ?? null),
        medicine: m?.name ?? 'Removed medicine', amount: m?.dose ?? null, asNeeded: false, status, scheduledFor: slot, note: null, by: lg.by })
    }
    if (o.skippedAndMissed) {
      for (let d = o.from; d <= o.to && d <= ymd(now); d = addDays(d, 1)) {
        for (const x of dosesForDay(h, d, now)) {
          if (x.status !== 'missed' || (o.memberId != null && x.med.memberId !== o.memberId)) continue
          out.push({ at: atTime(d, x.slot), memberId: x.med.memberId, person: person(x.med.memberId), medicine: x.med.name, amount: x.med.dose,
            asNeeded: false, status: 'Missed', scheduledFor: x.slot, note: null, by: null })
        }
      }
    }
  }
  if (o.asNeeded) {
    for (const d of h.prnLog) {
      if (!inRange(ymd(d.at)) || (o.memberId != null && d.memberId !== o.memberId)) continue
      out.push({ at: d.at, memberId: d.memberId, person: person(d.memberId), medicine: d.name, amount: d.amount, asNeeded: true,
        status: 'Given', scheduledFor: null, note: d.note, by: d.by })
    }
  }
  out.sort((a, b) => a.at.getTime() - b.at.getTime() || a.person.localeCompare(b.person) || a.medicine.localeCompare(b.medicine))
  return o.newestFirst ? out.reverse() : out
}

/** "Leo" / "Everyone" */
export const exportWho = (h: House, o: MedExportOptions) => (o.memberId ? memberById(h, o.memberId)?.name : null) ?? 'Everyone'

/** "Nov 1 – Nov 9, 2026" */
export function rangeText(from: LocalDate, to: LocalDate): string {
  const md = (d: LocalDate) => `${monthShort(d)} ${dayOfMonth(d)}`
  return from.slice(0, 4) === to.slice(0, 4) ? `${md(from)} – ${md(to)}, ${to.slice(0, 4)}` : `${md(from)}, ${from.slice(0, 4)} – ${md(to)}, ${to.slice(0, 4)}`
}

/** "homeboard-medications-leo-2026-11-01-to-2026-11-09" (no extension) */
export const exportFileName = (h: House, o: MedExportOptions) =>
  'homeboard-medications-' + exportWho(h, o).toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') + `-${o.from}-to-${o.to}`

// Spreadsheet cells: quote when needed, and stop a cell being read as a formula.
function cell(v: string | null): string {
  let s = v ?? ''
  if (s && '=+-@'.includes(s[0])) s = "'" + s
  return /[",\r\n]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s
}

/** One row per dose; starts with a byte-order mark so Excel reads it as UTF-8. */
export function exportCsv(rows: MedExportRow[]): string {
  let out = '﻿Date,Time,Person,Medicine,Amount,Type,Status,Scheduled for,Note,Given by\r\n'
  for (const r of rows) {
    out += [ymd(r.at), hhmm(r.at), r.person, r.medicine, r.amount, r.asNeeded ? 'As needed' : 'Scheduled', r.status, r.scheduledFor, r.note, r.by]
      .map(cell).join(',') + '\r\n'
  }
  return out
}

const esc = (s: string | null | undefined) => (s ?? '').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')

/** A plain page grouped by day, for printing or saving as PDF. */
export function exportHtml(h: House, o: MedExportOptions, rows: MedExportRow[], now: Date): string {
  const everyone = o.memberId == null
  const kinds = [o.scheduled && 'scheduled', o.asNeeded && 'as-needed', o.skippedAndMissed && 'skipped and missed'].filter(Boolean).join(', ')
  const cols = 6 + (everyone ? 1 : 0) + (o.skippedAndMissed ? 1 : 0)
  const today = ymd(now)
  let out = `<!doctype html><html><head><meta charset="utf-8"><title>${esc('Medications given – ' + exportWho(h, o))}</title><style>
body{font-family:-apple-system,"Segoe UI",Roboto,Helvetica,Arial,sans-serif;color:#111;margin:28px 32px;font-size:12.5px}
h1{font-size:20px;margin:0}.sub{color:#555;margin:4px 0 14px}
table{border-collapse:collapse;width:100%}th{text-align:left;border-bottom:2px solid #333;padding:5px 6px;font-size:11.5px}
td{border-bottom:1px solid #e3e3e3;padding:5px 6px;vertical-align:top}tr.day td{background:#f4f4f4;font-weight:700;border-bottom:1px solid #ccc}
tr{page-break-inside:avoid}.prn{color:#b4236b;font-weight:600}.Skipped{color:#a15c00;font-weight:600}.Missed{color:#c62828;font-weight:600}
@media print{body{margin:0}tr.day td{-webkit-print-color-adjust:exact;print-color-adjust:exact}}
</style></head><body>`
  out += `<h1>Medications given — ${esc(exportWho(h, o))}</h1>`
  out += `<div class="sub">${esc(rangeText(o.from, o.to))} · ${esc(kinds)} · exported ${esc(`${monthShort(today)} ${dayOfMonth(today)}, ${today.slice(0, 4)} ${clock(now)}`)}</div>`
  if (!rows.length) return out + '<p>No doses in these dates.</p></body></html>'
  out += '<table><tr><th style="width:70px">Time</th>' + (everyone ? '<th>Person</th>' : '') + '<th>Medicine</th><th>Amount</th><th>Type</th>' +
    (o.skippedAndMissed ? '<th>Status</th>' : '') + '<th>Note</th><th>Given by</th></tr>'
  let day = ''
  for (const r of rows) {
    const d = ymd(r.at)
    if (d !== day) { day = d; out += `<tr class="day"><td colspan="${cols}">${esc(`${dayName(d)}, ${monthName(d)} ${dayOfMonth(d)}`)}</td></tr>` }
    out += `<tr><td>${esc(clock(r.at))}</td>` + (everyone ? `<td>${esc(r.person)}</td>` : '') + `<td>${esc(r.medicine)}</td><td>${esc(r.amount)}</td>` +
      (r.asNeeded ? '<td class="prn">As needed</td>' : '<td>Scheduled</td>') + (o.skippedAndMissed ? `<td class="${r.status}">${esc(r.status)}</td>` : '') +
      `<td>${esc(r.note)}</td><td>${esc(r.by)}</td></tr>`
  }
  return out + '</table></body></html>'
}
