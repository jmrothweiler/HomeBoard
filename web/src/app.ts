/*
 * Everything the screens show, and every action they can take (the web version of the Android
 * app's HomeViewModel). Screens re-render whenever `set` is called.
 */
import { useEffect, useState } from 'preact/hooks'
import { DavClient, TaskItem, hasEvents, uuid, overlaps, sortEvents, type CalEvent, type CalendarInfo } from './core/dav'
import { ICal, type ICalComponent } from './core/ical'
import {
  addDays, addMinutes, atStart, atTime, firstOfMonth, startOfWeek, today, ymd, type LocalDate,
} from './core/dates'
import {
  choreKey, choresForDay, pickupScheduled, withPrnDose, dosesDue, dosesForDay, emptyHouse, memberByName, prunedTrash, recordGrocery,
  storeByName, trashAlert, upsert, withChoreDone, withLog, type Chore, type ChoreTask, type Dose, type DoseState,
  type House, type Med, type Member, type Store, type TrashPlan, type BoardInfo,
} from './core/house'
import { Cookbook, Ingredients, applyDraft, draftFrom, type Ingredient, type O, type Recipe, type RecipeDraft, type RecipeStub } from './core/cookbook'
import { emptyBoard, applyOp, newBoardId, drawBoard, BOARD_ASPECT, type Board, type BoardOp } from './core/board'
import { BoardStore, HouseStore } from './core/stores'
import { CHECK_IN_MINUTES, deviceFromJson, devicePath, deviceToJson, type DeviceInfo } from './core/devices'
import { dominantColor } from './core/color'
import type { Repeat } from './core/repeat'
import { loadPrefs, savePrefs, type Prefs } from './prefs'
import type { PrnDose, PrnMed } from './core/asNeeded'
import { DEFAULT_WEATHER_PLACE, forecastUrl, geocodeUrl, parseForecast, parseGeocode, type Forecast, type WeatherPlace } from './core/weather'
import { collectPhotos, folderName, listFolder, previewUrl, type FolderListing, type PhotoFile } from './core/photos'
import { NC_PREFIX, fetchFavicon, getSession, http, imagePixels, loginPoll, loginStart, logout, pushKey, pushSubscribe, pushTest, pushUnsubscribe, toPng, whenSignedOut } from './net'

export type ListKind = 'todo' | 'grocery'

export type Screen = 'today' | 'calendar' | 'weather' | 'todo' | 'shopping' | 'meals' | 'chores' | 'board' | 'meds' | 'settings'

export interface State {
  ready: boolean
  signedIn: boolean
  login: string | null
  nextcloud: string
  screen: Screen
  calendars: CalendarInfo[]
  todayEvents: CalEvent[]
  month: LocalDate              // first of the shown month
  monthEvents: CalEvent[]
  weekStart: LocalDate
  weekEvents: CalEvent[]
  day: LocalDate
  dayEvents: CalEvent[]
  todos: TaskItem[]
  groceries: TaskItem[]
  house: House
  houseLoaded: boolean
  now: Date
  loading: boolean
  lastSync: Date | null
  problem: string | null
  message: string | null
  prefs: Prefs
  loginBusy: string | null
  loginError: string | null
  loginUrl: string | null
  // meals
  recipes: RecipeStub[]
  recipesLoaded: boolean
  cookbookProblem: string | null
  recipeCache: Record<string, Recipe>
  mealsWeekStart: LocalDate
  mealEvents: CalEvent[]
  todayDinners: CalEvent[]
  // boards
  boards: Record<string, Board>
  // weather
  forecast: Forecast | null
  forecastFor: string | null      // "lat,lon" the forecast is for
  forecastAt: Date | null
  weatherProblem: string | null
  // photo screensaver
  photos: PhotoFile[]
  photosProblem: string | null
  photosLoading: boolean
  // devices (Settings)
  devices: DeviceInfo[] | null
  devicesProblem: string | null
}

const prefs0 = loadPrefs()
export const state: State = {
  ready: false, signedIn: false, login: null, nextcloud: '', screen: 'today',
  calendars: [], todayEvents: [], month: firstOfMonth(today()), monthEvents: [],
  weekStart: startOfWeek(today(), prefs0.weekFirstDay), weekEvents: [], day: today(), dayEvents: [],
  todos: [], groceries: [], house: emptyHouse(), houseLoaded: false, now: new Date(), loading: false, lastSync: null,
  problem: null, message: null, prefs: prefs0, loginBusy: null, loginError: null, loginUrl: null,
  recipes: [], recipesLoaded: false, cookbookProblem: null, recipeCache: {},
  mealsWeekStart: startOfWeek(today(), prefs0.weekFirstDay), mealEvents: [], todayDinners: [], boards: {},
  forecast: null, forecastFor: null, forecastAt: null, weatherProblem: null,
  photos: [], photosProblem: null, photosLoading: false,
  devices: null, devicesProblem: null,
}

const listeners = new Set<() => void>()
let scheduled = false
export function set(patch: Partial<State>) {
  Object.assign(state, patch)
  if (!scheduled) {
    scheduled = true
    queueMicrotask(() => { scheduled = false; listeners.forEach(l => l()) })
  }
}

/** Re-renders the calling component whenever the app state changes. */
export function useApp(): State {
  const [, bump] = useState(0)
  useEffect(() => {
    const l = () => bump(n => n + 1)
    listeners.add(l)
    return () => { listeners.delete(l) }
  }, [])
  return state
}

/* ---------------------------------------------------------------- services */

let dav = new DavClient(http, NC_PREFIX)
let cookbook = new Cookbook(http, NC_PREFIX)
const houseStore = () => new HouseStore(dav, state.prefs.houseFolder)
const boardStore = () => new BoardStore(dav, state.prefs.houseFolder)

export function setPrefs(patch: Partial<Prefs>) {
  const p = { ...state.prefs, ...patch }
  savePrefs(p)
  set({ prefs: p })
}

export function toast(message: string | null) { set({ message }) }

/** Runs an action, shows `success` when it worked and the error when it didn't. */
async function act(success: string | null, block: () => Promise<void>) {
  try {
    await block()
    if (success) toast(success)
  } catch (e) {
    toast((e as Error).message || 'Something went wrong.')
  }
}

