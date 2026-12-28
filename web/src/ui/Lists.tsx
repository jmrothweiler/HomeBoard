import { useEffect, useMemo, useRef, useState } from 'preact/hooks'
import type { ComponentChildren } from 'preact'
import {
  addGrocery, addTodo, chooseList, clearDone, clearList, createList, deleteStore, deleteTask, editGrocery, editTodo,
  fetchStoreIcon, iconColor, listCal, listsShared, memberOf, saveStore, storeOf, toggleTask, useApp, type ListKind,
} from '../app'
import { addDays, dayOfMonth, monthShort, shortDate, today, type LocalDate } from '../core/dates'
import { hasTasks, type TaskItem } from '../core/dav'
import { groceryAgain, newId, storeByName, type Member, type Store } from '../core/house'
import { Btn, C, Check, Chip, ColorPicker, Confirm, Dialog, Dot, Empty, MemberTag, Section, StoreIcon } from './common'

/* ---------------------------------------------------------------- shared */

function ListSetup({ kind }: { kind: ListKind }) {
  const s = useApp()
  const lists = s.calendars.filter(hasTasks)
  const [name, setName] = useState(kind === 'todo' ? 'HomeBoard To-Do' : 'Shopping')
  const other: ListKind = kind === 'todo' ? 'grocery' : 'todo'
  const usedByOther = listCal(other)?.href
  const color = kind === 'todo' ? C.todo : C.grocery
  return (
    <Section title={kind === 'todo' ? 'Choose a to-do list' : 'Choose a shopping list'} color={color}>
      <p style={{ color: 'var(--muted)', marginTop: '.3rem' }}>
        HomeBoard keeps this list in Nextcloud Tasks, so it also shows up in the Tasks app. Everyone in the house should pick the same list —
        share it from Nextcloud first if it belongs to someone else.
      </p>
      {lists.map(c => {
        const taken = c.href === usedByOther
        return (
          <div key={c.href} class={taken ? 'row' : 'row click'} onClick={taken ? undefined : () => chooseList(kind, c)}>
            <Dot color={c.color ?? 'var(--neutral)'} />
            <div class="t grow" style={taken ? { color: 'var(--faint)' } : undefined}>{c.name}</div>
            {c.readOnly && <span style={{ color: 'var(--faint)' }}>read only</span>}
            {taken ? <span style={{ color: 'var(--faint)' }}>used for {other === 'todo' ? 'To-Do' : 'Shopping'}</span> : <span style={{ color: 'var(--accent)', fontWeight: 600 }}>Use</span>}
          </div>
        )
      })}
      {!s.calendars.length && <Empty>Loading your lists…</Empty>}
      <div class="hrow" style={{ marginTop: '.7rem' }}>
        <input class="field" aria-label="New list name" placeholder="New list name" value={name} onInput={e => setName(e.currentTarget.value)} />
        <Btn kind="pri" color={color} disabled={!name.trim()} onClick={() => createList(kind, name)}>Create</Btn>
      </div>
    </Section>
  )
}

function SharedListWarning({ kind }: { kind: ListKind }) {
  if (!listsShared()) return null
  const name = listCal(kind)?.name ?? 'the same list'
  const me = kind === 'todo' ? 'To-Do' : 'Shopping'
  return (
    <div style={{ marginBottom: '1rem' }}>
      <Section title={`Same list as ${kind === 'todo' ? 'Shopping' : 'To-Do'}`} color="var(--bad)">
        <p>To-Do and Shopping are both using the Nextcloud list "{name}", so they show the same items. Give {me} its own list:</p>
        <div class="hrow">
          <Btn kind="pri" onClick={() => { clearList(kind); createList(kind, kind === 'todo' ? 'HomeBoard To-Do' : 'Shopping') }}>Create a new {me} list</Btn>
          <Btn onClick={() => clearList(kind)}>Choose another list</Btn>
        </div>
        <p style={{ color: 'var(--faint)', fontSize: '.85rem' }}>Nothing is deleted. Items already on "{name}" stay there.</p>
      </Section>
    </div>
  )
}

function MemberSelect({ value, onChange, members }: { value: Member | null; onChange: (m: Member | null) => void; members: Member[] }) {
  return (
    <select class="select field" aria-label="Who" value={value?.id ?? ''} onChange={e => onChange(members.find(m => m.id === e.currentTarget.value) ?? null)}>
      <option value="">Anyone</option>
      {members.map(m => <option key={m.id} value={m.id}>{m.name}</option>)}
    </select>
  )
}

