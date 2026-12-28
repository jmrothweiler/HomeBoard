/*
 * The shared "house file" (HomeBoard/house.json in Nextcloud): people, stores, medications,
 * the dose log, chores, trash schedule, tabs and shopping history. Same format as the Android app,
 * and keys this version doesn't know are kept as they are.
 */
import {
  addDays, atTime, daysBetween, dayOfMonth, isoDow, isValidDate, monthLength, monthsBetween, parseStamp,
  stamp, today, weeksBetween, ymd, type LocalDate, firstOfMonth, hhmm, monthShort,
} from './dates'
import { uuid } from './dav'
import type { WeatherPlace } from './weather'
import { prnLogIn, prnLogOut, prnMedsIn, prnMedsOut, sortedLog, type PrnDose, type PrnMed } from './asNeeded'

export interface Member { id: string; name: string; color: string }
export interface Med {
  id: string; memberId: string | null; name: string; dose: string | null
  times: string[]                  // "HH:mm"
  days: number[]                   // ISO 1 = Monday … 7 = Sunday
  notes: string | null; active: boolean
  created: LocalDate               // "0001-01-01"-ish when unknown
  start?: LocalDate | null         // first day, for a medicine taken for a set time (none = from when it was added)
  end?: LocalDate | null           // last day (none = ongoing)
}

/** Whether a medicine's doses fall on a day: from the first day (or when it was added) up to the last day, if any. */
export const medRunsOn = (m: Med, day: LocalDate) => day >= (m.start ?? m.created) && (!m.end || day <= m.end)
/** A date-range medicine past its last day. */
export const medFinished = (m: Med, today: LocalDate) => !!m.end && today > m.end
export type DoseState = 'taken' | 'skipped' | 'snoozed'
export interface DoseLog { state: DoseState; at: Date; by: string | null; snoozeUntil: Date | null }
export interface GroceryUse { text: string; aisle: string | null; count: number; last: Date | null; store: string | null }

/**
 * Things bought before, to add again from the shopping list's Add box: not already on the list, at `store` when one
 * is chosen, and containing what's been typed (`query`). Names that start with it come first, then newest first.
 * Same rules as the Android app (groceryAgain in House.kt).
 */
export function groceryAgain(history: Record<string, GroceryUse>, onList: Set<string>, store: string | null, query: string, max = 40): GroceryUse[] {
  const q = query.trim().toLowerCase()
  return Object.entries(history)
    .filter(([k, g]) => !onList.has(k) && (!store || (g.store ?? '').toLowerCase() === store.toLowerCase()) && (!q || g.text.toLowerCase().includes(q)))
    .map(([, g]) => g)
    .sort((a, b) => {
      const sa = q && !a.text.toLowerCase().startsWith(q) ? 1 : 0, sb = q && !b.text.toLowerCase().startsWith(q) ? 1 : 0
      return sa - sb || (b.last?.getTime() ?? 0) - (a.last?.getTime() ?? 0) || b.count - a.count || a.text.toLowerCase().localeCompare(b.text.toLowerCase())
    })
    .slice(0, max)
}
export interface Store { id: string; name: string; color: string; website: string | null; icon: string | null }
export interface BoardInfo { id: string; name: string }

export type ChoreFreq = 'daily' | 'days' | 'weekly' | 'biweekly' | 'monthly'
export interface Chore {
  id: string; name: string; memberIds: string[]; rotate: boolean; freq: ChoreFreq
  days: number[]; start: LocalDate; stars: number; active: boolean
}
export interface ChoreDone { at: Date; by: string | null }

export interface Pickup { weekday: number; everyOther: boolean; anchor: LocalDate | null }
export interface TrashPlan {
  trash: Pickup | null; recycling: Pickup | null
  eveningBefore: boolean; morning: boolean
  delayed: LocalDate[]; done: LocalDate[]
}

export interface House {
  members: Member[]
  stores: Store[]
  meds: Med[]
  log: Record<string, DoseLog>              // medId|yyyy-MM-dd|HH:mm
  groceryHistory: Record<string, GroceryUse>  // lower-case item text
  chores: Chore[]
  choreDone: Record<string, ChoreDone>      // choreId|yyyy-MM-dd|memberId
  hiddenTabs: string[]
  trash: TrashPlan
  boards: BoardInfo[]
  weather: WeatherPlace | null      // where the forecast is for (null = the default place)
  prnMeds: PrnMed[]                 // medicines given as needed
  prnLog: PrnDose[]                 // as-needed doses given, newest first
  extra: Record<string, unknown>
}

