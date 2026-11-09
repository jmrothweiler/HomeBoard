// How a new event repeats: the RRULE, a description in words, and a VTIMEZONE so repeating events keep their
// local time across daylight-saving changes. Matches the Android app's Repeat.kt.
import { ICalComponent } from './ical'
import { dayOfMonth, isoDow, monthLength, monthShort, type LocalDate } from './dates'

export type RepeatFreq = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY'

/** weekdays: 1 = Monday … 7 = Sunday (weekly). monthlyByWeekday: "the 2nd Tuesday" instead of "the 10th". */
export interface Repeat {
  freq: RepeatFreq; interval: number; weekdays: number[]; monthlyByWeekday: boolean
  until: LocalDate | null; count: number | null
}

const CODES = ['MO', 'TU', 'WE', 'TH', 'FR', 'SA', 'SU']
const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']
const pad = (n: number) => String(n).padStart(2, '0')

/** Which week of the month a day falls in: 1–4, or -1 for the last one (a 5th week). */
export function nth(d: LocalDate): number { const n = Math.floor((dayOfMonth(d) - 1) / 7) + 1; return n >= 5 ? -1 : n }

const allDays = (r: Repeat, start: LocalDate) => Array.from(new Set([...r.weekdays, isoDow(start)])).sort()

/** "20261110T173000" — a local time for DTSTART/DTEND with a TZID. */
export const localStamp = (t: Date) => `${t.getFullYear()}${pad(t.getMonth() + 1)}${pad(t.getDate())}T${pad(t.getHours())}${pad(t.getMinutes())}${pad(t.getSeconds())}`
const utcStamp = (t: Date) => `${t.getUTCFullYear()}${pad(t.getUTCMonth() + 1)}${pad(t.getUTCDate())}T${pad(t.getUTCHours())}${pad(t.getUTCMinutes())}${pad(t.getUTCSeconds())}Z`

/** The RRULE for an event starting on start; allDay events end on a date, timed ones at the end of that day (UTC). */
export function rrule(r: Repeat, start: LocalDate, allDay: boolean): string {
  const parts = [`FREQ=${r.freq}`]
  if (r.interval > 1) parts.push(`INTERVAL=${r.interval}`)
  if (r.freq === 'WEEKLY') parts.push('BYDAY=' + allDays(r, start).map(n => CODES[n - 1]).join(','))
  if (r.freq === 'MONTHLY') parts.push(r.monthlyByWeekday ? `BYDAY=${nth(start)}${CODES[isoDow(start) - 1]}` : `BYMONTHDAY=${dayOfMonth(start)}`)
  if (r.count != null) parts.push(`COUNT=${r.count}`)
  else if (r.until) {
    const [y, m, d] = r.until.split('-').map(Number)
    parts.push('UNTIL=' + (allDay ? r.until.replace(/-/g, '') : utcStamp(new Date(y, m - 1, d, 23, 59, 59))))
  }
  return parts.join(';')
}

const ordinal = (n: number) => n + (n % 100 >= 11 && n % 100 <= 13 ? 'th' : n % 10 === 1 ? 'st' : n % 10 === 2 ? 'nd' : n % 10 === 3 ? 'rd' : 'th')
const join = (l: string[]) => l.length <= 1 ? (l[0] ?? '') : l.length === 2 ? `${l[0]} and ${l[1]}` : `${l.slice(0, -1).join(', ')}, and ${l[l.length - 1]}`

