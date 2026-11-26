import { describe, expect, it } from 'vitest'
import { ICal } from '../src/core/ical'
import { DavClient, cleanEtag, overlaps, hasTasks } from '../src/core/dav'
import * as D from '../src/core/dates'
import {
  binsOn, choreKey, choresForDay, dosesForDay, emptyHouse, emptyTrash, houseFromJson, houseToJson, nextPickup,
  occurrencesBefore, occursOn, starsThisWeek, trashAlert, withChoreDone, withLog, type Chore, type House, type TrashPlan,
} from '../src/core/house'
import { Cookbook, Ingredients, applyDraft, draftFrom, parseRecipe, parseRecipeList } from '../src/core/cookbook'
import { applyOp, boardFromJson, boardToJson, hitStrokes, simplify, type Stroke } from '../src/core/board'
import { dominantColor } from '../src/core/color'
import { BoardStore, HouseStore } from '../src/core/stores'
import { candidates, siteRoot } from '../server/favicon.mjs'
// @ts-expect-error plain JS helper
import { FakeNextcloud, fakeHttp, demo } from './fake-nextcloud.mjs'

describe('iCalendar', () => {
  it('round-trips, unfolds and escapes', () => {
    const text = 'BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:1\r\nSUMMARY:Milk\\, eggs\r\nDESCRIPTION:line one\\nline\r\n  two\r\nCATEGORIES:Dairy,Aldi\\, Main St\r\nX-CUSTOM;FOO="a:b":keep me\r\nEND:VTODO\r\nEND:VCALENDAR\r\n'
    const cal = ICal.parse(text)[0]
    const t = cal.child('VTODO')!
    expect(t.text('SUMMARY')).toBe('Milk, eggs')
    expect(t.text('DESCRIPTION')).toBe('line one\nline two')
    expect(ICal.splitList(t.get('CATEGORIES')!.value)).toEqual(['Dairy', 'Aldi, Main St'])
    const again = ICal.parse(ICal.serialize(cal))[0].child('VTODO')!
    expect(again.get('X-CUSTOM')!.params.FOO).toBe('a:b')
    expect(again.text('X-CUSTOM')).toBe('keep me')
  })

  it('folds long lines at 75 bytes without splitting characters', () => {
    const c = ICal.parse('BEGIN:VEVENT\r\nEND:VEVENT')[0]
    c.setText('SUMMARY', 'ü'.repeat(100))
    const lines = ICal.serialize(c).split('\r\n')
    for (const l of lines) expect(new TextEncoder().encode(l).length).toBeLessThanOrEqual(75)
    expect(ICal.parse(ICal.serialize(c))[0].text('SUMMARY')).toBe('ü'.repeat(100))
  })

  it('reads dates, UTC times and zoned times', () => {
    const d = ICal.toLocal({ name: 'DTSTART', params: { VALUE: 'DATE' }, value: '20261103' })!
    expect(d.allDay).toBe(true)
    expect(D.ymd(d.time)).toBe('2026-11-03')
    const u = ICal.toLocal({ name: 'DTSTART', params: {}, value: '20261103T150000Z' })!
    expect(u.time.toISOString()).toBe('2026-11-03T15:00:00.000Z')
    const z = ICal.toLocal({ name: 'DTSTART', params: { TZID: 'America/Chicago' }, value: '20261103T090000' })!
    expect(z.time.toISOString()).toBe('2026-11-03T15:00:00.000Z')   // CST is UTC-6
    const s = ICal.toLocal({ name: 'DTSTART', params: { TZID: 'America/Chicago' }, value: '20260701T090000' })!
    expect(s.time.toISOString()).toBe('2026-07-01T14:00:00.000Z')   // CDT is UTC-5
    expect(ICal.duration('PT1H30M')).toBe(5400000)
    expect(ICal.duration('P2W')).toBe(14 * 86400000)
    expect(ICal.duration('-P1D')).toBe(-86400000)
  })
})

