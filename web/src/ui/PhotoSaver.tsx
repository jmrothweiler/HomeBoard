/* The wall display's photo screensaver, its settings, and the folder picker. */
import { useEffect, useRef, useState } from 'preact/hooks'
import { dueHere, listPhotoFolder, loadPhoto, loadPhotos, mealsCal, setPrefs, state, useApp } from '../app'
import { addDays, clock, dayName, dayOfMonth, hhmm, monthName, today, ymd } from '../core/dates'
import type { CalEvent } from '../core/dav'
import { PhotoDeck, countText, crumbs, folderName, previewUrl, type FolderListing, type PhotoFile } from '../core/photos'
import { skyIcon } from '../core/weather'
import { NC_PREFIX } from '../net'
import { Btn, C, Chip, Dialog, Link, Section, Switch } from './common'
import { WeatherIcon } from './Weather'

const sleep = (ms: number) => new Promise(r => setTimeout(r, ms))
const ACTIVITY = ['pointerdown', 'pointermove', 'keydown', 'wheel', 'touchstart']

function isNight(now: Date): boolean {
  const p = state.prefs
  if (!p.nightDim) return false
  const t = hhmm(now), a = p.nightStart, b = p.nightEnd
  return a <= b ? t >= a && t < b : t >= a || t < b
}

/** Full-screen random photos when the wall display has been left alone; any touch, click or key brings HomeBoard back. */
export function PhotoScreensaver() {
  const s = useApp()
  const p = s.prefs
  const enabled = p.wallMode && p.photoSaver && p.photoFolder != null
  const last = useRef(Date.now())
  const [idle, setIdle] = useState(false)

  useEffect(() => {
    if (!enabled) { setIdle(false); return }
    last.current = Date.now()
    const touch = (e: Event) => {
      // A tap on the photos only ends the screensaver; it doesn't reach the screen underneath (see onClick below).
      if (e.type === 'pointermove' && (e as PointerEvent).pointerType === 'touch') return
      last.current = Date.now()
      if (e.type !== 'pointerdown' && e.type !== 'touchstart') setIdle(false)
    }
    for (const e of ACTIVITY) window.addEventListener(e, touch, { passive: true })
    const t = setInterval(() => setIdle(Date.now() - last.current >= state.prefs.photoStartMin * 60000), 5000)
    return () => { clearInterval(t); for (const e of ACTIVITY) window.removeEventListener(e, touch) }
  }, [enabled])

  const show = enabled && idle && !isNight(s.now) && !dueHere().length
  if (!show) return null
  return <Photos onWake={() => { last.current = Date.now(); setIdle(false) }} />
}

function Photos({ onWake }: { onWake: () => void }) {
  const s = useApp()
  const p = s.prefs
  const deck = useRef(new PhotoDeck())
  const [shown, setShown] = useState<{ url: string; n: number }[]>([])
  const [hint, setHint] = useState(true)

  useEffect(() => { deck.current.setPhotos(s.photos) }, [s.photos])
  useEffect(() => {
    let stop = false
    const t = setTimeout(() => setHint(false), 8000)
    loadPhotos()
    const w = Math.min(2560, Math.round(window.innerWidth * (window.devicePixelRatio || 1)))
    const h = Math.min(2560, Math.round(window.innerHeight * (window.devicePixelRatio || 1)))
    ;(async () => {
      let shownAt = 0, misses = 0, n = 0
      while (!stop) {
        const ph = deck.current.next()
        if (!ph) { await sleep(1000); continue }
        const url = await loadPhoto(ph, w, h)
        if (stop) break
        if (!url) { misses++; await sleep(misses >= deck.current.size ? 30000 : 300); continue }
        misses = 0
        const wait = state.prefs.photoEverySec * 1000 - (Date.now() - shownAt)
        if (wait > 0) await sleep(wait)
        if (stop) break
        n++
        // Keep the previous photo underneath while the new one fades in.
        setShown(list => [...list.slice(-1), { url, n }])
        shownAt = Date.now()
        loadPhotos()   // picks up new photos about once an hour
      }
    })()
    return () => { stop = true; clearTimeout(t) }
  }, [])

  const whole = p.photoFit === 'whole'
  return (
    <div class="saver" role="button" aria-label="Photo screensaver. Tap to return." onClick={e => { e.stopPropagation(); onWake() }}>
      {shown.map(x => (
        <div key={x.n} class="saver-photo">
          {whole && <img class="saver-blur" src={x.url} alt="" />}
          <img src={x.url} alt="" style={{ objectFit: whole ? 'contain' : 'cover' }} />
        </div>
      ))}
      {!shown.length && <div class="saver-wait">{s.photosProblem && !s.photos.length ? s.photosProblem : <span class="saver-spin" />}</div>}
      {hint && <div class="saver-hint">Tap to return</div>}
      {p.photoOverlay && <Overlay />}
    </div>
  )
}

