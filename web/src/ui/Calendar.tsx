import { useEffect, useRef, useState } from 'preact/hooks'
import {
  addEvent, calendarFor, chooseWeekView, deleteEvent, monthGridStart, showMonth, showWeek, useApp, writableEventCalendars, mealsCal,
} from '../app'
import {
  addDays, atStart, atTime, clock, dayOfMonth, dayShort, firstOfMonth, hhmm, monthName, monthShort, shortDate, today, ymd, type LocalDate,
} from '../core/dates'
import { overlaps, type CalEvent, type CalendarInfo } from '../core/dav'
import { Btn, C, Dialog, Dot, Empty, Section, Seg, Switch } from './common'

const evColor = (e: CalEvent) => calendarFor(e)?.color ?? 'var(--neutral)'

export function EventRow({ e, day, onClick }: { e: CalEvent; day: LocalDate; onClick: () => void }) {
  const now = new Date()
  const past = e.end < now && !(e.allDay && overlaps(e, today()))
  const cal = calendarFor(e)
  const when = e.allDay ? 'All day' : e.start < atStart(day) ? `until ${clock(e.end)}` : clock(e.start)
  const sub = [cal?.name, e.location].filter(Boolean).join(' · ')
  return (
    <div class={past ? 'row click past' : 'row click'} onClick={onClick}>
      <span class="bar" style={{ background: evColor(e) }} />
      <span class="when">{when}</span>
      <div class="grow">
        <div class="t ellipsis">{e.title}</div>
        {sub && <div class="s">{sub}</div>}
      </div>
    </div>
  )
}

export function CalendarScreen() {
  const s = useApp()
  const [selected, setSelected] = useState(today())
  const [open, setOpen] = useState<CalEvent | null>(null)
  const [adding, setAdding] = useState<LocalDate | null>(null)
  const week = s.prefs.calendarWeek
  const ws = s.weekStart
  const month = s.month
  const meals = mealsCal()?.href
  const visible = (list: CalEvent[]) => list.filter(e => e.calendarHref !== meals || true)

  const we = addDays(ws, 6)
  const title = !week ? `${monthName(month)} ${month.slice(0, 4)}`
    : ws.slice(0, 7) === we.slice(0, 7) ? `${monthShort(ws)} ${dayOfMonth(ws)} – ${dayOfMonth(we)}, ${we.slice(0, 4)}`
      : `${monthShort(ws)} ${dayOfMonth(ws)} – ${monthShort(we)} ${dayOfMonth(we)}, ${we.slice(0, 4)}`

  const prev = () => (week ? showWeek(addDays(ws, -7)) : showMonth(addMonthsSafe(month, -1)))
  const next = () => (week ? showWeek(addDays(ws, 7)) : showMonth(addMonthsSafe(month, 1)))

  useEffect(() => {
    const k = (e: KeyboardEvent) => {
      if ((e.target as HTMLElement)?.closest?.('input, textarea, select, .dialog')) return
      if (e.key === 'ArrowLeft') prev()
      if (e.key === 'ArrowRight') next()
    }
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  })

  return (
    <>
      <div class="page-head">
        <h1>{title}</h1>
        <Seg value={week} options={[[false, 'Month'], [true, 'Week']]} onChange={on => {
          chooseWeekView(on)
          if (on) showWeek(selected); else if (firstOfMonth(ws) !== month) showMonth(ws)
        }} />
        <Btn onClick={prev} title={week ? 'Previous week' : 'Previous month'}>‹</Btn>
        <Btn onClick={() => { setSelected(today()); showMonth(today()); showWeek(today()) }}>Today</Btn>
        <Btn onClick={next} title={week ? 'Next week' : 'Next month'}>›</Btn>
        <Btn kind="pri" color={C.calendar} onClick={() => setAdding(selected)}>+ Event</Btn>
      </div>
      {week ? <WeekGrid ws={ws} events={visible(s.weekEvents)} onOpen={setOpen} onAdd={setAdding} />
        : (
          <div class="grid2" style={{ gridTemplateColumns: 'minmax(0, 2.2fr) minmax(16rem, 1fr)' }}>
            <MonthGrid month={month} events={visible(s.monthEvents)} selected={selected} onSelect={d => { setSelected(d); if (firstOfMonth(d) !== month) showMonth(d) }} />
            <DayPanel day={selected} events={visible(s.monthEvents).filter(e => overlaps(e, selected))} onOpen={setOpen} onAdd={() => setAdding(selected)} />
          </div>
        )}
      {open && <EventDialog e={open} onClose={() => setOpen(null)} />}
      {adding && <AddEventDialog day={adding} onClose={() => setAdding(null)} />}
    </>
  )
}