/* ---------------------------------------------------------------- to-do */

function dueLabel(due: LocalDate): [string, string] {
  const t = today()
  if (due < t) return [`Overdue · ${monthShort(due)} ${dayOfMonth(due)}`, 'var(--bad)']
  if (due === t) return ['Due today', 'var(--warn)']
  if (due === addDays(t, 1)) return ['Due tomorrow', 'var(--muted)']
  return [`Due ${shortDate(due)}`, 'var(--muted)']
}

export function TodoRow({ t, onEdit }: { t: TaskItem; onEdit: () => void }) {
  const due = t.due
  return (
    <div class="row click" onClick={onEdit}>
      <span onClick={e => e.stopPropagation()}><Check on={t.done} color={C.todo} onClick={() => toggleTask('todo', t)} label={`Done: ${t.summary}`} /></span>
      <div class="grow">
        <div class={t.done ? 't done-text' : 't'}>{t.summary}</div>
        <div class="s"><MemberTag m={memberOf(t)} />{due && !t.done && (() => { const [l, c] = dueLabel(due); return <span style={{ color: c }}>{l}</span> })()}</div>
      </div>
    </div>
  )
}

export function TodoScreen() {
  const s = useApp()
  const [filter, setFilter] = useState<string | null>(null)
  const [editing, setEditing] = useState<TaskItem | null>(null)
  const [text, setText] = useState('')
  const [who, setWho] = useState<Member | null>(null)
  const [due, setDue] = useState('')
  const members = s.house.members
  const done = s.todos.filter(t => t.done).length
  const add = () => { if (text.trim()) { addTodo(text, who, due || null); setText(''); setDue('') } }
  const shown = s.todos.filter(t => filter == null || memberOf(t)?.id === filter)
    .sort((a, b) => (Number(a.done) - Number(b.done)) || (a.due ?? '9999').localeCompare(b.due ?? '9999') || a.summary.toLowerCase().localeCompare(b.summary.toLowerCase()))
  return (
    <>
      <div class="page-head">
        <h1>To-Do</h1>
        {done > 0 && <Btn kind="ghost" color={C.todo} onClick={() => clearDone('todo')}>Clear finished ({done})</Btn>}
      </div>
      <SharedListWarning kind="todo" />
      {!listCal('todo') ? <ListSetup kind="todo" /> : (
        <div class="form" style={{ gap: '1rem' }}>
          {members.length > 0 && (
            <div class="chips">
              <Chip color={C.todo} on={filter == null} onClick={() => setFilter(null)}>Everyone</Chip>
              {members.map(m => <Chip key={m.id} color={m.color} on={filter === m.id} onClick={() => { setFilter(m.id); setWho(m) }}>{filter !== m.id && <Dot color={m.color} />}{m.name}</Chip>)}
            </div>
          )}
          <div class="hrow">
            <input class="field" style={{ flex: 3, minWidth: '14rem' }} placeholder="Add a task…" aria-label="New task" value={text} onInput={e => setText(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && add()} />
            {members.length > 0 && <div style={{ flex: 1, minWidth: '9rem' }}><MemberSelect value={who} onChange={setWho} members={members} /></div>}
            <input class="field" type="date" style={{ flex: 1, minWidth: '9rem' }} aria-label="Due date" value={due} onInput={e => setDue(e.currentTarget.value)} />
            <Btn kind="pri" color={C.todo} disabled={!text.trim()} onClick={add}>Add</Btn>
          </div>
          <Section title="Tasks" color={C.todo}>
            {!shown.length && <Empty>Nothing to do. Add a task above.</Empty>}
            {shown.map(t => <TodoRow key={t.href} t={t} onEdit={() => setEditing(t)} />)}
          </Section>
        </div>
      )}
      {editing && <EditTodo t={editing} onClose={() => setEditing(null)} />}
    </>
  )
}

function EditTodo({ t, onClose }: { t: TaskItem; onClose: () => void }) {
  const s = useApp()
  const [text, setText] = useState(t.summary)
  const [who, setWho] = useState<Member | null>(memberOf(t) ?? null)
  const [due, setDue] = useState(t.due ?? '')
  const save = () => { editTodo(t, text.trim() || t.summary, who, due || null); onClose() }
  return (
    <Dialog title="Edit task" onClose={onClose} color={C.todo} footer={<>
      <Btn kind="danger" class="left" onClick={() => { deleteTask('todo', t); onClose() }}>Delete</Btn>
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.todo} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <label class="lbl">Task</label>
        <input class="field" value={text} onInput={e => setText(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && save()} />
        {s.house.members.length > 0 && <><label class="lbl">Who</label><MemberSelect value={who} onChange={setWho} members={s.house.members} /></>}
        <label class="lbl">Due date (optional)</label>
        <div class="hrow"><input class="field" type="date" value={due} onInput={e => setDue(e.currentTarget.value)} />{due && <Btn kind="ghost" onClick={() => setDue('')}>Clear</Btn>}</div>
      </div>
    </Dialog>
  )
}

/* ---------------------------------------------------------------- shopping */

const STORE_COLORS = ['#2d9cdb', '#f0444f', '#ff7a3d', '#8b5cf6', '#22b573', '#ec4899', '#ffc24b', '#14b8a6', '#64748b']

export function ShoppingScreen() {
  const s = useApp()
  const [storeId, setStoreId] = useState<string | null>(null)
  const [editing, setEditing] = useState<TaskItem | null>(null)
  const [editingStore, setEditingStore] = useState<Store | null>(null)
  const [addingStore, setAddingStore] = useState(false)
  const store = s.house.stores.find(x => x.id === storeId) ?? null
  const allDone = s.groceries.filter(g => g.done).length
  const ready = !!listCal('grocery')
  return (
    <>
      <div class="page-head shop-head">
        <h1>Shopping</h1>
        {ready && <div class="hrow shop-store">
          <StorePicker store={store} onSelect={st => setStoreId(st?.id ?? null)} onAdd={() => setAddingStore(true)} />
          {store && <button class="dd-btn icon" title={`Rename or remove ${store.name}`} aria-label={`Rename or remove ${store.name}`} onClick={() => setEditingStore(store)}>
            <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 20h9" /><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4Z" /></svg>
          </button>}
        </div>}
        {allDone > 0 && <Btn kind="ghost" color={C.grocery} onClick={() => clearDone('grocery')}>Clear checked ({allDone})</Btn>}
      </div>
      <SharedListWarning kind="grocery" />
      {!ready ? <ListSetup kind="grocery" /> : (
        <div class="form" style={{ gap: '1rem' }}>
          <ShoppingBody store={store} onEdit={setEditing} />
        </div>
      )}
      {editing && <EditGrocery g={editing} onClose={() => setEditing(null)} />}
      {addingStore && <StoreDialog st={null} onSaved={st => setStoreId(st.id)} onClose={() => setAddingStore(false)} />}
      {editingStore && <StoreDialog st={editingStore} onSaved={() => {}} onDeleted={() => setStoreId(null)} onClose={() => setEditingStore(null)} />}
    </>
  )
}

/** A button that opens a menu below it; closes on a click outside or Escape. `children` gets a function that closes it. */
export function DropMenu(p: { label: string; button: ComponentChildren; align?: 'left' | 'right'; border?: string; children: (close: () => void) => ComponentChildren }) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const out = (e: Event) => { if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false) }
    const esc = (e: KeyboardEvent) => { if (e.key === 'Escape') setOpen(false) }
    document.addEventListener('pointerdown', out)
    document.addEventListener('keydown', esc)
    return () => { document.removeEventListener('pointerdown', out); document.removeEventListener('keydown', esc) }
  }, [open])
  return (
    <div class="dd-wrap" ref={ref}>
      <button class="dd-btn" aria-label={p.label} aria-haspopup="menu" aria-expanded={open} onClick={() => setOpen(!open)}
        style={p.border ? { borderColor: p.border, borderWidth: '2px' } : undefined}>
        {p.button}<span class="caret" aria-hidden="true">▾</span>
      </button>
      {open && <div class={`dd-menu ${p.align === 'right' ? 'right' : ''}`} role="menu">{p.children(() => setOpen(false))}</div>}
    </div>
  )
}

