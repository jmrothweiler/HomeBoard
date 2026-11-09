import { useEffect, useMemo, useState } from 'preact/hooks'
import {
  addIngredients, chooseMealsCalendar, createMealsCalendar, deleteRecipe, dinnersOn, importRecipe, ingredientOnList, loadRecipes, mealsCal, recipe,
  recipeImage, removeDinner, showMealsWeek, planDinner, useApp, weekIngredientsNeeded,
} from '../app'
import { addDays, dayOfMonth, dayShort, monthShort, shortDate, today, ymd, type LocalDate } from '../core/dates'
import { hasEvents, type CalEvent } from '../core/dav'
import { Ingredients, type Ingredient, type Recipe, type RecipeStub } from '../core/cookbook'
import type { Store } from '../core/house'
import { Btn, C, Confirm, Dialog, Dot, Empty, Section, Seg, StoreIcon } from './common'
import { RecipeEditor } from './RecipeEditor'

export function RecipePhoto({ id, title, full = false, radius = 0, height }: { id: string | null; title: string; full?: boolean; radius?: number; height?: string }) {
  const [bad, setBad] = useState(false)
  useEffect(() => setBad(false), [id])
  const style = { borderRadius: radius + 'px', ...(height ? { aspectRatio: 'auto', height } : {}) }
  if (!id || bad) return <div class="photo ph" style={style} aria-label={title}>🍽️</div>
  return <img class="photo" src={recipeImage(id, full)} alt={title} style={style} loading="lazy" onError={() => setBad(true)} />
}

export function MealsScreen() {
  const s = useApp()
  const [mode, setMode] = useState<'plan' | 'recipes'>('plan')
  const [openId, setOpenId] = useState<string | null>(null)
  const [plan, setPlan] = useState<{ day: LocalDate; preset: RecipeStub | null } | null>(null)
  const [dinner, setDinner] = useState<CalEvent | null>(null)
  const [importing, setImporting] = useState(false)
  const [weekList, setWeekList] = useState(false)
  const [newRecipe, setNewRecipe] = useState(false)
  useEffect(() => { loadRecipes() }, [])

  if (openId) return <>
    <RecipeDetail id={openId} onBack={() => setOpenId(null)} onPlan={r => setPlan({ day: today(), preset: r })} />
    {plan && <PlanDinner day={plan.day} preset={plan.preset} onClose={() => setPlan(null)} />}
  </>

  const ws = s.mealsWeekStart
  const we = addDays(ws, 6)
  const planned = s.mealEvents.filter(e => e.recipeId).length
  return (
    <>
      <div class="page-head">
        <h1>{mode === 'recipes' ? 'Recipes' : `Dinners · ${monthShort(ws)} ${dayOfMonth(ws)} – ${ws.slice(0, 7) === we.slice(0, 7) ? '' : monthShort(we) + ' '}${dayOfMonth(we)}`}</h1>
        <Seg value={mode} options={[['plan', 'Dinner plan'], ['recipes', 'Recipes']]} onChange={setMode} />
        {mode === 'recipes' ? <>
          <Btn color={C.meal} onClick={() => setImporting(true)}>+ Add from website</Btn>
          <Btn kind="pri" color={C.meal} onClick={() => setNewRecipe(true)}>+ New recipe</Btn>
        </> : <>
          <Btn onClick={() => showMealsWeek(addDays(ws, -7))} title="Previous week">‹</Btn>
          <Btn onClick={() => showMealsWeek(today())}>This week</Btn>
          <Btn onClick={() => showMealsWeek(addDays(ws, 7))} title="Next week">›</Btn>
        </>}
      </div>
      {mode === 'recipes' ? <RecipeBrowser onOpen={r => setOpenId(r.id)} />
        : !mealsCal() ? <MealsSetup /> : <>
          <div class="mealweek">
            {Array.from({ length: 7 }, (_, i) => addDays(ws, i)).map(d => {
              const dinners = dinnersOn(d)
              const isToday = d === today()
              return (
                <div key={d} class={isToday ? 'mday today' : 'mday'} style={d < today() ? { opacity: 0.6 } : undefined}>
                  <header><span>{isToday ? 'Today' : dayShort(d)}</span><b>{dayOfMonth(d)}</b></header>
                  {dinners.map(e => <DinnerCard key={e.uid} e={e} onClick={() => setDinner(e)} />)}
                  <div class="add"><Btn sm kind={dinners.length ? 'ghost' : undefined} color={C.meal} onClick={() => setPlan({ day: d, preset: null })}>+ {dinners.length ? 'Add' : 'Plan dinner'}</Btn></div>
                </div>
              )
            })}
          </div>
          {planned > 0 && (
            <div class="hrow" style={{ marginTop: '1rem' }}>
              <Btn kind="pri" color={C.grocery} onClick={() => setWeekList(true)}>Add this week's ingredients to Shopping</Btn>
              <span style={{ color: 'var(--muted)', fontSize: '.9rem' }}>{planned} dinner{planned === 1 ? '' : 's'} with recipes</span>
            </div>
          )}
        </>}
      {plan && <PlanDinner day={plan.day} preset={plan.preset} onClose={() => setPlan(null)} />}
      {newRecipe && <RecipeEditor id={null} onClose={() => setNewRecipe(false)} onSaved={rid => { setMode('recipes'); setOpenId(rid) }} />}
      {dinner && <DinnerDialog e={dinner} onOpenRecipe={id => { setDinner(null); setOpenId(id) }} onClose={() => setDinner(null)} />}
      {importing && <ImportDialog onImported={id => setOpenId(id)} onClose={() => setImporting(false)} />}
      {weekList && <WeekIngredients onClose={() => setWeekList(false)} />}
    </>
  )
}