const addMonthsSafe = (m: LocalDate, n: number) => {
  const [y, mo] = m.split('-').map(Number)
  const t = y * 12 + mo - 1 + n
  return `${Math.floor(t / 12)}-${String(t % 12 + 1).padStart(2, '0')}-01`
}

const DOW = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat']

function MonthGrid({ month, events, selected, onSelect }: { month: LocalDate; events: CalEvent[]; selected: LocalDate; onSelect: (d: LocalDate) => void }) {
  const s = useApp()
  const start = monthGridStart(month)
  const first = s.prefs.monthFirstDay % 7
  const lead = Math.round((atStart(month).getTime() - atStart(start).getTime()) / 86400000)
  const days = new Date(+month.slice(0, 4), +month.slice(5, 7), 0).getDate()
  const weeks = Math.ceil((lead + days) / 7)
  const t = today()
  return (
    <div class="month" role="grid">
      {Array.from({ length: 7 }, (_, i) => <div key={i} class="dow">{DOW[(first + i) % 7]}</div>)}
      {Array.from({ length: weeks * 7 }, (_, i) => {
        const d = addDays(start, i)
        const evs = events.filter(e => overlaps(e, d))
        const cls = ['cell', d.slice(0, 7) !== month.slice(0, 7) && 'other', d === t && 'today'].filter(Boolean).join(' ')
        return (
          <div key={d} class={cls} style={d === selected ? { outline: '2px solid var(--calendar)', outlineOffset: '-2px' } : undefined} onClick={() => onSelect(d)} role="gridcell" aria-label={shortDate(d)}>
            <div class="num">{dayOfMonth(d)}</div>
            {evs.slice(0, 3).map(e => {
              const col = evColor(e)
              return e.allDay
                ? <div key={e.uid} class="ev" style={{ background: col, color: '#fff' }}>{e.title}</div>
                : <div key={e.uid} class="ev timed" style={{ '--evc': col }}>{clock(e.start).replace(':00', '').replace(' ', '').toLowerCase()} {e.title}</div>
            })}
            {evs.length > 3 && <div class="more">+{evs.length - 3} more</div>}
          </div>
        )
      })}
    </div>
  )
}

function DayPanel({ day, events, onOpen, onAdd }: { day: LocalDate; events: CalEvent[]; onOpen: (e: CalEvent) => void; onAdd: () => void }) {
  return (
    <Section title={`${dayShort(day)}, ${monthShort(day)} ${dayOfMonth(day)}`} color={C.calendar}>
      {!events.length && <Empty>No events.</Empty>}
      {events.map(e => <EventRow key={e.uid} e={e} day={day} onClick={() => onOpen(e)} />)}
      <div style={{ marginTop: '.6rem' }}><Btn kind="pri" color={C.calendar} class="full" onClick={onAdd}>+ Add event</Btn></div>
    </Section>
  )
}

const HOUR_REM = 3