async function updateHouse(change: (h: House) => House): Promise<House> {
  const h = await houseStore().update(change)
  set({ house: h })
  return h
}

/* ---------------------------------------------------------------- start & sign-in */

whenSignedOut(() => { if (state.signedIn) { set({ signedIn: false, problem: null }); toast('You were signed out. Sign in again.') } })

export async function start() {
  try {
    const s = await getSession()
    dav = new DavClient(http, NC_PREFIX, s.ncPath ?? '')
    cookbook = new Cookbook(http, NC_PREFIX)
    set({ ready: true, signedIn: s.signedIn, login: s.login ?? null, nextcloud: s.nextcloud })
    if (s.signedIn) { refresh(true); if (state.prefs.push) updatePushPlan() }
  } catch (e) {
    set({ ready: true, problem: (e as Error).message })
  }
}

let loginTimer: number | undefined
export async function beginLogin() {
  set({ loginError: null, loginBusy: 'Contacting Nextcloud…' })
  // Open the window right away (browsers block pop-ups opened later), then point it at Nextcloud.
  const win = window.open('about:blank', '_blank')
  try {
    const { loginUrl } = await loginStart()
    set({ loginUrl, loginBusy: 'Approve HomeBoard in the Nextcloud tab, then come back here.' })
    if (win) win.location.href = loginUrl
    clearInterval(loginTimer)
    const startedAt = Date.now()
    loginTimer = window.setInterval(async () => {
      if (Date.now() - startedAt > 19 * 60000) { cancelLogin(); set({ loginError: 'Sign-in took too long. Try again.' }); return }
      try {
        const r = await loginPoll()
        if (r.done) {
          clearInterval(loginTimer)
          set({ loginBusy: null, loginUrl: null })
          await start()
        }
      } catch (e) {
        clearInterval(loginTimer)
        set({ loginBusy: null, loginError: (e as Error).message })
      }
    }, 2000)
  } catch (e) {
    win?.close()
    set({ loginBusy: null, loginError: (e as Error).message })
  }
}

export function cancelLogin() { clearInterval(loginTimer); set({ loginBusy: null, loginUrl: null }) }

export async function signOut() {
  try { await logout() } catch { /* ignore */ }
  set({ signedIn: false, calendars: [], todayEvents: [], monthEvents: [], weekEvents: [], dayEvents: [], todos: [], groceries: [],
    house: emptyHouse(), houseLoaded: false, boards: {}, recipes: [], recipesLoaded: false, mealEvents: [], todayDinners: [] })
}

/* ---------------------------------------------------------------- loading */

let refreshing = false
let eventsLoadedAt: Date | null = null

export async function refresh(force = false) {
  if (!state.signedIn || refreshing) return
  refreshing = true
  set({ loading: true })
  try {
    const cals = await dav.listCalendars()
    set({ calendars: cals })
    set({ house: await houseStore().load(), houseLoaded: true })
    checkIn().catch(() => {})   // the Devices card; never holds up syncing
    if (tabVisible('weather')) loadWeather()
    await loadLists()
    const stale = !eventsLoadedAt || eventsLoadedAt.getTime() + 5 * 60000 < Date.now() || ymd(eventsLoadedAt) !== today()
    if (force || stale) {
      await Promise.all([loadToday(), loadMonth(), loadMeals().catch(() => {})])
      eventsLoadedAt = new Date()
    }
    set({ lastSync: new Date(), problem: null })
  } catch (e) {
    set({ problem: (e as Error).message || String(e) })
  } finally {
    refreshing = false
    set({ loading: false, now: new Date() })
  }
}

export function tick() { set({ now: new Date() }) }

function visibleEventCalendars() {
  const chosen = state.prefs.visibleCalendars
  return state.calendars.filter(c => hasEvents(c) && (chosen == null || chosen.includes(c.href)))
}

async function loadEvents(from: LocalDate, to: LocalDate): Promise<CalEvent[]> {
  const a = atStart(from), b = atStart(to)
  const lists = await Promise.all(visibleEventCalendars().map(c => dav.events(c, a, b).catch(() => [] as CalEvent[])))
  return sortEvents(lists.flat())
}

async function loadToday() { const t = today(); set({ todayEvents: await loadEvents(t, addDays(t, 2)) }) }

export function monthGridStart(m: LocalDate) { return startOfWeek(m, state.prefs.monthFirstDay) }
export function weekStartOf(d: LocalDate) { return startOfWeek(d, state.prefs.weekFirstDay) }

async function loadMonth() {
  const s = monthGridStart(state.month)
  const [m, w, d] = await Promise.all([loadEvents(s, addDays(s, 42)), loadEvents(state.weekStart, addDays(state.weekStart, 7)),
    loadEvents(state.day, addDays(state.day, 1))])
  set({ monthEvents: m, weekEvents: w, dayEvents: d })
}

export function showMonth(m: LocalDate) { set({ month: firstOfMonth(m) }); act(null, loadMonth) }
export function showWeek(d: LocalDate) {
  set({ weekStart: weekStartOf(d) })
  act(null, async () => set({ weekEvents: await loadEvents(state.weekStart, addDays(state.weekStart, 7)) }))
}
export function showDay(d: LocalDate) {
  set({ day: d })
  act(null, async () => set({ dayEvents: await loadEvents(d, addDays(d, 1)) }))
}
/** The calendar's view on this device: "month", "week" or "day". */
export const calendarView = () => state.prefs.calendarView ?? (state.prefs.calendarWeek ? 'week' : 'month')
export function chooseCalendarView(v: 'month' | 'week' | 'day') { setPrefs({ calendarView: v, calendarWeek: v === 'week' }) }

export function setFirstDay(forMonth: boolean, isoDay: number) {
  setPrefs(forMonth ? { monthFirstDay: isoDay } : { weekFirstDay: isoDay })
  set({ weekStart: weekStartOf(addDays(state.weekStart, 3)), mealsWeekStart: weekStartOf(addDays(state.mealsWeekStart, 3)) })
  act(null, async () => { await loadMonth(); await loadMeals().catch(() => {}) })
}