describe('dates', () => {
  it('does day arithmetic across DST and months', () => {
    expect(D.addDays('2026-11-01', 1)).toBe('2026-11-02')
    expect(D.addDays('2026-03-08', 1)).toBe('2026-03-09')
    expect(D.isoDow('2026-11-03')).toBe(2)
    expect(D.isoDow('2026-11-01')).toBe(7)
    expect(D.startOfWeek('2026-11-04', 7)).toBe('2026-11-01')
    expect(D.startOfWeek('2026-11-04', 1)).toBe('2026-11-02')
    expect(D.addMonths('2026-12-15', 1)).toBe('2027-01-01')
    expect(D.addMonths('2026-01-15', -1)).toBe('2025-12-01')
    expect(D.monthLength('2028-02-10')).toBe(29)
    expect(D.parseStamp('2026-11-03T08:05')!.getMinutes()).toBe(5)
    expect(D.stamp(D.parseStamp('2026-11-03T08:05:09.123')!)).toBe('2026-11-03T08:05:09')
  })
})

describe('CalDAV client', () => {
  it('lists calendars, events and tasks; edits tasks', async () => {
    const fake = new FakeNextcloud()
    demo(fake, new Date(2026, 10, 3))
    const dav = new DavClient(fakeHttp(fake), '/nc')
    const cals = await dav.listCalendars()
    expect(cals.map(c => c.name)).toContain('Shopping')
    // Subscriptions (imported calendars) are listed, read only, with their events.
    const hol = cals.find(c => c.name === 'US Holidays')!
    expect([hol.readOnly, hol.subscribed]).toEqual([true, true])
    await dav.setCalendarColor(hol, '#14b8a6')
    expect((await dav.listCalendars()).find(c => c.name === 'US Holidays')!.color).toBe('#14b8a6')
    expect((await dav.events(hol, new Date(2026, 10, 1), new Date(2026, 11, 1))).map(e => e.title)).toContain('Veterans Day')
    const shop = cals.find(c => c.name === 'Shopping')!
    expect(hasTasks(shop)).toBe(true)
    const tasks = await dav.tasks(shop)
    const milk = tasks.find(t => t.summary === 'Milk')!
    expect(milk.categories).toEqual(['Dairy', 'Aldi'])
    expect(milk.description).toBe('1 gal')
    const done = await dav.setTaskDone(milk, true)
    expect(done.done).toBe(true)
    expect((await dav.tasks(shop)).find(t => t.summary === 'Milk')!.done).toBe(true)
    // A stale copy is refused.
    await expect(dav.setTaskDone(milk, false)).rejects.toThrow(/Someone else/)
    const fam = cals.find(c => c.name === 'Family')!
    const evs = await dav.events(fam, new Date(2026, 10, 1), new Date(2026, 10, 10))
    expect(evs.some(e => e.title === 'Grandma visiting' && e.allDay)).toBe(true)
    expect(overlaps(evs.find(e => e.title === 'Grandma visiting')!, '2026-11-05')).toBe(true)
    expect(overlaps(evs.find(e => e.title === 'Grandma visiting')!, '2026-11-07')).toBe(true)   // three days
    expect(overlaps(evs.find(e => e.title === 'Grandma visiting')!, '2026-11-08')).toBe(false)
    const href = await dav.createEvent(fam, 'Haircut', new Date(2026, 10, 4, 15), new Date(2026, 10, 4, 16), false, null, null)
    expect(href.endsWith('.ics')).toBe(true)
    const list = await dav.makeCalendar('Groceries 2', ['VTODO'])
    expect((await dav.listCalendars()).some(c => c.href === list.href)).toBe(true)
  })

  it('cleans ETags changed by proxies', () => {
    expect(cleanEtag('W/"abc-gzip"')).toBe('"abc"')
    expect(cleanEtag('abc')).toBe('"abc"')
  })

  it('maps hrefs when Nextcloud lives in a sub-folder', () => {
    const dav = new DavClient(fakeHttp(new FakeNextcloud()), '/nc', '/nextcloud')
    expect(dav.abs('/nextcloud/remote.php/dav/calendars/jon/x/')).toBe('/nc/remote.php/dav/calendars/jon/x/')
    expect(dav.abs('https://cloud.example.org/nextcloud/remote.php/dav/a')).toBe('/nc/remote.php/dav/a')
  })
})

