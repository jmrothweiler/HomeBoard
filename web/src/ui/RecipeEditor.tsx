import { useEffect, useState } from 'preact/hooks'
import { recipeForEditing, saveRecipe } from '../app'
import type { O, RecipeDraft } from '../core/cookbook'
import { Btn, C, Dialog, Empty } from './common'

const EMPTY: RecipeDraft = { name: '', description: '', category: '', keywords: '', servings: '', prepMinutes: null, cookMinutes: null, ingredients: [], steps: [], image: '', url: '' }
const lines = (s: string) => s.split('\n').map(x => x.trim()).filter(Boolean)
const num = (s: string) => { const n = parseInt(s, 10); return Number.isFinite(n) && n > 0 ? n : null }

/** Add a recipe (id null) or change one; saved in Nextcloud Cookbook. onSaved gets the recipe's id. */
export function RecipeEditor({ id, onClose, onSaved }: { id: string | null; onClose: () => void; onSaved?: (id: string) => void }) {
  const [raw, setRaw] = useState<O | null>(null)
  const [loaded, setLoaded] = useState(id == null)
  const [problem, setProblem] = useState<string | null>(null)
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  const [category, setCategory] = useState('')
  const [keywords, setKeywords] = useState('')
  const [servings, setServings] = useState('')
  const [prep, setPrep] = useState('')
  const [cook, setCook] = useState('')
  const [ingredients, setIngredients] = useState('')
  const [steps, setSteps] = useState('')
  const [image, setImage] = useState('')
  const [url, setUrl] = useState('')
  const [saving, setSaving] = useState(false)
  const fill = (d: RecipeDraft) => {
    setName(d.name); setDescription(d.description); setCategory(d.category); setKeywords(d.keywords); setServings(d.servings)
    setPrep(d.prepMinutes ? String(d.prepMinutes) : ''); setCook(d.cookMinutes ? String(d.cookMinutes) : '')
    setIngredients(d.ingredients.join('\n')); setSteps(d.steps.join('\n')); setImage(d.image); setUrl(d.url)
  }
  useEffect(() => {
    if (id == null) { fill(EMPTY); return }
    recipeForEditing(id).then(({ raw, draft }) => { setRaw(raw); fill(draft); setLoaded(true) }).catch(e => setProblem((e as Error).message))
  }, [id])
  const ok = loaded && name.trim() && !saving
  const save = async () => {
    if (!ok) return
    setSaving(true)
    const saved = await saveRecipe(id, raw, {
      name, description, category, keywords, servings, prepMinutes: num(prep), cookMinutes: num(cook),
      ingredients: lines(ingredients), steps: lines(steps), image, url,
    })
    setSaving(false)
    if (saved) { onSaved?.(saved); onClose() }
  }
  const sub = { fontSize: '.8rem', color: 'var(--muted)' }
  const digits = (set: (v: string) => void) => (e: Event) => set((e.currentTarget as HTMLInputElement).value.replace(/\D/g, '').slice(0, 4))
  return (
    <Dialog title={id ? 'Edit recipe' : 'New recipe'} onClose={onClose} color={C.meal} wide footer={<>
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.meal} disabled={!ok} onClick={save}>{saving ? 'Saving…' : 'Save'}</Btn>
    </>}>
      {problem ? <p style={{ color: 'var(--bad)' }}>{problem}</p> : !loaded ? <Empty>Loading…</Empty> : (
        <div class="form">
          <input class="field" placeholder="Recipe name" aria-label="Recipe name" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus />
          <input class="field" placeholder="Short description (optional)" aria-label="Description" value={description} onInput={e => setDescription(e.currentTarget.value)} />
          <div class="formgrid two">
            <label><span class="lbl" style={sub}>Category</span><input class="field" placeholder="e.g. Dinner" aria-label="Category" value={category} onInput={e => setCategory(e.currentTarget.value)} /></label>
            <label><span class="lbl" style={sub}>Keywords</span><input class="field" placeholder="e.g. tacos, quick" aria-label="Keywords" value={keywords} onInput={e => setKeywords(e.currentTarget.value)} /></label>
          </div>
          <div class="formgrid three">
            <label><span class="lbl" style={sub}>Serves</span><input class="field" inputMode="numeric" aria-label="Serves" value={servings} onInput={digits(setServings)} /></label>
            <label><span class="lbl" style={sub}>Prep (min)</span><input class="field" inputMode="numeric" aria-label="Prep minutes" value={prep} onInput={digits(setPrep)} /></label>
            <label><span class="lbl" style={sub}>Cook (min)</span><input class="field" inputMode="numeric" aria-label="Cook minutes" value={cook} onInput={digits(setCook)} /></label>
          </div>
          <label><span class="lbl" style={sub}>Ingredients — one per line</span>
            <textarea class="field" rows={6} aria-label="Ingredients" placeholder={'1 lb chicken thighs\n8 tortillas'} value={ingredients} onInput={e => setIngredients(e.currentTarget.value)} /></label>
          <label><span class="lbl" style={sub}>Steps — one per line</span>
            <textarea class="field" rows={5} aria-label="Steps" value={steps} onInput={e => setSteps(e.currentTarget.value)} /></label>
          <div class="formgrid two">
            <label><span class="lbl" style={sub}>Picture link (optional)</span><input class="field" type="url" placeholder="https://…" aria-label="Picture link" value={image} onInput={e => setImage(e.currentTarget.value)} /></label>
            <label><span class="lbl" style={sub}>Recipe website (optional)</span><input class="field" type="url" placeholder="https://" aria-label="Recipe website" value={url} onInput={e => setUrl(e.currentTarget.value)} /></label>
          </div>
          <div style={{ color: 'var(--faint)', fontSize: '.82rem' }}>Saved in Nextcloud Cookbook.</div>
        </div>
      )}
    </Dialog>
  )
}