function Overlay() {
  const s = useApp()
  const f = s.forecast
  const next = nextEvents(s.todayEvents, s.now)
  const d = ymd(s.now)
  return (
    <>
      {f && <div class="saver-wx"><WeatherIcon name={skyIcon(f.now.sky, f.now.day)} size={2.3} /><span>{f.now.temp}°</span></div>}
      <div class="saver-bottom">
        <div class="grow">
          <div class="saver-clock">{clock(s.now).replace(/\s?[AP]M$/i, '')}</div>
          <div class="saver-date">{dayName(d)}, {monthName(d)} {dayOfMonth(d)}</div>
        </div>
        {next.length > 0 && <div class="saver-next">
          <div class="k">NEXT</div>
          {next.map(([when, e], i) => <div key={e.uid} class={i === 0 ? 'first' : ''}>{when} · {e.title}</div>)}
        </div>}
      </div>
    </>
  )
}

/** The next two events today or tomorrow (dinner plans left out), labelled "4:30 PM", "Tomorrow 10:15 AM", "Today". */
export function nextEvents(events: CalEvent[], now: Date, mealsHref = mealsCal()?.href): [string, CalEvent][] {
  const t = today(), tomorrowEnd = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 2).getTime()
  const startOfToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()
  return events
    .filter(e => e.calendarHref !== mealsHref && e.end.getTime() > now.getTime() && e.start.getTime() < tomorrowEnd)
    .sort((a, b) => Math.max(a.start.getTime(), startOfToday) - Math.max(b.start.getTime(), startOfToday) || Number(b.allDay) - Number(a.allDay))
    .slice(0, 2)
    .map(e => {
      const day = ymd(e.start) <= t ? 'Today' : 'Tomorrow'
      const when = e.allDay ? (ymd(e.start) === addDays(t, 1) ? 'Tomorrow' : 'Today')
        : e.start.getTime() <= now.getTime() ? 'Now'
        : day === 'Today' ? clock(e.start) : `Tomorrow ${clock(e.start)}`
      return [when, e]
    })
}

/* ---------------------------------------------------------------- settings */

export function PhotoSaverSettings() {
  const s = useApp()
  const p = s.prefs
  const [picking, setPicking] = useState(false)
  useEffect(() => { if (p.photoSaver) loadPhotos() }, [p.photoSaver, p.photoFolder, p.photoSubfolders])

  const folderText = p.photoFolder == null ? 'None chosen yet'
    : s.photosLoading && !s.photos.length ? `${p.photoFolder || 'All files'} · looking for photos…`
    : s.photosProblem ? s.photosProblem
    : `${p.photoFolder || 'All files'} · ${countText(s.photos.length, 0)}${p.photoSubfolders ? ', including subfolders' : ''}`

  return (
    <Section title="Photo screensaver" color={C.settings}>
      <div class="setrow">
        <div class="grow">Show photos when idle<small>Random photos from a Nextcloud folder after the screen is left alone.</small></div>
        <Switch on={p.photoSaver} label="Show photos when idle" onChange={v => { setPrefs({ photoSaver: v }); if (v && p.photoFolder == null) setPicking(true) }} />
      </div>
      {p.photoSaver && <>
        <div class="setrow">
          <div class="grow">Folder<small style={s.photosProblem && p.photoFolder != null ? { color: 'var(--warn)' } : undefined}>{folderText}</small></div>
          <Btn onClick={() => setPicking(true)}>Change…</Btn>
        </div>
        <div class="setrow">
          <div class="grow">Include subfolders</div>
          <Switch on={p.photoSubfolders} label="Include subfolders" onChange={v => setPrefs({ photoSubfolders: v })} />
        </div>
        <div class="setrow">
          <div class="grow">Start after</div>
          <div class="chips">{[1, 3, 5, 10].map(m => <Chip key={m} color={C.settings} on={p.photoStartMin === m} onClick={() => setPrefs({ photoStartMin: m })}>{m} min</Chip>)}</div>
        </div>
        <div class="setrow">
          <div class="grow">Change photo every</div>
          <div class="chips">{([[10, '10 s'], [20, '20 s'], [60, '1 min'], [300, '5 min']] as const).map(([v, l]) =>
            <Chip key={v} color={C.settings} on={p.photoEverySec === v} onClick={() => setPrefs({ photoEverySec: v })}>{l}</Chip>)}</div>
        </div>
        <div class="setrow">
          <div class="grow">Show clock, next event and weather</div>
          <Switch on={p.photoOverlay} label="Show clock, next event and weather" onChange={v => setPrefs({ photoOverlay: v })} />
        </div>
        <div class="setrow">
          <div class="grow">Photo fit<small>Fill screen crops the edges; Whole photo shows all of it on a blurred border.</small></div>
          <div class="chips">
            <Chip color={C.settings} on={p.photoFit === 'fill'} onClick={() => setPrefs({ photoFit: 'fill' })}>Fill screen</Chip>
            <Chip color={C.settings} on={p.photoFit === 'whole'} onClick={() => setPrefs({ photoFit: 'whole' })}>Whole photo</Chip>
          </div>
        </div>
      </>}
      {picking && <PhotoFolderDialog start={p.photoFolder ?? 'Photos'} onClose={() => setPicking(false)}
        onPick={f => { setPrefs({ photoFolder: f }); setPicking(false); loadPhotos(true) }} />}
    </Section>
  )
}