/** One dropdown for all the stores, with how many things are on the list for each, and adding a store. */
function StorePicker({ store, onSelect, onAdd }: { store: Store | null; onSelect: (st: Store | null) => void; onAdd: () => void }) {
  const s = useApp()
  const open = s.groceries.filter(g => !g.done)
  const count = (st: Store | null) => st ? open.filter(g => storeOf(g)?.id === st.id).length : open.length
  const mark = (st: Store | null) => st ? <StoreIcon store={st} size={1.4} /> : <Dot color={C.grocery} size={0.75} />
  return (
    <DropMenu label="Store" border={store?.color ?? C.grocery} button={<>{mark(store)}<b>{store?.name ?? 'All stores'} · {count(store)}</b></>}>
      {close => <>
        {[null, ...s.house.stores].map(st => (
          <button key={st?.id ?? 'all'} role="menuitem" class={`dd-item ${st?.id === store?.id ? 'on' : ''}`} onClick={() => { close(); onSelect(st) }}>
            {mark(st)}<span class="grow">{st?.name ?? 'All stores'}</span><span class="n">{count(st)}</span>
          </button>
        ))}
        <hr />
        <button role="menuitem" class="dd-item act" onClick={() => { close(); onAdd() }}>+ Add a store…</button>
      </>}
    </DropMenu>
  )
}