describe('house file', () => {
  it('round-trips and keeps unknown keys', () => {
    const h = houseFromJson(JSON.stringify({ future: { x: 1 }, members: [{ id: 'a', name: 'Mom', color: '#fff000' }],
      meds: [{ id: 'm', name: 'Pill', times: ['8:00', '08:00', '20:5'], days: [], created: '-999999999-01-01' }] }))
    expect(h.meds[0].times).toEqual(['08:00', '20:05'])
    expect(h.meds[0].days).toEqual([1, 2, 3, 4, 5, 6, 7])
    const back = JSON.parse(houseToJson(h))
    expect(back.future).toEqual({ x: 1 })
    expect(back.meds[0].created).toBe('-999999999-01-01')
    expect(houseFromJson('{}').hiddenTabs).toEqual(['chores'])
    expect(houseFromJson(houseToJson({ ...emptyHouse(), hiddenTabs: [] })).hiddenTabs).toEqual([])
  })

  it('works out dose status', () => {
    let h: House = { ...emptyHouse(), meds: [{ id: 'm', memberId: null, name: 'Pill', dose: null, times: ['08:00', '20:00'], days: [1, 2, 3, 4, 5, 6, 7], notes: null, active: true, created: '2026-01-01' }] }
    const now = new Date(2026, 10, 3, 9, 0)
    expect(dosesForDay(h, '2026-11-03', now).map(d => d.status)).toEqual(['due', 'upcoming'])
    expect(dosesForDay(h, '2026-11-03', new Date(2026, 10, 3, 12, 30)).map(d => d.status)).toEqual(['missed', 'upcoming'])
    h = withLog(h, 'm', D.today(), '08:00', { state: 'taken', at: now, by: 'Web', snoozeUntil: null })
    expect(dosesForDay(h, D.today(), new Date())[0].status).toBe('taken')
    const back = houseFromJson(houseToJson(h))
    expect(Object.values(back.log)[0].by).toBe('Web')
  })
})

describe('chores', () => {
  const mon = '2026-11-02'
  const c = (id: string, name: string, memberIds: string[], rotate: boolean, freq: Chore['freq'], days: number[], start: string, stars: number): Chore =>
    ({ id, name, memberIds, rotate, freq, days, start, stars, active: true })
  const dog = c('dog', 'Feed the dog', ['a', 'l'], true, 'daily', [], mon, 1)
  const bed = c('bed', 'Make bed', ['a', 'l'], false, 'daily', [], mon, 1)
  const trash = c('t', 'Trash', ['a'], false, 'days', [2, 5], mon, 0)
  const mow = c('m', 'Mow', ['a', 'l'], true, 'biweekly', [], D.addDays(mon, 5), 3)
  const rent = c('r', 'Pay rent', ['a'], false, 'monthly', [], '2026-01-31', 0)
  let h: House = { ...emptyHouse(), members: [{ id: 'a', name: 'Ava', color: '#0f0' }, { id: 'l', name: 'Leo', color: '#f80' }], chores: [dog, bed, trash, mow, rent] }
  it('matches the Android rules', () => {
    const who = (d: string, id: string) => choresForDay(h, d).filter(t => t.chore.id === id).map(t => t.memberId)
    expect(who(mon, 'dog')).toEqual(['a'])
    expect(who(D.addDays(mon, 1), 'dog')).toEqual(['l'])
    expect(who(D.addDays(mon, 2), 'dog')).toEqual(['a'])
    expect(who(mon, 'bed').length).toBe(2)
    expect([0, 1, 2, 3, 4, 5, 6].filter(i => choresForDay(h, D.addDays(mon, i)).some(t => t.chore.id === 't')).length).toBe(2)
    expect(occurrencesBefore(trash, D.addDays(mon, 14))).toBe(4)
    expect(who(D.addDays(mon, 5), 'm').length && who(D.addDays(mon, 19), 'm').length).toBeTruthy()
    expect(who(D.addDays(mon, 12), 'm')).toEqual([])
    expect(who(D.addDays(mon, 19), 'm')).toEqual(['l'])
    expect(occursOn(rent, '2026-02-28') && occursOn(rent, '2026-04-30')).toBe(true)
    expect(choresForDay(h, D.addDays(mon, -1))).toEqual([])
    h = withChoreDone(h, choreKey('bed', mon, 'a'), { at: new Date(2026, 10, 2, 7), by: 'tablet' })
    h = withChoreDone(h, choreKey('dog', mon, 'a'), { at: new Date(2026, 10, 2, 7, 5), by: 'tablet' })
    expect(starsThisWeek(h, 'a', D.addDays(mon, 3))).toBe(2)
    expect(starsThisWeek(h, 'a', D.addDays(mon, 7))).toBe(0)
    expect(houseFromJson(houseToJson(h)).chores).toEqual(h.chores)
  })
})

