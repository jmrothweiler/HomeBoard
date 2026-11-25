import { describe, expect, it } from 'vitest'
import { ICalComponent, ICal } from '../src/core/ical'
import { colorHex, colorName, readEventColor, writeEventColor } from '../src/core/eventColor'
import { DavClient, hasEvents } from '../src/core/dav'
import { FakeNextcloud, demo, fakeHttp } from './fake-nextcloud.mjs'

describe('event colors', () => {
  it('names, matching the Android app', () => {
    expect(colorName('#1e90ff')).toBe('dodgerblue')
    expect(colorHex('DodgerBlue')).toBe('#1e90ff')
    expect(colorHex('#ABCDEF')).toBe('#abcdef')
    expect(colorHex('nope')).toBeNull()
  })
  it('keeps the exact color until it is changed elsewhere', () => {
    const ev = new ICalComponent('VEVENT')
    writeEventColor(ev, '#2D9CDB')
    expect(readEventColor(ev)).toBe('#2d9cdb')
    expect(ev.text('COLOR')).toBe(colorName('#2d9cdb'))
    ev.set('COLOR', 'crimson')
    expect(readEventColor(ev)).toBe('#dc143c')
    writeEventColor(ev, null)
    expect(ev.get('COLOR')).toBeFalsy()
    expect(ev.get('X-HOMEBOARD-COLOR')).toBeFalsy()
  })
  it('new events and recoloring, through Nextcloud', async () => {
    const fake = new FakeNextcloud()
    demo(fake, new Date(2026, 10, 3))
    const dav = new DavClient(fakeHttp(fake), '/nc')
    const cal = (await dav.listCalendars()).find(c => hasEvents(c) && !c.readOnly)!
    const start = new Date(2026, 10, 26, 16, 30)
    const href = await dav.createEvent(cal, 'Piano', start, new Date(start.getTime() + 3600000), false, null, null, {}, null, '#ff69b4')
    const evs = await dav.events(cal, new Date(2026, 10, 1), new Date(2026, 11, 1))
    expect(evs.find(e => e.title === 'Piano')?.color).toBe('#ff69b4')
    await dav.setEventColor(href, '#3cb371')
    expect((await dav.events(cal, new Date(2026, 10, 1), new Date(2026, 11, 1))).find(e => e.title === 'Piano')?.color).toBe('#3cb371')
    await dav.setEventColor(href, null)
    expect((await dav.events(cal, new Date(2026, 10, 1), new Date(2026, 11, 1))).find(e => e.title === 'Piano')?.color ?? null).toBeNull()
    expect(ICal).toBeTruthy()
  })
})
