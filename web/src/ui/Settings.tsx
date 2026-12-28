import { useEffect, useState } from 'preact/hooks'
import { isOnline, lastSeenText, newestVersion, shortVersion, updateHint, visibleDevices, type DeviceInfo } from '../core/devices'
import {
  changeFolder, chooseList, clearList, deleteMember, isCalendarVisible, listCal, listsShared, saveMember, saveTrash, setCalendarVisible,
  pushSupport, sendTestPush, setCalendarColor, setFirstDay, setPrefs, setPush, updatePushPlan, setTabVisible, signOut, weatherPlace, searchPlaces, setWeatherPlace, tabVisible, thisWeeksRegularPickup, toggleDelay, useApp, loadDevices, removeDevice, chooseMealsCalendar, mealsCal,
} from '../app'
import { addDays, clock, dayName, isoDow, monthShort, dayOfMonth, today, type LocalDate } from '../core/dates'
import { hasEvents, hasTasks } from '../core/dav'
import { binsOn, newId, nextPickup, type Member, type Pickup } from '../core/house'
import type { WeatherPlace } from '../core/weather'
import { PhotoSaverSettings } from './PhotoSaver'
import { CAL_COLORS } from './common'
import { Btn, C, Chip, ColorPicker, Confirm, Dialog, Dot, Icon, Link, Section, Seg, Switch, SWATCHES } from './common'

function Toggle({ title, sub, on, onChange, color }: { title: string; sub?: string; on: boolean; onChange: (v: boolean) => void; color?: string }) {
  return (
    <div class="setrow">
      <div class="grow">{title}{sub && <small>{sub}</small>}</div>
      <Switch on={on} onChange={onChange} color={color} label={title} />
    </div>
  )
}

const WEEK: [number, string][] = [[7, 'Sun'], [1, 'Mon'], [2, 'Tue'], [3, 'Wed'], [4, 'Thu'], [5, 'Fri'], [6, 'Sat']]
const nextOn = (wd: number, from: LocalDate) => { let d = from; while (isoDow(d) !== wd) d = addDays(d, 1); return d }
const longDate = (d: LocalDate) => `${dayName(d)}, ${monthShort(d)} ${dayOfMonth(d)}`

/** Swatches offered for calendar colours (the last circle opens a full colour picker). */

const PHONE_TAB_CHOICES: [string, string][] = [['today', 'Today'], ['calendar', 'Calendar'], ['weather', 'Weather'], ['todo', 'To-Do'],
  ['shopping', 'Shopping'], ['meals', 'Meals'], ['chores', 'Chores'], ['board', 'Board'], ['meds', 'Meds']]