describe('trash', () => {
  const tue = '2026-11-03'
  const plan: TrashPlan = { ...emptyTrash(), trash: { weekday: 2, everyOther: false, anchor: null }, recycling: { weekday: 2, everyOther: true, anchor: tue } }
  const at = (d: string, h: number, m: number) => { const x = D.atStart(d); x.setHours(h, m); return x }
  it('matches the Android rules', () => {
    expect(binsOn(plan, tue)).toEqual({ trash: true, recycling: true })
    expect(binsOn(plan, D.addDays(tue, 7))).toEqual({ trash: true, recycling: false })
    expect(binsOn(plan, D.addDays(tue, 14))).toEqual({ trash: true, recycling: true })
    expect(binsOn(plan, D.addDays(tue, -14))).toEqual({ trash: true, recycling: true })
    expect(binsOn(plan, D.addDays(tue, 1))).toEqual({ trash: false, recycling: false })
    expect(trashAlert(plan, at(tue, 7, 30))?.tomorrow).toBe(false)
    expect(trashAlert(plan, at(D.addDays(tue, -1), 17, 15))?.day).toBe(tue)
    expect(trashAlert(plan, at(D.addDays(tue, -1), 15, 0))).toBe(null)
    expect(trashAlert({ ...plan, done: [tue] }, at(tue, 7, 30))).toBe(null)
    const delayed = { ...plan, delayed: [tue] }
    expect(binsOn(delayed, tue)).toEqual({ trash: false, recycling: false })
    expect(binsOn(delayed, D.addDays(tue, 1))).toEqual({ trash: true, recycling: true })
    expect(nextPickup(plan, D.addDays(tue, 1))).toBe(D.addDays(tue, 7))
    expect(houseFromJson(houseToJson({ ...emptyHouse(), trash: delayed })).trash).toEqual(delayed)
  })
})

describe('recipes', () => {
  it('parses Cookbook data', () => {
    const list = parseRecipeList('[{"recipe_id":"12","name":"Tacos","keywords":"quick,kids","category":"Dinner"},{"id":3,"name":"Chili","keywords":""}]')
    expect(list.map(r => [r.id, r.name])).toEqual([['3', 'Chili'], ['12', 'Tacos']])
    expect(list[1].keywords).toEqual(['quick', 'kids'])
    const r = parseRecipe('12', `{"id":"12","name":"Tacos","recipeIngredient":["1 lb chicken thighs","8 small tortillas"],
      "recipeInstructions":[{"@type":"HowToStep","text":"Season."},"Cook.",{"@type":"HowToSection","itemListElement":[{"text":"Serve."}]}],
      "totalTime":"PT25M","recipeYield":4}`)
    expect(r.steps).toEqual(['Season.', 'Cook.', 'Serve.'])
    expect([r.minutes, r.servings, r.ingredients.length]).toEqual([25, '4', 2])
    expect(parseRecipe('1', '{"name":"x","prepTime":"PT10M","cookTime":"PT1H"}').minutes).toBe(70)
  })
  it('splits ingredient lines', () => {
    const p = (s: string) => { const i = Ingredients.parse(s); return [i.amount, i.item] }
    expect(p('1 lb chicken thighs, diced')).toEqual(['1 lb', 'chicken thighs'])
    expect(p('8 small tortillas')).toEqual(['8 small', 'tortillas'])
    expect(p('1 1/2 cups shredded cheese')).toEqual(['1 1/2 cups', 'shredded cheese'])
    expect(p('½ cup salsa')).toEqual(['½ cup', 'salsa'])
    expect(p('2 (15 oz) cans black beans')).toEqual(['2 cans', 'black beans'])
    expect(p('Salt and pepper to taste')).toEqual([null, 'salt and pepper to taste'])
    expect(p('2 limes')).toEqual(['2', 'limes'])
    expect(p('3 cloves of garlic')).toEqual(['3 cloves', 'garlic'])
    expect(Ingredients.onList('limes', ['Lime'])).toBe(true)
    expect(Ingredients.onList('shredded cheese', ['Cheese'])).toBe(true)
    expect(Ingredients.onList('salsa', ['Milk', 'Eggs'])).toBe(false)
  })
})

