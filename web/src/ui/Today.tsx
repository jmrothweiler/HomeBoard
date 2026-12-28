import { useState } from 'preact/hooks'
import {
  binsOut, boardList, choresOn, currentTrashAlert, dosesToday, listCal, logDose, mealsCal, storeOf, tabVisible, useApp, type Screen,
} from '../app'
import { addDays, dayName, monthName, dayOfMonth, clock } from '../core/dates'
import { overlaps, type CalEvent } from '../core/dav'
import { Btn, C, Chip, Dot, DoseRow, Empty, Icon, Link, MissedCount, Section, StoreIcon } from './common'
import type { TaskItem } from '../core/dav'
import type { Store } from '../core/house'
import { AddEventDialog, EventDialog, EventRow } from './Calendar'
import { TodoRow } from './Lists'
import { RecipePhoto } from './Meals'
import { BoardPreview } from './Board'
import { TodayWeatherCard } from './Weather'
import { GiveDoseDialog, PrnDoseRow } from './AsNeeded'
import { prnForToday, type PrnDose, type PrnMed } from '../core/asNeeded'
import { ymd } from '../core/dates'

export function TodayScreen({ go }: { go: (s: Screen) => void }) {
  const s = useApp()
  const now = s.now
  const t = ymd(now)
  const meals = mealsCal()?.href
  const todays = s.todayEvents.filter(e => overlaps(e, t) && e.calendarHref !== meals)
  const tomorrows = s.todayEvents.filter(e => overlaps(e, addDays(t, 1)) && e.calendarHref !== meals)
  const openTodos = s.todos.filter(x => !x.done)
  const openShop = s.groceries.filter(x => !x.done)
  const doses = dosesToday()
  const h = now.getHours()
  const greet = h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
  const [open, setOpen] = useState<CalEvent | null>(null)
  const [adding, setAdding] = useState(false)
  const [give, setGive] = useState<{ med: PrnMed | null; dose: PrnDose | null } | null>(null)
  const prnToday = prnForToday(s.house.prnMeds, s.house.prnLog, s.now)
  const alert = currentTrashAlert()

  const left = (
    <div class="col">
      <Section title="Today" color={C.today} action={<Link color={C.today} onClick={() => setAdding(true)}>+ Event</Link>}>
        {!todays.length && <Empty>Nothing on the calendar today.</Empty>}
        {todays.map(e => <EventRow key={e.uid} e={e} day={t} onClick={() => setOpen(e)} />)}
      </Section>
      <Section title="Tomorrow" color={C.calendar}>
        {!tomorrows.length && <Empty>Nothing scheduled.</Empty>}
        {tomorrows.map(e => <EventRow key={e.uid} e={e} day={addDays(t, 1)} onClick={() => setOpen(e)} />)}
      </Section>
      {tabVisible('meals') && mealsCal() && (
        <Section title="Dinner" color={C.meal} action={<Link color={C.meal} onClick={() => go('meals')}>Plan</Link>}>
          {!s.todayDinners.length && <Empty>Nothing planned for tonight.</Empty>}
          {s.todayDinners.map(e => (
            <div key={e.uid} class="row click" onClick={() => go('meals')}>
              <div style={{ width: '6rem', flex: 'none' }}><RecipePhoto id={e.recipeId} title={e.title} radius={10} /></div>
              <div class="t grow">{e.title}</div>
            </div>
          ))}
        </Section>
      )}
      {tabVisible('chores') && s.house.chores.length > 0 && (() => {
        const tasks = choresOn(t)
        const leftN = tasks.filter(x => !x.done).length
        return (
          <Section title="Chores" color={C.chore} action={<Link color={C.chore} onClick={() => go('chores')}>All</Link>}>
            {!tasks.length ? <Empty>No chores today.</Empty> : leftN === 0 ? <div class="t" style={{ padding: '.6rem 0' }}>All of today's chores are done! 🎉</div>
              : s.house.members.map(m => {
                const mine = tasks.filter(x => x.memberId === m.id && !x.done)
                return mine.length > 0 && (
                  <div key={m.id} class="hrow" style={{ padding: '.35rem 0', flexWrap: 'nowrap' }}>
                    <Dot color={m.color} size={0.75} />
                    <b style={{ width: '5rem', flex: 'none' }}>{m.name}</b>
                    <span style={{ color: 'var(--muted)' }}>{mine.map(x => x.chore.name).join(', ')}</span>
                  </div>
                )
              })}
          </Section>
        )
      })()}
    </div>
  )

  const right = (
    <div class="col">
      {tabVisible('weather') && <TodayWeatherCard go={() => go('weather')} />}
      {tabVisible('meds') && (doses.length > 0 || prnToday.length > 0 || s.house.prnMeds.some(m => m.active)) && (
        <Section title="Medications" color={C.meds} action={<span class="hrow" style={{ gap: '.2rem' }}>
          <MissedCount doses={doses} /><Link color={C.meds} onClick={() => setGive({ med: null, dose: null })}>+ Give</Link><Link color={C.meds} onClick={() => go('meds')}>All</Link></span>}>
          {doses.map(d => <DoseRow key={d.med.id + d.slot} d={d} onTake={at => logDose(d, 'taken', 10, at)} onUndo={() => logDose(d, null)} />)}
          {prnToday.length > 0 && <>
            <div class="label" style={{ '--c': C.meds }}>As needed</div>
            {prnToday.map(d => <PrnDoseRow key={d.id} d={d} compact onClick={() => setGive({ med: null, dose: d })} />)}
          </>}
          {!doses.length && !prnToday.length && <Empty>No medications today.</Empty>}
        </Section>
      )}
      {tabVisible('board') && (() => {
        const first = boardList()[0]
        const b = s.boards[first.id]
        return (
          <Section title={first.name} color={C.board} action={<Link color={C.board} onClick={() => go('board')}>Open</Link>}>
            <BoardPreview id={first.id} onClick={() => go('board')} />
            {b?.updatedAt && <div class="s" style={{ marginTop: '.4rem' }}>Updated {clock(b.updatedAt)}{b.updatedBy ? ` by ${b.updatedBy}` : ''}</div>}
          </Section>
        )
      })()}
      {tabVisible('todo') && (
        <Section title="To-Do" color={C.todo} action={<Link color={C.todo} onClick={() => go('todo')}>All ({openTodos.length})</Link>}>
          {!listCal('todo') ? <Empty>No to-do list chosen yet. Open To-Do to set one up.</Empty> : !openTodos.length && <Empty>All caught up.</Empty>}
          {openTodos.slice(0, 6).map(x => <TodoRow key={x.href} t={x} onEdit={() => go('todo')} />)}
        </Section>
      )}
      {tabVisible('shopping') && (
        <Section title="Shopping" color={C.grocery} action={<Link color={C.grocery} onClick={() => go('shopping')}>Open list ({openShop.length})</Link>}>
          {!openShop.length && <Empty>The list is empty.</Empty>}
          <ShopGroups items={openShop} onOpen={() => go('shopping')} />
        </Section>
      )}
    </div>
  )

  return (
    <>
      <div class="greet">{greet}</div>
      <div class="bigdate">{dayName(t)}, {monthName(t)} {dayOfMonth(t)}</div>
      {alert && <TrashBanner day={alert.day} trash={alert.bins.trash} recycling={alert.bins.recycling} tomorrow={alert.tomorrow} nextWeek={alert.bins.trash && !alert.bins.recycling && !!s.house.trash.recycling} />}
      <div class="grid2">{left}{right}</div>
      {open && <EventDialog e={open} onClose={() => setOpen(null)} />}
      {give && <GiveDoseDialog med={give.med} dose={give.dose} onClose={() => setGive(null)} />}
      {adding && <AddEventDialog day={t} onClose={() => setAdding(false)} />}
    </>
  )
}