function WeekGrid({ ws, events, onOpen, onAdd }: { ws: LocalDate; events: CalEvent[]; onOpen: (e: CalEvent) => void; onAdd: (d: LocalDate) => void }) {
  const s = useApp()
  const days = Array.from({ length: 7 }, (_, i) => addDays(ws, i))
  const t = today()
  const body = useRef<HTMLDivElement>(null)
  useEffect(() => {
    // Start the view around 7 AM.
    const px = parseFloat(getComputedStyle(document.documentElement).fontSize) * HOUR_REM
    if (body.current) body.current.scrollTop = px * 7
  }, [ws])
  const rem = parseFloat(getComputedStyle(document.documentElement).fontSize)
  return (
    <div class="week">
      <div />
      {days.map(d => (
        <div key={d} class={d === t ? 'wh today' : 'wh'} onClick={() => onAdd(d)} title="Add an event">
          <span>{dayShort(d).toUpperCase()}</span><b>{dayOfMonth(d)}</b>
        </div>
      ))}
      <div class="gutter" style={{ fontSize: '.7rem', paddingTop: '.4rem' }}>all-day</div>
      {days.map(d => (
        <div key={d} class="allday">
          {events.filter(e => e.allDay && overlaps(e, d)).map(e =>
            <div key={e.uid} class="ev" style={{ background: evColor(e), color: '#fff', cursor: 'pointer' }} onClick={() => onOpen(e)}>{e.title}</div>)}
        </div>
      ))}
      <div class="body" ref={body}>
        <div>{Array.from({ length: 24 }, (_, h) => <div key={h} class="gutter" style={{ height: HOUR_REM + 'rem' }}>{h === 0 ? '' : clock(new Date(2000, 0, 1, h)).replace(':00', '')}</div>)}</div>
        {days.map(d => {
          const dayStart = atStart(d).getTime()
          const evs = events.filter(e => !e.allDay && overlaps(e, d))
          const placed = layout(evs, dayStart)
          return (
            <div key={d} class="daycol">
              {Array.from({ length: 24 }, (_, h) => <div key={h} class="hour" onClick={() => onAdd(d)} />)}
              {placed.map(({ e, top, height, col, cols }) => (
                <div key={e.uid} class="blk" onClick={() => onOpen(e)} title={e.title}
                  style={{ '--evc': evColor(e), top: top * HOUR_REM * rem / 60 + 'px', height: Math.max(22, height * HOUR_REM * rem / 60 - 2) + 'px',
                    left: `calc(${(col / cols) * 100}% + 2px)`, width: `calc(${100 / cols}% - 4px)`, right: 'auto' }}>
                  <b class="ellipsis">{e.title}</b>{clock(e.start)}
                </div>
              ))}
              {d === t && <div class="nowline" style={{ top: ((s.now.getHours() * 60 + s.now.getMinutes()) * HOUR_REM * rem / 60) + 'px' }} />}
            </div>
          )
        })}
      </div>
    </div>
  )
}

/** Places overlapping events side by side. Minutes from midnight. */
function layout(evs: CalEvent[], dayStart: number) {
  const items = evs.map(e => {
    const top = Math.max(0, (e.start.getTime() - dayStart) / 60000)
    const bottom = Math.min(24 * 60, (e.end.getTime() - dayStart) / 60000)
    return { e, top, height: Math.max(20, bottom - top), col: 0, cols: 1 }
  }).sort((a, b) => a.top - b.top)
  let group: typeof items = []
  let groupEnd = -1
  const flush = () => { const n = Math.max(...group.map(g => g.col)) + 1; group.forEach(g => (g.cols = n)); group = [] }
  for (const it of items) {
    if (it.top >= groupEnd && group.length) flush()
    const used = new Set(group.filter(g => g.top + g.height > it.top).map(g => g.col))
    let c = 0
    while (used.has(c)) c++
    it.col = c
    group.push(it)
    groupEnd = Math.max(groupEnd, it.top + it.height)
  }
  if (group.length) flush()
  return items
}

export function EventDialog({ e, onClose }: { e: CalEvent; onClose: () => void }) {
  const cal = calendarFor(e)
  let when: string
  if (e.allDay) {
    const last = addDays(ymd(e.end), -1)
    when = last > ymd(e.start) ? `${shortDate(ymd(e.start))} – ${shortDate(last)}` : `${shortDate(ymd(e.start))} · All day`
  } else {
    const endDay = ymd(e.end) !== ymd(e.start) ? `${monthShort(ymd(e.end))} ${dayOfMonth(ymd(e.end))} ` : ''
    when = `${shortDate(ymd(e.start))} · ${clock(e.start)} – ${endDay}${clock(e.end)}`
  }
  const canDelete = !e.recurring && cal && !cal.readOnly
  return (
    <Dialog title={e.title} onClose={onClose} color={C.calendar} footer={<>
      {canDelete && <Btn kind="danger" class="left" onClick={() => { deleteEvent(e); onClose() }}>Delete</Btn>}
      <Btn onClick={onClose}>Close</Btn>
    </>}>
      <div class="form" style={{ gap: '.6rem' }}>
        <div style={{ fontSize: '1.15rem' }}>{when}</div>
        {cal && <div class="hrow" style={{ color: 'var(--muted)' }}><Dot color={cal.color ?? 'var(--neutral)'} />{cal.name}</div>}
        {e.location && <div style={{ color: 'var(--muted)' }}>📍 {e.location}</div>}
        {e.notes && <div style={{ whiteSpace: 'pre-wrap' }}>{e.notes}</div>}
        {e.recurring && <div style={{ color: 'var(--faint)', fontSize: '.9rem' }}>Repeating event — change it in your calendar app.</div>}
      </div>
    </Dialog>
  )
}