export function SettingsScreen() {
  const s = useApp()
  const p = s.prefs
  const [member, setMember] = useState<Member | 'new' | null>(null)
  const [folder, setFolder] = useState(p.houseFolder)
  const [deviceName, setDeviceName] = useState(p.deviceName)
  const [colorFor, setColorFor] = useState<string | null>(null)
  const barTabs = p.phoneTabs.filter(k => k === 'today' || k === 'calendar' || tabVisible(k))
  const [confirmOut, setConfirmOut] = useState(false)
  const notifState = typeof Notification === 'undefined' ? 'unsupported' : Notification.permission
  const pushState = pushSupport()
  const plan = s.house.trash
  const configured = !!(plan.trash || plan.recycling)
  const pickup = thisWeeksRegularPickup()
  const next = configured ? nextPickup(plan, today()) : null

  const enableNotifications = async (on: boolean) => {
    if (on && typeof Notification !== 'undefined' && Notification.permission !== 'granted') {
      const r = await Notification.requestPermission()
      if (r !== 'granted') { setPrefs({ notify: false }); return }
    }
    setPrefs({ notify: on })
  }

  return (
    <>
      <div class="page-head"><h1>Settings</h1></div>
      <div class="grid2" style={{ '--cols': '1fr 1fr' }}>
        <div class="col">
          <Section title="Household" color={C.meds} action={<Link onClick={() => setMember('new')}>+ Person</Link>}>
            {!s.house.members.length && <div class="empty">Add the people in your home. Tasks, medications and chores can be assigned to them.</div>}
            {s.house.members.map(m => (
              <div key={m.id} class="row click" onClick={() => setMember(m)}>
                <Dot color={m.color} size={1.1} /><span class="t grow">{m.name}</span><span style={{ color: 'var(--faint)' }}>Edit</span>
              </div>
            ))}
          </Section>

          <Section title="This browser" color={C.today}>
            <div class="setrow">
              <div class="grow">Appearance</div>
              <Seg value={p.theme} options={[['system', 'Automatic'], ['light', 'Light'], ['dark', 'Dark']]} onChange={v => setPrefs({ theme: v })} />
            </div>
            <div class="setrow">
              <div class="grow">Display size<small>Text, buttons and spacing in this browser.</small></div>
              <Seg value={p.displaySize} options={[['large', 'Large'], ['medium', 'Medium'], ['small', 'Small']]} onChange={v => setPrefs({ displaySize: v })} />
            </div>
            <div class="setrow">
              <div class="grow">Month view starts on</div>
              <Seg value={p.monthFirstDay} options={[[7, 'Sunday'], [1, 'Monday']]} onChange={v => setFirstDay(true, v)} />
            </div>
            <div class="setrow">
              <div class="grow">Week views start on<small>The calendar week and the Meals plan.</small></div>
              <Seg value={p.weekFirstDay} options={[[7, 'Sunday'], [1, 'Monday']]} onChange={v => setFirstDay(false, v)} />
            </div>
            <div style={{ padding: '.7rem 0 .2rem' }}>Medication reminders in this browser for:</div>
            {!s.house.members.length && <div class="empty">Add people under Household first.</div>}
            <div class="chips">
              {s.house.members.map(m => {
                const on = p.remindMembers.includes(m.id)
                return <Chip key={m.id} color={m.color} on={on} onClick={() => { setPrefs({ remindMembers: on ? p.remindMembers.filter(x => x !== m.id) : [...p.remindMembers, m.id] }); updatePushPlan() }}>{!on && <Dot color={m.color} />}{m.name}</Chip>
              })}
            </div>
            {pushState === 'ok' ? <>
              <Toggle title="Notifications, even when HomeBoard is closed" color={C.meds} on={p.push} onChange={setPush}
                sub="Sent by your HomeBoard server to this phone or browser: the medications for the people above, when each dose is due." />
              {p.push && <>
                <Toggle title="Trash & recycling reminders" color={C.meds} on={p.pushTrash} onChange={v => { setPrefs({ pushTrash: v }); updatePushPlan() }}
                  sub="At 7 PM the evening before pickup, and at 6:30 AM on the day." />
                <div style={{ padding: '.2rem 0 .4rem' }}><Link onClick={sendTestPush}>Send a test notification</Link></div>
              </>}
            </> : pushState === 'add-to-home' && <div class="setrow"><div class="grow">Notifications on this iPhone
              <small>First add HomeBoard to the Home Screen: tap Share, then "Add to Home Screen". Open HomeBoard from there and turn notifications on here.</small></div></div>}
            {!p.push && <Toggle title="Desktop notifications" color={C.meds}
              sub={notifState === 'denied' ? 'Blocked by the browser — allow notifications for this site in its settings.'
                : notifState === 'unsupported' ? "This browser doesn't support notifications." : 'Pops up when a dose is due, while HomeBoard is open in a tab.'}
              on={p.notify && notifState === 'granted'} onChange={enableNotifications} />}
            <Toggle title="Wall display mode" color={C.today} on={p.wallMode} onChange={v => setPrefs({ wallMode: v })}
              sub="For a kitchen screen: full-screen medication alerts with a chime, back to Today after 3 minutes, dims at night." />
            {p.wallMode && <>
              <Toggle title="Dim at night" on={p.nightDim} onChange={v => setPrefs({ nightDim: v })} sub="Click the dimmed screen to wake it for two minutes." />
              {p.nightDim && <div class="setrow">
                <div class="grow">Night hours</div>
                <input class="field" type="time" style={{ width: '8.5rem' }} value={p.nightStart} onInput={e => e.currentTarget.value && setPrefs({ nightStart: e.currentTarget.value })} />
                <span>to</span>
                <input class="field" type="time" style={{ width: '8.5rem' }} value={p.nightEnd} onInput={e => e.currentTarget.value && setPrefs({ nightEnd: e.currentTarget.value })} />
              </div>}
            </>}
            <div class="setrow">
              <input class="field grow" aria-label="Device name" placeholder="Device name (shown in the dose log)" value={deviceName} onInput={e => setDeviceName(e.currentTarget.value)} />
              <Btn disabled={!deviceName.trim() || deviceName.trim() === p.deviceName} onClick={() => setPrefs({ deviceName: deviceName.trim() })}>Save</Btn>
            </div>
            <div style={{ color: 'var(--faint)', fontSize: '.82rem' }}>The device name shows who marked a dose, ticked a chore or left a note.</div>
          </Section>
          {p.wallMode && <PhotoSaverSettings />}

          <Section title="Tabs" color={C.settings}>
            {([['weather', 'Weather', 'weather', '7-day forecast, and a weather card on Today'], ['todo', 'To-Do', 'todo', ''], ['shopping', 'Shopping', 'grocery', ''], ['meals', 'Meals', 'meals', 'Recipes come from the Cookbook app in Nextcloud'],
              ['chores', 'Chores', 'chores', 'Chore charts with optional stars for kids'], ['board', 'Board', 'board', 'A family whiteboard for notes and drawings'],
              ['meds', 'Meds', 'meds', '']] as [string, string, string, string][]).map(([key, label, icon, sub]) => (
              <div key={key} class="setrow">
                <Icon name={icon} class="ic" />
                <div class="grow">{label}{sub && <small>{sub}</small>}</div>
                <Switch on={tabVisible(key)} onChange={v => setTabVisible(key, v)} label={label} />
              </div>
            ))}
            <div style={{ color: 'var(--faint)', fontSize: '.82rem', paddingTop: '.4rem' }}>Today, Calendar and Settings are always shown. This is saved for the whole household.</div>
            <div class="setrow" style={{ flexWrap: 'wrap', marginTop: '.4rem' }}>
              <div class="grow">Phone bottom bar<small>On a phone, these 4 are in the bar and the rest are under More. Saved in this browser.</small></div>
              <div class="chips" style={{ flexBasis: '100%' }}>
                {PHONE_TAB_CHOICES.filter(([k]) => k === 'today' || k === 'calendar' || tabVisible(k)).map(([k, label]) => {
                  const on = barTabs.includes(k)
                  return <Chip key={k} color={C.settings} on={on} disabled={!on && barTabs.length >= 4}
                    onClick={() => setPrefs({ phoneTabs: on ? barTabs.filter(x => x !== k) : [...barTabs, k] })}>{label}</Chip>
                })}
              </div>
            </div>
          </Section>
        </div>

        <div class="col">
          {tabVisible('weather') && <WeatherSettings />}
          <Section title="Calendars to show" color={C.calendar}>
            {s.calendars.filter(hasEvents).map(c => (
              <div key={c.href}>
                <div class="setrow">
                  <button class={colorFor === c.href ? 'colorbtn on' : 'colorbtn'} style={{ background: c.color ?? 'var(--neutral)' }}
                    aria-label={`Colour of ${c.name}`} aria-expanded={colorFor === c.href} onClick={() => setColorFor(colorFor === c.href ? null : c.href)} />
                  <div class="grow">{c.name}{(c.subscribed || c.readOnly) && <small>{[c.subscribed && 'subscribed', c.readOnly && 'read only'].filter(Boolean).join(' · ')}</small>}</div>
                  <Switch on={isCalendarVisible(c)} onChange={v => setCalendarVisible(c, v)} color={c.color ?? undefined} label={c.name} />
                </div>
                {colorFor === c.href && (
                  <div class="palette">
                    <ColorPicker value={c.color ?? CAL_COLORS[0]} options={CAL_COLORS} commit
                      onChange={col => { const v = col.toLowerCase(); setColorFor(null); if (v !== c.color) setCalendarColor(c, v) }} />
                  </div>
                )}
              </div>
            ))}
            <div style={{ color: 'var(--faint)', fontSize: '.82rem', paddingTop: '.4rem' }}>Which calendars show is saved in this browser. Tap a colour to change it; colours are saved in Nextcloud, so they match the Nextcloud Calendar app and every device signed in to your account.</div>
          </Section>

          <Section title="Lists" color={C.grocery}>
            {(['todo', 'grocery'] as const).map(kind => {
              const cur = listCal(kind)
              return (
                <div key={kind} class="setrow">
                  <div class="grow">{kind === 'todo' ? 'To-Do list' : 'Shopping list'}</div>
                  <select class="select field" style={{ maxWidth: '16rem' }} value={cur?.href ?? ''} aria-label={kind === 'todo' ? 'To-Do list' : 'Shopping list'}
                    onChange={e => { const c = s.calendars.find(x => x.href === e.currentTarget.value); if (c) chooseList(kind, c); else clearList(kind) }}>
                    <option value="">Choose a list…</option>
                    {s.calendars.filter(hasTasks).map(c => <option key={c.href} value={c.href}>{c.name}</option>)}
                  </select>
                </div>
              )
            })}
            {tabVisible('meals') && (
              <div class="setrow">
                <div class="grow">Meals calendar</div>
                <select class="select field" style={{ maxWidth: '16rem' }} value={mealsCal()?.href ?? ''} aria-label="Meals calendar"
                  onChange={e => { const c = s.calendars.find(x => x.href === e.currentTarget.value); if (c) chooseMealsCalendar(c) }}>
                  <option value="">Choose a calendar…</option>
                  {s.calendars.filter(c => hasEvents(c) && !c.readOnly).map(c => <option key={c.href} value={c.href}>{c.name}</option>)}
                </select>
              </div>
            )}
            {listsShared() && <div style={{ color: 'var(--bad)', padding: '.4rem 0' }}>To-Do and Shopping use the same list, so they show the same items. Pick a different one for one of them.</div>}
            <div style={{ color: 'var(--faint)', fontSize: '.82rem', padding: '.3rem 0 .6rem' }}>To create a new list, pick "Choose a list…", then open To-Do or Shopping.</div>
            <div style={{ color: 'var(--muted)', fontSize: '.9rem', marginBottom: '.4rem' }}>Shared data folder in Nextcloud (holds people, medications and the dose log):</div>
            <div class="hrow">
              <input class="field" aria-label="Shared data folder" value={folder} onInput={e => setFolder(e.currentTarget.value)} />
              <Btn disabled={!folder.trim() || folder.trim().replace(/^\/+|\/+$/g, '') === p.houseFolder} onClick={() => changeFolder(folder.trim().replace(/^\/+|\/+$/g, ''))}>Use</Btn>
            </div>
          </Section>

          <Section title="Trash & recycling" color={C.settings}>
            <PickupEditor label="Trash" icon="trash" color={C.settings} p={plan.trash} set={x => saveTrash({ ...plan, trash: x })} />
            <PickupEditor label="Recycling" icon="recycle" color={C.today} p={plan.recycling} set={x => saveTrash({ ...plan, recycling: x })} />
            {configured && <>
              <Toggle title="Remind the evening before" sub="Shows on Today from 5 PM the night before" on={plan.eveningBefore} onChange={v => saveTrash({ ...plan, eveningBefore: v })} />
              <Toggle title="Remind on pickup morning" sub={'Until someone clicks "Bins are out"'} on={plan.morning} onChange={v => saveTrash({ ...plan, morning: v })} />
              {pickup && (
                <div class="setrow">
                  <div class="grow">Holiday this week?<small>{plan.delayed.includes(pickup) ? `Pickup moved to ${dayName(addDays(pickup, 1))}` : `Usual pickup: ${longDate(pickup)}`}</small></div>
                  <Btn onClick={toggleDelay}>{plan.delayed.includes(pickup) ? 'Undo delay' : 'Delay a day'}</Btn>
                </div>
              )}
              {next && (() => { const b = binsOn(plan, next); return <div style={{ color: 'var(--faint)', fontSize: '.85rem', paddingTop: '.3rem' }}>Next pickup: {longDate(next)} · {[b.trash && 'trash', b.recycling && 'recycling'].filter(Boolean).join(' & ')}</div> })()}
            </>}
          </Section>

          <Section title="Nextcloud" color={C.settings}>
            <div style={{ fontSize: '1.05rem', paddingTop: '.3rem' }}>{s.nextcloud}</div>
            <div style={{ color: 'var(--muted)' }}>Signed in as {s.login}</div>
            <div style={{ color: 'var(--muted)' }}>{s.lastSync ? `Last synced ${clock(s.lastSync)}` : 'Not synced yet'}</div>
            {s.problem && <div style={{ color: 'var(--bad)' }}>{s.problem}</div>}
            <div class="hrow" style={{ marginTop: '.7rem' }}>
              <Btn kind="danger" onClick={() => setConfirmOut(true)}>Sign out</Btn>
            </div>
            <div style={{ color: 'var(--faint)', fontSize: '.8rem', marginTop: '.7rem' }}>HomeBoard for the web · {__APP_VERSION__}</div>
          </Section>

          <DevicesCard />
        </div>
      </div>
      {member && <MemberDialog m={member === 'new' ? null : member} onClose={() => setMember(null)} />}
      {confirmOut && <Confirm title="Sign out?" text="This browser stops syncing and showing reminders. Nothing is deleted from Nextcloud." ok="Sign out" onOk={signOut} onClose={() => setConfirmOut(false)} />}
    </>
  )
}