export const DEFAULT_HIDDEN_TABS = ['chores']
export const MIN_DATE = '0001-01-01'

export const emptyTrash = (): TrashPlan => ({ trash: null, recycling: null, eveningBefore: true, morning: true, delayed: [], done: [] })

export function emptyHouse(): House {
  return { members: [], stores: [], meds: [], log: {}, groceryHistory: {}, chores: [], choreDone: {},
    hiddenTabs: [...DEFAULT_HIDDEN_TABS], trash: emptyTrash(), boards: [], weather: null, prnMeds: [], prnLog: [], extra: {} }
}

/* ---- tolerant JSON readers */
type O = Record<string, unknown>
const obj = (v: unknown): O => (v && typeof v === 'object' && !Array.isArray(v) ? v as O : {})
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
const str = (o: O, k: string): string | null => (typeof o[k] === 'string' ? o[k] as string : null)
const nonBlank = (s: string | null) => (s && s.trim() ? s : null)
const bool = (o: O, k: string, d = false): boolean => (typeof o[k] === 'boolean' ? o[k] as boolean : d)
const int = (o: O, k: string, d = 0): number => (typeof o[k] === 'number' ? Math.trunc(o[k] as number) : d)
const dateOr = (s: string | null, d: LocalDate) => (isValidDate(s) ? s : d)

export function normSlot(s: string): string | null {
  const m = /^\s*(\d{1,2}):(\d{1,2})\s*$/.exec(s)
  if (!m) return null
  const h = +m[1], mi = +m[2]
  if (h > 23 || mi > 59) return null
  return `${String(h).padStart(2, '0')}:${String(mi).padStart(2, '0')}`
}

const KNOWN = ['version', 'members', 'stores', 'meds', 'log', 'groceryHistory', 'chores', 'choreDone', 'hiddenTabs', 'trash', 'boards', 'weather', 'prnMeds', 'prnLog']

