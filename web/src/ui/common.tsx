import type { ComponentChildren, JSX } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { ICONS } from '../icons'
import { state, storeIconUrl } from '../app'
import type { Dose, Member, Store } from '../core/house'
import { memberById } from '../core/house'
import { atTime, clock } from '../core/dates'

export const C = {
  today: 'var(--today)', calendar: 'var(--calendar)', todo: 'var(--todo)', grocery: 'var(--grocery)', meds: 'var(--meds)',
  settings: 'var(--settings)', meal: 'var(--meal)', chore: 'var(--chore)', board: 'var(--board)', weather: 'var(--weather)',
}

/** Colors offered for people, stores and other things. */
/** Colors offered for calendars and events. */
export const CAL_COLORS = ['#1e6fd9', '#2d9cdb', '#14b8a6', '#22b573', '#84cc16', '#e8a100', '#ff7a3d', '#d14343', '#ec4899', '#8b5cf6', '#795548']

export const SWATCHES = ['#2d9cdb', '#ec4899', '#22b573', '#ff7a3d', '#8b5cf6', '#ffc24b', '#14b8a6', '#f0444f', '#64748b']

const cv = (c: string) => ({ '--c': c } as JSX.CSSProperties)

export function Icon({ name, class: cls }: { name: string; class?: string }) {
  return <span class={cls ?? 'ic'} aria-hidden="true" dangerouslySetInnerHTML={{ __html: ICONS[name] ?? '' }} />
}

export function Section(p: { title: string; color: string; action?: ComponentChildren; children?: ComponentChildren; flush?: boolean }) {
  return (
    <section class="sec" style={cv(p.color)}>
      <div class="stripe" />
      <div class="hd"><span class="title">{p.title}</span>{p.action}</div>
      <div class={p.flush ? 'bd flush' : 'bd'}>{p.children}</div>
    </section>
  )
}

export function Link(p: { color?: string; onClick: () => void; children: ComponentChildren }) {
  return <button class="link" style={p.color ? cv(p.color) : undefined} onClick={p.onClick}>{p.children}</button>
}

export const Empty = ({ children }: { children: ComponentChildren }) => <div class="empty">{children}</div>

export function Btn(p: { kind?: 'pri' | 'good' | 'danger' | 'ghost'; sm?: boolean; color?: string; onClick?: () => void; disabled?: boolean; type?: 'submit' | 'button'; children: ComponentChildren; title?: string; class?: string }) {
  return (
    <button type={p.type ?? 'button'} title={p.title} class={['btn', p.kind, p.sm && 'sm', p.class].filter(Boolean).join(' ')}
      style={p.color ? cv(p.color) : undefined} onClick={p.onClick} disabled={p.disabled}>{p.children}</button>
  )
}

export const Dot = ({ color, size = 0.65 }: { color: string; size?: number }) =>
  <span class="dot" style={{ background: color, width: size + 'rem', height: size + 'rem' }} />

export function MemberTag({ m }: { m: Member | undefined | null }) {
  if (!m) return <span class="tag" style={{ color: 'var(--faint)' }}>Everyone</span>
  return <span class="tag"><Dot color={m.color} />{m.name}</span>
}

