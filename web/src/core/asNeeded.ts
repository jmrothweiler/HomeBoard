/*
 * As-needed ("PRN") medicines (port of the Android app's AsNeeded.kt). Nothing is scheduled; the household
 * records each dose when it's given. A medicine can have an optional wait between doses and an optional
 * most-doses-in-24-hours, copied from its label, so HomeBoard can say "OK now" or "Next OK 1:40 PM".
 * HomeBoard never suggests amounts or limits itself.
 */
import { clock, parseStamp, stamp } from './dates'

/** One amount of a medicine and who gets it, e.g. "5 mL" for Leo and Ava. No people = anyone. */
export interface PrnAmount { amount: string | null; memberIds: string[] }

/** A medicine the household gives as needed, with a dose per person (or group of people). */
export interface PrnMed {
  id: string; name: string; doses: PrnAmount[]
  waitMinutes: number | null; maxPerDay: number | null; active: boolean
}

/** Everyone with their own dose, in the order they were set up. */
export const peopleOf = (m: PrnMed) => [...new Set(m.doses.flatMap(d => d.memberIds))]
/** True when one of the doses is for anyone. */
export const forAnyone = (m: PrnMed) => !m.doses.length || m.doses.some(d => !d.memberIds.length)

/**
 * The doses memberId can have: the ones naming them, else the ones for anyone. A person can be in more than
 * one dose (e.g. 5 mL or 7.5 mL). With nobody chosen, every dose.
 */
export function dosesFor(m: PrnMed, memberId: string | null): PrnAmount[] {
  if (memberId == null) return m.doses
  const mine = m.doses.filter(d => d.memberIds.includes(memberId))
  return mine.length ? mine : m.doses.filter(d => !d.memberIds.length)
}

/** The dose to fill in for memberId: only when exactly one fits. */
export function doseFor(m: PrnMed, memberId: string | null): PrnAmount | null {
  const l = dosesFor(m, memberId)
  return l.length === 1 ? l[0] : null
}

/** Whether memberId can be given m (nobody chosen yet counts as yes). */
export const canGive = (m: PrnMed, memberId: string | null) => memberId == null || !m.doses.length || dosesFor(m, memberId).length > 0

/** The one person a medicine is for, if it's for exactly one person. */
export const onlyPerson = (m: PrnMed) => { const p = peopleOf(m); return p.length === 1 && !forAnyone(m) ? p[0] : null }

/** One dose given. medId null for a one-off medicine that isn't set up. */
export interface PrnDose {
  id: string; medId: string | null; name: string; amount: string | null; memberId: string | null
  at: Date; by: string | null; note: string | null
}

export interface PrnStatus { last: PrnDose | null; nextOk: Date | null; okNow: boolean; in24h: number; limited: boolean }

/** Medication history (scheduled and as-needed) is kept a year, so exports can reach back that far. */
export const KEEP_DAYS = 366
const H = 3600000

export const matches = (d: PrnDose, m: PrnMed) => d.medId === m.id || (d.medId == null && d.name.toLowerCase() === m.name.toLowerCase())

/** The one person a medicine is for, or whoever had it most recently. */
export function personFor(m: PrnMed, log: PrnDose[]): string | null {
  const only = onlyPerson(m)
  if (only) return only
  let best: PrnDose | null = null
  for (const d of log) if (matches(d, m) && (!best || d.at > best.at)) best = d
  return best?.memberId ?? null
}

/** How long a medicine stays on Today's list after it becomes OK to give again. */
export const SHOW_AFTER_OK_HOURS = 8

/**
 * The doses for Today's list, newest first: everything given today, plus each person's latest dose of a
 * medicine while it isn't OK to give again yet, and for SHOW_AFTER_OK_HOURS after it becomes OK
 * (for a medicine without a wait, that's counted from the dose).
 */
export function prnForToday(meds: PrnMed[], log: PrnDose[], now: Date): PrnDose[] {
  const sameDay = (a: Date) => a.getFullYear() === now.getFullYear() && a.getMonth() === now.getMonth() && a.getDate() === now.getDate()
  const latest = new Map<string, PrnDose>()
  for (const d of log) {
    const k = (d.medId ?? d.name.toLowerCase()) + '|' + (d.memberId ?? '')
    const cur = latest.get(k)
    if (!cur || d.at > cur.at) latest.set(k, d)
  }
  const latestIds = new Set([...latest.values()].map(d => d.id))
  return log.filter(d => {
    if (sameDay(d.at)) return true
    if (!latestIds.has(d.id) || d.at > now) return false
    const m = meds.find(x => matches(d, x))
    const okAt = (m && prnStatus(m, d.memberId, log, now).nextOk) || d.at
    const from = okAt > d.at ? okAt : d.at
    return now.getTime() < from.getTime() + SHOW_AFTER_OK_HOURS * 3600000
  }).sort((a, b) => b.at.getTime() - a.at.getTime())
}

export function prnStatus(m: PrnMed, memberId: string | null, log: PrnDose[], now: Date, excludeId: string | null = null): PrnStatus {
  const mine = log.filter(d => matches(d, m) && d.memberId === memberId && d.id !== excludeId && d.at <= now)
  let last: PrnDose | null = null
  for (const d of mine) if (!last || d.at > last.at) last = d
  const window = mine.filter(d => d.at.getTime() > now.getTime() - 24 * H).sort((a, b) => a.at.getTime() - b.at.getTime())
  const wait = m.waitMinutes ?? 0, max = m.maxPerDay ?? 0
  let next: Date | null = null
  if (last && wait > 0) next = new Date(last.at.getTime() + wait * 60000)
  if (max > 0 && window.length >= max) {
    const freeAt = new Date(window[window.length - max].at.getTime() + 24 * H)
    if (!next || freeAt > next) next = freeAt
  }
  return { last, nextOk: next, okNow: !next || next <= now, in24h: window.length, limited: wait > 0 || max > 0 }
}

