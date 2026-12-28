import { useState } from 'preact/hooks'
import { toast, useApp } from '../app'
import { addDays, addMonths, clock, dayName, dayOfMonth, firstOfMonth, monthName, ymd, type LocalDate } from '../core/dates'
import { KEEP_DAYS } from '../core/asNeeded'
import { memberById } from '../core/house'
import { exportCsv, exportFileName, exportHtml, exportRows, exportWho, rangeText, type MedExportOptions, type MedExportRow } from '../core/medExport'
import { Btn, C, Dot, Empty } from './common'
import { DropMenu } from './Lists'

type Range = 'week' | 'month30' | 'thisMonth' | 'lastMonth' | 'custom'
const RANGES: [Range, string][] = [['week', 'Last 7 days'], ['month30', 'Last 30 days'], ['thisMonth', 'This month'], ['lastMonth', 'Last month'], ['custom', 'Custom']]

function rangeDates(r: Range, t: LocalDate): [LocalDate, LocalDate] {
  switch (r) {
    case 'week': return [addDays(t, -6), t]
    case 'month30': return [addDays(t, -29), t]
    case 'thisMonth': return [firstOfMonth(t), t]
    default: { const f = firstOfMonth(addMonths(t, -1)); return [f, addDays(firstOfMonth(t), -1)] }
  }
}

/** Print a page from a hidden frame; the print screen can also save it as a PDF. */
function printPage(html: string) {
  const f = document.createElement('iframe')
  f.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0'
  f.srcdoc = html
  f.onload = () => { f.contentWindow?.focus(); f.contentWindow?.print(); setTimeout(() => f.remove(), 60000) }
  document.body.appendChild(f)
}

/** Groups rows by day, keeping their order. */
function byDay(rows: MedExportRow[]): [LocalDate, MedExportRow[]][] {
  const out: [LocalDate, MedExportRow[]][] = []
  for (const r of rows) {
    const d = ymd(r.at)
    if (out.length && out[out.length - 1][0] === d) out[out.length - 1][1].push(r)
    else out.push([d, [r]])
  }
  return out
}

