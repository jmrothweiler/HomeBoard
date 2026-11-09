import { render } from 'preact'
import { useEffect, useState } from 'preact/hooks'
import './styles.css'
import {
  choresLeftToday, dueHere, logDose, refresh, set, start, state, tabVisible, tick, toast, useApp, prepareIcons, type Screen,
} from './app'
import { Btn, C, Icon, slot } from './ui/common'
import { clock, dayShort, monthShort, dayOfMonth, today, hhmm } from './core/dates'
import { memberById, doseKey, dosesDue } from './core/house'
import { Login } from './ui/Login'
import { TodayScreen } from './ui/Today'
import { CalendarScreen } from './ui/Calendar'
import { TodoScreen, ShoppingScreen } from './ui/Lists'
import { MealsScreen } from './ui/Meals'
import { ChoresScreen } from './ui/Chores'
import { BoardScreen } from './ui/Board'
import { MedsScreen } from './ui/Meds'
import { SettingsScreen } from './ui/Settings'
import { WeatherScreen } from './ui/Weather'
import { PhotoScreensaver } from './ui/PhotoSaver'

interface Tab { id: Screen; label: string; icon: string; color: string; tab?: string }
const TABS: Tab[] = [
  { id: 'today', label: 'Today', icon: 'today', color: C.today },
  { id: 'calendar', label: 'Calendar', icon: 'calendar', color: C.calendar },
  { id: 'weather', label: 'Weather', icon: 'weather', color: C.weather, tab: 'weather' },
  { id: 'todo', label: 'To-Do', icon: 'todo', color: C.todo, tab: 'todo' },
  { id: 'shopping', label: 'Shopping', icon: 'grocery', color: C.grocery, tab: 'shopping' },
  { id: 'meals', label: 'Meals', icon: 'meals', color: C.meal, tab: 'meals' },
  { id: 'chores', label: 'Chores', icon: 'chores', color: C.chore, tab: 'chores' },
  { id: 'board', label: 'Board', icon: 'board', color: C.board, tab: 'board' },
  { id: 'meds', label: 'Meds', icon: 'meds', color: C.meds, tab: 'meds' },
]

export function go(s: Screen) {
  set({ screen: s })
  if (location.hash !== '#' + s) history.replaceState(null, '', '#' + s)
  document.querySelector('.main')?.scrollTo(0, 0)
}

function fromHash(): Screen | null {
  const h = location.hash.slice(1) as Screen
  return [...TABS.map(t => t.id), 'settings'].includes(h) ? h : null
}

/* ---- theme and size follow the settings */
function useLook() {
  const s = useApp()
  useEffect(() => {
    const mq = matchMedia('(prefers-color-scheme: dark)')
    const apply = () => {
      const dark = s.prefs.theme === 'dark' || (s.prefs.theme === 'system' && mq.matches)
      document.documentElement.dataset.theme = dark ? 'dark' : 'light'
      document.documentElement.dataset.size = s.prefs.displaySize
    }
    apply()
    mq.addEventListener('change', apply)
    return () => mq.removeEventListener('change', apply)
  }, [s.prefs.theme, s.prefs.displaySize])
}

/** True on a phone-sized screen, where the bottom bar shows 4 tabs and More. */
function usePhone() {
  const [phone, setPhone] = useState(() => matchMedia('(max-width: 640px)').matches)
  useEffect(() => {
    const mq = matchMedia('(max-width: 640px)')
    const f = () => setPhone(mq.matches)
    mq.addEventListener('change', f)
    return () => mq.removeEventListener('change', f)
  }, [])
  return phone
}

/** The tabs in a phone's bottom bar: the chosen ones that are switched on, topped up to 4 in the usual order. */
export function phoneBarTabs(chosen: string[]): Screen[] {
  const visible = TABS.filter(t => !t.tab || tabVisible(t.tab)).map(t => t.id)
  const picked = chosen.filter(id => visible.includes(id as Screen)) as Screen[]
  for (const id of visible) if (picked.length < 4 && !picked.includes(id)) picked.push(id)
  return picked.slice(0, 4)
}

