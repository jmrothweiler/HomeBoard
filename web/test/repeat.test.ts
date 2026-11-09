// These cases are for a household in Chicago (Node picks up a changed TZ straight away).
process.env.TZ = 'America/Chicago'
import { describe, expect, it } from 'vitest'
import { describeRepeat, rrule, vtimezone, type Repeat } from '../src/core/repeat'
import { ICal } from '../src/core/ical'

// Same cases as the Android app's checks.
const R = (r: Partial<Repeat> & Pick<Repeat, 'freq'>): Repeat => ({ interval: 1, weekdays: [], monthlyByWeekday: false, until: null, count: null, ...r })
const tue = '2026-11-10'

describe('repeating events', () => {
  it('writes the rule', () => {
    const weekly = R({ freq: 'WEEKLY', weekdays: [4], until: '2026-12-17' })
    expect(rrule(weekly, tue, false)).toBe('FREQ=WEEKLY;BYDAY=TU,TH;UNTIL=20261218T055959Z')
    expect(describeRepeat(weekly, tue)).toBe('Every Tuesday and Thursday, until Thu, Dec 17')
    const monthly = R({ freq: 'MONTHLY', monthlyByWeekday: true, count: 10 })
    expect(rrule(monthly, tue, false)).toBe('FREQ=MONTHLY;BYDAY=2TU;COUNT=10')
    expect(describeRepeat(monthly, tue)).toBe('Every month on the 2nd Tuesday, 10 times')
    expect(rrule(R({ freq: 'MONTHLY' }), tue, false)).toBe('FREQ=MONTHLY;BYMONTHDAY=10')
    expect(describeRepeat(R({ freq: 'MONTHLY', monthlyByWeekday: true }), '2026-11-30')).toBe('Every month on the last Monday')
    expect(rrule(R({ freq: 'YEARLY', until: '2030-01-01' }), tue, true)).toBe('FREQ=YEARLY;UNTIL=20300101')
    expect(describeRepeat(R({ freq: 'DAILY', interval: 2 }), tue)).toBe('Every 2 days')
    expect(describeRepeat(R({ freq: 'WEEKLY', interval: 2 }), tue)).toBe('Every 2 weeks on Tuesday')
  })
  it('describes the time zone', () => {
    const tz = ICal.serialize(vtimezone('America/Chicago', 2026))
    expect(tz).toContain('TZID:America/Chicago')
    expect(tz).toContain('BEGIN:DAYLIGHT')
    expect(tz).toContain('DTSTART:19700308T020000')
    expect(tz).toContain('RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=2SU')
    expect(tz).toContain('DTSTART:19701101T020000')
    expect(tz).toContain('RRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=1SU')
    expect(tz).toContain('TZOFFSETTO:-0500')
    expect(tz).toContain('TZOFFSETTO:-0600')
  })
})