function PickupEditor({ label, icon, color, p, set }: { label: string; icon: string; color: string; p: Pickup | null; set: (p: Pickup | null) => void }) {
  return (
    <div style={{ padding: '.6rem 0', borderTop: '1px solid var(--line)' }}>
      <div class="hrow" style={{ marginBottom: '.5rem' }}>
        <span style={{ width: '1.9rem', height: '1.9rem', display: 'block' }}><Icon name={icon} class="ic" /></span>
        <span class="t grow">{label}</span>
        {p && <Btn sm kind="ghost" color="var(--muted)" onClick={() => set(null)}>None</Btn>}
      </div>
      <div class="chips">
        {WEEK.map(([n, l]) => (
          <Chip key={n} color={color} on={p?.weekday === n} onClick={() => set({ weekday: n, everyOther: p?.everyOther ?? false,
            anchor: p?.anchor ? nextOn(n, p.anchor) : p?.everyOther ? nextOn(n, today()) : null })}>{l}</Chip>
        ))}
      </div>
      {p && <div class="chips" style={{ marginTop: '.5rem' }}>
        <Chip color={color} on={!p.everyOther} onClick={() => set({ ...p, everyOther: false })}>Every week</Chip>
        <Chip color={color} on={p.everyOther} onClick={() => set({ ...p, everyOther: true, anchor: p.anchor ?? nextOn(p.weekday, today()) })}>Every other week</Chip>
      </div>}
      {p?.everyOther && <div class="hrow" style={{ marginTop: '.5rem' }}>
        <span style={{ color: 'var(--muted)', fontSize: '.9rem' }}>A pickup date (so it knows which weeks):</span>
        <input class="field" type="date" style={{ maxWidth: '11rem' }} value={p.anchor ?? ''} onInput={e => { const d = e.currentTarget.value; if (d) set({ ...p, anchor: d, weekday: isoDow(d) }) }} />
      </div>}
    </div>
  )
}