async function loadLists() {
  const td = listCal('todo'), gr = listCal('grocery')
  const cutoff = Date.now() - 2 * 86400000
  const recent = (t: TaskItem) => !t.done || ((t.completedAt?.getTime() ?? 0) > cutoff)
  const [a, b] = await Promise.all([td ? dav.tasks(td) : [], gr ? dav.tasks(gr) : []])
  set({ todos: a.filter(recent), groceries: b.filter(recent) })
}

export function listCal(kind: ListKind): CalendarInfo | undefined {
  const href = kind === 'todo' ? state.prefs.todoList : state.prefs.groceryList
  return state.calendars.find(c => c.href === href)
}

/* ---------------------------------------------------------------- helpers for screens */

export const calendarFor = (e: CalEvent) => state.calendars.find(c => c.href === e.calendarHref)
export const memberOf = (t: TaskItem) => t.categories.map(c => memberByName(state.house, c)).find(Boolean)
export const storeOf = (t: TaskItem) => t.categories.map(c => storeByName(state.house, c)).find(Boolean)
export const writableEventCalendars = () => state.calendars.filter(c => hasEvents(c) && !c.readOnly)
export const tabVisible = (name: string) => !state.house.hiddenTabs.includes(name)

function replaceIn(kind: ListKind, t: TaskItem) {
  if (kind === 'todo') set({ todos: state.todos.map(x => (x.href === t.href ? t : x)) })
  else set({ groceries: state.groceries.map(x => (x.href === t.href ? t : x)) })
}

function setCategories(v: ICalComponent, cats: string[]) {
  v.remove('CATEGORIES')
  const c = Array.from(new Set(cats.filter(s => s.trim())))
  if (c.length) v.set('CATEGORIES', c.map(ICal.escape).join(','))
}

/* ---------------------------------------------------------------- events */

export function addEvent(cal: CalendarInfo, title: string, start: Date, end: Date, allDay: boolean, location: string, notes: string, repeat: Repeat | null = null,
                         color: string | null = null) {
  return act('Event added', async () => {
    await dav.createEvent(cal, title.trim(), start, end, allDay, location.trim() || null, notes.trim() || null, {}, repeat, color)
    await Promise.all([loadToday(), loadMonth()])
  })
}

/** The color an event shows in: its own, or else its calendar's. */
export const eventColor = (e: CalEvent) => e.color ?? calendarFor(e)?.color ?? null

/** Gives an event (every occurrence, if it repeats) its own color; null goes back to the calendar's. */
export function setEventColor(e: CalEvent, color: string | null) {
  return act(null, async () => { await dav.setEventColor(e.href, color); await Promise.all([loadToday(), loadMonth()]) })
}

export function deleteEvent(e: CalEvent) {
  return act('Event deleted', async () => { await dav.delete(e.href); await Promise.all([loadToday(), loadMonth()]) })
}

/* ---------------------------------------------------------------- tasks */

export function toggleTask(kind: ListKind, t: TaskItem) {
  return act(null, async () => replaceIn(kind, await dav.setTaskDone(t, !t.done)))
}

export function addTodo(text: string, member: Member | null, due: LocalDate | null) {
  return act(null, async () => {
    const cal = listCal('todo')
    if (!cal) throw new Error('Choose a to-do list first.')
    const t = await dav.createTask(cal, text.trim(), due, member ? [member.name] : [], null)
    set({ todos: [...state.todos, t] })
  })
}

export function editTodo(t: TaskItem, text: string, member: Member | null, due: LocalDate | null) {
  return act(null, async () => {
    replaceIn('todo', await dav.updateTask(t, v => {
      v.setText('SUMMARY', text.trim())
      if (due) v.set('DUE', ICal.date(due), { VALUE: 'DATE' }); else v.remove('DUE')
      setCategories(v, [...t.categories.filter(c => !memberByName(state.house, c)), ...(member ? [member.name] : [])])
    }))
  })
}

export function addGrocery(text: string, store: Store | null, qty: string | null = null) {
  return act(null, async () => {
    const cal = listCal('grocery')
    if (!cal) throw new Error('Choose a shopping list first.')
    const clean = text.trim()
    if (state.groceries.some(g => !g.done && g.summary.toLowerCase() === clean.toLowerCase() && storeOf(g)?.id === store?.id)) return
    const t = await dav.createTask(cal, clean, null, store ? [store.name] : [], qty?.trim() || null)
    set({ groceries: [...state.groceries, t] })
    try { await updateHouse(h => recordGrocery(h, clean, null, new Date(), store?.name ?? null)) } catch { /* history is a nicety */ }
  })
}

export function editGrocery(t: TaskItem, text: string, qty: string | null, store: Store | null) {
  return act(null, async () => {
    replaceIn('grocery', await dav.updateTask(t, v => {
      v.setText('SUMMARY', text.trim())
      v.setText('DESCRIPTION', qty?.trim() || null)
      // Only the store is HomeBoard's; any other categories (e.g. old aisles) are left as they are.
      const keep = t.categories.filter(c => !storeByName(state.house, c))
      setCategories(v, [...keep, ...(store ? [store.name] : [])])
    }))
    try { await updateHouse(h => recordGrocery(h, text, null, new Date(), store?.name ?? null)) } catch { /* ignore */ }
  })
}

export function deleteTask(kind: ListKind, t: TaskItem) {
  return act(null, async () => {
    await dav.delete(t.href, t.etag)
    if (kind === 'todo') set({ todos: state.todos.filter(x => x.href !== t.href) })
    else set({ groceries: state.groceries.filter(x => x.href !== t.href) })
  })
}

export function clearDone(kind: ListKind) {
  return act(null, async () => {
    const list = kind === 'todo' ? state.todos : state.groceries
    for (const t of list.filter(x => x.done)) await dav.delete(t.href, t.etag)
    if (kind === 'todo') set({ todos: state.todos.filter(x => !x.done) }); else set({ groceries: state.groceries.filter(x => !x.done) })
  })
}

export const listsShared = () => !!state.prefs.todoList && state.prefs.todoList === state.prefs.groceryList

export function chooseList(kind: ListKind, cal: CalendarInfo) {
  const other = kind === 'todo' ? state.prefs.groceryList : state.prefs.todoList
  if (cal.href === other) {
    toast(`"${cal.name}" is already used for ${kind === 'todo' ? 'Shopping' : 'To-Do'}. Pick or create a different list.`)
    return
  }
  setPrefs(kind === 'todo' ? { todoList: cal.href } : { groceryList: cal.href })
  act(null, loadLists)
}

