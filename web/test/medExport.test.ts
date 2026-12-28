import { describe, expect, it } from 'vitest'
import { dosesForDay, emptyHouse, houseFromJson, houseToJson, medCourse, medFinished, medRangeTag, withLog, withPrnDose, type House, type Med } from '../src/core/house'
import { exportCsv, exportFileName, exportHtml, exportRows, type MedExportOptions } from '../src/core/medExport'
import type { PrnMed } from '../src/core/asNeeded'

// Same cases as the Android app's checks.
describe('medications-given export', () => {
  const now = new Date(2026, 10, 9, 10, 0)
  const drops: Med = { id: 'dr', memberId: 'leo', name: 'Allergy drops', dose: '2 drops', times: ['07:30'], days: [1, 2, 3, 4, 5, 6, 7], notes: null, active: true, created: '2026-11-01' }
  const vit: Med = { ...drops, id: 'vd', memberId: 'sara', name: 'Vitamin D', dose: '1 capsule', times: ['08:00'], created: '2026-11-07' }
  const ty: PrnMed = { id: 'ty', name: "Children's Tylenol", doses: [{ amount: '5 mL', memberIds: ['leo'] }], waitMinutes: 240, maxPerDay: 5, active: true }
  let h: House = { ...emptyHouse(), members: [{ id: 'leo', name: 'Leo', color: '#ff7a3d' }, { id: 'sara', name: 'Sara', color: '#ec4899' }], meds: [drops, vit], prnMeds: [ty] }
  h = withLog(h, 'dr', '2026-11-08', '07:30', { state: 'taken', at: new Date(2026, 10, 8, 7, 31), by: 'Sara', snoozeUntil: null })
  h = withLog(h, 'dr', '2026-11-09', '07:30', { state: 'skipped', at: new Date(2026, 10, 9, 7, 40), by: 'Jon', snoozeUntil: null })
  h = withLog(h, 'vd', '2026-11-08', '08:00', { state: 'taken', at: new Date(2026, 10, 8, 8, 2), by: null, snoozeUntil: null })
  h = withPrnDose(h, { id: 'p1', medId: 'ty', name: "Children's Tylenol", amount: '5 mL', memberId: 'leo', at: new Date(2026, 10, 8, 22, 30), by: 'Kitchen PC', note: 'fever, 101.4°' })
  h = withPrnDose(h, { id: 'p2', medId: null, name: '=Cough drops', amount: '1', memberId: 'leo', at: new Date(2026, 9, 30, 9, 0), by: null, note: null })
  const o: MedExportOptions = { from: '2026-11-01', to: '2026-11-09', memberId: 'leo', scheduled: true, asNeeded: true, skippedAndMissed: false }

  it('picks the doses', () => {
    expect(exportRows(h, o, now).map(r => r.medicine + '/' + r.status)).toEqual(['Allergy drops/Given', "Children's Tylenol/Given"])
    const all = exportRows(h, { ...o, memberId: null, skippedAndMissed: true }, now).map(r => r.at.getDate() + ' ' + r.medicine + '/' + r.status)
    expect(all).toContain('8 Vitamin D/Given')
    expect(all).toContain('9 Allergy drops/Skipped')
    expect(all).toContain('7 Vitamin D/Missed')
    expect(all).not.toContain('9 Vitamin D/Missed')
    expect(all.filter(x => x.includes('Allergy') && x.endsWith('/Missed')).length).toBe(7)
    expect(exportRows(h, { ...o, scheduled: false }, now).length).toBe(1)
    const onlyMissed = exportRows(h, { ...o, memberId: null, scheduled: false, asNeeded: false, skippedAndMissed: true }, now)
    expect(onlyMissed.length).toBeGreaterThan(0)
    expect(onlyMissed.every(r => r.status !== 'Given')).toBe(true)
    expect(onlyMissed.some(r => r.status === 'Skipped')).toBe(true)
    expect(exportRows(h, { ...o, newestFirst: true }, now).map(r => r.medicine)).toEqual(["Children's Tylenol", 'Allergy drops'])
    expect(exportRows(h, { ...o, from: '2026-10-01' }, now).length).toBe(3)
  })

  it('writes a spreadsheet and a page', () => {
    const csv = exportCsv(exportRows(h, { ...o, from: '2026-10-01' }, now))
    expect(csv.startsWith('﻿Date,Time,Person')).toBe(true)
    expect(csv).toContain(`2026-11-08,22:30,Leo,Children's Tylenol,5 mL,As needed,Given,,"fever, 101.4°",Kitchen PC`)
    expect(csv).toContain(",'=Cough drops,")
    const html = exportHtml(h, o, exportRows(h, o, now), now)
    expect(html).toContain('Medications given — Leo')
    expect(html).toContain('Nov 1 – Nov 9, 2026')
    expect(html).not.toContain('<th>Person</th>')
    expect(exportFileName(h, o)).toBe('homeboard-medications-leo-2026-11-01-to-2026-11-09')
  })
})

describe('medications for a date range', () => {
  const amox: Med = { id: 'am', memberId: 'leo', name: 'Amoxicillin', dose: '5 mL', times: ['08:00', '20:00'], days: [1, 2, 3, 4, 5, 6, 7], notes: null, active: true,
    created: '2026-11-01', start: '2026-11-09', end: '2026-11-18' }
  const now = new Date(2026, 10, 9, 10, 0)
  const h: House = { ...emptyHouse(), meds: [amox] }
  it('only has doses between the dates', () => {
    expect(dosesForDay(h, '2026-11-08', now).length).toBe(0)
    expect(dosesForDay(h, '2026-11-18', now).length).toBe(2)
    expect(dosesForDay(h, '2026-11-19', now).length).toBe(0)
    expect(medCourse('2026-11-09', '2026-11-18', amox.days, amox.times)).toEqual({ days: 10, doses: 20, last: new Date(2026, 10, 18, 20, 0) })
    expect(medCourse('2026-11-09', '2026-11-15', [1, 3, 5], ['08:00']).doses).toBe(3)
  })
  it('describes the dates', () => {
    expect(medRangeTag(amox, '2026-11-09')).toBe('Nov 9 – Nov 18 · 10 days left')
    expect(medRangeTag(amox, '2026-11-05')).toBe('Starts Nov 9 · 10 days')
    expect(medRangeTag(amox, '2026-11-18')).toBe('Nov 9 – Nov 18 · last day today')
    expect(medRangeTag(amox, '2026-11-20')).toBe('Nov 9 – Nov 18')
    expect([medFinished(amox, '2026-11-19'), medFinished(amox, '2026-11-18')]).toEqual([true, false])
    expect(medRangeTag({ ...amox, end: null }, '2026-11-09')).toBe(null)
    const back = houseFromJson(houseToJson(h)).meds[0]
    expect([back.start, back.end]).toEqual(['2026-11-09', '2026-11-18'])
    expect(houseFromJson(houseToJson({ ...h, meds: [{ ...amox, start: null, end: null }] })).meds[0].end).toBe(null)
  })
})
