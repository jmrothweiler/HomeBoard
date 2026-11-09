/* Client for the Nextcloud Cookbook app, plus ingredient parsing (port of Cookbook.kt). */
import { DavError, enc, type Http } from './dav'
import { ICal } from './ical'

export interface RecipeStub { id: string; name: string; category: string | null; keywords: string[] }
export interface Recipe {
  id: string; name: string; ingredients: string[]; steps: string[]; minutes: number | null
  servings: string | null; category: string | null; keywords: string[]; url: string | null
}

export type O = Record<string, unknown>
const obj = (v: unknown): O => (v && typeof v === 'object' && !Array.isArray(v) ? v as O : {})
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
const str = (o: O, k: string) => (typeof o[k] === 'string' ? o[k] as string : null)
const idString = (v: unknown) => (typeof v === 'number' ? String(Math.trunc(v)) : typeof v === 'string' ? v : null)
const strings = (v: unknown): string[] =>
  typeof v === 'string' ? v.split(',').map(s => s.trim()).filter(Boolean)
    : arr(v).filter((x): x is string => typeof x === 'string').map(s => s.trim()).filter(Boolean)
const isoMinutes = (s: string) => { const ms = ICal.duration(s.trim()); return ms == null ? null : Math.trunc(ms / 60000) }

export class Cookbook {
  readonly api: string
  constructor(private http: Http, prefix: string) { this.api = `${prefix}/index.php/apps/cookbook/api/v1` }

  private async get(path: string, what: string): Promise<string> {
    const r = await this.http.execute('GET', this.api + path, { Accept: 'application/json' })
    if (r.code >= 200 && r.code < 300) return r.body
    if (r.code === 401) throw new DavError(`Nextcloud rejected the sign-in while ${what}.`, 401)
    if (r.code === 404) throw new DavError("The Cookbook app isn't installed or turned on in Nextcloud. An admin can add it under Apps → search \"Cookbook\".", 404)
    throw new DavError(`Cookbook answered ${r.code} while ${what}.`, r.code)
  }

  async list(): Promise<RecipeStub[]> { return parseRecipeList(await this.get('/recipes', 'loading recipes')) }
  async recipe(id: string): Promise<Recipe> { return parseRecipe(id, await this.get(`/recipes/${enc(id)}`, 'loading a recipe')) }
  imageUrl(id: string, full = false) { return `${this.api}/recipes/${enc(id)}/image?size=${full ? 'full' : 'thumb'}` }

  /** The recipe as Cookbook stores it, for editing. */
  async raw(id: string): Promise<O> { return obj(JSON.parse(await this.get(`/recipes/${enc(id)}`, 'loading a recipe'))) }

  /** Saves a recipe: a new one (id null) or changes to one. Returns its id. */
  async save(id: string | null, recipe: O): Promise<string> {
    const r = await this.http.execute(id ? 'PUT' : 'POST', id ? `${this.api}/recipes/${enc(id)}` : `${this.api}/recipes`,
      { Accept: 'application/json' }, JSON.stringify(id ? { ...recipe, id } : recipe), 'application/json')
    if (r.code === 409) throw new DavError('There is already a recipe with that name.', 409)
    if (r.code === 404) throw new DavError(id ? 'That recipe is no longer in your cookbook.' : "The Cookbook app isn't installed in Nextcloud.", 404)
    if (r.code < 200 || r.code >= 300) {
      let msg: string | null = null
      try { msg = str(obj(JSON.parse(r.body)), 'msg') } catch { /* not JSON */ }
      throw new DavError(`Couldn't save the recipe${msg ? ': ' + msg : '.'}`, r.code)
    }
    let v: unknown = null
    try { v = JSON.parse(r.body) } catch { /* plain text */ }
    return idString(v) ?? idString(obj(v).id) ?? id ?? r.body.trim()
  }

  async delete(id: string): Promise<void> {
    const r = await this.http.execute('DELETE', `${this.api}/recipes/${enc(id)}`, { Accept: 'application/json' })
    if (r.code !== 404 && (r.code < 200 || r.code >= 300)) throw new DavError(`Couldn't delete the recipe (${r.code}).`, r.code)
  }