export function clearList(kind: ListKind) {
  if (kind === 'todo') { setPrefs({ todoList: null }); set({ todos: [] }) } else { setPrefs({ groceryList: null }); set({ groceries: [] }) }
}

export function createList(kind: ListKind, name: string) {
  return act('List created', async () => {
    const cal = await dav.makeCalendar(name.trim(), ['VTODO'], kind === 'todo' ? '#5aa9f2' : '#6cc08b')
    const cals = await dav.listCalendars()
    set({ calendars: cals })
    const real = cals.find(c => c.href.replace(/\/+$/, '') === cal.href.replace(/\/+$/, '')) ?? cal
    setPrefs(kind === 'todo' ? { todoList: real.href } : { groceryList: real.href })
    await loadLists()
  })
}

/* ---------------------------------------------------------------- stores */

async function retagStore(oldName: string, newName: string | null) {
  const tagged = state.groceries.filter(t => t.categories.some(c => c.toLowerCase() === oldName.toLowerCase()))
  for (const t of tagged) {
    replaceIn('grocery', await dav.updateTask(t, v => setCategories(v,
      t.categories.flatMap(c => (c.toLowerCase() === oldName.toLowerCase() ? (newName ? [newName] : []) : [c])))))
  }
}

export function saveStore(st: Store) {
  return act(null, async () => {
    const old = state.house.stores.find(s => s.id === st.id)
    if (state.house.stores.some(s => s.id !== st.id && s.name.toLowerCase() === st.name.toLowerCase())) throw new Error(`There's already a store called ${st.name}.`)
    await updateHouse(h => ({ ...h, stores: upsert(h.stores, st) }))
    if (old && old.name !== st.name) await retagStore(old.name, st.name)
  })
}

export function deleteStore(st: Store) {
  return act('Store removed', async () => {
    await updateHouse(h => ({ ...h, stores: h.stores.filter(s => s.id !== st.id) }))
    await retagStore(st.name, null)
  })
}