export function houseFromJson(text: string): House {
  const root = obj(JSON.parse(text))
  const extra: O = {}
  for (const k of Object.keys(root)) if (!KNOWN.includes(k)) extra[k] = root[k]
  const h: House = emptyHouse()
  h.extra = extra
  h.members = arr(root.members).map(obj).flatMap(o => {
    const id = str(o, 'id'); return id ? [{ id, name: str(o, 'name') ?? '?', color: str(o, 'color') ?? '#7c8799' }] : []
  })
  h.stores = arr(root.stores).map(obj).flatMap(o => {
    const id = str(o, 'id')
    return id ? [{ id, name: str(o, 'name') ?? '?', color: str(o, 'color') ?? '#2d9cdb', website: nonBlank(str(o, 'website')), icon: nonBlank(str(o, 'icon')) }] : []
  })
  h.meds = arr(root.meds).map(obj).flatMap(o => {
    const id = str(o, 'id')
    if (!id) return []
    const times = Array.from(new Set(arr(o.times).flatMap(t => (typeof t === 'string' ? [normSlot(t)].filter(Boolean) as string[] : [])))).sort()
    let days = Array.from(new Set(arr(o.days).filter((d): d is number => typeof d === 'number').map(Math.trunc).filter(d => d >= 1 && d <= 7))).sort()
    if (!days.length) days = [1, 2, 3, 4, 5, 6, 7]
    return [{ id, memberId: str(o, 'memberId'), name: str(o, 'name') ?? '?', dose: str(o, 'dose'), times, days,
      notes: str(o, 'notes'), active: bool(o, 'active', true), created: dateOr(str(o, 'created'), MIN_DATE),
      start: isValidDate(str(o, 'start')) ? str(o, 'start') : null, end: isValidDate(str(o, 'end')) ? str(o, 'end') : null }]
  })
  for (const [k, v] of Object.entries(obj(root.log))) {
    const o = obj(v)
    const state = (str(o, 'state') ?? '').toLowerCase()
    const at = parseStamp(str(o, 'at'))
    if (!['taken', 'skipped', 'snoozed'].includes(state) || !at) continue
    h.log[k] = { state: state as DoseState, at, by: str(o, 'by'), snoozeUntil: parseStamp(str(o, 'snoozeUntil')) }
  }
  for (const [k, v] of Object.entries(obj(root.groceryHistory))) {
    const o = obj(v)
    h.groceryHistory[k] = { text: str(o, 'text') ?? k, aisle: str(o, 'aisle'), count: int(o, 'count', 1), last: parseStamp(str(o, 'last')), store: str(o, 'store') }
  }
  h.chores = arr(root.chores).map(obj).flatMap(o => {
    const id = str(o, 'id')
    if (!id) return []
    const f = (str(o, 'freq') ?? 'daily').toLowerCase()
    return [{
      id, name: str(o, 'name') ?? '?',
      memberIds: arr(o.memberIds).filter((x): x is string => typeof x === 'string'),
      rotate: bool(o, 'rotate'),
      freq: (['daily', 'days', 'weekly', 'biweekly', 'monthly'].includes(f) ? f : 'daily') as ChoreFreq,
      days: Array.from(new Set(arr(o.days).filter((d): d is number => typeof d === 'number').map(Math.trunc).filter(d => d >= 1 && d <= 7))).sort(),
      start: dateOr(str(o, 'start'), '2026-01-04'),
      stars: Math.min(3, Math.max(0, int(o, 'stars'))),
      active: bool(o, 'active', true),
    }]
  })
  for (const [k, v] of Object.entries(obj(root.choreDone))) {
    const o = obj(v); const at = parseStamp(str(o, 'at'))
    if (at) h.choreDone[k] = { at, by: str(o, 'by') }
  }
  h.hiddenTabs = 'hiddenTabs' in root ? arr(root.hiddenTabs).filter((x): x is string => typeof x === 'string') : [...DEFAULT_HIDDEN_TABS]
  const t = obj(root.trash)
  const pickup = (v: unknown): Pickup | null => {
    if (!v || typeof v !== 'object') return null
    const o = v as O
    const wd = typeof o.weekday === 'number' ? Math.trunc(o.weekday) : 0
    if (wd < 1 || wd > 7) return null
    const a = str(o, 'anchor')
    return { weekday: wd, everyOther: bool(o, 'everyOther'), anchor: isValidDate(a) ? a : null }
  }
  const dates = (v: unknown) => Array.from(new Set(arr(v).filter((s): s is string => isValidDate(s as string)))).sort()
  h.trash = { trash: pickup(t.trash), recycling: pickup(t.recycling), eveningBefore: bool(t, 'eveningBefore', true),
    morning: bool(t, 'morning', true), delayed: dates(t.delayed), done: dates(t.done) }
  h.boards = arr(root.boards).map(obj).flatMap(o => { const id = str(o, 'id'); return id ? [{ id, name: str(o, 'name') ?? 'Board' }] : [] })
  h.prnMeds = prnMedsIn(root.prnMeds)
  h.prnLog = prnLogIn(root.prnLog)
  const w = obj(root.weather)
  if (typeof w.lat === 'number' && typeof w.lon === 'number' && Math.abs(w.lat) <= 90 && Math.abs(w.lon) <= 180) {
    h.weather = { name: str(w, 'name') ?? 'Home', lat: w.lat, lon: w.lon, query: str(w, 'query') }
  }
  return h
}

const sortedEntries = <T>(m: Record<string, T>) => Object.keys(m).sort().map(k => [k, m[k]] as [string, T])

