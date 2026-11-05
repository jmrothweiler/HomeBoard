import { describe, expect, it } from 'vitest'
import { limitsText, personFor, prnStatus, prnWarning, waitText, type PrnDose, type PrnMed } from '../src/core/asNeeded'
import { emptyHouse, houseFromJson, houseToJson, withPrnDose } from '../src/core/house'

// Same cases as the Android app's checks.
const t = new Date(2026, 10, 5, 11, 0)
const at = (h: number, m = 0, dayOffset = 0) => new Date(2026, 10, 5 + dayOffset, h, m)
const plusH = (d: Date, h: number) => new Date(d.getTime() + h * 3600000)
const tylenol: PrnMed = { id: 'ty', name: "Children's Tylenol", amount: '5 mL', memberId: 'leo', waitMinutes: 240, maxPerDay: 5, active: true }
const ibu: PrnMed = { id: 'ib', name: 'Ibuprofen', amount: '200 mg', memberId: null, waitMinutes: 360, maxPerDay: null, active: true }
const zyr: PrnMed = { id: 'zy', name: 'Zyrtec', amount: '5 mg', memberId: 'ava', waitMinutes: null, maxPerDay: null, active: true }
const d = (id: string, m: PrnMed | null, who: string | null, when: Date, name = m?.name ?? '?'): PrnDose =>
  ({ id, medId: m?.id ?? null, name, amount: m?.amount ?? null, memberId: who, at: when, by: 'Sara', note: null })
const log = [d('1', tylenol, 'leo', at(9, 40)), d('2', ibu, 'jon', at(7, 5)), d('3', ibu, 'sara', plusH(t, -48)), d('4', null, 'leo', plusH(t, -24), "children's tylenol")]

describe('as-needed medicines', () => {
  it('works out when the next dose is OK', () => {
    const s = prnStatus(tylenol, 'leo', log, t)
    expect(s.last?.id).toBe('1')
    expect(s.nextOk).toEqual(at(13, 40))
    expect(s.okNow).toBe(false)
    expect(prnStatus(tylenol, 'leo', log, at(13, 40)).okNow).toBe(true)
    expect(prnStatus(tylenol, 'ava', log, t).okNow).toBe(true)
    expect(personFor(ibu, log)).toBe('jon')
    expect(prnStatus(ibu, 'jon', log, t).nextOk).toEqual(at(13, 5))
    const z = prnStatus(zyr, 'ava', log, t)
    expect([z.limited, z.okNow]).toEqual([false, true])
    expect(prnStatus(tylenol, 'leo', log, plusH(t, -12)).last?.id).toBe('4')
    const busy = [0, 1, 2, 3, 4].map(i => d('b' + i, tylenol, 'leo', plusH(t, -(20 - i * 4))))
    const sb = prnStatus(tylenol, 'leo', busy, t)
    expect(sb.in24h).toBe(5)
    expect(sb.nextOk).toEqual(plusH(t, 4))
    expect(prnWarning(tylenol, 'leo', t, busy, 'Leo')).toContain('at most 5 a day')
  })

  it('warns only with the limits entered', () => {
    expect(prnWarning(tylenol, 'leo', t, log, 'Leo')).toBe("Leo had Children's Tylenol at 9:40 AM (1 hr 20 min earlier). You set every 4 hours.")
    expect(prnWarning(tylenol, 'leo', at(14), log, 'Leo')).toBe(null)
    expect(prnWarning(tylenol, 'leo', t, log, 'Leo', '1')).toBe(null)
    expect(prnWarning(zyr, 'ava', t, log, 'Ava')).toBe(null)
    expect(limitsText(tylenol)).toBe('Every 4 hr · max 5/day')
    expect(limitsText({ ...zyr, waitMinutes: 1440 })).toBe('Once a day')
    expect(limitsText(zyr)).toBe(null)
    expect(waitText(90)).toBe('1 hr 30 min')
  })

  it('round-trips through the house file', () => {
    const old = d('old', ibu, 'jon', new Date(Date.now() - 61 * 86400000))
    const h = withPrnDose({ ...emptyHouse(), prnMeds: [tylenol, ibu], prnLog: log }, old)
    const back = houseFromJson(houseToJson(h))
    expect(back.prnMeds).toEqual([tylenol, ibu])
    expect(back.prnLog.some(x => x.id === 'old')).toBe(false)
    expect(back.prnLog.map(x => x.id)).toEqual(['1', '2', '4', '3'])
    expect(withPrnDose(back, log[0], true).prnLog.some(x => x.id === '1')).toBe(false)
  })
})
