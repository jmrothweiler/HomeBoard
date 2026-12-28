import { describe, expect, it } from 'vitest'
import { prnForToday, canGive, doseFor, dosesFor, limitsText, personFor, prnMedsIn, prnMedsOut, prnStatus, prnWarning, waitText, type PrnDose, type PrnMed } from '../src/core/asNeeded'
import { emptyHouse, houseFromJson, houseToJson, withPrnDose } from '../src/core/house'

// Same cases as the Android app's checks.
const t = new Date(2026, 10, 5, 11, 0)
const at = (h: number, m = 0, dayOffset = 0) => new Date(2026, 10, 5 + dayOffset, h, m)
const plusH = (d: Date, h: number) => new Date(d.getTime() + h * 3600000)
const tylenol: PrnMed = { id: 'ty', name: "Children's Tylenol", doses: [{ amount: '5 mL', memberIds: ['leo'] }, { amount: '7.5 mL', memberIds: ['ava'] }], waitMinutes: 240, maxPerDay: 5, active: true }
const ibu: PrnMed = { id: 'ib', name: 'Ibuprofen', doses: [{ amount: '200 mg', memberIds: [] }], waitMinutes: 360, maxPerDay: null, active: true }
const zyr: PrnMed = { id: 'zy', name: 'Zyrtec', doses: [{ amount: '5 mg', memberIds: ['ava'] }], waitMinutes: null, maxPerDay: null, active: true }
const d = (id: string, m: PrnMed | null, who: string | null, when: Date, name = m?.name ?? '?'): PrnDose =>
  ({ id, medId: m?.id ?? null, name, amount: m ? doseFor(m, who)?.amount ?? null : null, memberId: who, at: when, by: 'Sara', note: null })
const log = [d('1', tylenol, 'leo', at(9, 40)), d('2', ibu, 'jon', at(7, 5)), d('3', ibu, 'sara', plusH(t, -48)), d('4', null, 'leo', plusH(t, -24), "children's tylenol")]

describe('as-needed medicines', () => {
  it("keeps recent doses on Today's list past midnight", () => {
    const now = new Date(2026, 10, 9, 10, 0)
    const y = (h: number) => new Date(2026, 10, 8, h, 0)
    const l = [d('ty-late', tylenol, 'leo', y(23)), d('ty-early', tylenol, 'leo', y(19)), d('ib', ibu, 'jon', y(9)), d('zy', zyr, 'ava', y(20)),
      d('drops', null, 'ava', new Date(2026, 10, 9, 1, 0), 'Cough drops')]
    const ids = (n: Date) => prnForToday([tylenol, ibu, zyr], l, n).map(x => x.id)
    expect(ids(now)).toEqual(['drops', 'ty-late'])
    expect(ids(new Date(2026, 10, 9, 2, 0))).toEqual(['drops', 'ty-late', 'zy'])
    expect(ids(new Date(2026, 10, 9, 11, 0))).toEqual(['drops'])
  })

  it('has a dose per person', () => {
    expect(doseFor(tylenol, 'ava')?.amount).toBe('7.5 mL')
    expect(doseFor(tylenol, 'jon')).toBe(null)
    expect([canGive(tylenol, 'jon'), canGive(tylenol, 'leo'), canGive(ibu, 'jon')]).toEqual([false, true, true])
    expect(doseFor(zyr, null)?.amount).toBe('5 mg')
    const motrin: PrnMed = { ...zyr, id: 'mo', doses: [{ amount: '5 mL', memberIds: ['leo', 'ava'] }, { amount: '7.5 mL', memberIds: ['ava'] }] }
    expect(dosesFor(motrin, 'ava').map(x => x.amount)).toEqual(['5 mL', '7.5 mL'])
    expect(doseFor(motrin, 'ava')).toBe(null)
    expect(doseFor(motrin, 'leo')?.amount).toBe('5 mL')
    expect(prnMedsIn([{ id: 'o', name: 'Old', amount: '1 tab', memberId: 'leo' }])[0].doses).toEqual([{ amount: '1 tab', memberIds: ['leo'] }])
    expect(prnMedsOut([zyr])[0].memberId).toBe('ava')
  })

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
    const old = d('old', ibu, 'jon', new Date(Date.now() - 367 * 86400000))
    const h = withPrnDose({ ...emptyHouse(), prnMeds: [tylenol, ibu], prnLog: log }, old)
    const back = houseFromJson(houseToJson(h))
    expect(back.prnMeds).toEqual([tylenol, ibu])
    expect(back.prnLog.some(x => x.id === 'old')).toBe(true) // history is kept for good
    expect(back.prnLog.map(x => x.id)).toEqual(['1', '2', '4', '3', 'old'])
    expect(withPrnDose(back, log[0], true).prnLog.some(x => x.id === '1')).toBe(false)
  })
})