/** "Every Tuesday and Thursday", "Every 2 weeks on Monday", "Every month on the 2nd Tuesday", … plus how it ends. */
export function describeRepeat(r: Repeat, start: LocalDate): string {
  const n = r.interval
  const every = (unit: string) => (n === 1 ? `Every ${unit}` : `Every ${n} ${unit}s`)
  let base: string
  switch (r.freq) {
    case 'DAILY': base = n === 1 ? 'Every day' : `Every ${n} days`; break
    case 'WEEKLY': { const days = join(allDays(r, start).map(d => DAYS[d - 1])); base = n === 1 ? `Every ${days}` : `Every ${n} weeks on ${days}`; break }
    case 'MONTHLY': base = every('month') + ' on the ' + (r.monthlyByWeekday ? `${nth(start) === -1 ? 'last' : ordinal(nth(start))} ${DAYS[isoDow(start) - 1]}` : ordinal(dayOfMonth(start))); break
    default: base = every('year') + ` on ${monthShort(start)} ${dayOfMonth(start)}`
  }
  if (r.count != null) return `${base}, ${r.count} ${r.count === 1 ? 'time' : 'times'}`
  if (r.until) return `${base}, until ${DAYS[isoDow(r.until) - 1].slice(0, 3)}, ${monthShort(r.until)} ${dayOfMonth(r.until)}`
  return base
}

const offsetText = (minutesEast: number) => `${minutesEast < 0 ? '-' : '+'}${pad(Math.floor(Math.abs(minutesEast) / 60))}${pad(Math.abs(minutesEast) % 60)}`

/** This browser's time zone as a VTIMEZONE, worked out from its daylight-saving changes this year. */
export function vtimezone(zone = Intl.DateTimeFormat().resolvedOptions().timeZone, year = new Date().getFullYear()): ICalComponent {
  const tz = new ICalComponent('VTIMEZONE')
  tz.set('TZID', zone)
  const east = (t: Date) => -t.getTimezoneOffset()
  const changes: { before: number; after: number; wall: Date }[] = []
  // Find each change to the hour.
  let prev = new Date(year, 0, 1, 12)
  for (let day = 1; day <= 366; day++) {
    const next = new Date(year, 0, day + 1, 12)
    if (east(next) !== east(prev)) {
      let lo = prev.getTime(), hi = next.getTime()
      while (hi - lo > 60000) { const mid = Math.floor((lo + hi) / 2); if (east(new Date(mid)) === east(prev)) lo = mid; else hi = mid }
      // The wall-clock time of the change in the old offset (e.g. 2:00 AM), read with the UTC getters.
      changes.push({ before: east(prev), after: east(new Date(hi)), wall: new Date(hi + east(prev) * 60000) })
    }
    prev = next
  }
  if (!changes.length) {
    const c = new ICalComponent('STANDARD')
    c.set('DTSTART', '19700101T000000'); c.set('TZOFFSETFROM', offsetText(east(prev))); c.set('TZOFFSETTO', offsetText(east(prev)))
    tz.children.push(c)
    return tz
  }
  for (const ch of changes) {
    const c = new ICalComponent(ch.after > ch.before ? 'DAYLIGHT' : 'STANDARD')
    const w = ch.wall, month = w.getUTCMonth() + 1, dom = w.getUTCDate()
    const d = `${w.getUTCFullYear()}-${pad(month)}-${pad(dom)}`
    const dow = isoDow(d)
    const which = dom + 7 > monthLength(d) ? -1 : Math.floor((dom - 1) / 7) + 1   // "last Sunday" or "2nd Sunday"
    // The same weekday rule's date in 1970, which is when the rule starts.
    const first = new Date(Date.UTC(1970, month - 1, 1)).getUTCDay() || 7
    const len = new Date(Date.UTC(1970, month, 0)).getUTCDate()
    let day = 1 + ((dow - first + 7) % 7)
    if (which === -1) { while (day + 7 <= len) day += 7 } else day += (which - 1) * 7
    c.set('DTSTART', `1970${pad(month)}${pad(day)}T${pad(w.getUTCHours())}${pad(w.getUTCMinutes())}00`)
    c.set('RRULE', `FREQ=YEARLY;BYMONTH=${month};BYDAY=${which}${CODES[dow - 1]}`)
    c.set('TZOFFSETFROM', offsetText(ch.before))
    c.set('TZOFFSETTO', offsetText(ch.after))
    tz.children.push(c)
  }
  return tz
}