function MemberDialog({ m, onClose }: { m: Member | null; onClose: () => void }) {
  const s = useApp()
  const [name, setName] = useState(m?.name ?? '')
  const [color, setColor] = useState(m?.color ?? SWATCHES[s.house.members.length % SWATCHES.length])
  const [confirm, setConfirm] = useState(false)
  return (
    <Dialog title={m ? 'Edit person' : 'Add a person'} onClose={onClose} color={color} footer={<>
      {m && <Btn kind="danger" class="left" onClick={() => setConfirm(true)}>Remove</Btn>}
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={color} disabled={!name.trim()} onClick={() => { saveMember({ id: m?.id ?? newId(), name: name.trim(), color }); onClose() }}>Save</Btn>
    </>}>
      <div class="form">
        <input class="field" placeholder="Name" aria-label="Name" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
        <div style={{ color: 'var(--faint)', fontSize: '.85rem' }}>Tasks are tagged with this name in Nextcloud Tasks.</div>
        <label class="lbl">Color</label>
        <ColorPicker value={color} onChange={setColor} />
      </div>
      {confirm && m && <Confirm title={`Remove ${m.name}?`} text="Their medications stay, marked as unassigned." ok="Remove" onOk={() => { deleteMember(m); onClose() }} onClose={() => setConfirm(false)} />}
    </Dialog>
  )
}