function Nav() {
  const s = useApp()
  const phone = usePhone()
  const [more, setMore] = useState(false)
  const now = s.now
  const openTodos = s.todos.filter(t => !t.done).length
  const openShop = s.groceries.filter(t => !t.done).length
  const due = dosesDue(s.house, s.now).length
  const badges: Partial<Record<Screen, [number, string]>> = {
    todo: [openTodos, C.todo], shopping: [openShop, C.grocery], chores: [choresLeftToday(), C.chore], meds: [due, 'var(--bad)'],
  }
  const visible = TABS.filter(t => !t.tab || tabVisible(t.tab))
  const item = (t: Tab, after?: () => void) => {
    const b = badges[t.id]
    return (
      <button key={t.id} class={s.screen === t.id ? 'nav-item on' : 'nav-item'} style={{ '--c': t.color }} onClick={() => { go(t.id); after?.() }} aria-current={s.screen === t.id ? 'page' : undefined}>
        <Icon name={t.icon} /><span>{t.label}</span>
        {b && b[0] > 0 && <span class="badge" style={{ '--c': b[1] }}>{b[0]}</span>}
      </button>
    )
  }
  const settingsItem = (after?: () => void) => (
    <button class={s.screen === 'settings' ? 'nav-item on' : 'nav-item'} style={{ '--c': C.settings }} onClick={() => { go('settings'); after?.() }}>
      <Icon name="settings" /><span>Settings</span>
    </button>
  )
  if (phone) {
    const bar = phoneBarTabs(s.prefs.phoneTabs)
    const rest = visible.filter(t => !bar.includes(t.id))
    const inMore = !bar.includes(s.screen)
    const moreBadge = rest.some(t => (badges[t.id]?.[0] ?? 0) > 0)
    return (
      <>
        {more && <div class="more-scrim" onClick={() => setMore(false)}>
          <div class="more-sheet" role="dialog" aria-label="More" onClick={e => e.stopPropagation()}>
            <div class="more-title">More</div>
            {rest.map(t => item(t, () => setMore(false)))}
            {settingsItem(() => setMore(false))}
          </div>
        </div>}
        <nav class="nav phone" aria-label="Sections">
          {visible.filter(t => bar.includes(t.id)).sort((a, b) => bar.indexOf(a.id) - bar.indexOf(b.id)).map(t => item(t))}
          <button class={inMore || more ? 'nav-item on' : 'nav-item'} style={{ '--c': C.settings }} onClick={() => setMore(!more)} aria-expanded={more}>
            <span class="ic more-ic" aria-hidden="true">•••</span><span>More</span>
            {moreBadge && <span class="badge dot" style={{ '--c': 'var(--bad)' }} />}
          </button>
        </nav>
      </>
    )
  }
  return (
    <nav class="nav" aria-label="Sections">
      <div class="clock"><b>{clock(now).replace(/ (AM|PM)$/, '')}</b><span>{dayShort(today())}, {monthShort(today())} {dayOfMonth(today())}</span></div>
      {visible.map(t => item(t))}
      <div class="spacer" />
      {settingsItem()}
      <div class="sync">{s.loading ? 'Syncing…' : s.lastSync ? `Synced ${clock(s.lastSync)}` : ''}</div>
    </nav>
  )
}

function Toast() {
  const s = useApp()
  useEffect(() => {
    if (!s.message) return
    const t = setTimeout(() => toast(null), 4500)
    return () => clearTimeout(t)
  }, [s.message])
  if (!s.message) return null
  return <div class="toast" role="status"><span>{s.message}</span><button onClick={() => toast(null)}>OK</button></div>
}

/* ---- medication reminders: desktop notifications, plus a full-screen alert in wall mode */
const notified: Record<string, number> = {}
function remind() {
  const due = dueHere()
  const p = state.prefs
  // With server notifications on, those cover it (and work when HomeBoard is closed).
  if (p.push || !p.notify || typeof Notification === 'undefined' || Notification.permission !== 'granted') return
  for (const d of due) {
    const k = doseKey(d)
    if (notified[k] && Date.now() - notified[k] < 15 * 60000) continue
    notified[k] = Date.now()
    const m = memberById(state.house, d.med.memberId)
    const n = new Notification(`Medication time${m ? ' for ' + m.name : ''}`, {
      body: `${d.med.name}${d.med.dose ? ' · ' + d.med.dose : ''} — ${slot(d.slot)}`, tag: k, requireInteraction: true, icon: '/icon-192.png',
    })
    n.onclick = () => { window.focus(); go('meds'); n.close() }
  }
}

let audio: AudioContext | null = null
function chime() {
  try {
    audio ??= new AudioContext()
    const t = audio.currentTime
    for (const [i, f] of [880, 1175, 1568].entries()) {
      const o = audio.createOscillator(), g = audio.createGain()
      o.frequency.value = f
      g.gain.setValueAtTime(0.0001, t + i * 0.22)
      g.gain.exponentialRampToValueAtTime(0.3, t + i * 0.22 + 0.02)
      g.gain.exponentialRampToValueAtTime(0.0001, t + i * 0.22 + 0.9)
      o.connect(g).connect(audio.destination)
      o.start(t + i * 0.22); o.stop(t + i * 0.22 + 1)
    }
  } catch { /* sound blocked until the page is touched */ }
}

