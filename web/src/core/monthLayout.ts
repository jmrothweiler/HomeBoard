/* How the month view lays out a week. Same rules as the Android app (MonthLayout.kt). */
import { addDays, ymd, type LocalDate } from './dates'
import type { CalEvent } from './dav'

/** A multi-day event's bar in one week: from column `col` for `cols` days, in row `lane` at the top of the days. */
export interface SpanBar { event: CalEvent; col: number; cols: number; lane: number; fromBefore: boolean; toAfter: boolean }
/** One week: bars for multi-day events, each day's own events (column 0–6), and per day how many bars didn't fit. */
export interface WeekLayout { spans: SpanBar[]; lanes: number; singles: CalEvent[][]; hidden: number[] }

export const MAX_LANES = 2

export const firstDay = (e: CalEvent): LocalDate => ymd(e.start)

/** The last day the event touches (an event ending at midnight ends the day before). */
export function lastDay(e: CalEvent): LocalDate {
  const midnight = e.end.getHours() === 0 && e.end.getMinutes() === 0 && e.end.getSeconds() === 0
  let d = ymd(e.end)
  if (e.end.getTime() > e.start.getTime() && midnight) d = addDays(d, -1)
  return d < firstDay(e) ? firstDay(e) : d
}

const between = (a: LocalDate, b: LocalDate) => Math.round((Date.UTC(+b.slice(0, 4), +b.slice(5, 7) - 1, +b.slice(8, 10)) - Date.UTC(+a.slice(0, 4), +a.slice(5, 7) - 1, +a.slice(8, 10))) / 86400000)

export function weekLayout(events: CalEvent[], weekStart: LocalDate, maxLanes = MAX_LANES): WeekLayout {
  const weekEnd = addDays(weekStart, 6)
  const inWeek = events.filter(e => lastDay(e) >= weekStart && firstDay(e) <= weekEnd)
  const col = (d: LocalDate) => Math.min(6, Math.max(0, between(weekStart, d)))
  const multi = inWeek.filter(e => lastDay(e) > firstDay(e)).sort((a, b) => {
    const fa = firstDay(a) < weekStart ? weekStart : firstDay(a), fb = firstDay(b) < weekStart ? weekStart : firstDay(b)
    return fa.localeCompare(fb) || between(firstDay(b), lastDay(b)) - between(firstDay(a), lastDay(a)) || a.title.toLowerCase().localeCompare(b.title.toLowerCase())
  })
  const laneEnds: number[] = []
  const spans: SpanBar[] = []
  const hidden = [0, 0, 0, 0, 0, 0, 0]
  for (const e of multi) {
    const c0 = col(firstDay(e)), c1 = col(lastDay(e))
    let lane = laneEnds.findIndex(end => end < c0)
    if (lane === -1) { lane = laneEnds.length; laneEnds.push(c1) } else laneEnds[lane] = c1
    if (lane < maxLanes) spans.push({ event: e, col: c0, cols: c1 - c0 + 1, lane, fromBefore: firstDay(e) < weekStart, toAfter: lastDay(e) > weekEnd })
    else for (let c = c0; c <= c1; c++) hidden[c]++
  }
  const singles = Array.from({ length: 7 }, (_, c) => {
    const d = addDays(weekStart, c)
    return inWeek.filter(e => firstDay(e) === d && lastDay(e) === d)
      .sort((a, b) => Number(a.allDay ? 0 : 1) - Number(b.allDay ? 0 : 1) || a.start.getTime() - b.start.getTime() || a.title.toLowerCase().localeCompare(b.title.toLowerCase()))
  })
  return { spans, lanes: spans.reduce((m, s) => Math.max(m, s.lane + 1), 0), singles, hidden }
}
