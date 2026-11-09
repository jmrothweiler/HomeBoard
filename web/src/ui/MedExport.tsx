import { useState } from 'preact/hooks'
import { toast, useApp } from '../app'
import { addDays, addMonths, firstOfMonth, ymd, type LocalDate } from '../core/dates'
import { KEEP_DAYS } from '../core/asNeeded'
import { exportCsv, exportFileName, exportHtml, exportRows, exportWho, rangeText, type MedExportOptions } from '../core/medExport'
import { Btn, C, Chip, Dialog, Switch } from './common'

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

/** Export the medications given, as a printable page (print or save as PDF) or a spreadsheet (CSV). */
export function MedExportDialog({ onClose }: { onClose: () => void }) {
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
  const [format, setFormat] = useState<'print' | 'csv'>('print')
  const pick = (r: Range) => { setRange(r); if (r !== 'custom') { const [f, e] = rangeDates(r, t); setFrom(f); setTo(e) } }
  const o: MedExportOptions = { from, to, memberId: who, scheduled, asNeeded, skippedAndMissed: missed }
  const datesOk = !!from && !!to && from <= to
  const rows = datesOk ? exportRows(s.house, o, s.now) : []
  const ok = datesOk && (scheduled || asNeeded)
  const go = () => {
    if (!ok) return
    if (format === 'csv') {
      const url = URL.createObjectURL(new Blob([exportCsv(rows)], { type: 'text/csv;charset=utf-8' }))
      const a = document.createElement('a')
      a.href = url; a.download = exportFileName(s.house, o) + '.csv'
      document.body.appendChild(a); a.click(); a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 10000)
      toast('Spreadsheet downloaded')
    } else {
      // Print from a hidden frame; the browser's print dialog can also save it as a PDF.
      const f = document.createElement('iframe')
      f.style.cssText = 'position:fixed;right:0;bottom:0;width:0;height:0;border:0'
      f.srcdoc = exportHtml(s.house, o, rows, s.now)
      f.onload = () => { f.contentWindow?.focus(); f.contentWindow?.print(); setTimeout(() => f.remove(), 60000) }
      document.body.appendChild(f)
    }
    onClose()
  }
  const sub = { fontSize: '.8rem', color: 'var(--muted)' }
  return (
    <Dialog title="Export medications given" onClose={onClose} color={C.meds} footer={<>
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.meds} disabled={!ok} onClick={go}>Export</Btn>
    </>}>
      <div class="form">
        <label class="lbl">Dates</label>
        <div class="chips">{RANGES.map(([r, l]) => <Chip key={r} color={C.meds} on={range === r} onClick={() => pick(r)}>{l}</Chip>)}</div>
        <div class="hrow">
          <label class="grow"><span class="lbl" style={sub}>From</span>
            <input class="field" type="date" aria-label="From" min={oldest} max={t} value={from} onInput={e => { setRange('custom'); setFrom(e.currentTarget.value) }} /></label>
          <label class="grow"><span class="lbl" style={sub}>To</span>
            <input class="field" type="date" aria-label="To" min={oldest} max={t} value={to} onInput={e => { setRange('custom'); setTo(e.currentTarget.value) }} /></label>
        </div>
        {s.house.members.length > 0 && <>
          <label class="lbl">Who</label>
          <div class="chips">
            <Chip color={C.meds} on={who == null} onClick={() => setWho(null)}>Everyone</Chip>
            {s.house.members.map(m => <Chip key={m.id} color={m.color} on={who === m.id} onClick={() => setWho(m.id)}>{m.name}</Chip>)}
          </div>
        </>}
        <label class="lbl">Include</label>
        <label class="hrow"><span class="grow">Scheduled medications</span><Switch on={scheduled} onChange={setScheduled} color={C.meds} label="Scheduled medications" /></label>
        <label class="hrow"><span class="grow">As-needed doses</span><Switch on={asNeeded} onChange={setAsNeeded} color={C.meds} label="As-needed doses" /></label>
        <label class="hrow"><span class="grow">Skipped and missed doses</span><Switch on={missed} onChange={setMissed} color={C.meds} label="Skipped and missed doses" /></label>
        <label class="lbl">Format</label>
        <div class="chips">
          <Chip color={C.meds} on={format === 'print'} onClick={() => setFormat('print')}>Printable / PDF</Chip>
          <Chip color={C.meds} on={format === 'csv'} onClick={() => setFormat('csv')}>Spreadsheet (CSV)</Chip>
        </div>
        <div style={{ color: datesOk ? 'var(--muted)' : 'var(--bad)', fontSize: '.9rem' }}>
          {!datesOk ? 'The "From" date has to be on or before the "To" date.'
            : `${rows.length} ${rows.length === 1 ? 'dose' : 'doses'} for ${exportWho(s.house, o)}, ${rangeText(from, to)}`}
        </div>
        <div style={{ color: 'var(--faint)', fontSize: '.8rem' }}>HomeBoard keeps a year of medication history.</div>
      </div>
    </Dialog>
  )
}