function DinnerCard({ e, onClick }: { e: CalEvent; onClick: () => void }) {
  const s = useApp()
  const r = e.recipeId ? s.recipeCache[e.recipeId] : null
  useEffect(() => { if (e.recipeId && !r) recipe(e.recipeId).catch(() => {}) }, [e.recipeId])
  return (
    <div class="dish" onClick={onClick}>
      <RecipePhoto id={e.recipeId} title={e.title} radius={10} />
      <p>{e.title}</p>
      {r?.minutes ? <div class="s">⏱ {r.minutes} min</div> : !e.recipeId && <div class="s" style={{ color: 'var(--faint)' }}>No recipe</div>}
    </div>
  )
}

function MealsSetup() {
  const s = useApp()
  const cals = s.calendars.filter(c => hasEvents(c) && !c.readOnly)
  return (
    <Section title="Set up the dinner plan" color={C.meal}>
      <p style={{ color: 'var(--muted)' }}>Planned dinners are saved as events in a Nextcloud calendar, so they also show up in everyone's phone calendar.</p>
      {cals.map(c => (
        <div key={c.href} class="row click" onClick={() => chooseMealsCalendar(c)}>
          <Dot color={c.color ?? 'var(--neutral)'} /><div class="t grow">{c.name}</div><span style={{ color: 'var(--meal)', fontWeight: 600 }}>Use</span>
        </div>
      ))}
      <div style={{ margin: '.8rem 0' }}><Btn kind="pri" color={C.meal} onClick={createMealsCalendar}>Create a "Meals" calendar</Btn></div>
      <p style={{ color: 'var(--faint)', fontSize: '.88rem' }}>Family members: share the Meals calendar with them in Nextcloud so their devices see the same plan.</p>
    </Section>
  )
}

