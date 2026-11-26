import { describe, expect, it } from 'vitest'
import { lastDay, weekLayout } from '../src/core/monthLayout'
import type { CalEvent } from '../src/core/dav'

const ev = (t: string, s: Date, e: Date, allDay = false): CalEvent =>
  ({ href: 'h' + t, calendarHref: 'c', uid: t, title: t, start: s, end: e, allDay, location: null, notes: null, recurring: false, recipeId: null })
const d = (day: number, h = 0) => new Date(2026, 11, day, h)

describe('month layout (same as Android)', () => {
  it('lays out a week with bars and each day\'s events', () => {
    const trip = ev('Trip', d(16), d(19), true), late = ev('Late', d(11, 20), d(14, 9)), camp = ev('Camp', d(18), d(22), true)
    const party = ev('Party', d(18, 18), d(18, 22)), bday = ev('Bday', d(18), d(19), true), third = ev('Third', d(16), d(18), true)
    expect(lastDay(trip)).toBe('2026-12-18')
    const fair = ev('Fair', d(16), d(19), true)
    const l = weekLayout([trip, late, camp, party, bday, third, fair], '2026-12-13')
    const bars = Object.fromEntries(l.spans.map(s => [s.event.title, [s.col, s.cols, s.lane]]))
    expect(bars.Late).toEqual([0, 2, 0])
    expect(bars.Fair).toEqual([3, 3, 0])
    expect(bars.Trip).toEqual([3, 3, 1])
    expect(bars.Third).toBeUndefined()
    expect(bars.Camp).toBeUndefined()
    expect(l.hidden).toEqual([0, 0, 0, 1, 1, 1, 1])
    expect(l.spans.find(s => s.event.title === 'Late')!.fromBefore).toBe(true)
    expect(l.lanes).toBe(2)
    expect(l.singles[5].map(e => e.title)).toEqual(['Bday', 'Party'])
    const c = weekLayout([camp], '2026-12-13').spans[0]
    expect([c.col, c.toAfter]).toEqual([5, true])
  })
})