  /** Asks Cookbook to import a recipe from a website. Returns the new recipe's id. */
  async import(url: string): Promise<string> {
    const r = await this.http.execute('POST', `${this.api}/import`, { Accept: 'application/json' }, JSON.stringify({ url: url.trim() }), 'application/json')
    if (r.code === 409) throw new DavError('That recipe is already in your cookbook.', 409)
    if (r.code === 404) throw new DavError("The Cookbook app isn't installed in Nextcloud.", 404)
    if (r.code < 200 || r.code >= 300) {
      let msg: string | null = null
      try { msg = str(obj(JSON.parse(r.body)), 'msg') } catch { /* not JSON */ }
      throw new DavError(`Couldn't import that page${msg ? ': ' + msg : '.'}`, r.code)
    }
    let o: O = {}
    try { o = obj(JSON.parse(r.body)) } catch { /* ignore */ }
    return idString(o.id ?? o.recipe_id) ?? ''
  }
}

/** What the recipe editor works with. Times are minutes; ingredients and steps are one per line. */
export interface RecipeDraft {
  name: string; description: string; category: string; keywords: string; servings: string
  prepMinutes: number | null; cookMinutes: number | null; ingredients: string[]; steps: string[]
  image: string; url: string
}

const minutesIso = (m: number | null) => (m && m > 0 ? `PT${Math.floor(m / 60)}H${m % 60}M0S` : '')

/** The editor's view of a recipe as Cookbook stores it. */
export function draftFrom(o: O): RecipeDraft {
  const r = parseRecipe(idString(o.id) ?? '', JSON.stringify(o))
  const mins = (k: string) => { const v = str(o, k); const n = v ? isoMinutes(v) : null; return n && n > 0 ? n : null }
  const img = str(o, 'image')
  return {
    name: str(o, 'name') ?? '', description: str(o, 'description') ?? '', category: r.category ?? '', keywords: r.keywords.join(', '),
    servings: r.servings ?? '', prepMinutes: mins('prepTime'), cookMinutes: mins('cookTime'), ingredients: r.ingredients, steps: r.steps,
    // Cookbook may hand back its own image path; only a web address is something to show and keep.
    image: img && /^https?:\/\//i.test(img) ? img : '', url: r.url ?? '',
  }
}

/** Puts the editor's fields into a Cookbook recipe, keeping anything else it has (nutrition, tools, dates). */
export function applyDraft(o: O, d: RecipeDraft): O {
  const out: O = { ...o }
  const yieldN = parseInt(d.servings, 10)
  out.name = d.name.trim()
  out.description = d.description.trim()
  out.recipeCategory = d.category.trim()
  out.keywords = d.keywords.split(',').map(k => k.trim()).filter(Boolean).join(',')
  out.recipeYield = Number.isFinite(yieldN) && yieldN > 0 ? yieldN : 1
  out.prepTime = minutesIso(d.prepMinutes)
  out.cookTime = minutesIso(d.cookMinutes)
  out.totalTime = minutesIso((d.prepMinutes ?? 0) + (d.cookMinutes ?? 0))
  out.recipeIngredient = d.ingredients.map(x => x.trim()).filter(Boolean)
  out.recipeInstructions = d.steps.map(x => x.trim()).filter(Boolean)
  if (d.image.trim()) out.image = d.image.trim()
  out.url = d.url.trim()
  if (!out['@context']) out['@context'] = 'http://schema.org'
  if (!out['@type']) out['@type'] = 'Recipe'
  return out
}

export function parseRecipeList(json: string): RecipeStub[] {
  return arr(JSON.parse(json)).map(obj).flatMap(o => {
    const id = idString(o.recipe_id ?? o.id)
    return id ? [{ id, name: str(o, 'name') ?? 'Recipe', category: str(o, 'category')?.trim() || null, keywords: strings(o.keywords) }] : []
  }).sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
}