/** The medications given, shown as a page, with Save (PDF or spreadsheet) and Print. Replaces the old Export dialog. */
export function MedHistory({ onBack }: { onBack: () => void }) {
  const s = useApp()
  const t = ymd(s.now)
  const oldest = addDays(t, -KEEP_DAYS)
  const [range, setRange] = useState<Range>('week')
  const [from, setFrom] = useState(addDays(t, -6))
  const [to, setTo] = useState(t)
  const [who, setWho] = useState<string | null>(null)
  const [scheduled, setScheduled] = useState(true)
  const [asNeeded, setAsNeeded] = useState(true)
  const [missed, setMissed] = useState(false)
  const [newestFirst, setNewestFirst] = useState(true)
  const pick = (r: Range) => { setRange(r); if (r !== 'custom') { const [f, e] = rangeDates(r, t); setFrom(f); setTo(e) } }
  const o: MedExportOptions = { from, to, memberId: who, scheduled, asNeeded, skippedAndMissed: missed, newestFirst }
  const datesOk = !!from && !!to && from <= to
  const rows = datesOk && (scheduled || asNeeded || missed) ? exportRows(s.house, o, s.now) : []
  const ok = datesOk && (scheduled || asNeeded || missed)
  const everyone = who == null
  const page = () => exportHtml(s.house, o, rows, s.now)
  const saveCsv = () => {
    const url = URL.createObjectURL(new Blob([exportCsv(rows)], { type: 'text/csv;charset=utf-8' }))
    const a = document.createElement('a')
    a.href = url; a.download = exportFileName(s.house, o) + '.csv'
    document.body.appendChild(a); a.click(); a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 10000)
    toast('Spreadsheet downloaded')
  }
  const savePdf = () => { toast('Choose "Save as PDF" on the print screen'); printPage(page()) }
  const kind = (r: MedExportRow) => r.asNeeded ? <span class="hist-prn">As needed</span> : <span>Scheduled</span>
  const status = (r: MedExportRow) => r.status !== 'Given' && <span class={`hist-st ${r.status}`}>{r.status}</span>
  const days = byDay(rows)
  const includeText = [scheduled && 'Scheduled', asNeeded && 'As needed', missed && 'Missed'].filter(Boolean).join(', ') || 'Nothing'
  return (
    <>
      <div class="page-head">
        <Btn kind="ghost" color={C.meds} onClick={onBack} title="Back to Medications" class="hist-back">←</Btn>
        <h1 class="hist-h1"><span class="hist-long">Medication history</span><span class="hist-short">History</span></h1>
        <DropMenu label="Save" align="right" border={C.meds} button={<b style={{ color: C.meds }}>Save</b>}>
          {close => <>
            <button role="menuitem" class="dd-item" disabled={!ok} onClick={() => { close(); savePdf() }}>
              <span class="grow">Save as PDF<div class="hist-hint">A copy of this page</div></span></button>
            <button role="menuitem" class="dd-item" disabled={!ok} onClick={() => { close(); saveCsv() }}>
              <span class="grow">Save as spreadsheet<div class="hist-hint">CSV, opens in Excel</div></span></button>
          </>}
        </DropMenu>
        <Btn kind="pri" color={C.meds} disabled={!ok} onClick={() => printPage(page())}>Print</Btn>
      </div>
      <div class="hist-bar">
        <DropMenu label="Dates" border={C.meds} button={<b>{RANGES.find(r => r[0] === range)![1]}</b>}>
          {close => RANGES.map(([r, l]) => <button key={r} role="menuitem" class={`dd-item ${range === r ? 'on' : ''}`} onClick={() => { close(); pick(r) }}>{l}</button>)}
        </DropMenu>
        {s.house.members.length > 0 && <DropMenu label="Who" border={C.meds}
          button={<>{who && <Dot color={memberById(s.house, who)?.color ?? C.meds} />}<b>{exportWho(s.house, o)}</b></>}>
          {close => [null, ...s.house.members].map(m => <button key={m?.id ?? 'all'} role="menuitem" class={`dd-item ${who === (m?.id ?? null) ? 'on' : ''}`}
            onClick={() => { close(); setWho(m?.id ?? null) }}>{m ? <Dot color={m.color} /> : <Dot color={C.meds} />}{m?.name ?? 'Everyone'}</button>)}
        </DropMenu>}
        <DropMenu label="Include" border={C.meds} button={<b>{includeText}</b>}>
          {() => <>
            {([['Scheduled', scheduled, setScheduled], ['As needed', asNeeded, setAsNeeded], ['Missed', missed, setMissed]] as const).map(([l, v, set]) =>
              <button key={l} role="menuitemcheckbox" aria-checked={v} class="dd-item" onClick={() => set(!v)}>
                <span class="hist-check" style={v ? { background: C.meds, borderColor: C.meds } : undefined}>{v ? '✓' : ''}</span>{l}</button>)}
          </>}
        </DropMenu>
        <button class="dd-btn hist-order" style={{ borderColor: C.meds, borderWidth: '2px' }} onClick={() => setNewestFirst(!newestFirst)}
          title="Change the order"><b>{newestFirst ? '↓ Newest' : '↑ Oldest'}<span class="hist-long"> first</span></b></button>
      </div>
      {range === 'custom' && <div class="hrow" style={{ marginTop: '.6rem' }}>
        <input class="field" type="date" aria-label="From" min={oldest} max={t} value={from} onInput={e => setFrom(e.currentTarget.value)} />
        <span style={{ color: 'var(--muted)' }}>to</span>
        <input class="field" type="date" aria-label="To" min={oldest} max={t} value={to} onInput={e => setTo(e.currentTarget.value)} />
      </div>}
      <div class="hist-sum" style={{ color: datesOk ? 'var(--muted)' : 'var(--bad)' }}>
        {!datesOk ? 'The first date has to be on or before the second.'
          : !ok ? 'Choose Scheduled, As needed or Missed.'
          : `${rows.length} ${rows.length === 1 ? 'dose' : 'doses'} · ${exportWho(s.house, o)} · ${rangeText(from, to)}`}
      </div>
      {ok && !rows.length && <Empty>No doses in these dates.</Empty>}
      {rows.length > 0 && <>
        {/* Phones: cards grouped by day */}
        <div class="hist-cards">
          {days.map(([d, rs]) => <div key={d}>
            <div class="hist-day">{dayName(d)}, {monthName(d)} {dayOfMonth(d)}</div>
            {rs.map((r, i) => <div class="hist-card" key={i}>
              <span class="hist-t">{clock(r.at)}</span>
              <Dot color={memberById(s.house, r.memberId)?.color ?? 'var(--faint)'} />
              <div class="grow">
                <div><b>{r.medicine}</b> {r.asNeeded && <span class="hist-prn">AS NEEDED</span>} {status(r)}</div>
                <div class="hist-hint">{[r.person, r.amount, r.note, r.by && 'by ' + r.by].filter(Boolean).join(' · ')}</div>
              </div>
            </div>)}
          </div>)}
        </div>
        {/* Bigger screens: the same table as the printout */}
        <div class="hist-table sec"><table>
          <thead><tr><th>Time</th>{everyone && <th>Person</th>}<th>Medicine</th><th>Amount</th><th>Type</th>{missed && <th>Status</th>}<th>Note</th><th>Given by</th></tr></thead>
          <tbody>{days.map(([d, rs]) => [
            <tr class="day" key={d}><td colSpan={7 + (missed ? 1 : 0)}>{dayName(d)}, {monthName(d)} {dayOfMonth(d)}</td></tr>,
            ...rs.map((r, i) => <tr key={d + i}>
              <td>{clock(r.at)}</td>{everyone && <td>{r.person}</td>}<td>{r.medicine}</td><td>{r.amount}</td><td>{kind(r)}</td>
              {missed && <td>{status(r) || 'Given'}</td>}<td>{r.note}</td><td>{r.by}</td></tr>),
          ])}</tbody>
        </table></div>
      </>}
      <div style={{ color: 'var(--faint)', fontSize: '.8rem', marginTop: '.8rem' }}>HomeBoard keeps a year of medication history.</div>
    </>
  )
}