/* ---------------------------------------------------------------- folder picker */

type Listing = { state: 'loading' } | { state: 'ok'; l: FolderListing } | { state: 'failed'; why: string }

/** Browses the user's Nextcloud folders (shared ones included) to choose where the screensaver's photos come from. */
export function PhotoFolderDialog({ start, onClose, onPick }: { start: string; onClose: () => void; onPick: (folder: string) => void }) {
  const [cur, setCur] = useState(start.replace(/^\/+|\/+$/g, ''))
  const [listing, setListing] = useState<Listing>({ state: 'loading' })
  useEffect(() => {
    let live = true
    setListing({ state: 'loading' })
    listPhotoFolder(cur).then(l => { if (live) setListing({ state: 'ok', l }) }, e => {
      if (!live) return
      // A folder that's gone (e.g. the default "Photos"): start from the top instead.
      if (cur && (e as { code?: number }).code === 404) setCur('')
      else setListing({ state: 'failed', why: (e as Error).message })
    })
    return () => { live = false }
  }, [cur])

  return (
    <Dialog title="Photo folder" color={C.settings} onClose={onClose} footer={<>
      <Btn kind="ghost" onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.settings} disabled={listing.state !== 'ok'} onClick={() => onPick(cur)}>Use “{folderName(cur)}”</Btn>
    </>}>
      <div class="crumbs">
        {crumbs(cur).map((c, i) => <span key={c}>{i > 0 && ' › '}{c === cur ? <b>{c ? c.split('/').pop() : 'Nextcloud'}</b>
          : <Link onClick={() => setCur(c)}>{c ? c.split('/').pop()! : 'Nextcloud'}</Link>}</span>)}
      </div>
      {listing.state === 'loading' && <div class="empty">Loading…</div>}
      {listing.state === 'failed' && <div class="empty" style={{ color: 'var(--bad)' }}>{listing.why}</div>}
      {listing.state === 'ok' && <>
        <div class="folders">
          {cur && <FolderRow name=".." onClick={() => setCur(cur.includes('/') ? cur.slice(0, cur.lastIndexOf('/')) : '')} />}
          {listing.l.folders.map(f => <FolderRow key={f} name={f.split('/').pop()!} path={f} onClick={() => setCur(f)} />)}
        </div>
        <div class="folder-count">{countText(listing.l.photos.length, listing.l.folders.length)} here</div>
        {listing.l.photos.length > 0 && <div class="thumbs">{listing.l.photos.slice(0, 5).map(ph => <Thumb key={ph.path} p={ph} />)}</div>}
      </>}
    </Dialog>
  )
}

function FolderRow({ name, path, onClick }: { name: string; path?: string; onClick: () => void }) {
  // How many photos and folders a subfolder holds, looked up once it's shown.
  const [count, setCount] = useState<string | null>(null)
  useEffect(() => {
    let live = true
    if (path) listPhotoFolder(path).then(l => { if (live) setCount(countText(l.photos.length, l.folders.length)) }, () => {})
    return () => { live = false }
  }, [path])
  return (
    <button class="folder" onClick={onClick}>
      <span class="ic">📁</span>
      <span class="n">{name}{count && <small>{count}</small>}</span>
      {path && <span class="chev">›</span>}
    </button>
  )
}

function Thumb({ p }: { p: PhotoFile }) {
  const src = previewUrl(NC_PREFIX, p, 160, 120)
  return <span class="thumb">{src && <img src={src} alt="" loading="lazy" />}</span>
}
