import { useState } from 'preact/hooks'
import { deletePrnDose, deletePrnMed, savePrnDose, savePrnMed, state, useApp } from '../app'
import { addDays, clock, dayShort, stamp, ymd } from '../core/dates'
import { limitsText, personFor, prnStatus, prnWarning, type PrnDose, type PrnMed, type PrnStatus } from '../core/asNeeded'
import { memberById, newId } from '../core/house'
import { Btn, C, Chip, Confirm, Dialog, Dot, Empty, Link, MemberTag, Section, Switch } from './common'

/** "9:40 AM", "yesterday 8:15 PM", "Tue 6:10 PM" */
export function whenText(d: Date, now = new Date()): string {
  const day = ymd(d), t = ymd(now)
  if (day === t) return clock(d)
  if (day === addDays(t, -1)) return `yesterday ${clock(d)}`
  if (day === addDays(t, 1)) return `tomorrow ${clock(d)}`
  return `${dayShort(day)} ${clock(d)}`
}

const OK_STYLE = { color: 'var(--good)', background: 'color-mix(in srgb, var(--good) 16%, transparent)' }
const WAIT_STYLE = { color: 'var(--warn)', background: 'color-mix(in srgb, var(--warn) 16%, transparent)' }

/** "OK NOW" or "NEXT OK 1:40 PM"; nothing for medicines without limits. */
export function PrnPill({ s, now }: { s: PrnStatus; now: Date }) {
  if (!s.limited) return null
  if (s.okNow) return <span class="pill" style={OK_STYLE}>OK NOW</span>
  return <span class="pill" style={WAIT_STYLE}>NEXT OK {whenText(s.nextOk!, now).toUpperCase()}</span>
}

const medOf = (d: PrnDose): PrnMed | undefined => state.house.prnMeds.find(m => m.id === d.medId)
  ?? state.house.prnMeds.find(m => d.medId == null && m.name.toLowerCase() === d.name.toLowerCase())

/** A dose as a row: time, medicine and amount, who; status when it's the latest of a limited medicine. */
export function PrnDoseRow({ d, onClick, showBy = true, compact = false }: { d: PrnDose; onClick: () => void; showBy?: boolean; compact?: boolean }) {
  const s = useApp()
  const m = medOf(d)
  const status = m ? prnStatus(m, d.memberId, s.house.prnLog, s.now) : null
  const latest = status?.last?.id === d.id
  const when = compact ? clock(d.at) : whenText(d.at, s.now).replace(/^yesterday/, 'Yesterday').replace(/^(\d)/, 'Today $1')
  return (
    <div class="row click" style={{ minHeight: '2.9rem' }} onClick={onClick}>
      <span style={{ width: compact ? '5.3rem' : '8.5rem', flex: 'none', fontWeight: compact ? 700 : 400, color: compact ? undefined : 'var(--muted)' }}>{when}</span>
      <div class="grow">
        <div class="t" style={compact ? undefined : { fontSize: '1.02rem' }}>{d.name}{d.amount && <span style={{ color: 'var(--muted)', fontSize: '.92rem' }}> · {d.amount}</span>}</div>
        <div class="s">
          <MemberTag m={memberById(s.house, d.memberId)} />
          {d.note && <span>· {d.note}</span>}
          {showBy && !compact && d.by && <span style={{ color: 'var(--faint)' }}>· by {d.by}</span>}
        </div>
      </div>
      {latest && status && <PrnPill s={status} now={s.now} />}
    </div>
  )
}

