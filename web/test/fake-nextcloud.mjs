/*
 * A small in-memory stand-in for Nextcloud: CalDAV calendars and task lists, WebDAV files,
 * Login Flow v2 and the Cookbook API. Used by the tests and for local previews.
 * Run as a server: node test/fake-nextcloud.mjs [port] [--demo]
 */
import http from 'node:http'
import crypto from 'node:crypto'
import fs from 'node:fs'

const USER = 'jon'
const xmlEsc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')

export class FakeNextcloud {
  constructor() {
    this.calendars = new Map()   // "/remote.php/dav/calendars/jon/personal/" → { name, color, comps, objects: Map(name → {data, etag}) }
    this.files = new Map()       // "HomeBoard/house.json" → { body: Buffer, etag, type }
    this.folders = new Set([''])
    this.recipes = new Map()
    this.etagCounter = 1
    this.fileIds = new Map()     // path → Nextcloud file id (for previews)
    this.loginApproved = false
    /** Called once before the next file PUT (to simulate another device saving first). */
    this.interfereOnce = null
    /** Simulate a proxy that rewrites ETags on downloads. */
    this.proxyMangle = false
    this.requests = []
  }

  nextEtag() { return `"e${this.etagCounter++}"` }

  addCalendar(slug, name, color, comps = ['VEVENT'], subscribed = false) {
    const href = `/remote.php/dav/calendars/${USER}/${slug}/`
    this.calendars.set(href, { name, color, comps, objects: new Map(), subscribed })
    return href
  }

  putObject(calHref, name, data) {
    this.calendars.get(calHref).objects.set(name, { data, etag: this.nextEtag() })
  }

  putFileText(path, text) {
    this.files.set(path, { body: Buffer.from(text), etag: this.nextEtag(), type: 'application/json' })
    const parts = path.split('/'); parts.pop()
    let cur = ''
    for (const p of parts) { cur = cur ? cur + '/' + p : p; this.folders.add(cur) }
  }

  ms(responses) {
    return `<?xml version="1.0"?>\n<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:x1="http://apple.com/ns/ical/" xmlns:oc="http://owncloud.org/ns">${responses.join('')}</d:multistatus>`
  }
  resp(href, props) {
    return `<d:response><d:href>${xmlEsc(href)}</d:href><d:propstat><d:prop>${props}</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>`
  }