export function houseToJson(h: House): string {
  const m: O = { ...h.extra }
  m.version = 1
  m.members = h.members.map(x => ({ id: x.id, name: x.name, color: x.color }))
  m.meds = h.meds.map(x => ({ id: x.id, memberId: x.memberId, name: x.name, dose: x.dose, times: x.times,
    days: [...x.days].sort(), notes: x.notes, active: x.active, created: x.created === MIN_DATE ? '-999999999-01-01' : x.created,
    start: x.start ?? null, end: x.end ?? null }))
  m.log = Object.fromEntries(sortedEntries(h.log).map(([k, l]) => [k, { state: l.state, at: stamp(l.at), by: l.by, snoozeUntil: l.snoozeUntil ? stamp(l.snoozeUntil) : null }]))
  m.stores = h.stores.map(s => ({ id: s.id, name: s.name, color: s.color, website: s.website, icon: s.icon }))
  m.chores = h.chores.map(c => ({ id: c.id, name: c.name, memberIds: c.memberIds, rotate: c.rotate, freq: c.freq,
    days: [...c.days].sort(), start: c.start, stars: c.stars, active: c.active }))
  m.choreDone = Object.fromEntries(sortedEntries(h.choreDone).map(([k, d]) => [k, { at: stamp(d.at), by: d.by }]))
  m.hiddenTabs = [...h.hiddenTabs].sort()
  const p = (x: Pickup | null) => (x ? { weekday: x.weekday, everyOther: x.everyOther, anchor: x.anchor } : null)
  m.trash = { trash: p(h.trash.trash), recycling: p(h.trash.recycling), eveningBefore: h.trash.eveningBefore,
    morning: h.trash.morning, delayed: [...h.trash.delayed].sort(), done: [...h.trash.done].sort() }
  m.boards = h.boards.map(b => ({ id: b.id, name: b.name }))
  m.prnMeds = prnMedsOut(h.prnMeds)
  m.prnLog = prnLogOut(h.prnLog)
  if (h.weather) m.weather = { name: h.weather.name, lat: h.weather.lat, lon: h.weather.lon, query: h.weather.query }
  m.groceryHistory = Object.fromEntries(Object.entries(h.groceryHistory).map(([k, g]) =>
    [k, { text: g.text, aisle: g.aisle, count: g.count, last: g.last ? stamp(g.last) : null, store: g.store }]))
  return JSON.stringify(m, null, 2) + '\n'
}

/* ---- lookups and edits (all return new objects) */

export const newId = () => uuid().slice(0, 12)
export const logKey = (medId: string, day: LocalDate, slot: string) => `${medId}|${day}|${slot}`
const ieq = (a: string, b: string) => a.localeCompare(b, undefined, { sensitivity: 'accent' }) === 0 || a.toLowerCase() === b.toLowerCase()

export const memberById = (h: House, id: string | null | undefined) => h.members.find(m => m.id === id)
export const memberByName = (h: House, n: string) => h.members.find(m => ieq(m.name, n))
export const storeByName = (h: House, n: string) => h.stores.find(s => ieq(s.name, n))

function keepRecent<T>(m: Record<string, T>, days = 60): Record<string, T> {
  const cutoff = addDays(today(), -days)
  return Object.fromEntries(Object.entries(m).filter(([k]) => (k.split('|')[1] ?? '') >= cutoff))
}

export function withLog(h: House, medId: string, day: LocalDate, slot: string, entry: DoseLog | null): House {
  const log = { ...h.log }
  const k = logKey(medId, day, slot)
  if (entry) log[k] = entry; else delete log[k]
  return { ...h, log } // medication history is kept for good (older years could move to archive files if house.json gets big)
}

export function withChoreDone(h: House, key: string, done: ChoreDone | null): House {
  const m = { ...h.choreDone }
  if (done) m[key] = done; else delete m[key]
  return { ...h, choreDone: keepRecent(m) }
}

/** Adds or replaces an as-needed dose (same id), dropping doses older than 60 days. */
export function withPrnDose(h: House, d: PrnDose, remove = false): House {
  const rest = h.prnLog.filter(x => x.id !== d.id)
  return { ...h, prnLog: sortedLog(remove ? rest : [...rest, d]) }
}

export function recordGrocery(h: House, text: string, aisle: string | null, now: Date, store: string | null = null): House {
  const k = text.trim().toLowerCase()
  const old = h.groceryHistory[k]
  const g: GroceryUse = { text: text.trim(), aisle: aisle ?? old?.aisle ?? null, count: (old?.count ?? 0) + 1, last: now, store: store ?? old?.store ?? null }
  return { ...h, groceryHistory: { ...h.groceryHistory, [k]: g } }
}