function TrashBanner(p: { day: string; trash: boolean; recycling: boolean; tomorrow: boolean; nextWeek: boolean }) {
  const what = p.trash && p.recycling ? 'Trash & recycling' : p.trash ? 'Trash' : 'Recycling'
  return (
    <div class="trash">
      <div class="bins">{p.trash && <Icon name="trash" />}{p.recycling && <Icon name="recycle" />}</div>
      <div class="grow">
        <h3>{p.tomorrow ? `${what} pickup tomorrow` : `${what} day`}</h3>
        <p>{p.tomorrow ? 'Take the bins to the curb tonight' : `Bins go to the curb this morning${p.nextWeek ? ' · recycling is next week' : ''}`}</p>
      </div>
      <Btn kind="good" onClick={() => binsOut(p.day)}>✓&nbsp; Bins are out</Btn>
    </div>
  )
}

/** Today's shopping card: open items grouped by store (stores in Settings order, then items with no store). */
function ShopGroups({ items, onOpen }: { items: TaskItem[]; onOpen: () => void }) {
  const s = useApp()
  const groups = [...s.house.stores.map(st => ({ st, list: items.filter(g => storeOf(g)?.id === st.id) })),
    { st: null as Store | null, list: items.filter(g => !storeOf(g)) }].filter(g => g.list.length)
  return (
    <div class="shopgroups">
      {groups.map(({ st, list }) => (
        <div key={st?.id ?? 'none'} class="shopgroup">
          <div class="label hrow" style={{ '--c': st?.color ?? 'var(--muted)', gap: '.45rem' }}>
            {st && <StoreIcon store={st} size={1.3} />}{st ? st.name : 'Any store'}
            <span style={{ color: 'var(--faint)', fontWeight: 600 }}>· {list.length}</span>
          </div>
          <div class="chips">{list.map(g => <Chip key={g.href} color={st?.color ?? C.grocery} onClick={onOpen}>{g.summary}</Chip>)}</div>
        </div>
      ))}
    </div>
  )
}