/**
 * The Add box: type a new item, or pick something bought before. Focusing it lists past items that aren't on the list
 * (newest first); typing narrows them. Picking one adds it, and the list stays open for more.
 */
function AddItemBox({ store, text, setText, onAdd }: { store: Store | null; text: string; setText: (t: string) => void; onAdd: () => void }) {
  const s = useApp()
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!open) return
    const out = (e: Event) => { if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false) }
    document.addEventListener('pointerdown', out)
    return () => document.removeEventListener('pointerdown', out)
  }, [open])
  const onList = new Set(s.groceries.filter(g => !g.done).map(g => g.summary.toLowerCase()))
  const items = groceryAgain(s.house.groceryHistory, onList, store?.name ?? null, text)
  const typed = text.trim()
  const exact = !!typed && (items.some(g => g.text.toLowerCase() === typed.toLowerCase()) || onList.has(typed.toLowerCase()))
  const show = open && (items.length > 0 || (!!typed && !exact))
  // Keep the box focused while tapping the list, so the keyboard stays up for more.
  const keep = (e: Event) => e.preventDefault()
  return (
    <div class="dd-wrap add-box" ref={ref} style={{ flex: 3, minWidth: '14rem' }}>
      <input class="field" style={{ width: '100%' }} placeholder={store ? `Add an item for ${store.name}…` : 'Add an item…'} aria-label="New item"
        role="combobox" aria-expanded={show} aria-autocomplete="list" autoComplete="off"
        value={text} onFocus={() => setOpen(true)} onInput={e => { setText(e.currentTarget.value); setOpen(true) }}
        onKeyDown={e => { if (e.key === 'Enter') onAdd(); if (e.key === 'Escape') setOpen(false) }} />
      {show && <div class="dd-menu" role="listbox">
        {items.length > 0 && <div class="dd-head">{store ? `Add again at ${store.name}` : 'Add again'}</div>}
        {items.map(g => {
          const st = store ?? (g.store ? storeByName(s.house, g.store) ?? null : null)
          return (
            <button key={g.text} role="option" class="dd-item" onPointerDown={keep} onClick={() => { addGrocery(g.text, st); setText('') }}>
              {st ? <StoreIcon store={st} size={1.3} /> : <Dot color={C.grocery} size={0.6} />}
              <span class="grow">{g.text}</span>{!st && !store && <span class="n">Any store</span>}
            </button>
          )
        })}
        {typed && !exact && <button role="option" class="dd-item" style={{ color: C.grocery, fontWeight: 700 }} onPointerDown={keep} onClick={onAdd}>+ Add “{typed}”</button>}
      </div>}
    </div>
  )
}