/** Replaces the item with the same id, or appends it. */
export function upsert<T extends { id: string }>(list: T[], item: T): T[] {
  return list.some(x => x.id === item.id) ? list.map(x => (x.id === item.id ? item : x)) : [...list, item]
}

/* ------------------------------------------------------------------ doses */

export type DoseStatus = 'taken' | 'skipped' | 'upcoming' | 'snoozed' | 'due' | 'missed'
export interface Dose { med: Med; day: LocalDate; slot: string; status: DoseStatus; log: DoseLog | null }
export const doseAt = (d: Dose) => atTime(d.day, d.slot)
export const doseKey = (d: Dose) => logKey(d.med.id, d.day, d.slot)

export const ALERT_WINDOW_MINUTES = 240

export function dosesForDay(h: House, day: LocalDate, now: Date): Dose[] {
  const out: Dose[] = []
  for (const m of h.meds) {
    if (!m.active || !m.days.includes(isoDow(day)) || !medRunsOn(m, day)) continue
    for (const slot of m.times) {
      const at = atTime(day, slot)
      const lg = h.log[logKey(m.id, day, slot)] ?? null
      let status: DoseStatus
      if (lg?.state === 'taken') status = 'taken'
      else if (lg?.state === 'skipped') status = 'skipped'
      else if (at > now) status = 'upcoming'
      else if (lg?.state === 'snoozed' && lg.snoozeUntil && lg.snoozeUntil > now) status = 'snoozed'
      else if ((now.getTime() - at.getTime()) / 60000 > ALERT_WINDOW_MINUTES) status = 'missed'
      else status = 'due'
      out.push({ med: m, day, slot, status, log: lg })
    }
  }
  return out.sort((a, b) => a.slot.localeCompare(b.slot) || a.med.name.localeCompare(b.med.name))
}

/** For a date range: how many days, how many doses, and when the last dose is. */
export function medCourse(start: LocalDate, end: LocalDate, weekdays: number[], times: string[]): { days: number; doses: number; last: Date | null } {
  if (end < start) return { days: 0, doses: 0, last: null }
  let n = 0, lastDay: LocalDate | null = null
  for (let d = start; d <= end; d = addDays(d, 1)) if (weekdays.includes(isoDow(d))) { n += times.length; lastDay = d }
  const lastTime = [...times].sort().pop()
  return { days: daysBetween(start, end) + 1, doses: n, last: lastDay && lastTime ? atTime(lastDay, lastTime) : null }
}

/** "Nov 9 – Nov 18 · 10 days left", "Starts Nov 12 · 5 days", "… · last day today", "Oct 20 – Oct 29" (finished); null if ongoing. */
export function medRangeTag(m: Med, today: LocalDate): string | null {
  if (!m.end) return null
  const start = m.start ?? m.created, end = m.end
  const md = (d: LocalDate) => `${monthShort(d)} ${dayOfMonth(d)}`
  const total = daysBetween(start, end) + 1
  if (today > end) return `${md(start)} – ${md(end)}`
  if (today < start) return `Starts ${md(start)} · ${total} ${total === 1 ? 'day' : 'days'}`
  if (today === end) return `${md(start)} – ${md(end)} · last day today`
  return `${md(start)} – ${md(end)} · ${daysBetween(today, end) + 1} days left`
}

/** Doses needing attention now, including late-evening ones from yesterday. */
export function dosesDue(h: House, now: Date): Dose[] {
  const d = ymd(now)
  return [...dosesForDay(h, addDays(d, -1), now), ...dosesForDay(h, d, now)].filter(x => x.status === 'due')
}

/* ------------------------------------------------------------------ chores */

export interface ChoreTask { chore: Chore; day: LocalDate; memberId: string; done: ChoreDone | null }
export const choreKey = (choreId: string, day: LocalDate, memberId: string) => `${choreId}|${day}|${memberId}`

export function occursOn(c: Chore, d: LocalDate): boolean {
  if (!c.active || d < c.start) return false
  switch (c.freq) {
    case 'daily': return true
    case 'days': return c.days.includes(isoDow(d))
    case 'weekly': return isoDow(d) === isoDow(c.start)
    case 'biweekly': return isoDow(d) === isoDow(c.start) && weeksBetween(c.start, d) % 2 === 0
    case 'monthly': return dayOfMonth(d) === Math.min(dayOfMonth(c.start), monthLength(d))
  }
}

