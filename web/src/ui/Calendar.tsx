import { useEffect, useState } from 'preact/hooks'
import {
  addEvent, calendarFor, chooseWeekView, deleteEvent, eventColor, setEventColor, monthGridStart, showMonth, showWeek, useApp, writableEventCalendars, mealsCal,
} from '../app'
import {
  addDays, atStart, atTime, clock, dayName, dayOfMonth, dayShort, firstOfMonth, hhmm, isoDow, monthName, monthShort, shortDate, slotLabel, today, ymd, type LocalDate,
} from '../core/dates'
import { describeRepeat, nth, type Repeat, type RepeatFreq } from '../core/repeat'
import { overlaps, type CalEvent, type CalendarInfo } from '../core/dav'
import { weekLayout } from '../core/monthLayout'
import { Btn, C, Chip, ColorPicker, Dialog, Dot, Empty, Section, Seg, Switch } from './common'

const evColor = (e: CalEvent) => eventColor(e) ?? 'var(--neutral)'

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
          <div class="grid2" style={{ '--cols': 'minmax(0, 2.2fr) minmax(16rem, 1fr)' }}>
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

/** Labels a day's box has room for (bars for multi-day events count too): 3 on a phone, 4 on a bigger screen. */
const slots = () => (typeof matchMedia === 'function' && matchMedia('(max-width: 640px)').matches ? 3 : 4)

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
      <div class="mrow dows">{Array.from({ length: 7 }, (_, i) => <div key={i} class="dow">{DOW[(first + i) % 7]}</div>)}</div>
      {Array.from({ length: weeks }, (_, w) => {
        const ws = addDays(start, w * 7)
        const lay = weekLayout(events, ws)
        const room = Math.max(1, slots() - lay.lanes)
        return (
          <div key={ws} class="mrow mweek" style={{ '--lanes': lay.lanes }}>
            {lay.singles.map((evs, c) => {
              const d = addDays(ws, c)
              const extra = lay.hidden[c]
              const fits = evs.length + (extra ? 1 : 0) <= room ? evs.length : room - 1
              const more = evs.length - fits + extra
              const cls = ['cell', d.slice(0, 7) !== month.slice(0, 7) && 'other', d === t && 'today', d === selected && 'sel'].filter(Boolean).join(' ')
              return (
                <div key={d} class={cls} onClick={() => onSelect(d)} role="gridcell" aria-label={shortDate(d)}>
                  <div class="num">{dayOfMonth(d)}</div>
                  <div class="lanes" />
                  {evs.slice(0, Math.max(0, fits)).map(e => (
                    // A day with just one event lets its name wrap onto the free lines.
                    <div key={e.uid} class={evs.length === 1 && !more && room > 1 ? 'ev wrap' : 'ev'} style={{ background: evColor(e), '--clamp': room }}>
                      {!e.allDay && <span class="tm">{clock(e.start).replace(':00', '').replace(' ', '').toLowerCase()} </span>}{e.title}
                    </div>
                  ))}
                  {more > 0 && <div class="more">+{more}</div>}
                </div>
              )
            })}
            {/* Multi-day events: one bar across their days, drawn over the grid lines. */}
            <div class="mspans" aria-hidden="true">
              {lay.spans.map(b => (
                <div key={b.event.uid + b.event.start.getTime()} class={`span${b.fromBefore ? ' from' : ''}${b.toAfter ? ' to' : ''}`}
                  style={{ gridColumn: `${b.col + 1} / span ${b.cols}`, gridRow: b.lane + 1, background: evColor(b.event) }}>{b.event.title}</div>
              ))}
            </div>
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

/** True on a phone-sized screen; follows the window as it's resized or turned. */
function usePhone() {
  const q = typeof matchMedia === 'function' ? matchMedia('(max-width: 640px)') : null
  const [phone, setPhone] = useState(!!q?.matches)
  useEffect(() => {
    if (!q) return
    const f = () => setPhone(q.matches)
    q.addEventListener('change', f)
    return () => q.removeEventListener('change', f)
  }, [])
  return phone
}

/** The week: a day-by-day list on a phone, a time grid on bigger screens. Same as the Android app. */
function WeekGrid(p: { ws: LocalDate; events: CalEvent[]; onOpen: (e: CalEvent) => void; onAdd: (d: LocalDate) => void }) {
  return usePhone() ? <WeekAgenda {...p} /> : <WeekTimeGrid {...p} />
}

function WeekAgenda({ ws, events, onOpen, onAdd }: { ws: LocalDate; events: CalEvent[]; onOpen: (e: CalEvent) => void; onAdd: (d: LocalDate) => void }) {
  const t = today()
  return (
    <Section title="This week" color={C.calendar}>
      {Array.from({ length: 7 }, (_, i) => addDays(ws, i)).map(d => {
        const evs = events.filter(e => overlaps(e, d))
        return (
          <div key={d} class="wk-day">
            <div class="wk-dayhead">
              <span style={{ color: d === t ? 'var(--accent)' : C.calendar }}>{`${dayName(d)}, ${monthShort(d)} ${dayOfMonth(d)}`.toUpperCase()}</span>
              <button class="wk-add" aria-label={`Add an event on ${shortDate(d)}`} onClick={() => onAdd(d)}>+</button>
            </div>
            {!evs.length && <div class="wk-none">Nothing scheduled</div>}
            {evs.map(e => <EventRow key={e.uid} e={e} day={d} onClick={() => onOpen(e)} />)}
          </div>
        )
      })}
    </Section>
  )
}

/** Height of an hour in the week grid, in pixels (same as the Android app's). */
const HOUR_PX = 44

/** Seven columns on a time grid (7 AM – 9 PM, stretched if something falls outside), all-day events in a strip on top. */
function WeekTimeGrid({ ws, events, onOpen, onAdd }: { ws: LocalDate; events: CalEvent[]; onOpen: (e: CalEvent) => void; onAdd: (d: LocalDate) => void }) {
  const s = useApp()
  const days = Array.from({ length: 7 }, (_, i) => addDays(ws, i))
  const t = today()
  const timed = events.filter(e => !e.allDay)
  const weekEnd = atStart(addDays(ws, 7)).getTime()
  const firstHour = Math.min(7, ...timed.filter(e => ymd(e.start) >= ws).map(e => e.start.getHours()))
  const lastHour = Math.min(24, Math.max(21, ...timed.filter(e => e.end.getTime() <= weekEnd).map(e => e.end.getHours() + (e.end.getMinutes() > 0 ? 1 : 0))))
  const hours = lastHour - firstHour
  // All-day strip: a multi-day event is one bar across its days, in the same columns as the grid below.
  const ad = weekLayout(events.filter(e => e.allDay), ws, 4)
  const now = new Date()
  return (
    <div class="wk">
      <div class="wk-row">
        <div />
        {days.map(d => (
          <div key={d} class="wk-head" onClick={() => onAdd(d)} title="Add an event">
            <span>{dayShort(d).toUpperCase()}</span><b class={d === t ? 'today' : ''}>{dayOfMonth(d)}</b>
          </div>
        ))}
      </div>
      <div class="wk-row wk-alldayrow">
        <div class="wk-gutter wk-adlabel">all-day</div>
        <div class="wk-allday" style={{ gridColumn: '2 / span 7' }}>
          {ad.spans.map(b => (
            <div key={b.event.uid + b.event.start.getTime()} class={`wk-chip${b.fromBefore ? ' from' : ''}${b.toAfter ? ' to' : ''}`} onClick={() => onOpen(b.event)}
              style={{ gridColumn: `${b.col + 1} / span ${b.cols}`, gridRow: b.lane + 1, background: evColor(b.event) }}>{b.event.title}</div>
          ))}
          {ad.singles.flatMap((list, c) => list.map((e, i) => (
            <div key={e.uid + c} class="wk-chip" onClick={() => onOpen(e)}
              style={{ gridColumn: `${c + 1}`, gridRow: ad.lanes + i + 1, background: evColor(e) }}>{e.title}</div>
          )))}
        </div>
      </div>
      <div class="wk-row wk-body" style={{ height: hours * HOUR_PX + 'px' }}>
        <div class="wk-gutter">
          {Array.from({ length: hours }, (_, i) => <div key={i} class="wk-hourlabel" style={{ top: i * HOUR_PX - 8 + 'px' }}>{clock(new Date(2000, 0, 1, firstHour + i)).replace(':00', '')}</div>)}
        </div>
        {days.map(d => {
          const dayStart = atStart(d).getTime() + firstHour * 3600000
          const placed = layout(timed.filter(e => overlaps(e, d)), dayStart)
          return (
            <div key={d} class={d === t ? 'wk-col today' : 'wk-col'} onClick={() => onAdd(d)}>
              {Array.from({ length: hours }, (_, h) => <div key={h} class="wk-line" style={{ top: h * HOUR_PX + 'px' }} />)}
              {placed.filter(x => x.top < hours * 60).map(({ e, top, height, col, cols }) => {
                const h = Math.max(22, Math.min(height, hours * 60 - top) * HOUR_PX / 60 - 2)
                return (
                  <div key={e.uid} class="wk-blk" onClick={ev => { ev.stopPropagation(); onOpen(e) }} title={e.title}
                    style={{ background: evColor(e), opacity: e.end < now ? 0.55 : 1, top: top * HOUR_PX / 60 + 'px', height: h + 'px',
                      left: `calc(${(col / cols) * 100}% + 2px)`, width: `calc(${100 / cols}% - 4px)` }}>
                    <b style={{ WebkitLineClamp: h < 38 ? 1 : 2 }}>{e.title}</b>{h > 34 && <span>{clock(e.start)}</span>}
                  </div>
                )
              })}
              {d === t && s.now.getHours() >= firstHour && s.now.getHours() < lastHour && <>
                <div class="wk-now" style={{ top: ((s.now.getHours() - firstHour) * 60 + s.now.getMinutes()) * HOUR_PX / 60 - 1 + 'px' }} />
                <div class="wk-nowdot" style={{ top: ((s.now.getHours() - firstHour) * 60 + s.now.getMinutes()) * HOUR_PX / 60 - 5 + 'px' }} />
              </>}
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
    const bottom = Math.min(24 * 60, (e.end.getTime() - dayStart) / 60000)   // minutes from the grid's first hour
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
  const [color, setColor] = useState<string | null>(e.color ?? null)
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
        {cal && !cal.readOnly && <>
          <label class="lbl">{e.recurring ? 'Color (every time it repeats)' : 'Color'}</label>
          <EventColorChoices value={color} calendarColor={cal.color} commit onChange={c => { if (c !== color) { setColor(c); setEventColor(e, c) } }} />
        </>}
        {e.recurring && <div style={{ color: 'var(--faint)', fontSize: '.9rem' }}>Repeating event — change its time in your calendar app.</div>}
      </div>
    </Dialog>
  )
}

const LENGTHS: [number, string][] = [[15, '15 min'], [30, '30 min'], [45, '45 min'], [60, '1 hr'], [90, '1½ hr'], [120, '2 hr'], [180, '3 hr']]
const WEEK_CHIPS: [number, string][] = [[7, 'Sun'], [1, 'Mon'], [2, 'Tue'], [3, 'Wed'], [4, 'Thu'], [5, 'Fri'], [6, 'Sat']]
type RepeatKind = 'none' | 'daily' | 'weekly' | 'monthly' | 'yearly' | 'custom'
const REPEAT_KINDS: [RepeatKind, string][] = [['none', "Doesn't repeat"], ['daily', 'Daily'], ['weekly', 'Weekly'], ['monthly', 'Monthly'], ['yearly', 'Yearly'], ['custom', 'Custom…']]
const UNITS: [RepeatFreq, string][] = [['DAILY', 'day'], ['WEEKLY', 'week'], ['MONTHLY', 'month'], ['YEARLY', 'year']]

/** New event: a start time and length (or end time), and how it repeats. */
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
  const [kind, setKind] = useState<RepeatKind>('none')
  const [every, setEvery] = useState('1')
  const [unit, setUnit] = useState<RepeatFreq>('WEEKLY')
  const [weekdays, setWeekdays] = useState<number[]>([])
  const [byWeekday, setByWeekday] = useState(false)
  const [ends, setEnds] = useState<'never' | 'until' | 'count'>('never')
  const [until, setUntil] = useState(addDays(day, 30))
  const [count, setCount] = useState('10')
  const [color, setColor] = useState<string | null>(null)   // null = the calendar's color
  const length = ((toMin(end) - toMin(start)) % 1440 + 1440) % 1440 || 1440
  const freq: RepeatFreq | null = kind === 'none' ? null : kind === 'custom' ? unit : kind === 'daily' ? 'DAILY' : kind === 'weekly' ? 'WEEKLY' : kind === 'monthly' ? 'MONTHLY' : 'YEARLY'
  const interval = kind === 'custom' ? Math.max(1, Math.min(99, parseInt(every, 10) || 1)) : 1
  const countN = Math.max(1, Math.min(999, parseInt(count, 10) || 1))
  const repeat: Repeat | null = freq && date ? { freq, interval, weekdays: freq === 'WEEKLY' ? weekdays : [], monthlyByWeekday: freq === 'MONTHLY' && byWeekday,
    until: ends === 'until' ? until : null, count: ends === 'count' ? countN : null } : null
  const untilBad = !!repeat && ends === 'until' && (!until || until < date)
  const ok = title.trim() && cal && date && !untilBad
  const timeText = allDay ? 'all day' : `${slotLabel(start)}–${slotLabel(end)}`
  const save = () => {
    if (!ok) return
    const s = allDay ? atStart(date) : atTime(date, start)
    let e = allDay ? atStart(addDays(date, 1)) : atTime(date, end)
    if (!allDay && end <= start) e = atTime(addDays(date, 1), end)   // runs past midnight
    addEvent(cal!, title, s, e, allDay, location, notes, repeat, color)
    onClose()
  }
  const changeStart = (v: string) => {
    setStart(v)
    const n = toMin(v) + length
    setEnd(fromMin(n))
  }
  const sub = { fontSize: '.85rem', color: 'var(--muted)' }
  const startDow = date ? isoDow(date) : 1
  return (
    <Dialog title="New event" onClose={onClose} color={C.calendar} footer={<><Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.calendar} disabled={!ok} onClick={save}>Save</Btn></>}>
      {!cals.length ? <p style={{ color: 'var(--bad)' }}>None of your Nextcloud calendars can be written to from this account.</p> : (
        <div class="form">
          <input class="field" placeholder="What is it?" aria-label="What is it?" value={title} onInput={e => setTitle(e.currentTarget.value)} autoFocus onKeyDown={e => e.key === 'Enter' && save()} />
          <div class="hrow">
            <input class="field" type="date" aria-label="Date" value={date} onInput={e => setDate(e.currentTarget.value)} />
            <label class="hrow" style={{ flex: 'none' }}>All day <Switch on={allDay} onChange={setAllDay} label="All day" color={C.calendar} /></label>
          </div>
          {!allDay && <>
            <div class="hrow">
              <label class="grow"><span class="lbl" style={sub}>Starts</span><input class="field" type="time" aria-label="Starts" value={start} onInput={e => changeStart(e.currentTarget.value)} /></label>
              <label class="grow"><span class="lbl" style={sub}>Ends</span><input class="field" type="time" aria-label="Ends" value={end} onInput={e => setEnd(e.currentTarget.value)} /></label>
            </div>
            <label class="lbl">Length</label>
            <div class="chips">{LENGTHS.map(([m, l]) => <Chip key={m} color={C.calendar} on={length === m} onClick={() => setEnd(fromMin(toMin(start) + m))}>{l}</Chip>)}</div>
          </>}
          <label class="lbl">Repeat</label>
          <div class="chips">{REPEAT_KINDS.map(([k, l]) => <Chip key={k} color={C.calendar} on={kind === k} onClick={() => setKind(k)}>{l}</Chip>)}</div>
          {repeat && <div class="repeatbox">
            {kind === 'custom' && <div class="hrow">
              <span>Every</span>
              <input class="field" style={{ maxWidth: '5rem' }} inputMode="numeric" aria-label="Every how many" value={every} onInput={e => setEvery(e.currentTarget.value.replace(/\D/g, '').slice(0, 2))} />
              <select class="select field" aria-label="Unit" value={unit} onChange={e => setUnit(e.currentTarget.value as RepeatFreq)}>
                {UNITS.map(([u, l]) => <option key={u} value={u}>{interval === 1 ? l : l + 's'}</option>)}
              </select>
            </div>}
            {freq === 'WEEKLY' && <>
              <span class="lbl" style={sub}>On</span>
              <div class="chips">{WEEK_CHIPS.map(([n, l]) => {
                const on = n === startDow || weekdays.includes(n)
                return <Chip key={n} color={C.calendar} on={on} onClick={() => n !== startDow && setWeekdays(weekdays.includes(n) ? weekdays.filter(x => x !== n) : [...weekdays, n])}>{l}</Chip>
              })}</div>
            </>}
            {freq === 'MONTHLY' && date && <div class="chips">
              <Chip color={C.calendar} on={!byWeekday} onClick={() => setByWeekday(false)}>On the {ordinalDay(dayOfMonth(date))}</Chip>
              <Chip color={C.calendar} on={byWeekday} onClick={() => setByWeekday(true)}>On the {nth(date) === -1 ? 'last' : ordinalDay(nth(date))} {dayName(date)}</Chip>
            </div>}
            <span class="lbl" style={sub}>Ends</span>
            <div class="chips">
              <Chip color={C.calendar} on={ends === 'never'} onClick={() => setEnds('never')}>Never</Chip>
              <Chip color={C.calendar} on={ends === 'until'} onClick={() => setEnds('until')}>On a date</Chip>
              <Chip color={C.calendar} on={ends === 'count'} onClick={() => setEnds('count')}>After…</Chip>
            </div>
            {ends === 'until' && <input class="field" type="date" aria-label="Last day" min={date} value={until} onInput={e => setUntil(e.currentTarget.value)} />}
            {ends === 'count' && <div class="hrow"><input class="field" style={{ maxWidth: '6rem' }} inputMode="numeric" aria-label="How many times" value={count}
              onInput={e => setCount(e.currentTarget.value.replace(/\D/g, '').slice(0, 3))} /><span>times</span></div>}
          </div>}
          {repeat && date && <div style={{ color: untilBad ? 'var(--bad)' : 'var(--muted)', fontSize: '.9rem' }}>
            {untilBad ? 'The last day has to be on or after the first one.' : `${describeRepeat(repeat, date).replace(/^([^,]*)/, `$1, ${timeText}`)}`}
          </div>}
          <select class="select field" aria-label="Calendar" value={cal?.href} onChange={e => setCal(cals.find(c => c.href === e.currentTarget.value))}>
            {cals.map(c => <option key={c.href} value={c.href}>{c.name}</option>)}
          </select>
          <label class="lbl">Color</label>
          <EventColorChoices value={color} calendarColor={cal?.color} onChange={setColor} />
          <input class="field" placeholder="Where (optional)" aria-label="Where" value={location} onInput={e => setLocation(e.currentTarget.value)} />
          <textarea class="field" rows={2} placeholder="Notes (optional)" aria-label="Notes" value={notes} onInput={e => setNotes(e.currentTarget.value)} />
        </div>
      )}
    </Dialog>
  )
}

const fromMin = (n: number) => `${String(Math.floor(n / 60) % 24).padStart(2, '0')}:${String(n % 60).padStart(2, '0')}`
const ordinalDay = (n: number) => n + (n % 100 >= 11 && n % 100 <= 13 ? 'th' : n % 10 === 1 ? 'st' : n % 10 === 2 ? 'nd' : n % 10 === 3 ? 'rd' : 'th')
const toMin = (s: string) => { const [h, m] = s.split(':').map(Number); return h * 60 + m }

/**
 * An event's own color: "Calendar" (no color of its own, so it follows its calendar), or the same swatches and
 * custom color as a person's color (Settings → People).
 */
export function EventColorChoices({ value, calendarColor, onChange, commit }: { value: string | null; calendarColor: string | null | undefined; onChange: (c: string | null) => void; commit?: boolean }) {
  return (
    <div class="ev-colors">
      <button class={value == null ? 'cal-color on' : 'cal-color'} onClick={() => onChange(null)} aria-pressed={value == null}>
        <span style={{ background: calendarColor ?? 'var(--calendar)' }} />Calendar
      </button>
      <ColorPicker value={value ?? ''} commit={commit} onChange={c => onChange(c)} />
    </div>
  )
}
