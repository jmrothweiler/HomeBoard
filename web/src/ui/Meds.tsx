import { useState } from 'preact/hooks'
import { deleteMed, dosesToday, logDose, saveMed, useApp } from '../app'
import { addDays, clock, shortDate, today, ymd, type LocalDate } from '../core/dates'
import { dosesForDay, medCourse, medFinished, medRangeTag, memberById, newId, type Med } from '../core/house'
import { Btn, C, Chip, Dialog, DoseRow, Empty, MemberTag, Section, Switch, slot } from './common'
import type { PrnDose, PrnMed } from '../core/asNeeded'
import { GiveDoseDialog, PrnCard, PrnLogCard, PrnMedDialog } from './AsNeeded'
import { MedExportDialog } from './MedExport'

const WEEK: [number, string][] = [[7, 'Sun'], [1, 'Mon'], [2, 'Tue'], [3, 'Wed'], [4, 'Thu'], [5, 'Fri'], [6, 'Sat']]
const daysSummary = (days: number[]) => (days.length === 7 ? 'Every day' : WEEK.filter(w => days.includes(w[0])).map(w => w[1]).join(', '))

export function MedsScreen() {
  const s = useApp()
  const [editing, setEditing] = useState<Med | null>(null)
  const [adding, setAdding] = useState(false)
  const [exporting, setExporting] = useState(false)
  const [give, setGive] = useState<{ med: PrnMed | null; dose: PrnDose | null } | null>(null)
  const [prnMed, setPrnMed] = useState<PrnMed | null | 'new'>(null)
  const doses = dosesToday()
  const t = ymd(s.now)
  const sortedMeds = [...s.house.meds].sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
  const MedRow = ({ m, finished = false }: { m: Med; finished?: boolean }) => {
    const tag = medRangeTag(m, t)
    return (
      <div class="row click" style={finished ? { opacity: .55 } : undefined} onClick={() => setEditing(m)}>
        <div class="grow">
          <div class="t" style={m.active ? undefined : { color: 'var(--faint)' }}>{m.name}{m.dose && <span style={{ color: 'var(--muted)' }}> · {m.dose}</span>}</div>
          <div class="s">
            <MemberTag m={memberById(s.house, m.memberId)} />
            <span>{m.times.map(slot).join(', ')}</span>
            <span>{daysSummary(m.days)}</span>
            {!m.active && <span style={{ color: 'var(--warn)' }}>Paused</span>}
          </div>
          {m.notes && <div class="s">{m.notes}</div>}
        </div>
        {tag && <span class={finished ? 'rangetag done' : 'rangetag'}>{tag}</span>}
      </div>
    )
  }
  const history = [0, 1, 2, 3, 4, 5, 6].map(i => addDays(t, -i)).map(d => [d, dosesForDay(s.house, d, s.now)] as const).filter(([, l]) => l.length)
  return (
    <>
      <div class="page-head">
        <h1>Medications</h1>
        <Btn color={C.meds} onClick={() => setExporting(true)}>Export…</Btn>
        <Btn color={C.meds} onClick={() => setGive({ med: null, dose: null })}>+ Give from the Medicine Cabinet</Btn>
        <Btn kind="pri" color={C.meds} onClick={() => setAdding(true)}>+ Add medication</Btn>
      </div>
      <div class="grid2">
        <div class="col">
          <Section title="Today · scheduled" color={C.meds}>
            {!doses.length && <Empty>No doses scheduled today.</Empty>}
            {doses.map(d => (
              <div key={d.med.id + d.slot}>
                <DoseRow d={d} onTake={() => logDose(d, 'taken')} onUndo={() => logDose(d, null)} />
                {(d.status === 'due' || d.status === 'snoozed') && (
                  <div class="hrow" style={{ justifyContent: 'flex-end', marginTop: '-.4rem', paddingBottom: '.5rem' }}>
                    <Btn sm kind="ghost" color="var(--warn)" onClick={() => logDose(d, 'snoozed', 10)}>Snooze 10 min</Btn>
                    <Btn sm kind="ghost" color="var(--muted)" onClick={() => logDose(d, 'skipped')}>Skip</Btn>
                  </div>
                )}
              </div>
            ))}
          </Section>
          <PrnCard onGive={m => setGive({ med: m, dose: null })} onEditMed={m => setPrnMed(m ?? 'new')} />
          <Section title="Scheduled · last 7 days" color={C.calendar}>
            {!history.length && <Empty>No history yet.</Empty>}
            {history.map(([day, list]) => {
              const counted = list.filter(x => x.status !== 'upcoming')
              const notTaken = list.filter(x => x.status === 'missed' || x.status === 'skipped')
              return (
                <div key={day} class="row" style={{ minHeight: '2.8rem' }}>
                  <span style={{ width: '7.5rem', flex: 'none' }}>{day === today() ? 'Today' : shortDate(day)}</span>
                  <span style={{ width: '4rem', color: 'var(--muted)', flex: 'none' }}>{list.filter(x => x.status === 'taken').length} of {counted.length}</span>
                  <span class="grow" style={{ color: notTaken.length ? 'var(--bad)' : 'var(--faint)' }}>
                    {notTaken.length ? notTaken.map(x => `${x.med.name} ${slot(x.slot)}${x.status === 'skipped' ? ' (skipped)' : ''}`).join(', ') : '—'}
                  </span>
                </div>
              )
            })}
          </Section>
        </div>
        <div class="col">
        <PrnLogCard onEdit={d => setGive({ med: null, dose: d })} />
        <Section title="Schedule" color={C.meds}>
          {!s.house.meds.length && <Empty>No medications yet. Add one to get reminders.</Empty>}
          {sortedMeds.filter(m => !medFinished(m, t)).map(m => <MedRow key={m.id} m={m} />)}
          {sortedMeds.some(m => medFinished(m, t)) && <div class="label" style={{ '--c': 'var(--muted)', marginTop: '.8rem' }}>Finished</div>}
          {sortedMeds.filter(m => medFinished(m, t)).map(m => <MedRow key={m.id} m={m} finished />)}
        </Section>
        </div>
      </div>
      {give && <GiveDoseDialog med={give.med} dose={give.dose} onClose={() => setGive(null)} />}
      {prnMed && <PrnMedDialog med={prnMed === 'new' ? null : prnMed} onClose={() => setPrnMed(null)} />}
      {adding && <MedDialog med={null} onClose={() => setAdding(false)} />}
      {exporting && <MedExportDialog onClose={() => setExporting(false)} />}
      {editing && <MedDialog med={editing} onClose={() => setEditing(null)} />}
    </>
  )
}