describe('boards', () => {
  const st: Stroke = { id: 's1', color: '#ff0000', width: 8, tool: 'pen', points: [0, 0, 5000, 5000, 10000, 0], by: 'Mom', at: new Date(2026, 10, 3, 8) }
  const note = { id: 'n1', x: 100, y: 200, text: 'Pizza, Friday?\nYes', color: '#fff3a3', by: 'Mom', at: null }
  it('round-trips and erases', () => {
    const b = { strokes: [st], notes: [note], updatedBy: null, updatedAt: null }
    const back = boardFromJson(boardToJson(b))
    expect(back.strokes).toEqual(b.strokes)
    expect(back.notes).toEqual(b.notes)
    expect(hitStrokes([st], 2500, 2600, 150)).toEqual(['s1'])
    expect(hitStrokes([st], 9000, 9000, 150)).toEqual([])
    expect(simplify([0, 0, 1, 1, 2, 2, 100, 100, 101, 101])).toEqual([0, 0, 100, 100, 101, 101])
  })
  it('keeps both drawings when two devices save at once', async () => {
    const fake = new FakeNextcloud()
    const store = new BoardStore(new DavClient(fakeHttp(fake), '/nc'), 'HomeBoard')
    await store.apply('family', [{ kind: 'addStroke', stroke: st }], 'tablet')
    fake.interfereOnce = (f: any, path: string) => {
      const cur = f.files.get(path)
      const other = applyOp(boardFromJson(cur.body.toString()), { kind: 'addStroke', stroke: { ...st, id: 's2' } })
      f.files.set(path, { body: Buffer.from(boardToJson(other)), etag: f.nextEtag(), type: 'application/json' })
    }
    await store.apply('family', [{ kind: 'putNote', note }], 'phone')
    const merged = await store.load('family')
    expect(merged.strokes.map(s => s.id)).toEqual(['s1', 's2'])
    expect(merged.notes.length).toBe(1)
    expect(merged.updatedBy).toBe('phone')
  })
})

describe('house store', () => {
  it('saves through ETag-mangling proxies and concurrent changes', async () => {
    const fake = new FakeNextcloud()
    const store = new HouseStore(new DavClient(fakeHttp(fake), '/nc'), 'HomeBoard')
    await store.update(h => ({ ...h, members: [{ id: 'a', name: 'Mom', color: '#fff000' }] }))
    fake.proxyMangle = true
    await store.update(h => ({ ...h, members: [...h.members, { id: 'b', name: 'Dad', color: '#000fff' }] }))
    fake.interfereOnce = (f: any, path: string) => {
      const h = houseFromJson(f.files.get(path).body.toString())
      f.files.set(path, { body: Buffer.from(houseToJson({ ...h, members: [...h.members, { id: 'c', name: 'Ava', color: '#00ff00' }] })), etag: f.nextEtag(), type: 'application/json' })
    }
    await store.update(h => ({ ...h, stores: [{ id: 's', name: 'Aldi', color: '#00f', website: null, icon: null }] }))
    const h = await store.load()
    expect(h.members.map(m => m.name)).toEqual(['Mom', 'Dad', 'Ava'])
    expect(h.stores.length).toBe(1)
  })
})

describe('store icons', () => {
  it('finds icon addresses in order', () => {
    expect(siteRoot('aldi.us')).toBe('https://aldi.us/')
    expect(siteRoot('https://www.costco.com/warehouse?x=1')).toBe('https://www.costco.com/')
    expect(siteRoot('not a site')).toBe(null)
    const html = `<head><link rel="icon" href="/favicon-32.png" sizes="32x32"><link rel='apple-touch-icon' sizes='180x180' href='img/touch.png'>
      <link rel="mask-icon" href="/safari.svg"><link rel="stylesheet" href="/a.css"><link href="https://cdn.x.com/i192.png" rel="icon" sizes="192x192"></head>`
    expect(candidates('https://www.target.com/', html)).toEqual([
      'https://www.target.com/img/touch.png', 'https://cdn.x.com/i192.png', 'https://www.target.com/favicon-32.png',
      'https://www.target.com/safari.svg', 'https://www.target.com/apple-touch-icon.png', 'https://www.target.com/favicon.ico'])
    expect(candidates('https://aldi.us/', null)).toEqual(['https://aldi.us/apple-touch-icon.png', 'https://aldi.us/favicon.ico'])
  })
  it('picks the logo color', () => {
    const px = (list: number[]) => { const a: number[] = []; for (const p of list) a.push((p >> 16) & 255, (p >> 8) & 255, p & 255, (p >>> 24) & 255); return a }
    const red = Array.from({ length: 1000 }, (_, i) => (i < 600 ? 0xFFFFFFFF : i < 900 ? 0xFFCC0000 + (i % 3) : 0xFF111111))
    expect(dominantColor(px(red))).toBe('#cc0001')
    expect(dominantColor(px(Array(50).fill(0)))).toBe(null)
    expect(dominantColor(px(Array(50).fill(0xFF202020)))).toBe('#202020')
    expect(dominantColor(px(Array.from({ length: 400 }, (_, i) => (i < 300 ? 0 : 0xFF0071CE))))).toBe('#0071ce')
  })
})