/** The "As needed" card: each medicine with its status and a Give button. */
export function PrnCard({ onGive, onEditMed }: { onGive: (m: PrnMed | null) => void; onEditMed: (m: PrnMed | null) => void }) {
  const s = useApp()
  const meds = s.house.prnMeds.filter(m => m.active).sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
  return (
    <Section title="As needed" color={C.meds} action={<Link color={C.meds} onClick={() => onGive(null)}>+ Give a dose</Link>}>
      {!meds.length && <Empty>No as-needed medicines yet. Add the ones you keep at home, like a fever reducer, so giving a dose is two taps.</Empty>}
      {meds.map(m => {
        const who = personFor(m, s.house.prnLog)
        const st = prnStatus(m, who, s.house.prnLog, s.now)
        const person = memberById(s.house, who)
        const last = st.last
          ? (m.memberId ? `Given ${whenText(st.last.at, s.now)}${st.last.by ? ` by ${st.last.by}` : ''}` : `${person?.name ?? 'Last'} had it ${whenText(st.last.at, s.now)}`)
          : 'Not given yet'
        const lim = limitsText(m)
        return (
          <div key={m.id} class="row">
            <div class="grow" style={{ cursor: 'pointer' }} onClick={() => onEditMed(m)}>
              <div class="t">{m.name}{m.amount && <span style={{ color: 'var(--muted)', fontSize: '.95rem' }}> · {m.amount}</span>}</div>
              <div class="s">
                {m.memberId ? <MemberTag m={memberById(s.house, m.memberId)} /> : <span style={{ color: 'var(--faint)' }}>Anyone</span>}
                {lim && <span>· {lim}</span>}
                <span style={{ color: 'var(--faint)' }}>· {last}</span>
                {(m.maxPerDay ?? 0) > 0 && st.in24h > 0 && <span>· {st.in24h} of {m.maxPerDay} in 24 hr</span>}
              </div>
            </div>
            <PrnPill s={st} now={s.now} />
            <Btn sm color={C.meds} class="give" onClick={() => onGive(m)}>+ Give</Btn>
          </div>
        )
      })}
      <div style={{ paddingTop: '.5rem' }}><Link color={C.meds} onClick={() => onEditMed(null)}>+ Add an as-needed medicine</Link></div>
    </Section>
  )
}

/** Doses from the last 7 days, newest first, optionally for one person. */
export function PrnLogCard({ onEdit }: { onEdit: (d: PrnDose) => void }) {
  const s = useApp()
  const [who, setWho] = useState<string | null>(null)
  const cut = new Date(s.now.getTime() - 7 * 86400000)
  const list = s.house.prnLog.filter(d => d.at > cut && (who == null || d.memberId === who))
  return (
    <Section title="As-needed doses · last 7 days" color={C.calendar}>
      {s.house.members.length > 1 && (
        <div class="chips" style={{ padding: '.2rem 0 .5rem' }}>
          <Chip color={C.calendar} on={who == null} onClick={() => setWho(null)}>Everyone</Chip>
          {s.house.members.map(m => <Chip key={m.id} color={m.color} on={who === m.id} onClick={() => setWho(m.id)}>{who !== m.id && <Dot color={m.color} />}{m.name}</Chip>)}
        </div>
      )}
      {!list.length && <Empty>No as-needed doses in the last 7 days.</Empty>}
      {list.map(d => <PrnDoseRow key={d.id} d={d} onClick={() => onEdit(d)} />)}
    </Section>
  )
}

const toInput = (d: Date) => stamp(d).slice(0, 16)
const fromInput = (v: string) => { const d = new Date(v); return Number.isNaN(d.getTime()) ? null : d }