function WeatherSettings() {
  const s = useApp()
  const place = weatherPlace()
  const [q, setQ] = useState('')
  const [busy, setBusy] = useState(false)
  const [found, setFound] = useState<WeatherPlace[] | null>(null)
  const [err, setErr] = useState<string | null>(null)
  const search = async () => {
    if (!q.trim() || busy) return
    setBusy(true); setErr(null); setFound(null)
    try {
      const r = await searchPlaces(q)
      setFound(r)
      if (!r.length) setErr('No places found. Try a ZIP code or "Town, ST".')
    } catch (e) { setErr((e as Error).message) } finally { setBusy(false) }
  }
  return (
    <Section title="Weather" color={C.weather}>
      <div class="setrow">
        <div class="grow">Forecast for <b>{place.name}</b>{place.query && /^\d{5}$/.test(place.query) ? ` (${place.query})` : ''}
          <small>Shared by the whole household.{!s.house.weather && ' This is the starting place.'}</small></div>
      </div>
      <div class="hrow">
        <input class="field" placeholder="ZIP code or town" aria-label="ZIP code or town" value={q} onInput={e => setQ(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && search()} />
        <Btn onClick={search} disabled={busy || !q.trim()}>{busy ? 'Searching…' : 'Search'}</Btn>
      </div>
      {err && <div style={{ color: 'var(--bad)', padding: '.4rem 0' }}>{err}</div>}
      {found && found.map(p => (
        <div key={p.name + p.lat} class="row click" onClick={() => { setWeatherPlace(p); setFound(null); setQ('') }}>
          <span class="grow">{p.name}</span><span style={{ color: 'var(--weather)', fontWeight: 600 }}>Use</span>
        </div>
      ))}
      <div class="setrow">
        <div class="grow">Weather card on Today<small>Saved in this browser.</small></div>
        <Seg value={s.prefs.weatherCard} options={[['full', 'Full'], ['compact', 'Compact']]} onChange={v => setPrefs({ weatherCard: v })} />
      </div>
    </Section>
  )
}

const KIND_ICON: Record<DeviceInfo['kind'], string> = { phone: '📱', tablet: '🖥️', computer: '💻' }

/** Every copy of HomeBoard that has checked in: online or when last seen, and its version. */
function DevicesCard() {
  const s = useApp()
  const [confirm, setConfirm] = useState<DeviceInfo | null>(null)
  useEffect(() => { loadDevices(); const t = setInterval(loadDevices, 60000); return () => clearInterval(t) }, [])
  const list = visibleDevices(s.devices ?? [], s.now)
  const newest = newestVersion(list)
  return (
    <Section title="Devices" color={C.settings} action={newest && <span class="dev-newest">Newest: {shortVersion(newest)}</span>}>
      {s.devices == null && !s.devicesProblem && <div style={{ color: 'var(--muted)' }}>Loading…</div>}
      {s.devicesProblem && <div style={{ color: 'var(--bad)' }}>{s.devicesProblem}</div>}
      {list.map(d => {
        const hint = updateHint(d, newest)
        const me = d.id === s.prefs.deviceId
        return (
          <div class="row dev" key={d.id}>
            <span class="dev-ic" aria-hidden="true">{KIND_ICON[d.kind]}</span>
            <div class="grow">
              <div class="t">{d.name}{me && <span class="dev-you">THIS DEVICE</span>}</div>
              <div class="s"><span><span class={isOnline(d, s.now) ? 'dev-dot on' : 'dev-dot'} />{lastSeenText(d, s.now)} · {d.platform === 'android' ? 'Android' : 'Web app'}{d.user && ` · ${d.user}`}</span></div>
            </div>
            <div class={hint ? 'dev-v old' : 'dev-v'}>{shortVersion(d.version)}<small>{hint ?? 'Up to date'}</small></div>
            {!me && <button class="dev-x" title="Remove from the list" aria-label={`Remove ${d.name} from the list`} onClick={() => setConfirm(d)}>✕</button>}
          </div>
        )
      })}
      <div class="dev-ft">Online = checked in within the last 20 minutes. Names come from each device's Settings. Devices not seen for 60 days drop off.</div>
      {confirm && <Confirm title={`Remove ${confirm.name}?`} text="It's only taken off this list. If it opens HomeBoard again, it comes back."
        ok="Remove" onOk={() => { removeDevice(confirm); setConfirm(null) }} onClose={() => setConfirm(null)} />}
    </Section>
  )
}