/** How many times the chore has come up before d (for taking turns). */
export function occurrencesBefore(c: Chore, d: LocalDate): number {
  let n: number
  switch (c.freq) {
    case 'daily': n = daysBetween(c.start, d); break
    case 'weekly': n = weeksBetween(c.start, d); break
    case 'biweekly': n = Math.trunc(weeksBetween(c.start, d) / 2); break
    case 'monthly': n = monthsBetween(firstOfMonth(c.start), firstOfMonth(d)); break
    case 'days': {
      const days = daysBetween(c.start, d)
      const weeks = Math.trunc(days / 7)
      n = weeks * c.days.length
      let x = addDays(c.start, weeks * 7)
      while (x < d) { if (c.days.includes(isoDow(x))) n++; x = addDays(x, 1) }
      break
    }
  }
  return Math.max(0, n)
}

export function choresForDay(h: House, d: LocalDate): ChoreTask[] {
  const out: ChoreTask[] = []
  for (const c of h.chores) {
    if (!occursOn(c, d)) continue
    const people = c.memberIds.filter(id => h.members.some(m => m.id === id))
    if (!people.length) continue
    const who = c.rotate && people.length > 1 ? [people[occurrencesBefore(c, d) % people.length]] : people
    for (const m of who) out.push({ chore: c, day: d, memberId: m, done: h.choreDone[choreKey(c.id, d, m)] ?? null })
  }
  return out.sort((a, b) => (Number(!!a.done) - Number(!!b.done)) || a.chore.name.toLowerCase().localeCompare(b.chore.name.toLowerCase()))
}

/** Sunday of d's week. */
export const sundayOf = (d: LocalDate) => addDays(d, -(isoDow(d) % 7))

export function starsThisWeek(h: House, memberId: string, d: LocalDate): number {
  const ws = sundayOf(d)
  let n = 0
  for (let i = 0; i < 7; i++) for (const t of choresForDay(h, addDays(ws, i))) if (t.memberId === memberId && t.done) n += t.chore.stars
  return n
}

/* ------------------------------------------------------------------ trash & recycling */

export function pickupScheduled(p: Pickup, d: LocalDate): boolean {
  if (isoDow(d) !== p.weekday) return false
  if (!p.everyOther || !p.anchor) return true
  const weeks = daysBetween(sundayOf(p.anchor), sundayOf(d)) / 7
  return ((weeks % 2) + 2) % 2 === 0
}

export interface Bins { trash: boolean; recycling: boolean }
export interface TrashAlert { day: LocalDate; bins: Bins; tomorrow: boolean }

function pickupOn(t: TrashPlan, p: Pickup | null, d: LocalDate): boolean {
  if (!p) return false
  const y = addDays(d, -1)
  return (pickupScheduled(p, d) && !t.delayed.includes(d)) || (pickupScheduled(p, y) && t.delayed.includes(y))
}

export const binsOn = (t: TrashPlan, d: LocalDate): Bins => ({ trash: pickupOn(t, t.trash, d), recycling: pickupOn(t, t.recycling, d) })
const any = (b: Bins) => b.trash || b.recycling

export function nextPickup(t: TrashPlan, from: LocalDate): LocalDate | null {
  for (let i = 0; i <= 20; i++) { const d = addDays(from, i); if (any(binsOn(t, d))) return d }
  return null
}

export function trashAlert(t: TrashPlan, now: Date): TrashAlert | null {
  const d = ymd(now)
  const time = hhmm(now)
  const b = binsOn(t, d)
  if (t.morning && any(b) && !t.done.includes(d) && time < '18:00') return { day: d, bins: b, tomorrow: false }
  const tm = addDays(d, 1)
  const bt = binsOn(t, tm)
  if (t.eveningBefore && any(bt) && !t.done.includes(tm) && time >= '17:00') return { day: tm, bins: bt, tomorrow: true }
  return null
}

export function prunedTrash(t: TrashPlan, d: LocalDate): TrashPlan {
  const cut = addDays(d, -14)
  return { ...t, delayed: t.delayed.filter(x => x >= cut), done: t.done.filter(x => x >= cut) }
}
