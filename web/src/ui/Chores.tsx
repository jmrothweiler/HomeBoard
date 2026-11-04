import { useState } from 'preact/hooks'
import { choresOn, deleteChore, saveChore, toggleChore, useApp } from '../app'
import { addDays, dayName, dayOfMonth, dayShort, isoDow, today, ymd, type LocalDate } from '../core/dates'
import { memberById, newId, starsThisWeek, type Chore, type ChoreFreq, type ChoreTask, type Member } from '../core/house'
import { Btn, C, Check, Chip, Dialog, Empty, MemberTag, Section, Switch } from './common'

const STAR = '#E8A100'
const WEEK: [number, string][] = [[7, 'Sun'], [1, 'Mon'], [2, 'Tue'], [3, 'Wed'], [4, 'Thu'], [5, 'Fri'], [6, 'Sat']]
const suffix = (n: number) => (n >= 11 && n <= 13 ? 'th' : ({ 1: 'st', 2: 'nd', 3: 'rd' } as Record<number, string>)[n % 10] ?? 'th')

function describe(c: Chore) {
  const wd = WEEK.find(w => w[0] === isoDow(c.start))![1]
  switch (c.freq) {
    case 'daily': return 'Every day'
    case 'days': return WEEK.filter(w => c.days.includes(w[0])).map(w => w[1]).join(', ')
    case 'weekly': return `${wd} · weekly`
    case 'biweekly': return `${wd} · every 2 weeks`
    case 'monthly': return `Monthly on the ${dayOfMonth(c.start)}${suffix(dayOfMonth(c.start))}`
  }
}

function Avatar({ m, size }: { m: Member; size: number }) {
  return <span style={{ width: size + 'rem', height: size + 'rem', borderRadius: '50%', background: m.color, color: '#fff', fontWeight: 800,
    display: 'inline-grid', placeItems: 'center', fontSize: size * 0.45 + 'rem', border: '2px solid var(--panel)', flex: 'none' }}>{m.name.slice(0, 1).toUpperCase()}</span>
}

export function ChoresScreen() {
  const s = useApp()
  const [editing, setEditing] = useState<Chore | null>(null)
  const [adding, setAdding] = useState(false)
  const t = ymd(s.now)
  const tasks = choresOn(t)
  const members = s.house.members
  const upcoming = [1, 2, 3, 4, 5, 6].map(i => addDays(t, i)).flatMap(d => choresOn(d).map(x => [d, x] as [LocalDate, ChoreTask]))
  return (
    <>
      <div class="page-head">
        <h1>Chores · {dayName(t)}</h1>
        <Btn kind="pri" color={C.chore} onClick={() => setAdding(true)}>+ Add chore</Btn>
      </div>
      <div class="form" style={{ gap: '1rem' }}>
        {!members.length ? <Section title="Chores" color={C.chore}><Empty>Add the people in your home under Settings → Household first.</Empty></Section> : <>
          <div class="people">
            {members.map(m => <PersonColumn key={m.id} m={m} tasks={tasks.filter(x => x.memberId === m.id)} day={t} />)}
          </div>
          <Section title="Coming up this week" color={C.chore}>
            {!upcoming.length && <Empty>Nothing else scheduled this week.</Empty>}
            {upcoming.map(([d, x]) => (
              <div key={d + x.chore.id + x.memberId} class="row" style={{ minHeight: '3rem' }}>
                <span style={{ width: '3.5rem', color: 'var(--muted)', flex: 'none' }}>{dayShort(d)}</span>
                <span class="t grow">{x.chore.name}</span>
                <MemberTag m={memberById(s.house, x.memberId)} />
              </div>
            ))}
          </Section>
        </>}
        <Section title="All chores" color={C.chore}>
          {!s.house.chores.length && <Empty>No chores yet. Click "Add chore".</Empty>}
          {[...s.house.chores].sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase())).map(c => (
            <div key={c.id} class="row click" onClick={() => setEditing(c)}>
              <div class="grow">
                <div class="t" style={c.active ? undefined : { color: 'var(--faint)' }}>{c.name}</div>
                <div class="s">
                  <span>{describe(c)}</span>
                  {c.rotate && c.memberIds.length > 1 && <span style={{ color: 'var(--chore)' }}>takes turns</span>}
                  {c.stars > 0 && <span style={{ color: STAR }}>⭐ {c.stars}</span>}
                  {!c.active && <span style={{ color: 'var(--warn)' }}>paused</span>}
                </div>
              </div>
              <div style={{ display: 'flex' }}>{c.memberIds.map(id => memberById(s.house, id)).filter(Boolean).map(m => <Avatar key={m!.id} m={m!} size={1.75} />)}</div>
            </div>
          ))}
        </Section>
      </div>
      {adding && <ChoreDialog chore={null} onClose={() => setAdding(false)} />}
      {editing && <ChoreDialog chore={editing} onClose={() => setEditing(null)} />}
    </>
  )
}

