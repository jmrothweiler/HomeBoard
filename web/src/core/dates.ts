/*
 * Dates without a time zone ("local dates") are kept as "YYYY-MM-DD" strings, exactly as the
 * Android app writes them into the shared house file. Times are JS Dates in the browser's zone,
 * and are written to the house file as "YYYY-MM-DDTHH:mm:ss" (Java's LocalDateTime format).
 */

export type LocalDate = string

const pad = (n: number, w = 2) => String(n).padStart(w, '0')

export function ymd(d: Date): LocalDate {
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

export function today(): LocalDate { return ymd(new Date()) }

/** Midnight of a local date, in the browser's zone. */
export function atStart(s: LocalDate): Date {
  const [y, m, d] = s.split('-').map(Number)
  return new Date(y, m - 1, d)
}

export function atTime(s: LocalDate, hhmm: string): Date {
  const [y, m, d] = s.split('-').map(Number)
  const [h, mi] = hhmm.split(':').map(Number)
  return new Date(y, m - 1, d, h, mi)
}

export function isValidDate(s: string | null | undefined): s is LocalDate {
  if (!s || !/^\d{4}-\d{2}-\d{2}$/.test(s)) return false
  const d = atStart(s)
  return ymd(d) === s
}

/** Day arithmetic done in UTC, so daylight-saving changes never skip or repeat a day. */
function utcDay(s: LocalDate): number {
  const [y, m, d] = s.split('-').map(Number)
  return Date.UTC(y, m - 1, d) / 86400000
}
function fromUtcDay(n: number): LocalDate {
  const d = new Date(n * 86400000)
  return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`
}

export function addDays(s: LocalDate, n: number): LocalDate { return fromUtcDay(utcDay(s) + n) }
export function daysBetween(a: LocalDate, b: LocalDate): number { return utcDay(b) - utcDay(a) }
/** Whole weeks from a to b, rounded toward zero (like Java's ChronoUnit.WEEKS). */
export function weeksBetween(a: LocalDate, b: LocalDate): number { return Math.trunc(daysBetween(a, b) / 7) }

/** Whole months from a to b (like ChronoUnit.MONTHS, for dates on the 1st). */
export function monthsBetween(a: LocalDate, b: LocalDate): number {
  const [ay, am, ad] = a.split('-').map(Number)
  const [by, bm, bd] = b.split('-').map(Number)
  let n = (by - ay) * 12 + (bm - am)
  if (n > 0 && bd < ad) n--
  if (n < 0 && bd > ad) n++
  return n
}

/** 1 = Monday ... 7 = Sunday */
export function isoDow(s: LocalDate): number {
  const w = new Date(utcDay(s) * 86400000).getUTCDay()
  return w === 0 ? 7 : w
}

export function dayOfMonth(s: LocalDate): number { return Number(s.slice(8, 10)) }

export function monthLength(s: LocalDate): number {
  const [y, m] = s.split('-').map(Number)
  return new Date(Date.UTC(y, m, 0)).getUTCDate()
}

export function firstOfMonth(s: LocalDate): LocalDate { return s.slice(0, 8) + '01' }

export function addMonths(s: LocalDate, n: number): LocalDate {
  const [y, m] = s.split('-').map(Number)
  const t = (y * 12 + (m - 1)) + n
  return `${pad(Math.floor(t / 12), 4)}-${pad((t % 12 + 12) % 12 + 1)}-01`
}

/** The first day of the week containing d, when weeks begin on ISO weekday `first` (7 = Sunday). */
export function startOfWeek(d: LocalDate, first: number): LocalDate {
  return addDays(d, -((isoDow(d) - first + 7) % 7))
}

/** "2026-11-03T08:05:00" in the browser's zone. */
export function stamp(d: Date): string {
  return `${ymd(d)}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

/** Parses Java LocalDateTime text ("2026-11-03T08:05", with optional seconds/fraction). */
export function parseStamp(s: string | null | undefined): Date | null {
  if (!s) return null
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.(\d+))?)?$/.exec(s.trim())
  if (!m) return null
  return new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], m[6] ? +m[6] : 0, m[7] ? Math.round(Number('0.' + m[7]) * 1000) : 0)
}

export function hhmm(d: Date): string { return `${pad(d.getHours())}:${pad(d.getMinutes())}` }

export function addMinutes(d: Date, n: number): Date { return new Date(d.getTime() + n * 60000) }

/* ---- display */

const DAY = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']
const MONTH = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December']

export const dayName = (s: LocalDate) => DAY[isoDow(s) - 1]
export const dayShort = (s: LocalDate) => DAY[isoDow(s) - 1].slice(0, 3)
export const isoDayName = (n: number) => DAY[n - 1]
export const monthName = (s: LocalDate) => MONTH[Number(s.slice(5, 7)) - 1]
export const monthShort = (s: LocalDate) => MONTH[Number(s.slice(5, 7)) - 1].slice(0, 3)

/** "9:30 AM" */
export function clock(d: Date): string {
  const h = d.getHours(), m = d.getMinutes()
  const h12 = h % 12 === 0 ? 12 : h % 12
  return `${h12}:${pad(m)} ${h < 12 ? 'AM' : 'PM'}`
}

/** "8:00" slot → "8:00 AM" */
export function slotLabel(slot: string): string { return clock(atTime('2000-01-01', slot)) }

/** "Tue, Nov 3" */
export function shortDate(s: LocalDate): string { return `${dayShort(s)}, ${monthShort(s)} ${dayOfMonth(s)}` }

/** "Today", "Tomorrow", or "Thursday, Nov 5" */
export function relDay(s: LocalDate, ref: LocalDate = today()): string {
  const n = daysBetween(ref, s)
  if (n === 0) return 'Today'
  if (n === 1) return 'Tomorrow'
  if (n === -1) return 'Yesterday'
  return `${dayName(s)}, ${monthShort(s)} ${dayOfMonth(s)}`
}