function MedDialog({ med, onClose }: { med: Med | null; onClose: () => void }) {
  const s = useApp()
  const members = s.house.members
  const [name, setName] = useState(med?.name ?? '')
  const [dose, setDose] = useState(med?.dose ?? '')
  const [who, setWho] = useState<string>(med ? med.memberId ?? '' : members[0]?.id ?? '')
  const [times, setTimes] = useState<string[]>(med?.times ?? ['08:00'])
  const [days, setDays] = useState<number[]>(med?.days ?? [1, 2, 3, 4, 5, 6, 7])
  const [notes, setNotes] = useState(med?.notes ?? '')
  const [active, setActive] = useState(med?.active ?? true)
  const [newTime, setNewTime] = useState('20:00')
  const [ranged, setRanged] = useState(!!med?.end)
  const [start, setStart] = useState<LocalDate>(med?.start ?? (med?.end ? med.created : today()))
  const [end, setEnd] = useState<LocalDate>(med?.end ?? addDays(today(), 9))
  const [error, setError] = useState<string | null>(null)
  const course = ranged && start && end ? medCourse(start, end, days, times) : null
  const lastText = course?.last ? `${shortDate(ymd(course.last))} at ${clock(course.last)}` : null
  const save = () => {
    const e = !name.trim() ? 'Enter the medication name.' : !times.length ? 'Add at least one reminder time.' : !days.length ? 'Pick at least one day.'
      : ranged && (!start || !end) ? 'Pick the first and last day.' : ranged && end < start ? 'The last day has to be on or after the first day.' : null
    setError(e)
    if (e) return
    saveMed({ id: med?.id ?? newId(), memberId: who || null, name: name.trim(), dose: dose.trim() || null, times: Array.from(new Set(times)).sort(),
      days: [...days].sort(), notes: notes.trim() || null, active, created: med?.created ?? today(),
      start: ranged ? start : null, end: ranged ? end : null })
    onClose()
  }
  return (
    <Dialog title={med ? 'Edit medication' : 'Add medication'} onClose={onClose} color={C.meds} footer={<>
      {med && <Btn kind="danger" class="left" onClick={() => { deleteMed(med); onClose() }}>Delete</Btn>}
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.meds} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <input class="field" placeholder="Name" aria-label="Name" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
        <input class="field" placeholder="Dose (e.g. 1 tablet, 10 mg)" aria-label="Dose" value={dose} onInput={e => setDose(e.currentTarget.value)} />
        <label class="lbl">For</label>
        <select class="select field" value={who} onChange={e => setWho(e.currentTarget.value)}>
          <option value="">Everyone / unassigned</option>
          {members.map(m => <option key={m.id} value={m.id}>{m.name}</option>)}
        </select>
        <label class="lbl">Reminder times</label>
        <div class="chips">{[...times].sort().map(t => <Chip key={t} color={C.meds} on onClick={() => setTimes(times.filter(x => x !== t))}>{slot(t)} ✕</Chip>)}</div>
        <div class="hrow">
          <input class="field" type="time" aria-label="New time" value={newTime} onInput={e => setNewTime(e.currentTarget.value)} style={{ maxWidth: '10rem' }} />
          <Btn onClick={() => { if (newTime && !times.includes(newTime)) setTimes([...times, newTime]) }}>+ Add time</Btn>
        </div>
        <label class="lbl">Days</label>
        <div class="chips">{WEEK.map(([n, l]) => <Chip key={n} color={C.meds} on={days.includes(n)} onClick={() => setDays(days.includes(n) ? days.filter(x => x !== n) : [...days, n])}>{l}</Chip>)}</div>
        <label class="lbl">How long</label>
        <div class="chips">
          <Chip color={C.meds} on={!ranged} onClick={() => setRanged(false)}>Ongoing</Chip>
          <Chip color={C.meds} on={ranged} onClick={() => setRanged(true)}>Date range</Chip>
        </div>
        {ranged && <>
          <div class="hrow">
            <label class="grow"><span class="lbl" style={{ fontSize: '.8rem', color: 'var(--muted)' }}>First day</span>
              <input class="field" type="date" aria-label="First day" value={start} onInput={e => setStart(e.currentTarget.value)} /></label>
            <label class="grow"><span class="lbl" style={{ fontSize: '.8rem', color: 'var(--muted)' }}>Last day</span>
              <input class="field" type="date" aria-label="Last day" min={start} value={end} onInput={e => setEnd(e.currentTarget.value)} /></label>
          </div>
          <div class="chips">
            {[5, 7, 10, 14, 30].map(n => <Chip key={n} color={C.meds} dashed on={!!start && end === addDays(start, n - 1)} onClick={() => start && setEnd(addDays(start, n - 1))}>{n} days</Chip>)}
          </div>
          {course && <div style={{ color: course.days ? 'var(--muted)' : 'var(--bad)', fontSize: '.9rem' }}>
            {course.days ? `${course.days} ${course.days === 1 ? 'day' : 'days'} · ${course.doses} ${course.doses === 1 ? 'dose' : 'doses'}${lastText ? ` · last dose ${lastText}` : ''}` : 'The last day has to be on or after the first day.'}
          </div>}
        </>}
        <input class="field" placeholder="Instructions (e.g. with food)" aria-label="Instructions" value={notes} onInput={e => setNotes(e.currentTarget.value)} />
        {med && <label class="hrow"><span class="grow">Reminders on</span><Switch on={active} onChange={setActive} color={C.meds} label="Reminders on" /></label>}
        {error && <div style={{ color: 'var(--bad)', fontWeight: 600 }}>{error}</div>}
      </div>
    </Dialog>
  )
}