function DinnerDialog({ e, onOpenRecipe, onClose }: { e: CalEvent; onOpenRecipe: (id: string) => void; onClose: () => void }) {
  return (
    <Dialog title={e.title} onClose={onClose} color={C.meal} footer={<>
      <Btn kind="danger" class="left" onClick={() => { removeDinner(e); onClose() }}>Remove from plan</Btn>
      {e.recipeId && <Btn kind="pri" color={C.meal} onClick={() => onOpenRecipe(e.recipeId!)}>Open recipe</Btn>}
      <Btn onClick={onClose}>Close</Btn>
    </>}>
      <div style={{ color: 'var(--muted)', marginBottom: '.8rem' }}>Dinner · {shortDate(ymd(e.start))}</div>
      <div style={{ maxWidth: '22rem' }}><RecipePhoto id={e.recipeId} title={e.title} radius={12} full /></div>
    </Dialog>
  )
}

function PlanDinner({ day: initial, preset, onClose }: { day: LocalDate; preset: RecipeStub | null; onClose: () => void }) {
  const s = useApp()
  const [day, setDay] = useState(initial)
  const [query, setQuery] = useState('')
  const [picked, setPicked] = useState<RecipeStub | null>(preset)
  const [text, setText] = useState('')
  const list = s.recipes.filter(r => !query || r.name.toLowerCase().includes(query.toLowerCase()) || r.keywords.some(k => k.toLowerCase().includes(query.toLowerCase())))
  const ok = !!picked || !!text.trim()
  return (
    <Dialog title="Plan dinner" onClose={onClose} color={C.meal} footer={<><Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.meal} disabled={!ok || !mealsCal()} onClick={() => { planDinner(day, picked, text); onClose() }}>Save</Btn></>}>
      <div class="form">
        {!mealsCal() && <p style={{ color: 'var(--bad)', margin: 0 }}>Set up a Meals calendar first (Meals → This week).</p>}
        <input class="field" type="date" aria-label="Day" value={day} onInput={e => setDay(e.currentTarget.value)} />
        {s.recipes.length > 0 && <>
          <input class="field" placeholder="Search recipes" aria-label="Search recipes" value={query} onInput={e => setQuery(e.currentTarget.value)} />
          <div style={{ maxHeight: '15rem', overflowY: 'auto', border: '1px solid var(--line)', borderRadius: '12px', padding: '0 .8rem' }}>
            {list.map(r => (
              <div key={r.id} class="row click" style={{ minHeight: '3rem' }} onClick={() => { setPicked(r); setText('') }}>
                <div style={{ width: '3.4rem', flex: 'none' }}><RecipePhoto id={r.id} title={r.name} radius={6} /></div>
                <div class="grow">{r.name}{r.category && <div class="s">{r.category}</div>}</div>
                {picked?.id === r.id && <b style={{ color: 'var(--meal)' }}>✓</b>}
              </div>
            ))}
            {!list.length && <Empty>No recipes match.</Empty>}
          </div>
        </>}
        <input class="field" placeholder="…or type a dinner (e.g. Leftovers, Eat out)" aria-label="Dinner" value={text}
          onInput={e => { setText(e.currentTarget.value); if (e.currentTarget.value.trim()) setPicked(null) }} />
      </div>
    </Dialog>
  )
}