/** Where a store's icon can be loaded from (the server signs the request in). */
export function storeIconUrl(st: Store | null | undefined): string | null {
  if (!st?.icon || !iconBase) return null
  return iconBase + [...state.prefs.houseFolder.split('/'), ...st.icon.split('/')].filter(Boolean).map(encodeURIComponent).join('/')
}
let iconBase: string | null = null
export async function prepareIcons() {
  try { iconBase = (await dav.fileUrl('')).replace(/\/*$/, '/') ; set({}) } catch { /* not signed in yet */ }
}

/** Gets the website's icon, saves it in HomeBoard/store-icons/ and returns the store with it set. */
export async function fetchStoreIcon(st: Store, website: string): Promise<Store | null> {
  try {
    const raw = await fetchFavicon(website)
    const { png } = await toPng(raw, 128)
    const rel = `store-icons/${st.id}-${Math.floor(Date.now() / 1000)}.png`
    await dav.putFile(`${state.prefs.houseFolder}/${rel}`, png, null, false, 'image/png')
    if (!iconBase) await prepareIcons()
    toast('Icon found')
    return { ...st, website: website.trim(), icon: rel }
  } catch (e) {
    toast((e as Error).message)
    return null
  }
}

export async function iconColor(st: Store): Promise<string | null> {
  const url = storeIconUrl(st)
  if (!url) return null
  try { return dominantColor(await imagePixels(url)) } catch (e) { toast((e as Error).message); return null }
}

export function forgetSuggestion(key: string) {
  return act(null, async () => { await updateHouse(h => { const g = { ...h.groceryHistory }; delete g[key]; return { ...h, groceryHistory: g } }) })
}

/* ---------------------------------------------------------------- people & meds */

export function saveMember(m: Member) {
  return act(null, async () => {
    const old = state.house.members.find(x => x.id === m.id)
    await updateHouse(h => ({ ...h, members: upsert(h.members, m) }))
    if (old && old.name !== m.name) {
      for (const t of state.todos.filter(t => t.categories.some(c => c.toLowerCase() === old.name.toLowerCase()))) {
        replaceIn('todo', await dav.updateTask(t, v => setCategories(v, t.categories.map(c => (c.toLowerCase() === old.name.toLowerCase() ? m.name : c)))))
      }
    }
  })
}

export function deleteMember(m: Member) {
  return act(null, async () => {
    await updateHouse(h => ({ ...h, members: h.members.filter(x => x.id !== m.id), meds: h.meds.map(x => (x.memberId === m.id ? { ...x, memberId: null } : x)) }))
    setPrefs({ remindMembers: state.prefs.remindMembers.filter(id => id !== m.id) })
  })
}

export function saveMed(m: Med) {
  return act('Saved', async () => {
    await updateHouse(h => ({ ...h, meds: h.meds.some(x => x.id === m.id) ? h.meds.map(x => (x.id === m.id ? { ...m, created: x.created } : x)) : [...h.meds, m] }))
  })
}

export function deleteMed(m: Med) { return act('Medication deleted', async () => { await updateHouse(h => ({ ...h, meds: h.meds.filter(x => x.id !== m.id) })) }) }

/** Records a dose. [at] is when it was given, for a missed dose marked given later; otherwise now. */
export function logDose(d: Dose, st: DoseState | null, minutes = 10, at?: Date) {
  const msg = st === 'taken' ? 'Marked as given' : st === 'skipped' ? 'Skipped' : st === 'snoozed' ? `Snoozed ${minutes} min` : null
  return act(msg, async () => {
    const now = new Date()
    const entry = st ? { state: st, at: st === 'taken' && at ? at : now, by: state.prefs.deviceName, snoozeUntil: st === 'snoozed' ? addMinutes(now, minutes) : null } : null
    await updateHouse(h => withLog(h, d.med.id, d.day, d.slot, entry))
    set({ now: new Date() })
  })
}

/* ---- as-needed medicines */

export function savePrnMed(m: PrnMed) { return act('Saved', async () => { await updateHouse(h => ({ ...h, prnMeds: upsert(h.prnMeds, m) })) }) }
export function deletePrnMed(m: PrnMed) {
  return act('Removed', async () => { await updateHouse(h => ({ ...h, prnMeds: h.prnMeds.filter(x => x.id !== m.id) })) })
}
/** Records (or corrects) an as-needed dose. */
export function savePrnDose(d: PrnDose, editing: boolean) {
  return act(editing ? 'Dose updated' : 'Dose recorded', async () => { await updateHouse(h => withPrnDose(h, { ...d, by: d.by ?? state.prefs.deviceName })) })
}
export function deletePrnDose(d: PrnDose) { return act('Dose removed', async () => { await updateHouse(h => withPrnDose(h, d, true)) }) }

export const dosesToday = () => dosesForDay(state.house, ymd(state.now), state.now)

/** Doses this browser should alert about. */
export function dueHere(): Dose[] {
  const p = state.prefs
  return dosesDue(state.house, state.now).filter(d => p.wallMode || (p.remindMembers.length > 0 && (d.med.memberId == null || p.remindMembers.includes(d.med.memberId))))
}

/* ---------------------------------------------------------------- settings */

/** Saves a calendar's colour in Nextcloud, so it matches everywhere that account is used. */
export function setCalendarColor(cal: CalendarInfo, color: string) {
  return act('Colour saved', async () => {
    await dav.setCalendarColor(cal, color)
    set({ calendars: state.calendars.map(c => (c.href === cal.href ? { ...c, color } : c)) })
  })
}

export function setCalendarVisible(cal: CalendarInfo, show: boolean) {
  const all = state.calendars.filter(hasEvents).map(c => c.href)
  const cur = state.prefs.visibleCalendars ?? all
  const next = show ? Array.from(new Set([...cur, cal.href])) : cur.filter(h => h !== cal.href)
  setPrefs({ visibleCalendars: next.length === all.length && all.every(h => next.includes(h)) ? null : next })
  act(null, async () => { await Promise.all([loadToday(), loadMonth()]) })
}
export const isCalendarVisible = (cal: CalendarInfo) => state.prefs.visibleCalendars?.includes(cal.href) ?? true

export function changeFolder(folder: string) {
  setPrefs({ houseFolder: folder.trim() || 'HomeBoard' })
  iconBase = null
  prepareIcons()
  refresh(true)
}

/* ---------------------------------------------------------------- meals */

export function mealsCal(): CalendarInfo | undefined {
  const chosen = state.prefs.mealsCalendar
  const w = state.calendars.filter(c => hasEvents(c) && !c.readOnly)
  return state.calendars.find(c => c.href === chosen) ?? w.find(c => /meal/i.test(c.name)) ?? w.find(c => /dinner/i.test(c.name))
}

async function loadMeals() {
  const cal = mealsCal()
  if (!cal) { set({ mealEvents: [], todayDinners: [] }); return }
  const a = state.mealsWeekStart
  const ev = await dav.events(cal, atStart(a), atStart(addDays(a, 7)))
  const t = today()
  const todays = t >= a && t < addDays(a, 7) ? ev.filter(e => overlaps(e, t)) : await dav.events(cal, atStart(t), atStart(addDays(t, 1)))
  set({ mealEvents: ev, todayDinners: todays })
}

export function showMealsWeek(d: LocalDate) { set({ mealsWeekStart: weekStartOf(d) }); act(null, loadMeals) }
export const dinnersOn = (d: LocalDate) => state.mealEvents.filter(e => overlaps(e, d))

export async function loadRecipes(force = false) {
  if (state.recipesLoaded && !force) return
  try { set({ recipes: await cookbook.list(), cookbookProblem: null }) } catch (e) { set({ cookbookProblem: (e as Error).message }) } finally { set({ recipesLoaded: true }) }
}

// Bumped when a recipe is saved, so a changed picture shows without waiting for the browser's cache.
const imageVersion: Record<string, number> = {}
export const recipeImage = (id: string, full = false) => cookbook.imageUrl(id, full) + (imageVersion[id] ? `&v=${imageVersion[id]}` : '')

export async function recipe(id: string): Promise<Recipe> {
  if (state.recipeCache[id]) return state.recipeCache[id]
  const r = await cookbook.recipe(id)
  set({ recipeCache: { ...state.recipeCache, [id]: r } })
  return r
}

/** A recipe as Cookbook stores it, plus the editor's view of it. */
export async function recipeForEditing(id: string): Promise<{ raw: O; draft: RecipeDraft }> {
  const raw = await cookbook.raw(id)
  return { raw, draft: draftFrom(raw) }
}

/** Saves a new recipe (id null) or changes to one, in Nextcloud Cookbook. Returns its id, or null if it failed. */
export async function saveRecipe(id: string | null, raw: O | null, draft: RecipeDraft): Promise<string | null> {
  try {
    const newId = await cookbook.save(id, applyDraft(raw ?? {}, draft))
    imageVersion[newId] = Date.now()
    const cache = { ...state.recipeCache }
    delete cache[id ?? newId]
    set({ recipeCache: cache, recipes: await cookbook.list() })
    toast(id ? 'Recipe saved' : 'Recipe added to your cookbook')
    return newId
  } catch (e) { toast((e as Error).message); return null }
}

export function deleteRecipe(id: string) {
  return act('Recipe deleted', async () => {
    await cookbook.delete(id)
    const cache = { ...state.recipeCache }
    delete cache[id]
    set({ recipeCache: cache, recipes: await cookbook.list() })
  })
}

export async function importRecipe(url: string): Promise<string | null> {
  try {
    const id = await cookbook.import(url)
    set({ recipes: await cookbook.list() })
    toast('Recipe added to your cookbook')
    return id || null
  } catch (e) { toast((e as Error).message); return null }
}

export function chooseMealsCalendar(cal: CalendarInfo) { setPrefs({ mealsCalendar: cal.href }); act(null, loadMeals) }

export function createMealsCalendar() {
  return act('Meals calendar created', async () => {
    const cal = await dav.makeCalendar('Meals', ['VEVENT'], '#e8a100')
    const cals = await dav.listCalendars()
    set({ calendars: cals })
    setPrefs({ mealsCalendar: (cals.find(c => c.href.replace(/\/+$/, '') === cal.href.replace(/\/+$/, '')) ?? cal).href })
    await loadMeals()
  })
}

export function planDinner(day: LocalDate, r: RecipeStub | null, text: string | null) {
  return act('Dinner planned', async () => {
    const cal = mealsCal()
    if (!cal) throw new Error('Set up a Meals calendar first.')
    const title = r?.name ?? text?.trim()
    if (!title) throw new Error('Pick a recipe or type a dinner.')
    await dav.createEvent(cal, title, atTime(day, '18:00'), atTime(day, '19:00'), false, null, 'Dinner', r ? { 'X-HOMEBOARD-RECIPE': r.id } : {})
    await loadMeals()
  })
}

export function removeDinner(e: CalEvent) { return act('Removed from the plan', async () => { await dav.delete(e.href); await loadMeals() }) }

const openShoppingNames = () => state.groceries.filter(g => !g.done).map(g => g.summary)
export const ingredientOnList = (i: Ingredient) => Ingredients.onList(i.item, openShoppingNames())
const cap = (s: string) => s.charAt(0).toUpperCase() + s.slice(1)

export function addIngredients(items: Ingredient[], store: Store | null) {
  return act(items.length === 1 ? 'Added 1 item to Shopping' : `Added ${items.length} items to Shopping`, async () => {
    const cal = listCal('grocery')
    if (!cal) throw new Error('Choose a shopping list first (Shopping tab).')
    const added: TaskItem[] = []
    for (const i of items) added.push(await dav.createTask(cal, cap(i.item), null, store ? [store.name] : [], i.amount))
    set({ groceries: [...state.groceries, ...added] })
    try { await updateHouse(h => items.reduce((acc, i) => recordGrocery(acc, cap(i.item), null, new Date(), store?.name ?? null), h)) } catch { /* ignore */ }
  })
}

export async function weekIngredientsNeeded(): Promise<Ingredient[]> {
  const ids = Array.from(new Set(state.mealEvents.map(e => e.recipeId).filter(Boolean) as string[]))
  const out: Ingredient[] = []
  for (const id of ids) {
    let r: Recipe
    try { r = await recipe(id) } catch { continue }
    for (const line of r.ingredients) {
      const i = Ingredients.parse(line)
      if (ingredientOnList(i)) continue
      if (out.some(o => Ingredients.onList(i.item, [o.item]))) continue
      out.push(i)
    }
  }
  return out
}

/* ---------------------------------------------------------------- chores */

export const choresOn = (d: LocalDate) => choresForDay(state.house, d)
export const choresLeftToday = () => (tabVisible('chores') ? choresOn(ymd(state.now)).filter(t => !t.done).length : 0)

export function toggleChore(t: ChoreTask) {
  return act(null, async () => {
    const done = t.done ? null : { at: new Date(), by: state.prefs.deviceName }
    await updateHouse(h => withChoreDone(h, choreKey(t.chore.id, t.day, t.memberId), done))
  })
}
export function saveChore(c: Chore) { return act('Saved', async () => { await updateHouse(h => ({ ...h, chores: upsert(h.chores, c) })) }) }
export function deleteChore(c: Chore) { return act('Chore deleted', async () => { await updateHouse(h => ({ ...h, chores: h.chores.filter(x => x.id !== c.id) })) }) }

/* ---------------------------------------------------------------- tabs */

export function setTabVisible(name: string, on: boolean) {
  return act(null, async () => {
    await updateHouse(h => ({ ...h, hiddenTabs: on ? h.hiddenTabs.filter(t => t !== name) : Array.from(new Set([...h.hiddenTabs, name])) }))
  })
}

/* ---------------------------------------------------------------- trash */

export const currentTrashAlert = () => trashAlert(state.house.trash, state.now)
export function binsOut(day: LocalDate) {
  return act('Thanks!', async () => { await updateHouse(h => ({ ...h, trash: prunedTrash({ ...h.trash, done: Array.from(new Set([...h.trash.done, day])) }, today()) })) })
}
export function saveTrash(plan: TrashPlan) { return act(null, async () => { await updateHouse(h => ({ ...h, trash: prunedTrash(plan, today()) })) }) }

/** The regular pickup this week (today or later) that a holiday could push back. */
export function thisWeeksRegularPickup(): LocalDate | null {
  const t = state.house.trash
  for (let i = 0; i < 7; i++) {
    const d = addDays(today(), i)
    if (scheduledOn(t.trash, d) || scheduledOn(t.recycling, d)) return d
  }
  return null
}
const scheduledOn = (p: TrashPlan['trash'], d: LocalDate) => !!p && pickupScheduled(p, d)

export function toggleDelay() {
  return act(null, async () => {
    const d = thisWeeksRegularPickup()
    if (!d) throw new Error('No pickup is scheduled this week.')
    await updateHouse(h => {
      const delayed = h.trash.delayed.includes(d) ? h.trash.delayed.filter(x => x !== d) : [...h.trash.delayed, d]
      return { ...h, trash: prunedTrash({ ...h.trash, delayed }, today()) }
    })
  })
}

/* ---------------------------------------------------------------- boards */

const myStrokes: Record<string, string[]> = {}
let boardSaving = 0
let boardQueue: Promise<void> = Promise.resolve()

export const noteAuthor = () => state.prefs.deviceName
export const boardList = (): BoardInfo[] => (state.house.boards.length ? state.house.boards : [{ id: 'family', name: 'Family board' }])

export async function loadBoard(id: string) {
  if (boardSaving > 0) return   // a save is in flight; it brings the latest copy back
  try { set({ boards: { ...state.boards, [id]: await boardStore().load(id) } }) } catch (e) { toast((e as Error).message) }
}

/** Shows the change at once, then saves it on top of the latest copy in Nextcloud. */
export function changeBoard(id: string, ...ops: BoardOp[]) {
  const local = ops.reduce(applyOp, state.boards[id] ?? emptyBoard())
  set({ boards: { ...state.boards, [id]: local } })
  for (const op of ops) if (op.kind === 'addStroke') (myStrokes[id] ??= []).push(op.stroke.id)
  boardSaving++
  boardQueue = boardQueue.then(async () => {
    try {
      const saved = await boardStore().apply(id, ops, state.prefs.deviceName)
      // Keep anything drawn locally while this save was running.
      set({ boards: { ...state.boards, [id]: saved } })
    } catch (e) { toast((e as Error).message || "Couldn't save the board.") } finally { boardSaving-- }
  })
}

export const canUndo = (id: string) => (myStrokes[id] ?? []).some(sid => state.boards[id]?.strokes.some(s => s.id === sid))

export function undo(id: string) {
  const q = myStrokes[id] ?? []
  while (q.length) {
    const sid = q.pop()!
    if (state.boards[id]?.strokes.some(s => s.id === sid)) { changeBoard(id, { kind: 'removeStrokes', ids: [sid] }); return }
  }
}

export async function addBoard(name: string): Promise<string | null> {
  const info = { id: newBoardId(), name: name.trim() }
  try {
    await updateHouse(h => ({ ...h, boards: [...(h.boards.length ? h.boards : [{ id: 'family', name: 'Family board' }]), info] }))
    return info.id
  } catch (e) { toast((e as Error).message); return null }
}

export function renameBoard(id: string, name: string) {
  return act(null, async () => {
    await updateHouse(h => ({ ...h, boards: (h.boards.length ? h.boards : [{ id: 'family', name: 'Family board' }]).map(b => (b.id === id ? { ...b, name: name.trim() } : b)) }))
  })
}

export function deleteBoard(id: string) {
  return act('Board deleted', async () => {
    await updateHouse(h => ({ ...h, boards: (h.boards.length ? h.boards : [{ id: 'family', name: 'Family board' }]).filter(b => b.id !== id) }))
    await boardStore().delete(id)
    const b = { ...state.boards }; delete b[id]; set({ boards: b })
  })
}

/** Draws the board as a 2000-pixel-wide PNG. */
export async function boardPng(id: string): Promise<Blob> {
  const b = state.boards[id] ?? await boardStore().load(id)
  const c = document.createElement('canvas')
  c.width = 2000
  c.height = Math.round(2000 / BOARD_ASPECT)
  drawBoard(c.getContext('2d')!, b, c.width, c.height)
  return new Promise((res, rej) => c.toBlob(x => (x ? res(x) : rej(new Error('Could not draw the board'))), 'image/png'))
}

const pad = (n: number) => String(n).padStart(2, '0')
const boardFileName = (id: string) => {
  const name = boardList().find(b => b.id === id)?.name ?? 'Board'
  const d = new Date()
  return `${name.replace(/[\\/:*?"<>|]/g, '-')} ${ymd(d)} ${pad(d.getHours())}.${pad(d.getMinutes())}.png`
}

/** Saves a PNG of the board to HomeBoard/Board pictures/ in Nextcloud. */
export function saveBoardPicture(id: string) {
  return act(null, async () => {
    const path = `${state.prefs.houseFolder}/Board pictures/${boardFileName(id)}`
    await dav.putFile(path, await boardPng(id), null, false, 'image/png')
    toast(`Saved to Nextcloud: ${path.slice(path.indexOf('/') + 1)}`)
  })
}

/** Downloads a PNG of the board to this computer. */
export async function downloadBoardPicture(id: string) {
  try {
    const url = URL.createObjectURL(await boardPng(id))
    const a = document.createElement('a')
    a.href = url; a.download = boardFileName(id)
    a.click()
    setTimeout(() => URL.revokeObjectURL(url), 5000)
  } catch (e) { toast((e as Error).message) }
}

/* ---------------------------------------------------------------- weather */

export const weatherPlace = (): WeatherPlace => state.house.weather ?? DEFAULT_WEATHER_PLACE
const placeKey = (p: WeatherPlace) => `${p.lat.toFixed(4)},${p.lon.toFixed(4)}`

/** Gets the forecast from Open-Meteo, at most every 30 minutes unless forced. */
export async function loadWeather(force = false) {
  const p = weatherPlace()
  const fresh = state.forecastAt && Date.now() - state.forecastAt.getTime() < 30 * 60000 && state.forecastFor === placeKey(p)
  if (fresh && !force) return
  try {
    const r = await fetch(forecastUrl(p), { cache: 'no-store' })
    const body = await r.text()
    if (!r.ok && !body.includes('"error"')) throw new Error(`The weather service answered ${r.status}.`)
    set({ forecast: parseForecast(body), forecastFor: placeKey(p), forecastAt: new Date(), weatherProblem: null })
  } catch (e) {
    const m = (e as Error).message
    set({ weatherProblem: m.includes('fetch') || m.includes('NetworkError') ? "Couldn't reach the weather service." : m })
  }
}

/** Towns or ZIP codes matching a search. */
export async function searchPlaces(q: string): Promise<WeatherPlace[]> {
  const r = await fetch(geocodeUrl(q)).catch(() => { throw new Error("Couldn't reach the weather service.") })
  if (!r.ok) throw new Error(`The place search answered ${r.status}.`)
  return parseGeocode(await r.text(), q)
}

export function setWeatherPlace(p: WeatherPlace) {
  return act(`Weather is now for ${p.name}`, async () => {
    await updateHouse(h => ({ ...h, weather: p }))
    set({ forecast: null, forecastAt: null })
    await loadWeather(true)
  })
}

/* ------------------------------------------------------------------ notifications from the server (Web Push) */

/** Whether this device can get notifications while HomeBoard is closed: 'ok', or on an iPhone or iPad,
 *  'add-to-home' until HomeBoard is opened from the home screen; otherwise 'unsupported'. */
export function pushSupport(): 'ok' | 'add-to-home' | 'unsupported' {
  if (typeof navigator === 'undefined') return 'unsupported'
  if ('serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window) return 'ok'
  const apple = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  const fromHome = matchMedia('(display-mode: standalone)').matches || (navigator as unknown as { standalone?: boolean }).standalone === true
  return apple && !fromHome ? 'add-to-home' : 'unsupported'
}

const b64uBytes = (s: string) => Uint8Array.from(atob(s.replace(/-/g, '+').replace(/_/g, '/') + '==='.slice((s.length + 3) % 4)), c => c.charCodeAt(0))

async function currentPush(): Promise<PushSubscription | null> {
  if (pushSupport() !== 'ok') return null
  const reg = await navigator.serviceWorker.ready
  return reg.pushManager.getSubscription()
}

async function sendPushPlan(sub?: PushSubscription | null) {
  sub ??= await currentPush()
  if (!sub) return
  const houseUrl = (await dav.fileUrl(houseStore().path)).replace(new RegExp('^' + NC_PREFIX), '')
  await pushSubscribe({
    subscription: sub.toJSON(), houseUrl, device: state.prefs.deviceName,
    plan: { meds: true, trash: state.prefs.pushTrash, members: state.prefs.remindMembers },
    tz: Intl.DateTimeFormat().resolvedOptions().timeZone,
  })
}

/** Tells the server what this device wants to hear about (after the people or the trash choice changes). */
export function updatePushPlan() { if (state.prefs.push) sendPushPlan().catch(e => console.warn('Push:', (e as Error).message)) }

/** Turns server notifications on or off for this device. */
export async function setPush(on: boolean) {
  try {
    if (!on) {
      const sub = await currentPush()
      if (sub) { await pushUnsubscribe(sub.endpoint).catch(() => {}); await sub.unsubscribe() }
      setPrefs({ push: false })
      return
    }
    const perm = await Notification.requestPermission()
    if (perm !== 'granted') {
      toast(perm === 'denied' ? 'Notifications are blocked for HomeBoard. Allow them in the phone or browser settings.' : 'Notifications were not turned on.')
      return
    }
    const reg = await navigator.serviceWorker.ready
    const { publicKey } = await pushKey()
    const sub = (await reg.pushManager.getSubscription()) ?? await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: b64uBytes(publicKey) })
    await sendPushPlan(sub)
    setPrefs({ push: true })
    toast('Notifications are on for this device')
  } catch (e) { toast(`Couldn't turn notifications on: ${(e as Error).message}`) }
}