/** Record a new dose, or correct one already recorded (dose given). */
export function GiveDoseDialog({ med, dose, onClose }: { med: PrnMed | null; dose: PrnDose | null; onClose: () => void }) {
  const s = useApp()
  const members = s.house.members
  const meds = s.house.prnMeds.filter(m => m.active || m.id === dose?.medId)
  const start = dose ? medOf(dose) ?? null : med
  const [medId, setMedId] = useState<string | null>(start?.id ?? (dose ? null : meds.length ? null : 'other'))
  const [other, setOther] = useState(dose && !start ? dose.name : '')
  const [who, setWho] = useState<string | null>(dose ? dose.memberId : start?.memberId ?? null)
  const [amount, setAmount] = useState(dose?.amount ?? start?.amount ?? '')
  const [when, setWhen] = useState(toInput(dose?.at ?? new Date()))
  const [note, setNote] = useState(dose?.note ?? '')
  const [confirm, setConfirm] = useState(false)
  const chosen = meds.find(m => m.id === medId) ?? null
  const isOther = medId === 'other' || (!chosen && !!other)
  const name = chosen?.name ?? other.trim()
  const at = fromInput(when)
  const pick = (m: PrnMed | null) => {
    setMedId(m ? m.id : 'other')
    if (m) { setAmount(m.amount ?? ''); if (m.memberId) setWho(m.memberId) }
  }
  // Check against the medicine's limits (a one-off with a known name counts too).
  const ruleMed = chosen ?? s.house.prnMeds.find(m => name && m.name.toLowerCase() === name.toLowerCase()) ?? null
  const warning = ruleMed && at ? prnWarning(ruleMed, who, at, s.house.prnLog, memberById(s.house, who)?.name ?? null, dose?.id ?? null) : null
  const future = at && at.getTime() > Date.now() + 5 * 60000
  const ok = !!name && !!at && !future && (members.length === 0 || who != null)
  const save = () => {
    if (!ok || !at) return
    savePrnDose({ id: dose?.id ?? newId(), medId: chosen?.id ?? null, name, amount: amount.trim() || null, memberId: who, at,
      by: dose?.by ?? null, note: note.trim() || null }, !!dose)
    onClose()
  }
  return (
    <Dialog title={dose ? 'Edit dose' : 'Give a dose'} onClose={onClose} color={C.meds} footer={<>
      {dose && <Btn kind="danger" class="left" onClick={() => setConfirm(true)}>Delete</Btn>}
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.meds} disabled={!ok} onClick={save}>{dose ? 'Save' : 'Save dose'}</Btn>
    </>}>
      <div class="form">
        {members.length > 0 && <>
          <label class="lbl">For</label>
          <div class="chips">{members.map(m => <Chip key={m.id} color={m.color} on={who === m.id} onClick={() => setWho(m.id)}>{m.name}</Chip>)}</div>
        </>}
        <label class="lbl">Medicine</label>
        <div class="chips">
          {meds.map(m => <Chip key={m.id} color={C.meds} on={medId === m.id} onClick={() => pick(m)}>{m.name}</Chip>)}
          <Chip color="var(--muted)" on={isOther && !chosen} onClick={() => pick(null)}>+ Other…</Chip>
        </div>
        {isOther && !chosen && <input class="field" placeholder="Medicine name" aria-label="Medicine name" value={other} onInput={e => setOther(e.currentTarget.value)} autoFocus />}
        <div class="hrow">
          <label class="grow"><span class="lbl" style={{ fontSize: '.85rem', color: 'var(--muted)' }}>Amount</span>
            <input class="field" placeholder="e.g. 5 mL" value={amount} onInput={e => setAmount(e.currentTarget.value)} /></label>
          <label class="grow"><span class="lbl" style={{ fontSize: '.85rem', color: 'var(--muted)' }}>Time given</span>
            <input class="field" type="datetime-local" value={when} onInput={e => setWhen(e.currentTarget.value)} /></label>
        </div>
        <input class="field" placeholder="Note (optional), e.g. fever 101.2°" aria-label="Note" value={note} onInput={e => setNote(e.currentTarget.value)} />
        {future && <div style={{ color: 'var(--bad)', fontWeight: 600 }}>That time is in the future.</div>}
        {warning && <div style={{ color: 'var(--warn)', fontWeight: 600 }}>⚠ {warning}</div>}
      </div>
      {confirm && dose && <Confirm title="Delete this dose?" text={`${dose.name} at ${whenText(dose.at)} will be removed from the log on every device.`} ok="Delete"
        onOk={() => { deletePrnDose(dose); onClose() }} onClose={() => setConfirm(false)} />}
    </Dialog>
  )
}

const WAITS: [number | null, string][] = [[null, 'None'], [240, '4 hr'], [360, '6 hr'], [480, '8 hr'], [720, '12 hr'], [1440, '24 hr']]