export function parseRecipe(id: string, json: string): Recipe {
  const o = obj(JSON.parse(json))
  const ins = o.recipeInstructions
  let steps: string[] = []
  if (typeof ins === 'string') steps = ins.split('\n')
  else if (Array.isArray(ins)) steps = ins.flatMap(s => {
    if (typeof s === 'string') return [s]
    if (s && typeof s === 'object') {
      const m = s as O
      const t = str(m, 'text')
      return t != null ? [t] : arr(m.itemListElement).map(obj).map(x => str(x, 'text')).filter((x): x is string => x != null)
    }
    return []
  })
  steps = steps.map(s => s.trim()).filter(Boolean)
  let minutes: number | null = null
  const total = str(o, 'totalTime')
  const t = total ? isoMinutes(total) : null
  if (t && t > 0) minutes = t
  else {
    const p = (str(o, 'prepTime') && isoMinutes(str(o, 'prepTime')!)) || 0
    const c = (str(o, 'cookTime') && isoMinutes(str(o, 'cookTime')!)) || 0
    minutes = p + c > 0 ? p + c : null
  }
  const y = o.recipeYield
  return {
    id: idString(o.id) ?? id,
    name: str(o, 'name') ?? 'Recipe',
    ingredients: arr(o.recipeIngredient).filter((x): x is string => typeof x === 'string').map(s => s.trim()).filter(Boolean),
    steps, minutes,
    servings: typeof y === 'number' ? String(Math.trunc(y)) : typeof y === 'string' && y.trim() ? y : null,
    category: str(o, 'recipeCategory')?.trim() || null,
    keywords: strings(o.keywords),
    url: str(o, 'url')?.trim() || null,
  }
}

/** An ingredient line split into amount and item: "1 lb chicken thighs, diced" → ("1 lb", "chicken thighs"). */
export interface Ingredient { line: string; amount: string | null; item: string }

const UNITS = [
  'cups', 'cup', 'c', 'tablespoons', 'tablespoon', 'tbsp', 'tbs', 'tb', 'teaspoons', 'teaspoon', 'tsp',
  'pounds', 'pound', 'lbs', 'lb', 'ounces', 'ounce', 'oz', 'grams', 'gram', 'g', 'kilograms', 'kg', 'kilos',
  'milliliters', 'ml', 'liters', 'liter', 'l', 'quarts', 'quart', 'qt', 'pints', 'pint', 'pt', 'gallons', 'gallon',
  'cans', 'can', 'jars', 'jar', 'packages', 'package', 'pkg', 'packets', 'packet', 'bags', 'bag', 'boxes', 'box',
  'bunches', 'bunch', 'cloves', 'clove', 'slices', 'slice', 'pinch', 'pinches', 'dash', 'sticks', 'stick',
  'heads', 'head', 'sprigs', 'sprig', 'handfuls', 'handful', 'pieces', 'piece', 'dozen',
  'large', 'medium', 'small',
].sort((a, b) => b.length - a.length)

const NUMBER = '(?:\\d+\\s+\\d+/\\d+|\\d+/\\d+|\\d+(?:[.,]\\d+)?(?:\\s*[-–]\\s*\\d+(?:[.,]\\d+)?)?\\s*[¼½¾⅓⅔⅛]?|[¼½¾⅓⅔⅛])'
const LEAD = new RegExp(`^\\s*(${NUMBER})\\s*(?:\\(([^)]*)\\)\\s*)?(${UNITS.join('|')})?\\.?(?=\\s|$)\\s*(?:of\\s+)?(.*)$`, 'i')

export const Ingredients = {
  parse(line: string): Ingredient {
    const clean = line.trim().replace(/\s+/g, ' ')
    const m = LEAD.exec(clean)
    let amount: string | null = null
    let rest = clean
    if (m && (m[4] ?? '').trim()) {
      amount = [m[1].trim(), (m[3] ?? '').trim()].filter(Boolean).join(' ')
      rest = m[4]
    }
    let item = rest.replace(/\([^)]*\)/g, '').split(',')[0].split(' - ')[0].trim()
    item = item.replace(/^of /, '').trim().replace(/[.;:]+$/, '')
    if (!item) item = clean
    return { line, amount, item: item.charAt(0).toLowerCase() + item.slice(1) }
  },

  /** True if the shopping list already has something that matches this item. */
  onList(item: string, listItems: string[]): boolean {
    const a = norm(item)
    return listItems.some(b0 => { const b = norm(b0); return !!b && (a === b || a.includes(b) || b.includes(a)) })
  },
}

function norm(s: string) {
  let t = s.toLowerCase().replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim()
  if (t.endsWith('es')) t = t.slice(0, -2)
  if (t.endsWith('s')) t = t.slice(0, -1)
  return t
}