export function AddEventDialog({ day, onClose }: { day: LocalDate; onClose: () => void }) {
  const cals = writableEventCalendars()
  const nextHour = new Date(); nextHour.setHours(nextHour.getHours() + 1, 0, 0, 0)
  const [title, setTitle] = useState('')
  const [date, setDate] = useState(day)
  const [allDay, setAllDay] = useState(false)
  const [start, setStart] = useState(hhmm(nextHour))
  const [end, setEnd] = useState(hhmm(new Date(nextHour.getTime() + 3600000)))
  const [location, setLocation] = useState('')
  const [notes, setNotes] = useState('')
  const [cal, setCal] = useState<CalendarInfo | undefined>(cals.find(c => !/meal|dinner/i.test(c.name)) ?? cals[0])
  const ok = title.trim() && cal && date
  const save = () => {
    if (!ok) return
    const s = allDay ? atStart(date) : atTime(date, start)
    let e = allDay ? atStart(addDays(date, 1)) : atTime(date, end)
    if (!allDay && end <= start) e = atTime(addDays(date, 1), end)   // runs past midnight
    addEvent(cal!, title, s, e, allDay, location, notes)
    onClose()
  }
  const changeStart = (v: string) => {
    const len = toMin(end) - toMin(start)
    setStart(v)
    const n = toMin(v) + (len > 0 ? len : 60)
    setEnd(`${String(Math.floor(n / 60) % 24).padStart(2, '0')}:${String(n % 60).padStart(2, '0')}`)
  }
  return (
    <Dialog title="New event" onClose={onClose} color={C.calendar} footer={<><Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.calendar} disabled={!ok} onClick={save}>Save</Btn></>}>
      {!cals.length ? <p style={{ color: 'var(--bad)' }}>None of your Nextcloud calendars can be written to from this account.</p> : (
        <div class="form">
          <input class="field" placeholder="What is it?" aria-label="What is it?" value={title} onInput={e => setTitle(e.currentTarget.value)} autoFocus onKeyDown={e => e.key === 'Enter' && save()} />
          <div class="hrow">
            <input class="field" type="date" aria-label="Date" value={date} onInput={e => setDate(e.currentTarget.value)} />
            <label class="hrow" style={{ flex: 'none' }}>All day <Switch on={allDay} onChange={setAllDay} label="All day" color={C.calendar} /></label>
          </div>
          {!allDay && <div class="hrow">
            <label class="grow"><span class="lbl" style={{ fontSize: '.85rem', color: 'var(--muted)' }}>Starts</span><input class="field" type="time" value={start} onInput={e => changeStart(e.currentTarget.value)} /></label>
            <label class="grow"><span class="lbl" style={{ fontSize: '.85rem', color: 'var(--muted)' }}>Ends</span><input class="field" type="time" value={end} onInput={e => setEnd(e.currentTarget.value)} /></label>
          </div>}
          <select class="select field" aria-label="Calendar" value={cal?.href} onChange={e => setCal(cals.find(c => c.href === e.currentTarget.value))}>
            {cals.map(c => <option key={c.href} value={c.href}>{c.name}</option>)}
          </select>
          <input class="field" placeholder="Where (optional)" aria-label="Where" value={location} onInput={e => setLocation(e.currentTarget.value)} />
          <textarea class="field" rows={2} placeholder="Notes (optional)" aria-label="Notes" value={notes} onInput={e => setNotes(e.currentTarget.value)} />
        </div>
      )}
    </Dialog>
  )
}

const toMin = (s: string) => { const [h, m] = s.split(':').map(Number); return h * 60 + m }