function RecipeBrowser({ onOpen }: { onOpen: (r: RecipeStub) => void }) {
  const s = useApp()
  const [query, setQuery] = useState('')
  const [cat, setCat] = useState<string | null>(null)
  if (s.cookbookProblem) return (
    <Section title="Cookbook" color={C.meal}>
      <p style={{ color: 'var(--bad)' }}>{s.cookbookProblem}</p>
      <p style={{ color: 'var(--muted)' }}>Cookbook is a free Nextcloud app. Once it's on, add recipes here with "Add from website" or in Nextcloud.</p>
      <Btn kind="ghost" color={C.meal} onClick={() => loadRecipes(true)}>Try again</Btn>
    </Section>
  )
  const cats = Array.from(new Set(s.recipes.map(r => r.category).filter(Boolean) as string[])).sort()
  const q = query.toLowerCase()
  const list = s.recipes.filter(r => (!cat || r.category === cat) && (!q || r.name.toLowerCase().includes(q) || r.keywords.some(k => k.toLowerCase().includes(q))))
  return (
    <div class="form" style={{ gap: '1rem' }}>
      <div class="hrow">
        <input class="field" placeholder="Search recipes…" aria-label="Search recipes" value={query} onInput={e => setQuery(e.currentTarget.value)} />
        {cats.length > 1 && <select class="select field" style={{ maxWidth: '14rem' }} aria-label="Category" value={cat ?? ''} onChange={e => setCat(e.currentTarget.value || null)}>
          <option value="">All categories</option>{cats.map(c => <option key={c}>{c}</option>)}</select>}
      </div>
      {!s.recipesLoaded ? <Empty>Loading recipes…</Empty> : !s.recipes.length ? <Empty>No recipes yet. Add one from a website.</Empty> : (
        <div class="recipes">
          {list.map(r => (
            <button key={r.id} class="rcard" onClick={() => onOpen(r)}>
              <RecipePhoto id={r.id} title={r.name} />
              <div class="rn">{r.name}{(r.category || r.keywords.length > 0) && <small>{[r.category, ...r.keywords.slice(0, 2)].filter(Boolean).join(' · ')}</small>}</div>
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

function ImportDialog({ onImported, onClose }: { onImported: (id: string) => void; onClose: () => void }) {
  const [url, setUrl] = useState('')
  const [busy, setBusy] = useState(false)
  const go = async () => {
    setBusy(true)
    const id = await importRecipe(url)
    setBusy(false)
    if (id) onImported(id)
    onClose()
  }
  return (
    <Dialog title="Add a recipe from a website" onClose={onClose} color={C.meal} footer={<><Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.meal} disabled={!/^https?:\/\//.test(url.trim()) || busy} onClick={go}>{busy ? 'Adding…' : 'Add'}</Btn></>}>
      <p style={{ color: 'var(--muted)', marginTop: 0 }}>Paste the address of a recipe page. Cookbook reads the ingredients, steps and photo from it.</p>
      <input class="field" placeholder="https://…" aria-label="Recipe address" value={url} onInput={e => setUrl(e.currentTarget.value)} autoFocus />
    </Dialog>
  )
}

function IngredientPicker({ items, onAdded }: { items: Ingredient[]; onAdded?: () => void }) {
  const s = useApp()
  const [checked, setChecked] = useState<boolean[]>(() => items.map(i => !ingredientOnList(i)))
  const [storeId, setStoreId] = useState('')
  useEffect(() => setChecked(items.map(i => !ingredientOnList(i))), [items])
  const store: Store | null = s.house.stores.find(x => x.id === storeId) ?? null
  const n = checked.filter(Boolean).length
  return (
    <>
      {items.map((ing, i) => {
        const onList = ingredientOnList(ing)
        return (
          <label key={i} class="row click" style={{ minHeight: '2.8rem' }}>
            <input type="checkbox" checked={checked[i]} onChange={() => setChecked(c => c.map((v, j) => (j === i ? !v : v)))} style={{ width: '1.2rem', height: '1.2rem', accentColor: 'var(--grocery)' }} />
            <span style={{ width: '6rem', color: 'var(--muted)', fontSize: '.92rem', flex: 'none' }}>{ing.amount ?? ''}</span>
            <span class="grow" style={{ color: checked[i] ? 'var(--text)' : 'var(--faint)' }}>{ing.item}</span>
            {onList && <span class="pill" style={{ color: 'var(--grocery)', background: 'color-mix(in srgb, var(--grocery) 14%, transparent)' }}>ON LIST</span>}
          </label>
        )
      })}
      <div class="hrow" style={{ marginTop: '.8rem' }}>
        {s.house.stores.length > 0 && <select class="select field" style={{ maxWidth: '12rem' }} aria-label="Store" value={storeId} onChange={e => setStoreId(e.currentTarget.value)}>
          <option value="">Any store</option>{s.house.stores.map(st => <option key={st.id} value={st.id}>{st.name}</option>)}</select>}
        {store && <StoreIcon store={store} />}
        <Btn kind="pri" color={C.grocery} disabled={!n} onClick={async () => { await addIngredients(items.filter((_, i) => checked[i]), store); onAdded?.() }}>
          {n ? `Add ${n} to Shopping` : 'Nothing selected'}
        </Btn>
      </div>
    </>
  )
}

function RecipeDetail({ id, onBack, onPlan }: { id: string; onBack: () => void; onPlan: (r: RecipeStub) => void }) {
  const s = useApp()
  const [problem, setProblem] = useState<string | null>(null)
  const [editing, setEditing] = useState(false)
  const [confirmDelete, setConfirmDelete] = useState(false)
  const r: Recipe | undefined = s.recipeCache[id]
  useEffect(() => { if (!r) recipe(id).catch(e => setProblem((e as Error).message)) }, [id, r])
  const parsed = useMemo(() => (r ? r.ingredients.map(Ingredients.parse) : []), [r])
  return (
    <>
      <div class="page-head">
        <Btn onClick={onBack}>‹ Recipes</Btn>
        <h1>{r?.name ?? s.recipes.find(x => x.id === id)?.name ?? 'Recipe'}</h1>
        {r?.minutes && <span style={{ color: 'var(--muted)' }}>⏱ {r.minutes} min</span>}
        {r && <Btn kind="danger" onClick={() => setConfirmDelete(true)}>Delete</Btn>}
        {r && <Btn onClick={() => setEditing(true)}>Edit</Btn>}
        {r && <Btn kind="pri" color={C.meal} onClick={() => onPlan({ id: r.id, name: r.name, category: r.category, keywords: r.keywords })}>Plan this dinner</Btn>}
      </div>
      {editing && <RecipeEditor id={id} onClose={() => setEditing(false)} />}
      {confirmDelete && r && <Confirm title={`Delete ${r.name}?`} text="It will be removed from Nextcloud Cookbook. Dinners already planned keep their name." ok="Delete"
        onOk={async () => { setConfirmDelete(false); await deleteRecipe(id); onBack() }} onClose={() => setConfirmDelete(false)} />}
      {problem && <p style={{ color: 'var(--bad)' }}>{problem}</p>}
      {!r ? !problem && <Empty>Loading…</Empty> : (
        <div class="grid2" style={{ '--cols': '1fr 1fr' }}>
          <Section title="Ingredients" color={C.grocery} action={r.servings && <span style={{ color: 'var(--muted)' }}>Serves {r.servings}</span>}>
            {!parsed.length ? <Empty>This recipe has no ingredient list.</Empty> : <IngredientPicker items={parsed} />}
          </Section>
          <div class="col">
            <RecipePhoto id={r.id} title={r.name} full radius={16} />
            <Section title="Steps" color={C.meal}>
              {!r.steps.length ? <Empty>No steps written down.</Empty> : <ol class="steps">{r.steps.map((x, i) => <li key={i}>{x}</li>)}</ol>}
              {r.url && <div style={{ color: 'var(--faint)', fontSize: '.85rem' }}>From <a href={r.url} target="_blank" rel="noopener noreferrer">{r.url}</a></div>}
            </Section>
          </div>
        </div>
      )}
    </>
  )
}

function WeekIngredients({ onClose }: { onClose: () => void }) {
  const [items, setItems] = useState<Ingredient[] | null>(null)
  useEffect(() => { weekIngredientsNeeded().then(setItems).catch(() => setItems([])) }, [])
  return (
    <Dialog title="This week's ingredients" onClose={onClose} color={C.grocery} footer={<Btn onClick={onClose}>Close</Btn>}>
      {items == null ? <Empty>Gathering ingredients…</Empty> : !items.length ? <p>Everything for this week's dinners is already on the shopping list.</p> : <>
        <p style={{ color: 'var(--muted)', marginTop: 0 }}>Not on the shopping list yet. Untick anything you already have.</p>
        <IngredientPicker items={items} onAdded={onClose} />
      </>}
    </Dialog>
  )
}