function ShoppingBody({ store, onEdit }: { store: Store | null; onEdit: (t: TaskItem) => void }) {
  const s = useApp()
  const [text, setText] = useState('')
  const [qty, setQty] = useState('')
  const [addTo, setAddTo] = useState<string>(store?.id ?? '')
  useEffect(() => setAddTo(store?.id ?? ''), [store?.id])
  const target = store ?? s.house.stores.find(x => x.id === addTo) ?? null
  const add = () => { if (text.trim()) { addGrocery(text, target, qty || null); setText(''); setQty('') } }

  const open = s.groceries.filter(g => !g.done && (!store || storeOf(g)?.id === store.id))
  const done = s.groceries.filter(g => g.done && (!store || storeOf(g)?.id === store.id))
  const tint = store?.color ?? C.grocery
  const az = (a: TaskItem, b: TaskItem) => a.summary.toLowerCase().localeCompare(b.summary.toLowerCase())

  const groups = useMemo(() => {
    if (!store && s.house.stores.length) {
      // Everything, grouped by store, A–Z within each.
      const by = new Map<string | null, TaskItem[]>()
      for (const g of open) { const k = storeOf(g)?.id ?? null; by.set(k, [...(by.get(k) ?? []), g]) }
      return [...s.house.stores.map(x => x.id), null].filter(k => by.has(k)).map(k => {
        const st = s.house.stores.find(x => x.id === k) ?? null
        return { key: k ?? 'any', st, title: st?.name ?? 'Any store', color: st?.color ?? 'var(--muted)', items: by.get(k)!.sort(az) }
      })
    }
    return [{ key: 'all', st: null as Store | null, title: '', color: C.grocery, items: [...open].sort(az) }]
  }, [s.groceries, s.house, store])

  return (
    <>
      <div class="hrow shop-add">
        <AddItemBox store={store} text={text} setText={setText} onAdd={add} />
        <input class="field" style={{ flex: 1, minWidth: '6rem' }} placeholder="How many" aria-label="How many" value={qty} onInput={e => setQty(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && add()} />
        {!store && s.house.stores.length > 0 && (
          <select class="select field" style={{ flex: 1, minWidth: '9rem' }} aria-label="Store for the new item" value={addTo} onChange={e => setAddTo(e.currentTarget.value)}>
            <option value="">Any store</option>{s.house.stores.map(st => <option key={st.id} value={st.id}>{st.name}</option>)}
          </select>
        )}
        <Btn kind="pri" color={tint} disabled={!text.trim()} onClick={add}>Add</Btn>
      </div>
      <Section title={store?.name ?? 'All stores'} color={tint}>
        {!open.length && !done.length && <Empty>{store ? `Nothing to buy at ${store.name}.` : 'The list is empty.'}</Empty>}
        {groups.map(gr => (
          <div key={gr.key}>
            {gr.title && <div class="label hrow" style={{ '--c': gr.color, gap: '.45rem' }}>{gr.st && <StoreIcon store={gr.st} size={1.3} />}{gr.title}</div>}
            {gr.items.map(g => <GroceryRow key={g.href} g={g} showStore={false} onEdit={() => onEdit(g)} />)}
          </div>
        ))}
        {done.length > 0 && <>
          <div class="label" style={{ '--c': C.grocery }}>In the cart</div>
          {done.map(g => <GroceryRow key={g.href} g={g} showStore={!store} onEdit={() => onEdit(g)} />)}
        </>}
      </Section>
    </>
  )
}

function GroceryRow({ g, showStore, onEdit }: { g: TaskItem; showStore: boolean; onEdit: () => void }) {
  const st = storeOf(g)
  const c = st?.color ?? C.grocery
  return (
    <div class="row click" onClick={onEdit}>
      <span class="bar" style={{ background: c, opacity: g.done ? 0.35 : 1, alignSelf: 'center', height: '2.5rem' }} />
      <span onClick={e => e.stopPropagation()}><Check ring on={g.done} color={c} onClick={() => toggleTask('grocery', g)} label={`In the cart: ${g.summary}`} /></span>
      <div class={g.done ? 't grow done-text' : 't grow'}>{g.summary}</div>
      {g.description && <span class="qty">× {g.description}</span>}
      {showStore && st && <span class="hrow" style={{ gap: '.35rem' }}><StoreIcon store={st} size={1.3} /><span class="pill" style={{ color: st.color, background: `color-mix(in srgb, ${st.color} 14%, transparent)` }}>{st.name}</span></span>}
    </div>
  )
}

function EditGrocery({ g, onClose }: { g: TaskItem; onClose: () => void }) {
  const s = useApp()
  const [text, setText] = useState(g.summary)
  const [qty, setQty] = useState(g.description ?? '')
  const [store, setStore] = useState<Store | null>(storeOf(g) ?? null)
  const save = () => { editGrocery(g, text.trim() || g.summary, qty, store); onClose() }
  return (
    <Dialog title="Edit item" onClose={onClose} color={C.grocery} footer={<>
      <Btn kind="danger" class="left" onClick={() => { deleteTask('grocery', g); onClose() }}>Remove</Btn>
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={C.grocery} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <label class="lbl">Item</label>
        <input class="field" value={text} onInput={e => setText(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && save()} />
        <label class="lbl">How many (e.g. 2, 1 lb)</label>
        <input class="field" value={qty} onInput={e => setQty(e.currentTarget.value)} />
        {s.house.stores.length > 0 && <>
          <label class="lbl">Store</label>
          <div class="chips">
            <Chip color={C.grocery} on={!store} onClick={() => setStore(null)}>Any store</Chip>
            {s.house.stores.map(st => <Chip key={st.id} color={st.color} on={store?.id === st.id} onClick={() => setStore(st)}><StoreIcon store={st} size={1.3} dot={store?.id === st.id ? '#fff' : undefined} />{st.name}</Chip>)}
          </div>
        </>}
      </div>
    </Dialog>
  )
}

function StoreDialog({ st, onSaved, onDeleted, onClose }: { st: Store | null; onSaved: (s: Store) => void; onDeleted?: () => void; onClose: () => void }) {
  const s = useApp()
  const [id] = useState(st?.id ?? newId())
  const [name, setName] = useState(st?.name ?? '')
  const [color, setColor] = useState(st?.color ?? STORE_COLORS[s.house.stores.length % STORE_COLORS.length])
  const [website, setWebsite] = useState(st?.website ?? '')
  const [icon, setIcon] = useState<string | null>(st?.icon ?? null)
  const [fetching, setFetching] = useState(false)
  const [icColor, setIcColor] = useState<string | null>(null)
  const [confirm, setConfirm] = useState(false)
  const draft: Store = { id, name: name || '?', color, website: website.trim() || null, icon }
  useEffect(() => {
    let live = true
    setIcColor(null)
    if (icon) iconColor(draft).then(c => { if (live) setIcColor(c) })
    return () => { live = false }
  }, [icon])
  const getIcon = async () => {
    if (fetching || !website.trim()) return
    setFetching(true)
    const got = await fetchStoreIcon(draft, website)
    if (got) setIcon(got.icon)
    setFetching(false)
  }
  const save = () => { const saved = { ...draft, name: name.trim() }; saveStore(saved); onSaved(saved); onClose() }
  return (
    <Dialog title={st ? 'Edit store' : 'Add a store'} onClose={onClose} color={color} footer={<>
      {st && <Btn kind="danger" class="left" onClick={() => setConfirm(true)}>Remove</Btn>}
      <Btn onClick={onClose}>Cancel</Btn><Btn kind="pri" color={color} disabled={!name.trim()} onClick={save}>Save</Btn>
    </>}>
      <div class="form">
        <input class="field" placeholder="Store name" aria-label="Store name" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
        <label class="lbl">Color</label>
        <ColorPicker value={color} onChange={setColor} options={STORE_COLORS} />
        {icColor && (
          <div class="hrow">
            <span class="swatch" style={{ background: icColor, width: '2rem', height: '2rem', borderColor: icColor.toLowerCase() === color.toLowerCase() ? 'var(--text)' : 'transparent' }} />
            <Btn kind="ghost" color={icColor} onClick={() => setColor(icColor)}>{icColor.toLowerCase() === color.toLowerCase() ? "Using the icon's color" : "Use the icon's color"}</Btn>
          </div>
        )}
        <label class="lbl">Icon (optional)</label>
        <div class="hrow" style={{ flexWrap: 'nowrap' }}>
          <span style={{ width: '3.2rem', display: 'grid', placeItems: 'center' }}><StoreIcon store={draft} size={3} /></span>
          <input class="field" placeholder="Store website, e.g. aldi.us" aria-label="Store website" value={website} onInput={e => setWebsite(e.currentTarget.value)} onKeyDown={e => e.key === 'Enter' && getIcon()} />
        </div>
        <div class="hrow">
          <Btn onClick={getIcon} disabled={fetching || !website.trim()}>{fetching ? 'Getting icon…' : 'Get icon from website'}</Btn>
          {icon && <Btn kind="ghost" color="var(--muted)" onClick={() => setIcon(null)}>Remove icon</Btn>}
        </div>
        {st && <div style={{ color: 'var(--faint)', fontSize: '.85rem' }}>Removing a store keeps its items on the list as "Any store".</div>}
      </div>
      {confirm && st && <Confirm title={`Remove ${st.name}?`} text={`${st.name}'s items stay on the list as "Any store".`} ok="Remove"
        onOk={() => { deleteStore(st); onDeleted?.(); onClose() }} onClose={() => setConfirm(false)} />}
    </Dialog>
  )
}