describe('recipe editing', () => {
  it('adds, changes and deletes a recipe, keeping fields it does not edit', async () => {
    const fake = new FakeNextcloud()
    const cb = new Cookbook(fakeHttp(fake), '/nc')
    const d = { name: 'Chicken tacos', description: 'Weeknight tacos', category: 'Dinner', keywords: 'tacos, kid favorite', servings: '4',
      prepMinutes: 10, cookMinutes: 25, ingredients: ['1 lb chicken thighs', ' 8 tortillas ', ''], steps: ['Season.', 'Cook 20 minutes.'], image: '', url: '' }
    const id = await cb.save(null, applyDraft({}, d))
    expect(id).toBeTruthy()
    const raw = await cb.raw(id)
    expect(raw.recipeIngredient).toEqual(['1 lb chicken thighs', '8 tortillas'])
    expect([raw.prepTime, raw.cookTime, raw.totalTime, raw.keywords, raw.recipeYield]).toEqual(['PT0H10M0S', 'PT0H25M0S', 'PT0H35M0S', 'tacos,kid favorite', 4])
    const back = draftFrom(raw)
    expect([back.prepMinutes, back.cookMinutes, back.keywords, back.servings, back.steps.length]).toEqual([10, 25, 'tacos, kid favorite', '4', 2])
    expect((await cb.recipe(id)).minutes).toBe(35)
    fake.recipes.set(id, { ...fake.recipes.get(id), nutrition: { calories: '400' } })
    await cb.save(id, applyDraft(await cb.raw(id), { ...back, name: 'Salsa chicken tacos', prepMinutes: null }))
    const after = await cb.raw(id)
    expect([after.name, after.prepTime, (after.nutrition as any).calories]).toEqual(['Salsa chicken tacos', '', '400'])
    await expect(cb.save(null, applyDraft({}, { ...d, name: 'Salsa chicken tacos' }))).rejects.toThrow('already a recipe with that name')
    await cb.delete(id)
    expect((await cb.list()).some(r => r.id === id)).toBe(false)
  })
})

describe('add again suggestions', () => {
  it('match the Android app', async () => {
    const { groceryAgain } = await import('../src/core/house')
    const t = new Date(2026, 10, 25, 12)
    const d = (n: number) => new Date(t.getTime() - n * 86400000)
    const h = {
      coffee: { text: 'Coffee', aisle: null, count: 3, last: d(5), store: 'Costco' },
      'taco shells': { text: 'Taco shells', aisle: null, count: 1, last: d(1), store: null },
      'cottage cheese': { text: 'Cottage cheese', aisle: null, count: 2, last: d(9), store: 'Aldi' },
      bread: { text: 'Bread', aisle: null, count: 9, last: t, store: 'Aldi' },
    }
    expect(groceryAgain(h, new Set(['bread']), null, '').map(g => g.text)).toEqual(['Taco shells', 'Coffee', 'Cottage cheese'])
    expect(groceryAgain(h, new Set(), null, 'co').map(g => g.text)).toEqual(['Coffee', 'Cottage cheese', 'Taco shells'])
    expect(groceryAgain(h, new Set(), 'aldi', '').map(g => g.text)).toEqual(['Bread', 'Cottage cheese'])
    expect(groceryAgain(h, new Set(), null, 'zz')).toEqual([])
  })
})