export async function sendTestPush() {
  try {
    const sub = await currentPush()
    if (!sub) throw new Error('Turn notifications on first.')
    await pushTest(sub.endpoint)
    toast('Test sent — it should arrive in a few seconds.')
  } catch (e) { toast((e as Error).message) }
}

/* ---------------------------------------------------------------- photo screensaver */

let photosKey: string | null = null
let photosAt = 0

/** Finds the photos in the chosen folder: at most once an hour, or at once when the folder changes. */
export async function loadPhotos(force = false) {
  const folder = state.prefs.photoFolder
  if (folder == null) { set({ photos: [] }); return }
  const sub = state.prefs.photoSubfolders
  const key = `${folder}|${sub}`
  if (state.photosLoading || (!force && key === photosKey && Date.now() - photosAt < 60 * 60000)) return
  if (key !== photosKey) set({ photos: [] })
  photosKey = key
  set({ photosLoading: true })
  try {
    const photos = await collectPhotos(p => listFolder(dav, p), folder, sub)
    photosAt = Date.now()
    set({ photos, photosProblem: photos.length ? null : `No photos in ${folderName(folder)}.` })
  } catch (e) {
    photosAt = Date.now() - 55 * 60000   // try again in about 5 minutes
    const code = (e as { code?: number }).code
    set({ photosProblem: code === 404 ? `The folder ${folderName(folder)} wasn't found in Nextcloud.` : (e as Error).message })
  } finally {
    set({ photosLoading: false })
  }
}