export function Check({ on, color, onClick, label, ring }: { on: boolean; color: string; onClick: () => void; label: string; ring?: boolean }) {
  return (
    <button class={on ? 'chk on' : 'chk'} style={{ ...cv(color), ...(ring && !on ? { borderColor: `color-mix(in srgb, ${color} 55%, transparent)` } : {}) }} onClick={onClick} aria-pressed={on} aria-label={label}>
      {on && <svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5" fill="none" stroke="#fff" stroke-width="3" stroke-linecap="round" stroke-linejoin="round" /></svg>}
    </button>
  )
}

export function Chip(p: { color: string; on?: boolean; dashed?: boolean; disabled?: boolean; onClick?: () => void; children: ComponentChildren; title?: string }) {
  return <button class={['chip', p.on && 'on', p.dashed && 'dashed', p.disabled && 'off'].filter(Boolean).join(' ')} style={cv(p.color)} onClick={p.onClick} title={p.title}
    disabled={p.disabled}>{p.children}</button>
}

export function Switch({ on, onChange, color, label }: { on: boolean; onChange: (v: boolean) => void; color?: string; label: string }) {
  return <button class={on ? 'switch on' : 'switch'} style={color ? cv(color) : undefined} role="switch" aria-checked={on} aria-label={label} onClick={() => onChange(!on)} />
}

export function Seg<T extends string | number | boolean>({ value, options, onChange }: { value: T; options: [T, string][]; onChange: (v: T) => void }) {
  return <div class="seg">{options.map(([v, l]) => <button key={String(v)} class={v === value ? 'on' : ''} onClick={() => onChange(v)}>{l}</button>)}</div>
}

/** "1 MISSED" in red for a card's header, or nothing. */
export function MissedCount({ doses }: { doses: Dose[] }) {
  const n = doses.filter(d => d.status === 'missed').length
  return n ? <span class="missed-count">{n} MISSED</span> : null
}

/** Hours (or minutes) since a time: "5 hr ago", "40 min ago". */
export function agoText(from: Date, now: Date): string {
  const min = Math.max(0, Math.round((now.getTime() - from.getTime()) / 60000))
  return min < 60 ? `${min} min ago` : `${Math.floor(min / 60)} hr ago`
}

/** What a scheduled dose's status line says, and its color. */
export function doseStatusText(d: Dose, now: Date): [string, string] {
  switch (d.status) {
    case 'taken': return [`✓ Given ${d.log ? clock(d.log.at) : ''}`.trim(), 'var(--good)']
    case 'skipped': return ['Skipped', 'var(--neutral)']
    case 'snoozed': return [d.log?.snoozeUntil ? `Snoozed until ${clock(d.log.snoozeUntil)}` : 'Snoozed', 'var(--warn)']
    case 'due': return ['Due now', 'var(--bad)']
    case 'missed': return [`⚠ Missed — ${agoText(atTime(d.day, d.slot), now)}`, 'var(--bad)']
    default: return ['Later today', 'var(--faint)']
  }
}

/**
 * One scheduled dose. The status is in the line under the name; the button says what it does:
 * "Give now" when it's due, "Mark given" otherwise (a missed dose first asks when it was given), and "Undo" once it's done.
 * A missed dose's row turns red.
 */
export function DoseRow({ d, onTake, onUndo, actions = true }: { d: Dose; onTake: (at?: Date) => void; onUndo: () => void; actions?: boolean }) {
  const m = memberById(state.house, d.med.memberId)
  const [asking, setAsking] = useState(false)
  const [text, color] = doseStatusText(d, state.now)
  const now = d.status === 'due' || d.status === 'snoozed'
  const done = d.status === 'taken' || d.status === 'skipped'
  const missed = d.status === 'missed'
  return (
    <div class={missed ? 'row dose missed' : 'row dose'}>
      <span class="dose-t">{slot(d.slot)}</span>
      <div class="grow">
        <div class="t ellipsis">{d.med.name}</div>
        <div class="s"><MemberTag m={m} />{d.med.dose && <span>· {d.med.dose}</span>}</div>
        <div class="dose-st" style={{ color }}>{text}</div>
      </div>
      {actions && (done ? <button class="undo-link" onClick={onUndo}>Undo</button>
        : now ? <Btn kind="good" sm onClick={() => onTake()}>Give now</Btn>
        : <Btn sm class={missed ? 'btn-missed' : 'btn-plain'} onClick={() => missed ? setAsking(true) : onTake()}>Mark given</Btn>)}
      {asking && <WhenGivenDialog d={d} onClose={() => setAsking(false)} onDone={at => { setAsking(false); onTake(at) }} />}
    </div>
  )
}

/** Asks when a missed dose was given: just now, at the scheduled time, or another time that day. */
function WhenGivenDialog({ d, onClose, onDone }: { d: Dose; onClose: () => void; onDone: (at: Date) => void }) {
  const [pick, setPick] = useState<'now' | 'slot' | 'other'>('now')
  const [other, setOther] = useState(d.slot)
  const m = memberById(state.house, d.med.memberId)
  const at = pick === 'now' ? new Date() : atTime(d.day, pick === 'slot' ? d.slot : other)
  const ok = pick === 'now' || (!!other && at.getTime() <= Date.now())
  return (
    <Dialog title={`Mark ${d.med.name} as given?`} onClose={onClose} color="var(--meds)" footer={<>
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="good" disabled={!ok} onClick={() => onDone(at)}>Mark given</Btn>
    </>}>
      <div class="form">
        <div style={{ color: 'var(--muted)' }}>{[m?.name, d.med.dose, `was due ${slot(d.slot)}`].filter(Boolean).join(' · ')}</div>
        <label class="lbl">When was it given?</label>
        <div class="chips">
          <Chip color="var(--meds)" on={pick === 'now'} onClick={() => setPick('now')}>Just now</Chip>
          <Chip color="var(--meds)" on={pick === 'slot'} onClick={() => setPick('slot')}>At {slot(d.slot)}</Chip>
          <Chip color="var(--meds)" on={pick === 'other'} onClick={() => setPick('other')}>Other time…</Chip>
        </div>
        {pick === 'other' && <input class="field" type="time" aria-label="Time given" value={other} onInput={e => setOther(e.currentTarget.value)} />}
        {!ok && <div style={{ color: 'var(--bad)', fontSize: '.9rem' }}>That time hasn't happened yet.</div>}
      </div>
    </Dialog>
  )
}

export const slot = (s: string) => { const [h, m] = s.split(':').map(Number); return clock(new Date(2000, 0, 1, h, m)) }

/* ---------------------------------------------------------------- dialogs */

export function Dialog(p: { title: string; onClose: () => void; children: ComponentChildren; footer?: ComponentChildren; wide?: boolean; color?: string }) {
  useEffect(() => {
    const k = (e: KeyboardEvent) => { if (e.key === 'Escape') p.onClose() }
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [p.onClose])
  return (
    <div class="scrim" onMouseDown={e => { if (e.target === e.currentTarget) p.onClose() }}>
      <div class={p.wide ? 'dialog wide' : 'dialog'} role="dialog" aria-modal="true" aria-label={p.title} style={p.color ? cv(p.color) : undefined}>
        <header><h2>{p.title}</h2><button class="x" onClick={p.onClose} aria-label="Close">×</button></header>
        <div class="content">{p.children}</div>
        {p.footer && <footer>{p.footer}</footer>}
      </div>
    </div>
  )
}

export function Confirm(p: { title: string; text: string; ok: string; onOk: () => void; onClose: () => void }) {
  return (
    <Dialog title={p.title} onClose={p.onClose} footer={<>
      <Btn onClick={p.onClose}>Cancel</Btn>
      <Btn kind="pri" color="var(--bad)" onClick={() => { p.onOk(); p.onClose() }}>{p.ok}</Btn>
    </>}>
      <p style={{ margin: 0, color: 'var(--muted)', lineHeight: 1.5 }}>{p.text}</p>
    </Dialog>
  )
}

/** One-line text prompt (rename, new list, …). */
export function Prompt(p: { title: string; label: string; initial?: string; ok: string; onOk: (v: string) => void; onClose: () => void; color?: string }) {
  const [v, setV] = useState(p.initial ?? '')
  const ref = useRef<HTMLInputElement>(null)
  useEffect(() => { ref.current?.focus(); ref.current?.select() }, [])
  const done = () => { if (v.trim()) { p.onOk(v.trim()); p.onClose() } }
  return (
    <Dialog title={p.title} onClose={p.onClose} color={p.color} footer={<><Btn onClick={p.onClose}>Cancel</Btn><Btn kind="pri" color={p.color} onClick={done} disabled={!v.trim()}>{p.ok}</Btn></>}>
      <input ref={ref} class="field" placeholder={p.label} aria-label={p.label} value={v} onInput={e => setV(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && done()} />
    </Dialog>
  )
}

/** Preset swatches plus a "custom color" swatch. */
/**
 * Swatches plus a custom-colour circle. With `commit`, a custom colour is reported once it's chosen rather than
 * continuously while dragging (for colours that are saved straight away).
 */
export function ColorPicker({ value, onChange, options = SWATCHES, round = true, commit = false }: { value: string; onChange: (c: string) => void; options?: string[]; round?: boolean; commit?: boolean }) {
  const custom = !!value && !options.some(o => o.toLowerCase() === value.toLowerCase())
  const r = round ? '50%' : '8px'
  return (
    <div class="swatches">
      {options.map(c => <button key={c} class={c.toLowerCase() === value.toLowerCase() ? 'swatch on' : 'swatch'} style={{ background: c, borderRadius: r }} onClick={() => onChange(c)} aria-label={c} />)}
      <label class={custom ? 'swatch custom on' : 'swatch custom'} style={{ borderRadius: r, ...(custom ? { background: value } : {}) }} title="Custom color">
        {/* Same as the Android app: a rainbow with "+", or the chosen custom color with "✎". */}
        <span class="mark" aria-hidden="true">{custom ? '✎' : '+'}</span>
        <input type="color" value={/^#[0-9a-f]{6}$/i.test(value) ? value : '#888888'} {...(commit ? { onChange: (e: Event) => onChange((e.currentTarget as HTMLInputElement).value) } : { onInput: (e: Event) => onChange((e.currentTarget as HTMLInputElement).value) })} aria-label="Custom color" />
      </label>
    </div>
  )
}

export function StoreIcon({ store, size = 1.5, dot }: { store: Store | null | undefined; size?: number; dot?: string }) {
  const url = storeIconUrl(store)
  const [bad, setBad] = useState(false)
  useEffect(() => setBad(false), [url])
  if (!store) return null
  if (!url || bad) return <Dot color={dot ?? store.color} />
  return <img class="store-ic" src={url} alt="" style={{ width: size + 'rem', height: size + 'rem', '--sc': store.color }} onError={() => setBad(true)} />
}

/** Live clock, refreshing every few seconds. */
export function useNow(ms = 15000): Date {
  const [now, setNow] = useState(new Date())
  useEffect(() => { const t = setInterval(() => setNow(new Date()), ms); return () => clearInterval(t) }, [ms])
  return now
}