function WallAlert() {
  const s = useApp()
  const due = s.prefs.wallMode ? dueHere() : []
  useEffect(() => {
    if (!due.length) return
    chime()
    const t = setInterval(chime, 45000)
    return () => clearInterval(t)
  }, [due.length])
  if (!due.length) return null
  return (
    <div class="alert" role="alertdialog" aria-label="Medication time">
      <h2>Medication time</h2>
      {due.map(d => {
        const m = memberById(s.house, d.med.memberId)
        return (
          <div key={doseKey(d)} class="dose">
            <b>{d.med.name}</b>{d.med.dose && ` · ${d.med.dose}`}{m && ` · ${m.name}`} — {slot(d.slot)}
            <div class="hrow" style={{ justifyContent: 'center', marginTop: '.8rem' }}>
              <Btn kind="good" onClick={() => logDose(d, 'taken')}>Taken</Btn>
              <Btn onClick={() => logDose(d, 'snoozed', 10)}>Snooze 10 min</Btn>
              <Btn onClick={() => logDose(d, 'skipped')}>Skip</Btn>
            </div>
          </div>
        )
      })}
    </div>
  )
}

/** Wall mode: dim at night (a click wakes it for two minutes) and go back to Today when left alone. */
function Wall() {
  const s = useApp()
  const [wokeAt, setWoke] = useState(0)
  useEffect(() => {
    if (!s.prefs.wallMode) return
    let last = Date.now()
    const touch = () => { last = Date.now() }
    const t = setInterval(() => { if (Date.now() - last > 3 * 60000 && state.screen !== 'today') go('today') }, 10000)
    for (const e of ['pointerdown', 'keydown', 'wheel']) window.addEventListener(e, touch)
    return () => { clearInterval(t); for (const e of ['pointerdown', 'keydown', 'wheel']) window.removeEventListener(e, touch) }
  }, [s.prefs.wallMode])
  if (!s.prefs.wallMode || !s.prefs.nightDim) return null
  const t = hhmm(s.now), a = s.prefs.nightStart, b = s.prefs.nightEnd
  const night = a <= b ? t >= a && t < b : t >= a || t < b
  if (!night || Date.now() - wokeAt < 2 * 60000 || dueHere().length) return null
  return <div class="dim" onClick={() => setWoke(Date.now())}>{clock(s.now)}</div>
}

function Body() {
  const s = useApp()
  switch (s.screen) {
    case 'today': return <TodayScreen go={go} />
    case 'calendar': return <CalendarScreen />
    case 'todo': return <TodoScreen />
    case 'shopping': return <ShoppingScreen />
    case 'meals': return <MealsScreen />
    case 'chores': return <ChoresScreen />
    case 'board': return <BoardScreen />
    case 'weather': return <WeatherScreen />
    case 'meds': return <MedsScreen />
    case 'settings': return <SettingsScreen />
  }
}

function App() {
  const s = useApp()
  useLook()
  useEffect(() => {
    start().then(() => prepareIcons())
    const h = fromHash()
    if (h) set({ screen: h })
    const onHash = () => { const x = fromHash(); if (x) set({ screen: x }) }
    window.addEventListener('hashchange', onHash)
    const t1 = setInterval(() => { if (document.visibilityState === 'visible') refresh() }, 45000)
    const t2 = setInterval(() => { tick(); remind() }, 20000)
    const vis = () => { if (document.visibilityState === 'visible') { tick(); refresh() } }
    document.addEventListener('visibilitychange', vis)
    return () => { clearInterval(t1); clearInterval(t2); window.removeEventListener('hashchange', onHash); document.removeEventListener('visibilitychange', vis) }
  }, [])
  useEffect(() => { if (s.signedIn) prepareIcons() }, [s.signedIn])
  useEffect(() => { remind() }, [s.house])

  if (!s.ready) return null
  if (!s.signedIn) return <><Login /><Toast /></>
  // A tab switched off for the household falls back to Today.
  const t = TABS.find(x => x.id === s.screen)
  if (s.houseLoaded && t?.tab && !tabVisible(t.tab)) queueMicrotask(() => go('today'))
  return (
    <div class="shell">
      <Nav />
      <main class="main">
        <div class="page">
          {s.problem && <div class="problem"><span>{s.problem}</span><Btn kind="ghost" sm onClick={() => refresh(true)}>Retry</Btn></div>}
          <Body />
        </div>
      </main>
      <Toast />
      <PhotoScreensaver />
      <WallAlert />
      <Wall />
    </div>
  )
}

render(<App />, document.getElementById('app')!)

// The service worker shows notifications the server pushes; tapping one opens the screen it's about.
if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('/sw.js').catch(e => console.warn('Service worker:', e.message))
  navigator.serviceWorker.addEventListener('message', e => {
    const open = (e.data as { open?: string } | null)?.open
    if (open) location.hash = new URL(open, location.origin).hash
  })
}
