import { describe, expect, it } from 'vitest'
import { emptyHouse, withLog, withPrnDose, type House, type Med } from '../src/core/house'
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