  /** Handles one request. body is a Buffer (or undefined). */
  handle(method, path, headers = {}, body) {
    const h = Object.fromEntries(Object.entries(headers).map(([k, v]) => [k.toLowerCase(), v]))
    const text = body ? body.toString('utf8') : ''
    this.requests.push(`${method} ${path}`)
    const [p, query = ''] = path.split('?')
    const r = (code, b = '', hdrs = {}) => ({ code, headers: hdrs, body: Buffer.isBuffer(b) ? b : Buffer.from(b) })

    if (p === '/index.php/login/v2' && method === 'POST') {
      return r(200, JSON.stringify({ poll: { token: 'tok', endpoint: `http://${h.host || 'localhost'}/index.php/login/v2/poll` }, login: `http://${h.host || 'localhost'}/index.php/login/v2/flow/abc` }), { 'content-type': 'application/json' })
    }
    if (p === '/index.php/login/v2/poll' && method === 'POST') {
      if (!this.loginApproved) return r(404, '[]')
      return r(200, JSON.stringify({ server: 'http://localhost', loginName: USER, appPassword: 'app-pass-123' }), { 'content-type': 'application/json' })
    }
    if (p === '/ocs/v2.php/core/apppassword' && method === 'DELETE') return r(200, '{}')

    if (h.authorization !== 'Basic ' + Buffer.from(`${USER}:app-pass-123`).toString('base64')) {
      return r(401, 'Unauthorized', { 'www-authenticate': 'Basic realm="Nextcloud"' })
    }

    if (p === '/index.php/core/preview' && method === 'GET') {
      // Nextcloud makes a resized JPEG; the fake hands back the stored picture (or its preview stand-in).
      const id = new URLSearchParams(query).get('fileId')
      const path = [...this.fileIds].find(([, v]) => v === id)?.[0]
      const f = path && this.files.get(path)
      if (!f || !f.type.startsWith('image/')) return r(404)
      return f.preview ? r(200, f.preview, { 'content-type': 'image/svg+xml' }) : r(200, f.body, { 'content-type': f.type })
    }
    if (p.startsWith('/index.php/apps/cookbook/api/v1/')) return this.cookbook(method, p.slice('/index.php/apps/cookbook/api/v1'.length), query, text)

    if (p === '/remote.php/dav/' && method === 'PROPFIND') {
      return r(207, this.ms([this.resp('/remote.php/dav/', `<d:current-user-principal><d:href>/remote.php/dav/principals/users/${USER}/</d:href></d:current-user-principal>`)]), { 'content-type': 'application/xml' })
    }
    if (p === `/remote.php/dav/principals/users/${USER}/` && method === 'PROPFIND') {
      return r(207, this.ms([this.resp(p, `<cal:calendar-home-set><d:href>/remote.php/dav/calendars/${USER}/</d:href></cal:calendar-home-set>`)]), { 'content-type': 'application/xml' })
    }
    const home = `/remote.php/dav/calendars/${USER}/`
    if (p === home && method === 'PROPFIND') {
      const out = [this.resp(home, '<d:resourcetype><d:collection/></d:resourcetype>')]
      // Like Nextcloud, subscriptions are only listed as calendars when the client asks for cached subscriptions.
      const cached = h['x-nc-caldav-webcal-caching'] === 'On'
      for (const [href, c] of this.calendars) {
        if (c.subscribed && !cached) { out.push(this.resp(href, `<d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype><d:displayname>${xmlEsc(c.name)}</d:displayname>`)); continue }
        out.push(this.resp(href, `<d:resourcetype><d:collection/><cal:calendar/>${c.subscribed ? '<cs:subscribed/>' : ''}</d:resourcetype><d:displayname>${xmlEsc(c.name)}</d:displayname>` +
          `<x1:calendar-color>${c.color}</x1:calendar-color><cs:getctag>${c.objects.size}</cs:getctag>` +
          `<cal:supported-calendar-component-set>${c.comps.map(x => `<cal:comp name="${x}"/>`).join('')}</cal:supported-calendar-component-set>` +
          `<d:current-user-privilege-set><d:privilege>${c.subscribed ? '<d:read/>' : '<d:write/>'}</d:privilege></d:current-user-privilege-set>`))
      }
      return r(207, this.ms(out), { 'content-type': 'application/xml' })
    }
    if (p.startsWith(home) && method === 'MKCALENDAR') {
      const name = /<d:displayname>([^<]*)<\/d:displayname>/.exec(text)?.[1] ?? 'New'
      const color = /<ic:calendar-color>([^<]*)</.exec(text)?.[1] ?? '#0082c9'
      const comps = Array.from(text.matchAll(/<c:comp name="(\w+)"/g)).map(m => m[1])
      this.calendars.set(p, { name, color, comps, objects: new Map() })
      return r(201)
    }
    if (method === 'PROPPATCH' && this.calendars.has(p)) {
      const color = /<ic:calendar-color>([^<]*)</.exec(text)?.[1]
      if (color) this.calendars.get(p).color = color
      return r(207, this.ms([this.resp(p, '<x1:calendar-color/>')]), { 'content-type': 'application/xml' })
    }
    const cal = this.calendars.get(p)
    if (cal && method === 'REPORT') {
      const wantTodo = text.includes('name="VTODO"')
      const range = /time-range start="(\w+)" end="(\w+)"/.exec(text)
      const out = []
      for (const [name, o] of cal.objects) {
        const isTodo = o.data.includes('BEGIN:VTODO')
        if (wantTodo !== isTodo) continue
        if (range && !wantTodo) {
          const st = /DTSTART[^:]*:(\d{8})(T\d{6}Z?)?/.exec(o.data)
          if (st) {
            const d = st[1]
            const a = range[1].slice(0, 8), b = range[2].slice(0, 8)
            if (d < addDaysCompact(a, -1) || d > b) continue
          }
        }
        out.push(this.resp(p + name, `<d:getetag>${o.etag}</d:getetag><cal:calendar-data>${xmlEsc(o.data)}</cal:calendar-data>`))
      }
      return r(207, this.ms(out), { 'content-type': 'application/xml' })
    }
    const slash = p.lastIndexOf('/')
    const objCal = this.calendars.get(p.slice(0, slash + 1))
    if (objCal) {
      const name = p.slice(slash + 1)
      const cur = objCal.objects.get(name)
      if (method === 'PUT') {
        if (h['if-none-match'] === '*' && cur) return r(412)
        if (h['if-match'] && (!cur || cur.etag !== h['if-match'])) return r(412)
        const etag = this.nextEtag()
        objCal.objects.set(name, { data: text, etag })
        return r(cur ? 204 : 201, '', { etag })
      }
      if (method === 'DELETE') {
        if (!cur) return r(404)
        if (h['if-match'] && cur.etag !== h['if-match']) return r(412)
        objCal.objects.delete(name)
        return r(204)
      }
      if (method === 'GET' && cur) return r(200, cur.data, { 'content-type': 'text/calendar', etag: cur.etag })
    }

    const filesRoot = `/remote.php/dav/files/${USER}/`
    if (p.startsWith(filesRoot)) {
      const fp = decodeURIComponent(p.slice(filesRoot.length)).replace(/\/+$/, '')
      const f = this.files.get(fp)
      const parent = fp.includes('/') ? fp.slice(0, fp.lastIndexOf('/')) : ''
      if (method === 'GET') {
        if (!f) return r(404)
        let etag = f.etag
        if (this.proxyMangle) etag = 'W/' + etag.replace(/"$/, '-gzip"')
        return r(200, f.body, { 'content-type': f.type, etag })
      }
      if (method === 'PROPFIND') {
        if (!f && !this.folders.has(fp)) return r(404)
        if (!f && h.depth === '1') {
          // A folder's own entry, then its subfolders and files (as Nextcloud lists them).
          const under = x => x !== fp && (fp === '' ? !x.includes('/') : x.startsWith(fp + '/') && !x.slice(fp.length + 1).includes('/'))
          const href = x => filesRoot + x.split('/').map(encodeURIComponent).join('/')
          const out = [this.resp(href(fp) + (fp ? '/' : ''), '<d:resourcetype><d:collection/></d:resourcetype>')]
          for (const d of [...this.folders].filter(under)) out.push(this.resp(href(d) + '/', '<d:resourcetype><d:collection/></d:resourcetype>'))
          for (const [k, v] of this.files) if (under(k)) out.push(this.resp(href(k), `<d:resourcetype/><d:getcontenttype>${v.type}</d:getcontenttype><d:getetag>${v.etag}</d:getetag><oc:fileid>${this.fileId(k)}</oc:fileid>`))
          return r(207, this.ms(out), { 'content-type': 'application/xml' })
        }
        return r(207, this.ms([this.resp(p, f ? `<d:getetag>${f.etag}</d:getetag>` : '<d:resourcetype><d:collection/></d:resourcetype>')]), { 'content-type': 'application/xml' })
      }
      if (method === 'PUT') {
        if (this.interfereOnce) { const fn = this.interfereOnce; this.interfereOnce = null; fn(this, fp) }
        const now = this.files.get(fp)
        if (!this.folders.has(parent)) return r(409)
        if (h['if-none-match'] === '*' && now) return r(412)
        if (h['if-match'] && (!now || now.etag !== h['if-match'])) return r(412)
        const etag = this.nextEtag()
        this.files.set(fp, { body: body ?? Buffer.alloc(0), etag, type: (h['content-type'] || 'application/octet-stream').split(';')[0] })
        return r(now ? 204 : 201, '', { etag })
      }
      if (method === 'MKCOL') {
        if (this.folders.has(fp)) return r(405)
        if (!this.folders.has(parent)) return r(409)
        this.folders.add(fp)
        return r(201)
      }
      if (method === 'DELETE') {
        if (!f) return r(404)
        this.files.delete(fp)
        return r(204)
      }
    }
    return r(404, 'Not found')
  }

  fileId(path) {
    if (!this.fileIds.has(path)) this.fileIds.set(path, String(1000 + this.fileIds.size))
    return this.fileIds.get(path)
  }

  cookbook(method, p, query, text) {
    const json = (code, v) => ({ code, headers: { 'content-type': 'application/json' }, body: Buffer.from(JSON.stringify(v)) })
    if (p === '/recipes' && method === 'GET') {
      return json(200, Array.from(this.recipes.values()).map(x => ({ recipe_id: x.id, name: x.name, keywords: [].concat(x.keywords || []).join(','), category: x.recipeCategory })))
    }
    let m = /^\/recipes\/(\w+)\/image$/.exec(p)
    if (m && this.recipes.has(m[1])) {
      const x = this.recipes.get(m[1])
      const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="240" height="180"><rect width="240" height="180" fill="${x.photo || '#e8a100'}"/><circle cx="120" cy="95" r="58" fill="#fff" opacity=".9"/><circle cx="120" cy="95" r="40" fill="${x.photo || '#e8a100'}" opacity=".5"/></svg>`
      return { code: 200, headers: { 'content-type': 'image/svg+xml' }, body: Buffer.from(svg) }
    }
    m = /^\/recipes\/(\w+)$/.exec(p)
    if (m && method === 'GET') return this.recipes.has(m[1]) ? json(200, this.recipes.get(m[1])) : json(404, { msg: 'Not found' })
    if (p === '/recipes' && method === 'POST') {
      const o = JSON.parse(text)
      if ([...this.recipes.values()].some(x => x.name === o.name)) return json(409, { msg: 'Another recipe with that name already exists' })
      const id = String(200 + this.recipes.size)
      this.recipes.set(id, { ...o, id })
      return json(200, Number(id))
    }
    if (m && method === 'PUT' && this.recipes.has(m[1])) { this.recipes.set(m[1], { ...JSON.parse(text), id: m[1] }); return json(200, Number(m[1])) }
    if (m && method === 'DELETE') { const had = this.recipes.delete(m[1]); return had ? json(200, 'Recipe deleted') : json(404, { msg: 'Not found' }) }
    if (p === '/import' && method === 'POST') {
      const id = String(100 + this.recipes.size)
      const url = JSON.parse(text).url
      this.recipes.set(id, { id, name: 'Imported recipe', recipeIngredient: ['2 cups rice'], recipeInstructions: ['Cook.'], url })
      return json(200, { id })
    }
    return json(404, { msg: 'Not found' })
  }
}

function addDaysCompact(ymd, n) {
  const d = new Date(Date.UTC(+ymd.slice(0, 4), +ymd.slice(4, 6) - 1, +ymd.slice(6, 8) + n))
  return d.toISOString().slice(0, 10).replace(/-/g, '')
}

/** Http transport for the core code that talks to a FakeNextcloud directly. */
export function fakeHttp(fake, prefix = '/nc') {
  return {
    async execute(method, url, headers = {}, body = null) {
      const path = url.startsWith(prefix) ? url.slice(prefix.length) : url
      const buf = body == null ? undefined : typeof body === 'string' ? Buffer.from(body) : Buffer.from(body)
      const res = fake.handle(method, path, { ...headers, Authorization: 'Basic ' + Buffer.from(`${USER}:app-pass-123`).toString('base64') }, buf)
      return { code: res.code, headers: Object.fromEntries(Object.entries(res.headers).map(([k, v]) => [k.toLowerCase(), v])), body: res.body.toString('utf8') }
    },
  }
}

/** Fills the fake with a believable household, dated around `today` (a Date). */
export function demo(fake, today = new Date()) {
  const pad = n => String(n).padStart(2, '0')
  const ymd = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
  const add = (d, n) => new Date(d.getFullYear(), d.getMonth(), d.getDate() + n)
  const utc = d => d.toISOString().replace(/[-:]/g, '').replace(/\.\d+/, '')
  const ev = (cal, title, day, h, m, mins, extra = '') => {
    const s = new Date(day.getFullYear(), day.getMonth(), day.getDate(), h, m)
    const e = new Date(s.getTime() + mins * 60000)
    const uid = crypto.randomUUID()
    fake.putObject(cal, uid + '.ics', `BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:${uid}\r\nDTSTART:${utc(s)}\r\nDTEND:${utc(e)}\r\nSUMMARY:${title}\r\n${extra}END:VEVENT\r\nEND:VCALENDAR\r\n`)
  }
  const allDay = (cal, title, day, days = 1) => {
    const uid = crypto.randomUUID()
    const d = ymd(day).replace(/-/g, ''), e = ymd(add(day, days)).replace(/-/g, '')
    fake.putObject(cal, uid + '.ics', `BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:${uid}\r\nDTSTART;VALUE=DATE:${d}\r\nDTEND;VALUE=DATE:${e}\r\nSUMMARY:${title}\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n`)
  }
  const task = (cal, summary, cats = [], desc = '', done = false, due = null) => {
    const uid = crypto.randomUUID()
    fake.putObject(cal, uid + '.ics', `BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VTODO\r\nUID:${uid}\r\nSUMMARY:${summary}\r\n` +
      (cats.length ? `CATEGORIES:${cats.join(',')}\r\n` : '') + (desc ? `DESCRIPTION:${desc}\r\n` : '') +
      (due ? `DUE;VALUE=DATE:${due.replace(/-/g, '')}\r\n` : '') +
      `STATUS:${done ? 'COMPLETED' : 'NEEDS-ACTION'}\r\n` + (done ? `COMPLETED:${utc(new Date())}\r\n` : '') + `END:VTODO\r\nEND:VCALENDAR\r\n`)
  }
  const t = today
  const fam = fake.addCalendar('family', 'Family', '#8b5cf6')
  const work = fake.addCalendar('work', 'Work', '#2d9cdb')
  const todo = fake.addCalendar('homeboard-todo', 'HomeBoard To-Do', '#5aa9f2', ['VTODO'])
  const shop = fake.addCalendar('shopping', 'Shopping', '#6cc08b', ['VTODO'])
  const meals = fake.addCalendar('meals', 'Meals', '#e8a100')
  const hol = fake.addCalendar('us-holidays', 'US Holidays', '#d14343', ['VEVENT'], true)
  allDay(hol, 'Veterans Day', add(t, 5))
  ev(fam, 'Ava — piano lesson', t, 16, 30, 45)
  ev(work, 'Team standup', t, 9, 0, 30)
  ev(fam, 'Dentist (Leo)', add(t, 1), 10, 15, 60)
  allDay(fam, 'Grandma visiting', add(t, 2), 3)
  ev(fam, 'Soccer practice', add(t, 2), 17, 30, 90)
  ev(work, 'Quarterly review', add(t, 3), 13, 0, 90)
  ev(fam, 'Date night', add(t, 4), 19, 0, 150)
  ev(fam, 'Farmers market', add(t, 5), 9, 0, 120)
  ev(fam, 'Book club', add(t, 9), 19, 30, 90)
  allDay(fam, 'School holiday', add(t, 12))
  ev(work, 'Flight to Denver', add(t, 15), 7, 40, 150)
  allDay(work, 'Denver work trip', add(t, 15), 4)
  task(todo, 'Call the plumber', ['Jon'], '', false, ymd(t))
  task(todo, 'Sign permission slip', ['Sara'], '', false, ymd(add(t, 1)))
  task(todo, 'Return library books', ['Ava'])
  task(todo, 'Renew car registration', [], '', false, ymd(add(t, 6)))
  task(todo, 'Order birthday gift', ['Jon'], '', true)
  task(shop, 'Bananas', ['Produce', 'Aldi'], '6')
  task(shop, 'Milk', ['Dairy', 'Aldi'], '1 gal')
  task(shop, 'Chicken thighs', ['Meat & Fish', 'Costco'], '2 lb')
  task(shop, 'Paper towels', ['Household', 'Costco'])
  task(shop, 'Tortillas', ['Bakery', 'Aldi'], '8')
  task(shop, 'Birthday candles', ['Target'])
  task(shop, 'Coffee filters', [])
  task(shop, 'Eggs', ['Dairy', 'Aldi'], '', true)
  fake.recipes.set('12', { id: '12', name: 'Chicken tacos', recipeCategory: 'Dinner', keywords: ['quick', 'kids'], photo: '#e07a3d',
    recipeIngredient: ['1 lb chicken thighs, diced', '8 small tortillas', '1 1/2 cups shredded cheese', '½ cup salsa', '2 limes', '1 bunch cilantro'],
    recipeInstructions: [{ '@type': 'HowToStep', text: 'Season the chicken with chili powder, cumin and salt.' }, 'Cook in a hot pan for 8–10 minutes.', 'Warm the tortillas and fill with chicken, cheese, salsa and cilantro.'],
    totalTime: 'PT25M', recipeYield: 4, url: 'https://example.com/tacos' })
  fake.recipes.set('7', { id: '7', name: 'Spaghetti bolognese', recipeCategory: 'Dinner', keywords: ['pasta'], photo: '#c2452d',
    recipeIngredient: ['1 lb ground beef', '1 onion, chopped', '2 cloves garlic', '1 (28 oz) can crushed tomatoes', '1 lb spaghetti'],
    recipeInstructions: ['Brown the beef.', 'Add onion and garlic.', 'Simmer with tomatoes for 30 minutes.', 'Serve over spaghetti.'], prepTime: 'PT10M', cookTime: 'PT40M', recipeYield: 6 })
  fake.recipes.set('31', { id: '31', name: 'Veggie stir-fry', recipeCategory: 'Dinner', keywords: ['vegetarian'], photo: '#3c9b5a',
    recipeIngredient: ['2 bell peppers', '1 head broccoli', '3 tbsp soy sauce', '2 cups rice'], recipeInstructions: ['Cook rice.', 'Stir-fry vegetables.', 'Add sauce.'], totalTime: 'PT30M' })
  fake.recipes.set('44', { id: '44', name: 'Sheet-pan salmon', recipeCategory: 'Dinner', keywords: ['fish'], photo: '#e8936a',
    recipeIngredient: ['4 salmon fillets', '1 lb green beans', '1 lemon'], recipeInstructions: ['Roast at 425°F for 15 minutes.'], totalTime: 'PT20M' })
  ev(meals, 'Chicken tacos', t, 18, 0, 60, 'X-HOMEBOARD-RECIPE:12\r\nDESCRIPTION:Dinner\r\n')
  ev(meals, 'Spaghetti bolognese', add(t, 1), 18, 0, 60, 'X-HOMEBOARD-RECIPE:7\r\nDESCRIPTION:Dinner\r\n')
  ev(meals, 'Leftovers', add(t, 2), 18, 0, 60, 'DESCRIPTION:Dinner\r\n')
  ev(meals, 'Sheet-pan salmon', add(t, 4), 18, 0, 60, 'X-HOMEBOARD-RECIPE:44\r\nDESCRIPTION:Dinner\r\n')
  const tue = add(t, ((2 - (t.getDay() === 0 ? 7 : t.getDay())) + 7) % 7)
  const stamp = d => `${ymd(d)}T${pad(d.getHours())}:${pad(d.getMinutes())}:00`
  const at = (h, m) => stamp(new Date(t.getFullYear(), t.getMonth(), t.getDate(), h, m))
  for (const n of ['aldi', 'costco', 'target']) {
    fake.files.set(`HomeBoard/store-icons/${n}.png`, { body: fs.readFileSync(new URL(`./fixtures/store-${n}.png`, import.meta.url)), etag: fake.nextEtag(), type: 'image/png' })
    fake.folders.add('HomeBoard/store-icons')
  }
  fake.putFileText('HomeBoard/house.json', JSON.stringify({
    version: 1,
    members: [{ id: 'jon', name: 'Jon', color: '#2d9cdb' }, { id: 'sara', name: 'Sara', color: '#ec4899' },
      { id: 'ava', name: 'Ava', color: '#22b573' }, { id: 'leo', name: 'Leo', color: '#ff7a3d' }],
    stores: [{ id: 'aldi', name: 'Aldi', color: '#00539f', website: 'aldi.us', icon: 'store-icons/aldi.png' },
      { id: 'costco', name: 'Costco', color: '#e31837', website: null, icon: 'store-icons/costco.png' },
      { id: 'target', name: 'Target', color: '#cc0000', website: null, icon: 'store-icons/target.png' }],
    meds: [
      { id: 'm1', memberId: 'jon', name: 'Lisinopril', dose: '10 mg', times: ['08:00'], days: [1, 2, 3, 4, 5, 6, 7], notes: null, active: true, created: '2026-01-01' },
      { id: 'm2', memberId: 'sara', name: 'Vitamin D', dose: '1 capsule', times: ['08:00', '20:00'], days: [1, 2, 3, 4, 5, 6, 7], notes: 'With food', active: true, created: '2026-01-01' },
      { id: 'm3', memberId: 'leo', name: 'Allergy drops', dose: '2 drops', times: ['07:30'], days: [1, 2, 3, 4, 5], notes: null, active: true, created: '2026-01-01' },
    ],
    log: { [`m1|${ymd(t)}|08:00`]: { state: 'taken', at: at(8, 4), by: 'Kitchen tablet', snoozeUntil: null } },
    groceryHistory: {
      bananas: { text: 'Bananas', aisle: 'Produce', count: 9, last: at(9, 0), store: 'Aldi' },
      bread: { text: 'Bread', aisle: 'Bakery', count: 7, last: at(9, 0), store: 'Aldi' },
      yogurt: { text: 'Yogurt', aisle: 'Dairy', count: 5, last: at(9, 0), store: 'Aldi' },
      'dish soap': { text: 'Dish soap', aisle: 'Household', count: 3, last: at(9, 0), store: 'Costco' },
      apples: { text: 'Apples', aisle: 'Produce', count: 6, last: at(9, 0), store: null },
    },
    chores: [
      { id: 'c1', name: 'Feed the dog', memberIds: ['ava', 'leo'], rotate: true, freq: 'daily', days: [], start: '2026-11-01', stars: 1, active: true },
      { id: 'c2', name: 'Make bed', memberIds: ['ava', 'leo'], rotate: false, freq: 'daily', days: [], start: '2026-11-01', stars: 1, active: true },
      { id: 'c3', name: 'Empty dishwasher', memberIds: ['ava', 'leo'], rotate: true, freq: 'daily', days: [], start: '2026-11-01', stars: 2, active: true },
      { id: 'c4', name: 'Water plants', memberIds: ['sara'], rotate: false, freq: 'days', days: [3, 6], start: '2026-11-01', stars: 0, active: true },
      { id: 'c5', name: 'Take out recycling', memberIds: ['jon'], rotate: false, freq: 'daily', days: [], start: '2026-11-01', stars: 0, active: true },
    ],
    choreDone: { [`c2|${ymd(t)}|ava`]: { at: at(7, 15), by: 'Kitchen tablet' } },
    hiddenTabs: [],
    trash: { trash: { weekday: (t.getDay() === 0 ? 7 : t.getDay()), everyOther: false, anchor: null },
      recycling: { weekday: (t.getDay() === 0 ? 7 : t.getDay()), everyOther: true, anchor: ymd(t) },
      eveningBefore: true, morning: true, delayed: [], done: [] },
    boards: [{ id: 'family', name: 'Family board' }, { id: 'b2', name: 'Weekend plans' }],
    prnMeds: [
      { id: 'p1', name: "Children's Tylenol", doses: [{ amount: '5 mL', memberIds: ['leo'] }, { amount: '7.5 mL', memberIds: ['ava'] }], waitMinutes: 240, maxPerDay: 5, active: true },
      { id: 'p2', name: "Children's Motrin", doses: [{ amount: '5 mL', memberIds: ['leo', 'ava'] }, { amount: '7.5 mL', memberIds: ['ava'] }], waitMinutes: 360, maxPerDay: 4, active: true },
      { id: 'p3', name: 'Ibuprofen', doses: [{ amount: '400 mg', memberIds: ['jon', 'sara'] }], waitMinutes: 360, maxPerDay: null, active: true },
      { id: 'p4', name: 'Zyrtec', amount: '5 mg', memberId: 'ava', waitMinutes: 1440, maxPerDay: null, active: true },
    ],
    prnLog: [
      { id: 'd1', medId: 'p1', name: "Children's Tylenol", amount: '5 mL', memberId: 'leo', at: stamp(new Date(Date.now() - 80 * 60000)), by: 'Sara', note: 'fever 101.2°' },
      { id: 'd2', medId: 'p3', name: 'Ibuprofen', amount: '400 mg', memberId: 'jon', at: stamp(new Date(Date.now() - 230 * 60000)), by: 'Jon', note: null },
      { id: 'd3', medId: 'p2', name: "Children's Motrin", amount: '5 mL', memberId: 'leo', at: stamp(new Date(Date.now() - 15 * 3600000)), by: 'Jon', note: null },
      { id: 'd4', medId: 'p1', name: "Children's Tylenol", amount: '5 mL', memberId: 'leo', at: stamp(new Date(Date.now() - 20 * 3600000)), by: 'Sara', note: null },
      { id: 'd5', medId: 'p3', name: 'Ibuprofen', amount: '400 mg', memberId: 'sara', at: stamp(new Date(Date.now() - 50 * 3600000)), by: 'Sara', note: null },
    ],
  }, null, 2))
  void tue
  fake.putFileText('HomeBoard/boards/family.json', JSON.stringify({
    version: 1, updatedBy: 'Kitchen tablet', updatedAt: at(7, 50),
    strokes: [
      { id: 's1', color: '#2d9cdb', width: 8, tool: 'pen', by: 'Ava', at: null, points: [800, 1500, 1200, 1100, 1700, 1000, 2200, 1300, 2500, 1900, 2300, 2600, 1800, 2900, 1200, 2700, 900, 2200, 800, 1500] },
      { id: 's2', color: '#22b573', width: 8, tool: 'pen', by: 'Leo', at: null, points: [3200, 7800, 3600, 6900, 4100, 6500, 4600, 6900, 5000, 7800] },
      { id: 's3', color: '#ffc24b', width: 8, tool: 'highlighter', by: 'Sara', at: null, points: [5600, 2200, 9200, 2200] },
      { id: 's4', color: '#ec4899', width: 4, tool: 'pen', by: 'Sara', at: null, points: [5600, 3200, 6000, 2900, 6400, 3300, 6800, 2900, 7200, 3300, 7600, 2900] },
    ],
    notes: [
      { id: 'n1', x: 5600, y: 4600, text: 'Pizza night Friday? 🍕', color: '#fff3a3', by: 'Sara', at: at(7, 40) },
      { id: 'n2', x: 7700, y: 6200, text: 'Leo: pack gym shoes', color: '#cfe8ff', by: 'Jon', at: at(7, 45) },
    ],
  }))
  fake.folders.add('HomeBoard/boards')
  demoPhotos(fake)
}

/** A few made-up "photos" (painted scenes) in Photos/Family and a subfolder, for the screensaver. */
export function demoPhotos(fake) {
  const scenes = [
    ['Photos/Family/Lake sunset.jpg', '#f6b56b', '#9fc2d6', '#4f6a5e', '#3d6378'],
    ['Photos/Family/Fall hike.jpg', '#fde4b8', '#e9a15a', '#b5532f', '#6b3a22'],
    ['Photos/Family/Snow day.jpg', '#cfe3f3', '#eef5fb', '#9db5c9', '#ffffff'],
    ['Photos/Family/Summer + Lake/Dock.jpg', '#7fc4f0', '#bfe6ff', '#2f7a4f', '#1f5f8a'],
    ['Photos/Family/Summer + Lake/Campfire.jpg', '#1b2340', '#3a4a7a', '#14202c', '#f28c28'],
  ]
  for (const f of ['Photos', 'Photos/Family', 'Photos/Family/Summer + Lake', 'Photos/Vacations', 'Documents']) fake.folders.add(f)
  for (const [path, sky, glow, hills, low] of scenes) {
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="1000" viewBox="0 0 1600 1000"><defs><linearGradient id="g" x2="0" y2="1"><stop offset="0" stop-color="${sky}"/><stop offset="1" stop-color="${glow}"/></linearGradient></defs><rect width="1600" height="1000" fill="url(#g)"/><circle cx="1080" cy="380" r="80" fill="#fff6dc" opacity=".85"/><path d="M0 560 L200 380 L360 500 L560 300 L760 520 L940 400 L1160 540 L1340 360 L1600 520 V700 H0Z" fill="${hills}" opacity=".85"/><rect y="680" width="1600" height="320" fill="${low}"/></svg>`
    fake.files.set(path, { body: Buffer.from('not really a jpeg'), preview: Buffer.from(svg), etag: fake.nextEtag(), type: 'image/jpeg' })
  }
  fake.files.set('Photos/Family/notes.txt', { body: Buffer.from('hi'), etag: fake.nextEtag(), type: 'text/plain' })
}

/* ---- run as a server */
if (process.argv[1] && import.meta.url.endsWith(process.argv[1].split('/').pop())) {
  const port = Number(process.argv[2] || 8090)
  const fake = new FakeNextcloud()
  if (process.argv.includes('--demo')) demo(fake)
  if (process.argv.includes('--approved')) fake.loginApproved = true
  http.createServer(async (req, res) => {
    const chunks = []
    for await (const c of req) chunks.push(c)
    if (req.url.startsWith('/index.php/login/v2/flow')) { fake.loginApproved = true; res.end('Approved — you can close this tab.'); return }
    const out = fake.handle(req.method, req.url, req.headers, Buffer.concat(chunks))
    res.writeHead(out.code, out.headers)
    res.end(out.body)
  }).listen(port, () => console.log('Fake Nextcloud on :' + port))
}