export function ago(ms: number): string {
  const m = Math.max(0, Math.floor(ms / 60000))
  if (m < 1) return 'just before'
  if (m < 60) return `${m} min earlier`
  if (m % 60 === 0 || m >= 600) return `${Math.floor((m + 30) / 60)} hr earlier`
  return `${Math.floor(m / 60)} hr ${m % 60} min earlier`
}

/** 240 → "4 hours", 90 → "1 hr 30 min" */
export function waitText(minutes: number): string {
  if (minutes % 60 === 0) return `${minutes / 60} hour${minutes === 60 ? '' : 's'}`
  if (minutes > 60) return `${Math.floor(minutes / 60)} hr ${minutes % 60} min`
  return `${minutes} min`
}

/** A warning for giving m to memberId at `at`, or null when it's fine. Only uses the limits the household entered. */
export function prnWarning(m: PrnMed, memberId: string | null, at: Date, log: PrnDose[], who: string | null, editingId: string | null = null): string | null {
  const s = prnStatus(m, memberId, log, at, editingId)
  const max = m.maxPerDay ?? 0
  if (s.okNow || (!s.last && max === 0)) return null
  const name = who ?? 'They'
  if (max > 0 && s.in24h >= max) return `${name} already had ${max} dose${max === 1 ? '' : 's'} of ${m.name} in the 24 hours before then. You set at most ${max} a day.`
  if (!s.last) return null
  return `${name} had ${m.name} at ${clock(s.last.at)} (${ago(at.getTime() - s.last.at.getTime())}). You set every ${waitText(m.waitMinutes ?? 0)}.`
}

/** Short label for a medicine's limits, e.g. "Every 4 hr · max 5/day". */
export function limitsText(m: PrnMed): string | null {
  const parts: string[] = []
  const w = m.waitMinutes ?? 0
  if (w > 0) parts.push(w === 1440 ? 'Once a day' : 'Every ' + waitText(w).replace(' hours', ' hr').replace(' hour', ' hr'))
  if ((m.maxPerDay ?? 0) > 0) parts.push(`max ${m.maxPerDay}/day`)
  return parts.length ? parts.join(' · ') : null
}

/** The log without doses older than KEEP_DAYS, newest first. */
export function prunedLog(log: PrnDose[], now: Date): PrnDose[] {
  const cut = now.getTime() - KEEP_DAYS * 24 * H
  return log.filter(d => d.at.getTime() > cut).sort((a, b) => b.at.getTime() - a.at.getTime())
}

/* ---- house file JSON */
type O = Record<string, unknown>
const obj = (v: unknown): O => (v && typeof v === 'object' && !Array.isArray(v) ? v as O : {})
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
const str = (o: O, k: string) => (typeof o[k] === 'string' ? o[k] as string : null)
const nb = (s: string | null) => (s && s.trim() ? s : null)
const posInt = (o: O, k: string) => (typeof o[k] === 'number' && (o[k] as number) > 0 ? Math.trunc(o[k] as number) : null)

// "amount" and "memberId" are still written (first dose, single person) for app versions before per-person doses.
export const prnMedsOut = (l: PrnMed[]) => l.map(m => ({ id: m.id, name: m.name,
  doses: m.doses.map(d => ({ amount: d.amount, memberIds: d.memberIds })), amount: m.doses[0]?.amount ?? null, memberId: onlyPerson(m),
  waitMinutes: m.waitMinutes, maxPerDay: m.maxPerDay, active: m.active }))
export const prnLogOut = (l: PrnDose[]) => l.map(d => ({ id: d.id, medId: d.medId, name: d.name, amount: d.amount, memberId: d.memberId, at: stamp(d.at), by: d.by, note: d.note }))

export function prnMedsIn(v: unknown): PrnMed[] {
  return arr(v).map(obj).flatMap(o => {
    const id = str(o, 'id')
    const memberId = str(o, 'memberId')
    let doses: PrnAmount[] = Array.isArray(o.doses)
      ? o.doses.map(obj).map(d => ({ amount: nb(str(d, 'amount')), memberIds: [...new Set(arr(d.memberIds).filter((x): x is string => typeof x === 'string'))] }))
      : [{ amount: nb(str(o, 'amount')), memberIds: memberId ? [memberId] : [] }]
    if (!doses.length) doses = [{ amount: null, memberIds: [] }]
    return id ? [{ id, name: str(o, 'name') ?? '?', doses,
      waitMinutes: posInt(o, 'waitMinutes'), maxPerDay: posInt(o, 'maxPerDay'), active: typeof o.active === 'boolean' ? o.active : true }] : []
  })
}

export function prnLogIn(v: unknown): PrnDose[] {
  return arr(v).map(obj).flatMap(o => {
    const id = str(o, 'id'), at = parseStamp(str(o, 'at'))
    return id && at ? [{ id, medId: str(o, 'medId'), name: str(o, 'name') ?? '?', amount: nb(str(o, 'amount')), memberId: str(o, 'memberId'),
      at, by: str(o, 'by'), note: nb(str(o, 'note')) }] : []
  }).sort((a, b) => b.at.getTime() - a.at.getTime())
}