/** A folder's subfolders and photos, for the folder picker. */
export const listPhotoFolder = (path: string): Promise<FolderListing> => listFolder(dav, path)

/**
 * Loads a photo sized for a w × h screen and returns an address the page can show: Nextcloud's preview, or the file
 * itself if Nextcloud can't make one. Null if neither works in this browser.
 */
export async function loadPhoto(p: PhotoFile, w: number, h: number): Promise<string | null> {
  const urls = [previewUrl(NC_PREFIX, p, w, h), await dav.fileUrl(p.path)].filter((u): u is string => !!u)
  for (const url of urls) {
    const img = new Image()
    img.src = url
    try { await img.decode(); return url } catch { /* try the next */ }
  }
  return null
}

/* ---------------------------------------------------------------- devices (Settings) */

let checkedInAt = 0

/** What kind of device this browser is on, for the Devices card's icon. */
function deviceKind(): DeviceInfo['kind'] {
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : ''
  if (/iPad|Tablet/i.test(ua) || (/Macintosh/.test(ua) && typeof navigator !== 'undefined' && navigator.maxTouchPoints > 1)) return 'tablet'
  if (/iPhone|Android.*Mobile|Mobile/i.test(ua)) return 'phone'
  if (/Android/i.test(ua)) return 'tablet'
  return 'computer'
}