function PersonColumn({ m, tasks, day }: { m: Member; tasks: ChoreTask[]; day: LocalDate }) {
  const s = useApp()
  const left = tasks.filter(t => !t.done).length
  const stars = starsThisWeek(s.house, m.id, day)
  const starChores = s.house.chores.some(c => c.stars > 0 && c.memberIds.includes(m.id))
  return (
    <Section title={m.name} color={m.color} action={starChores && <span class="pill" style={{ color: STAR, background: '#E8A10026', fontSize: '.85rem' }}>⭐ {stars} this week</span>}>
      <div class="hrow" style={{ padding: '.3rem 0 .4rem' }}>
        <Avatar m={m} size={2.2} />
        <span style={{ color: 'var(--muted)' }}>{!tasks.length ? 'Nothing today' : left === 0 ? 'All done! 🎉' : `${left} left today`}</span>
      </div>
      {tasks.map(t => {
        const meta = [t.chore.stars > 0 && `⭐ ${t.chore.stars}`, t.chore.rotate && t.chore.memberIds.length > 1 && 'takes turns'].filter(Boolean).join(' · ')
        return (
          <div key={t.chore.id} class="row click" onClick={() => toggleChore(t)}>
            <span onClick={e => e.stopPropagation()}><Check on={!!t.done} color={C.chore} onClick={() => toggleChore(t)} label={`Done: ${t.chore.name}`} /></span>
            <div class="grow">
              <div class={t.done ? 't done-text' : 't'}>{t.chore.name}</div>
              {meta && <div class="s">{meta}</div>}
            </div>
          </div>
        )
      })}
    </Section>
  )
}

function ChoreDialog({ chore, onClose }: { chore: Chore | null; onClose: () => void }) {
  const s = useApp()
  const members = s.house.members
  const [name, setName] = useState(chore?.name ?? '')
  const [who, setWho] = useState<string[]>(chore?.memberIds ?? [])
  const [rotate, setRotate] = useState(chore?.rotate ?? false)
  const [freq, setFreq] = useState<ChoreFreq>(chore?.freq ?? 'daily')
  const [days, setDays] = useState<number[]>(chore?.days.length ? chore.days : [1, 3, 5])
  const [start, setStart] = useState(chore?.start ?? today())
  const [stars, setStars] = useState(chore?.stars ?? 0)
  const [active, setActive] = useState(chore?.active ?? true)
  const ok = name.trim() && who.length && (freq !== 'days' || days.length)
  const save = () => {
    if (!ok) return
    // Daily / some-days chores count turns from today; the others from the chosen first date.
    const st = freq === 'daily' || freq === 'days' ? (chore && chore.freq === freq ? chore.start : today()) : start
    saveChore({ id: chore?.id ?? newId(), name: name.trim(), memberIds: members.map(m => m.id).filter(id => who.includes(id)),
      rotate: rotate && who.length > 1, freq, days: freq === 'days' ? [...days].sort() : [], start: st, stars, active })
    onClose()
  }
  const toggle = <T,>(list: T[], v: T) => (list.includes(v) ? list.filter(x => x !== v) : [...list, v])
  return (
    <Dialog title={chore ? 'Edit chore' : 'Add chore'} onClose={onClose} color={C.chore} footer={<>
      {chore && <Btn kind="danger" class="left" onClick={() => { deleteChore(chore); onClose() }}>Delete</Btn>}
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.chore} disabled={!ok} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <input class="field" placeholder="Chore" aria-label="Chore" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
        <label class="lbl">Who</label>
        <div class="chips">{members.map(m => <Chip key={m.id} color={m.color} on={who.includes(m.id)} onClick={() => setWho(toggle(who, m.id))}>{m.name}</Chip>)}</div>
        {who.length > 1 && <label class="hrow"><span class="grow">Take turns (rotates each time it's due)</span><Switch on={rotate} onChange={setRotate} color={C.chore} label="Take turns" /></label>}
        <label class="lbl">How often</label>
        <div class="chips">
          {([['daily', 'Every day'], ['days', 'Some days'], ['weekly', 'Weekly'], ['biweekly', 'Every 2 weeks'], ['monthly', 'Monthly']] as [ChoreFreq, string][])
            .map(([f, l]) => <Chip key={f} color={C.chore} on={freq === f} onClick={() => setFreq(f)}>{l}</Chip>)}
        </div>
        {freq === 'days' && <div class="chips">{WEEK.map(([n, l]) => <Chip key={n} color={C.chore} on={days.includes(n)} onClick={() => setDays(toggle(days, n))}>{l}</Chip>)}</div>}
        {(freq === 'weekly' || freq === 'biweekly' || freq === 'monthly') && <>
          <label class="lbl">{freq === 'monthly' ? 'First time (sets the day of the month)' : 'First time (sets the weekday)'}</label>
          <input class="field" type="date" value={start} onInput={e => e.currentTarget.value && setStart(e.currentTarget.value)} />
        </>}
        <label class="lbl">Stars (optional, for kids)</label>
        <div class="chips">{[0, 1, 2, 3].map(n => <Chip key={n} color={STAR} on={stars === n} onClick={() => setStars(n)}>{n === 0 ? 'None' : '⭐'.repeat(n)}</Chip>)}</div>
        {chore && <label class="hrow"><span class="grow">Active</span><Switch on={active} onChange={setActive} color={C.chore} label="Active" /></label>}
      </div>
    </Dialog>
  )
}