/** Add or edit an as-needed medicine. */
export function PrnMedDialog({ med, onClose }: { med: PrnMed | null; onClose: () => void }) {
  const s = useApp()
  const [name, setName] = useState(med?.name ?? '')
  const [amount, setAmount] = useState(med?.amount ?? '')
  const [who, setWho] = useState<string | null>(med?.memberId ?? null)
  const [wait, setWait] = useState<number | null>(med?.waitMinutes ?? null)
  const [customWait, setCustomWait] = useState(med?.waitMinutes && !WAITS.some(w => w[0] === med.waitMinutes) ? String(med.waitMinutes / 60) : '')
  const [max, setMax] = useState(med?.maxPerDay ? String(med.maxPerDay) : '')
  const [active, setActive] = useState(med?.active ?? true)
  const [confirm, setConfirm] = useState(false)
  const custom = customWait.trim() ? Math.round(parseFloat(customWait) * 60) : null
  const waitMinutes = custom && custom > 0 ? custom : wait
  const maxN = max.trim() ? parseInt(max, 10) : null
  const ok = name.trim() && (maxN == null || (maxN > 0 && maxN < 50)) && (custom == null || (custom > 0 && custom <= 72 * 60))
  const save = () => {
    if (!ok) return
    savePrnMed({ id: med?.id ?? newId(), name: name.trim(), amount: amount.trim() || null, memberId: who, waitMinutes: waitMinutes ?? null,
      maxPerDay: maxN, active })
    onClose()
  }
  return (
    <Dialog title={med ? 'As-needed medicine' : 'Add an as-needed medicine'} onClose={onClose} color={C.meds} footer={<>
      {med && <Btn kind="danger" class="left" onClick={() => setConfirm(true)}>Remove</Btn>}
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.meds} disabled={!ok} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <input class="field" placeholder="Medicine, e.g. Children's Tylenol" aria-label="Medicine" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
        <input class="field" placeholder="Usual amount (optional), e.g. 5 mL" aria-label="Usual amount" value={amount} onInput={e => setAmount(e.currentTarget.value)} />
        <label class="lbl">For</label>
        <div class="chips">
          <Chip color={C.meds} on={who == null} onClick={() => setWho(null)}>Anyone</Chip>
          {s.house.members.map(m => <Chip key={m.id} color={m.color} on={who === m.id} onClick={() => setWho(m.id)}>{m.name}</Chip>)}
        </div>
        <label class="lbl">Wait between doses (optional)</label>
        <div class="chips">
          {WAITS.map(([v, l]) => <Chip key={l} color={C.meds} on={!customWait.trim() && wait === v} onClick={() => { setWait(v); setCustomWait('') }}>{l}</Chip>)}
          <input class="field" style={{ width: '7.5rem', minHeight: '2.5rem' }} placeholder="Other (hr)" aria-label="Other wait in hours" inputMode="decimal"
            value={customWait} onInput={e => setCustomWait(e.currentTarget.value)} />
        </div>
        <label class="lbl">Most doses in 24 hours (optional)</label>
        <input class="field" style={{ maxWidth: '8rem' }} inputMode="numeric" placeholder="e.g. 5" aria-label="Most doses in 24 hours" value={max} onInput={e => setMax(e.currentTarget.value.replace(/\D/g, ''))} />
        <div style={{ color: 'var(--faint)', fontSize: '.85rem' }}>Copy these from the package label. HomeBoard only reminds you of what you enter here.</div>
        {med && <label class="hrow"><span class="grow">Show in the list</span><Switch on={active} onChange={setActive} color={C.meds} label="Show in the list" /></label>}
      </div>
      {confirm && med && <Confirm title={`Remove ${med.name}?`} text="Doses already recorded stay in the log." ok="Remove"
        onOk={() => { deletePrnMed(med); onClose() }} onClose={() => setConfirm(false)} />}
    </Dialog>
  )
}