/** Saves this browser's check-in file (name, version, account, time), at most every 15 minutes. */
export async function checkIn(force = false) {
  if (!state.signedIn || (!force && Date.now() - checkedInAt < CHECK_IN_MINUTES * 60000)) return
  checkedInAt = Date.now()
  const id = state.prefs.deviceId ?? uuid()
  if (!state.prefs.deviceId) setPrefs({ deviceId: id })
  const me: DeviceInfo = { id, name: state.prefs.deviceName, platform: 'web', kind: deviceKind(), version: __APP_RELEASE__,
    user: await dav.userId(), lastSeen: new Date() }
  await dav.putFile(devicePath(state.prefs.houseFolder, id), deviceToJson(me), null, false)
}

/** Reads every device's check-in file for the Devices card. */
export async function loadDevices() {
  try {
    await checkIn(true)
    const dir = devicePath(state.prefs.houseFolder, 'x').replace(/\/x\.json$/, '')
    const names = await dav.jsonFiles(dir)
    const got = await Promise.all(names.map(n => dav.getFile(`${dir}/${n}`).catch(() => null)))
    const list = got.map(g => (g ? deviceFromJson(g[0]) : null)).filter((d): d is DeviceInfo => !!d)
    set({ devices: list, devicesProblem: null, now: new Date() })
  } catch (e) {
    set({ devicesProblem: (e as Error).message || String(e) })
  }
}

/** Takes a device off the list (it comes back if it checks in again). */
export function removeDevice(d: DeviceInfo) {
  return act('Removed from the list', async () => {
    await dav.deleteFile(devicePath(state.prefs.houseFolder, d.id))
    set({ devices: (state.devices ?? []).filter(x => x.id !== d.id) })
  })
}
