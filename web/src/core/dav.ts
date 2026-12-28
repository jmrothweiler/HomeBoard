/* Minimal CalDAV + WebDAV client for Nextcloud (port of the Android app's Dav.kt). */
import { localStamp, rrule, vtimezone, type Repeat } from './repeat'
import { readEventColor, writeEventColor } from './eventColor'
import { ICal, ICalComponent } from './ical'
import { ymd, type LocalDate } from './dates'
import { parseXml, type XNode } from './xml'

export interface HttpResult { code: number; headers: Record<string, string>; body: string }

export interface Http {
  execute(method: string, url: string, headers?: Record<string, string>, body?: string | Blob | Uint8Array | null,
          contentType?: string | null): Promise<HttpResult>
}

export class DavError extends Error {
  constructor(message: string, public code = 0) { super(message) }
}

export interface CalendarInfo {
  href: string
  name: string
  color: string | null
  components: string[]
  ctag: string | null
  readOnly: boolean
  /** A webcal subscription Nextcloud keeps up to date. */
  subscribed?: boolean
}
/**
 * Asks Nextcloud to list calendar subscriptions (imported webcal / .ics links) as ordinary read-only
 * calendars it keeps up to date itself. Without it they appear only as links HomeBoard can't read.
 */
const WEBCAL = { 'X-NC-CalDAV-Webcal-Caching': 'On' }

export const hasEvents = (c: CalendarInfo) => c.components.length === 0 || c.components.includes('VEVENT')
export const hasTasks = (c: CalendarInfo) => c.components.includes('VTODO')

export interface CalEvent {
  href: string
  calendarHref: string
  uid: string
  title: string
  start: Date
  end: Date
  allDay: boolean
  location: string | null
  notes: string | null
  recurring: boolean
  recipeId: string | null
  color?: string | null        // the event's own color ("#rrggbb"); null = its calendar's
}

/** True if the event touches the given local day. */
export function overlaps(e: CalEvent, day: LocalDate): boolean {
  const [y, m, d] = day.split('-').map(Number)
  const a = new Date(y, m - 1, d).getTime()
  const b = new Date(y, m - 1, d + 1).getTime()
  const s = e.start.getTime(), en = e.end.getTime()
  return s < b && (en > a || (en === s && s >= a))
}

export class TaskItem {
  constructor(public href: string, public etag: string | null, public calendar: ICalComponent) {}
  get todo(): ICalComponent { return this.calendar.child('VTODO')! }
  get uid() { return this.todo.text('UID') ?? this.href }
  get summary() { return this.todo.text('SUMMARY') ?? '' }
  get description() { return this.todo.text('DESCRIPTION') }
  get done() { return this.todo.text('STATUS') === 'COMPLETED' || this.todo.get('COMPLETED') != null }
  get categories(): string[] { return this.todo.all('CATEGORIES').flatMap(p => ICal.splitList(p.value)) }
  get due(): LocalDate | null { const p = this.todo.get('DUE'); const w = p && ICal.toLocal(p); return w ? ymd(w.time) : null }
  get completedAt(): Date | null { const p = this.todo.get('COMPLETED'); return (p && ICal.toLocal(p)?.time) || null }
  get created(): Date | null { const p = this.todo.get('CREATED'); return (p && ICal.toLocal(p)?.time) || null }
}

export class DavResponse {
  constructor(public href: string, private props: XNode[]) {}
  prop(ns: string, local: string): XNode | undefined {
    return this.props.find(e => e.namespaceURI === ns && e.localName === local)
  }
}

export const CALDAV = 'urn:ietf:params:xml:ns:caldav'
const XML = 'application/xml; charset=utf-8'

export function enc(s: string): string {
  return encodeURIComponent(s).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase())
}
export function xmlEsc(s: string) {
  return s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
}
export function normColor(c: string): string | null {
  const m = /^#?([0-9a-fA-F]{6})/.exec(c.trim())
  return m ? '#' + m[1].toLowerCase() : null
}

/** Undoes proxy changes to an ETag: weak "W/" marks and -gzip / -br suffixes. */
export function cleanEtag(e: string): string {
  let t = e.trim().replace(/^W\//, '')
  for (const suffix of ['-gzip', '-br', '-deflate', ';gzip']) {
    if (t.endsWith(suffix + '"')) t = t.slice(0, -(suffix.length + 1)) + '"'
  }
  if (!t.startsWith('"')) t = `"${t}"`
  return t
}

const children = (e: XNode) => e.children
const descendants = (e: XNode) => e.descendants()

export function parseMultistatus(xml: string): DavResponse[] {
  let root: XNode
  try { root = parseXml(xml) } catch { throw new DavError('Nextcloud sent a reply HomeBoard could not read.') }
  const out: DavResponse[] = []
  const all = [root, ...root.descendants()]
  for (const resp of all.filter(e => e.namespaceURI === 'DAV:' && e.localName === 'response')) {
    const href = children(resp).find(e => e.localName === 'href')?.textContent?.trim()
    if (!href) continue
    const props: XNode[] = []
    for (const ps of children(resp).filter(e => e.localName === 'propstat')) {
      const status = children(ps).find(e => e.localName === 'status')?.textContent ?? ''
      if (!status.includes(' 200')) continue
      children(ps).filter(e => e.localName === 'prop').forEach(p => props.push(...children(p)))
    }
    out.push(new DavResponse(href, props))
  }
  return out
}

const childHref = (e: XNode) => children(e).find(c => c.localName === 'href')?.textContent?.trim() ?? null

export function wrap(c: ICalComponent): ICalComponent {
  const cal = new ICalComponent('VCALENDAR')
  cal.set('VERSION', '2.0')
  cal.set('PRODID', '-//HomeBoard//Web//EN')
  cal.children.push(c)
  return cal
}

export function uuid(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID()
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => {
    const r = Math.random() * 16 | 0
    return (c === 'x' ? r : (r & 0x3 | 0x8)).toString(16)
  })
}

/**
 * @param http   transport (the browser talks to HomeBoard's server, which signs requests in)
 * @param prefix where the Nextcloud root is reachable, e.g. "/nc"
 * @param ncPath the path Nextcloud itself lives under ("" or e.g. "/nextcloud"); DAV hrefs start with it
 */
export class DavClient {
  readonly davRoot: string
  private principalCache: string | null = null
  private homeCache: string | null = null

  constructor(private http: Http, readonly prefix: string, readonly ncPath = '') {
    this.davRoot = `${prefix}/remote.php/dav`
  }

  /** Turns a href from Nextcloud ("/remote.php/dav/…") into an address HomeBoard can request. */
  abs(href: string): string {
    if (/^https?:\/\//.test(href)) href = new URL(href).pathname
    if (href.startsWith(this.prefix + '/')) return href
    if (this.ncPath && href.startsWith(this.ncPath + '/')) href = href.slice(this.ncPath.length)
    return this.prefix + href
  }

  private check(r: HttpResult, what: string, ...ok: number[]): HttpResult {
    if (ok.includes(r.code) || (ok.length === 0 && r.code >= 200 && r.code < 300)) return r
    let msg: string
    if (r.code === 401) msg = 'Nextcloud rejected the sign-in. Sign out and sign in again.'
    else if (r.code === 403) msg = "Nextcloud says you don't have permission for this."
    else if (r.code === 404) msg = `Not found on Nextcloud: ${what}`
    else if (r.code === 502 || r.code === 504) msg = "HomeBoard's server couldn't reach Nextcloud."
    else if (r.code >= 500) msg = `Nextcloud had a server error (${r.code}) while ${what}.`
    else msg = `Unexpected response ${r.code} while ${what}.`
    throw new DavError(msg, r.code)
  }

  async propfind(url: string, depth: string, propXml: string): Promise<DavResponse[]> {
    const body = `<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:ic="http://apple.com/ns/ical/" xmlns:oc="http://owncloud.org/ns">
<d:prop>${propXml}</d:prop></d:propfind>`
    const r = this.check(await this.http.execute('PROPFIND', this.abs(url), { Depth: depth, ...WEBCAL }, body, XML), `reading ${url}`, 207)
    return parseMultistatus(r.body)
  }

  async principal(): Promise<string> {
    if (this.principalCache) return this.principalCache
    const r = await this.propfind(this.davRoot + '/', '0', '<d:current-user-principal/>')
    let href: string | null = null
    for (const x of r) { const p = x.prop('DAV:', 'current-user-principal'); if (p) { href = childHref(p); if (href) break } }
    if (!href) throw new DavError("Couldn't find your account on Nextcloud.")
    return (this.principalCache = href)
  }

  /** The user's internal Nextcloud id (may differ from the login name). */
  async userId(): Promise<string> {
    const p = (await this.principal()).replace(/\/+$/, '')
    return decodeURIComponent(p.slice(p.lastIndexOf('/') + 1))
  }

  async calendarHome(): Promise<string> {
    if (this.homeCache) return this.homeCache
    const r = await this.propfind(await this.principal(), '0', '<c:calendar-home-set/>')
    let href: string | null = null
    for (const x of r) { const p = x.prop(CALDAV, 'calendar-home-set'); if (p) { href = childHref(p); if (href) break } }
    if (!href) throw new DavError("This Nextcloud doesn't offer calendars (CalDAV).")
    return (this.homeCache = href)
  }

  async listCalendars(): Promise<CalendarInfo[]> {
    const home = await this.calendarHome()
    const rs = await this.propfind(home, '1', '<d:resourcetype/><d:displayname/><ic:calendar-color/><cs:getctag/>' +
      '<c:supported-calendar-component-set/><d:current-user-privilege-set/>')
    return rs
      .filter(r => { const t = r.prop('DAV:', 'resourcetype'); return !!t && children(t).some(c => c.namespaceURI === CALDAV && c.localName === 'calendar') })
      .map(r => {
        const set = r.prop(CALDAV, 'supported-calendar-component-set')
        const comps = set ? children(set).filter(e => e.localName === 'comp').map(e => e.getAttribute('name') || '').filter(Boolean) : []
        const privs = r.prop('DAV:', 'current-user-privilege-set')
        const canWrite = !privs || descendants(privs).some(e => ['write', 'write-content', 'all', 'bind'].includes(e.localName))
        const name = r.prop('DAV:', 'displayname')?.textContent?.trim() || r.href.replace(/\/+$/, '').split('/').pop() || '?'
        const color = r.prop('http://apple.com/ns/ical/', 'calendar-color')?.textContent?.trim()
        return {
          href: r.href, name,
          color: color ? normColor(color) : null,
          components: Array.from(new Set(comps)),
          ctag: r.prop('http://calendarserver.org/ns/', 'getctag')?.textContent?.trim() ?? null,
          readOnly: !canWrite,
          subscribed: children(r.prop('DAV:', 'resourcetype')!).some(c => c.namespaceURI === 'http://calendarserver.org/ns/' && c.localName === 'subscribed'),
        }
      })
      .filter(c => !c.href.includes('/inbox') && !c.href.includes('/outbox') && !c.href.includes('/trashbin'))
  }

  /** Events overlapping [from, to). Recurring events are expanded by Nextcloud. */
  async events(cal: CalendarInfo, from: Date, to: Date): Promise<CalEvent[]> {
    const s = ICal.utc(from), e = ICal.utc(to)
    const body = `<?xml version="1.0" encoding="utf-8"?>
<c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
<d:prop><d:getetag/><c:calendar-data><c:expand start="${s}" end="${e}"/></c:calendar-data></d:prop>
<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VEVENT"><c:time-range start="${s}" end="${e}"/></c:comp-filter></c:comp-filter></c:filter>
</c:calendar-query>`
    const r = this.check(await this.http.execute('REPORT', this.abs(cal.href), { Depth: '1', ...WEBCAL }, body, XML), `loading ${cal.name}`, 207)
    const out: CalEvent[] = []
    for (const resp of parseMultistatus(r.body)) {
      const data = resp.prop(CALDAV, 'calendar-data')?.textContent
      if (!data) continue
      for (const vcal of ICal.parse(data)) for (const ev of vcal.children.filter(c => c.name === 'VEVENT')) {
        const x = toEvent(ev, resp.href, cal.href)
        if (x) out.push(x)
      }
    }
    return sortEvents(out)
  }

  async tasks(cal: CalendarInfo): Promise<TaskItem[]> {
    const body = `<?xml version="1.0" encoding="utf-8"?>
<c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
<d:prop><d:getetag/><c:calendar-data/></d:prop>
<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VTODO"/></c:comp-filter></c:filter>
</c:calendar-query>`
    const r = this.check(await this.http.execute('REPORT', this.abs(cal.href), { Depth: '1', ...WEBCAL }, body, XML), `loading ${cal.name}`, 207)
    const out: TaskItem[] = []
    for (const resp of parseMultistatus(r.body)) {
      const data = resp.prop(CALDAV, 'calendar-data')?.textContent
      if (!data) continue
      const vcal = ICal.parse(data).find(c => c.name === 'VCALENDAR')
      if (!vcal || vcal.children.filter(c => c.name === 'VTODO').length !== 1) continue
      out.push(new TaskItem(resp.href, resp.prop('DAV:', 'getetag')?.textContent?.trim() ?? null, vcal))
    }
    return out
  }

  async putCalendarObject(href: string, ical: string, etag: string | null = null, create = false): Promise<string | null> {
    const h: Record<string, string> = {}
    if (create) h['If-None-Match'] = '*'; else if (etag) h['If-Match'] = etag
    const r = await this.http.execute('PUT', this.abs(href), h, ical, 'text/calendar; charset=utf-8')
    if (r.code === 412) throw new DavError('Someone else changed this item. Refresh and try again.', 412)
    this.check(r, 'saving', 200, 201, 204)
    return r.headers['etag'] ?? null
  }

  async delete(href: string, etag: string | null = null) {
    const r = await this.http.execute('DELETE', this.abs(href), etag ? { 'If-Match': etag } : {})
    if (r.code === 404) return
    if (r.code === 412) throw new DavError('Someone else changed this item. Refresh and try again.', 412)
    this.check(r, 'deleting', 200, 204)
  }

  newObjectHref(cal: CalendarInfo, uid: string) { return cal.href.replace(/\/+$/, '') + '/' + enc(uid) + '.ics' }

  async createEvent(cal: CalendarInfo, title: string, start: Date, end: Date, allDay: boolean,
                    location: string | null, notes: string | null, extra: Record<string, string> = {}, repeat: Repeat | null = null,
                    color: string | null = null): Promise<string> {
    const uid = uuid()
    const ev = new ICalComponent('VEVENT')
    const now = ICal.utc(new Date())
    ev.set('UID', uid)
    ev.set('DTSTAMP', now)
    ev.set('CREATED', now)
    ev.setText('SUMMARY', title)
    if (allDay) {
      ev.set('DTSTART', ICal.date(ymd(start)), { VALUE: 'DATE' })
      ev.set('DTEND', ICal.date(ymd(end)), { VALUE: 'DATE' })
    } else if (repeat) {
      // Local time with the time zone, so a repeating 5:30 PM event stays at 5:30 PM after the clocks change.
      const zone = Intl.DateTimeFormat().resolvedOptions().timeZone
      ev.set('DTSTART', localStamp(start), { TZID: zone })
      ev.set('DTEND', localStamp(end), { TZID: zone })
    } else {
      ev.set('DTSTART', ICal.utc(start))
      ev.set('DTEND', ICal.utc(end))
    }
    if (repeat) ev.set('RRULE', rrule(repeat, ymd(start), allDay))
    ev.setText('LOCATION', location)
    ev.setText('DESCRIPTION', notes)
    for (const [k, v] of Object.entries(extra)) ev.setText(k, v)
    writeEventColor(ev, color)
    const href = this.newObjectHref(cal, uid)
    const vcal = wrap(ev)
    if (repeat && !allDay) vcal.children.unshift(vtimezone())
    await this.putCalendarObject(href, ICal.serialize(vcal), null, true)
    return href
  }

  async createTask(cal: CalendarInfo, summary: string, due: LocalDate | null, categories: string[], description: string | null): Promise<TaskItem> {
    const uid = uuid()
    const t = new ICalComponent('VTODO')
    const now = ICal.utc(new Date())
    t.set('UID', uid)
    t.set('DTSTAMP', now)
    t.set('CREATED', now)
    t.set('LAST-MODIFIED', now)
    t.setText('SUMMARY', summary)
    t.set('STATUS', 'NEEDS-ACTION')
    if (due) t.set('DUE', ICal.date(due), { VALUE: 'DATE' })
    if (categories.length) t.set('CATEGORIES', categories.map(ICal.escape).join(','))
    t.setText('DESCRIPTION', description)
    const vcal = wrap(t)
    const href = this.newObjectHref(cal, uid)
    const etag = await this.putCalendarObject(href, ICal.serialize(vcal), null, true)
    return new TaskItem(href, etag, vcal)
  }

  /** Sets (or with null, clears) an event's own color, on every occurrence of a repeating event. */
  async setEventColor(href: string, color: string | null) {
    const r = this.check(await this.http.execute('GET', this.abs(href), { 'Accept-Encoding': 'identity', 'Cache-Control': 'no-cache' }), 'reading the event', 200)
    const vcal = ICal.parse(r.body)[0]
    const events = vcal?.children.filter(c => c.name === 'VEVENT') ?? []
    if (!events.length) throw new DavError("The event couldn't be read.")
    const now = ICal.utc(new Date())
    for (const ev of events) {
      writeEventColor(ev, color)
      ev.set('DTSTAMP', now)
      ev.set('LAST-MODIFIED', now)
      const seq = Number(ev.text('SEQUENCE'))
      if (ev.get('SEQUENCE') && Number.isFinite(seq)) ev.set('SEQUENCE', String(seq + 1))
    }
    await this.putCalendarObject(href, ICal.serialize(vcal), r.headers['etag'] ? cleanEtag(r.headers['etag']) : null)
  }

  /** Applies `change` to the task's VTODO and saves it, keeping every other property. */
  async updateTask(task: TaskItem, change: (t: ICalComponent) => void): Promise<TaskItem> {
    const vcal = ICal.parse(ICal.serialize(task.calendar))[0]
    const todo = vcal.child('VTODO')!
    change(todo)
    const now = ICal.utc(new Date())
    todo.set('LAST-MODIFIED', now)
    todo.set('DTSTAMP', now)
    const seq = Number(todo.text('SEQUENCE'))
    if (todo.get('SEQUENCE') && Number.isFinite(seq)) todo.set('SEQUENCE', String(seq + 1))
    const etag = await this.putCalendarObject(task.href, ICal.serialize(vcal), task.etag)
    return new TaskItem(task.href, etag, vcal)
  }

  setTaskDone(task: TaskItem, done: boolean): Promise<TaskItem> {
    return this.updateTask(task, t => {
      if (done) {
        t.set('STATUS', 'COMPLETED')
        t.set('COMPLETED', ICal.utc(new Date()))
        t.set('PERCENT-COMPLETE', '100')
      } else {
        t.set('STATUS', 'NEEDS-ACTION')
        t.remove('COMPLETED')
        t.remove('PERCENT-COMPLETE')
      }
    })
  }

  /**
   * Changes a calendar's colour in Nextcloud ("#RRGGBB"). Works for subscriptions too; on a calendar shared with
   * the user, Nextcloud keeps the colour for this user only.
   */
  async setCalendarColor(cal: CalendarInfo, color: string): Promise<void> {
    const body = `<?xml version="1.0" encoding="utf-8"?>
<d:propertyupdate xmlns:d="DAV:" xmlns:ic="http://apple.com/ns/ical/">
<d:set><d:prop><ic:calendar-color>${xmlEsc(color)}</ic:calendar-color></d:prop></d:set></d:propertyupdate>`
    const r = this.check(await this.http.execute('PROPPATCH', this.abs(cal.href), {}, body, XML), `changing the colour of ${cal.name}`, 207)
    if (!parseMultistatus(r.body).some(x => x.prop('http://apple.com/ns/ical/', 'calendar-color') != null)) {
      throw new DavError(`Nextcloud didn't save the colour of ${cal.name}.`)
    }
  }

  async makeCalendar(name: string, components: string[], color: string | null = null): Promise<CalendarInfo> {
    const slug = (name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '') || 'list') + '-' + uuid().slice(0, 6)
    const href = (await this.calendarHome()).replace(/\/+$/, '') + '/' + slug + '/'
    const comps = components.map(c => `<c:comp name="${c}"/>`).join('')
    const body = `<?xml version="1.0" encoding="utf-8"?>
<c:mkcalendar xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:ic="http://apple.com/ns/ical/">
<d:set><d:prop><d:displayname>${xmlEsc(name)}</d:displayname>
${color ? `<ic:calendar-color>${color}</ic:calendar-color>` : ''}
<c:supported-calendar-component-set>${comps}</c:supported-calendar-component-set></d:prop></d:set></c:mkcalendar>`
    this.check(await this.http.execute('MKCALENDAR', this.abs(href), {}, body, XML), `creating ${name}`, 201)
    return { href, name, color, components, ctag: null, readOnly: false }
  }

  /* ---- plain files */

  async fileUrl(path: string): Promise<string> {
    return `${this.davRoot}/files/${enc(await this.userId())}/` + path.split('/').filter(Boolean).map(enc).join('/')
  }

  /** [text, etag], or null when the file doesn't exist. */
  async getFile(path: string): Promise<[string, string | null] | null> {
    const r = await this.http.execute('GET', await this.fileUrl(path), { 'Accept-Encoding': 'identity', 'Cache-Control': 'no-cache' })
    if (r.code === 404) return null
    this.check(r, `reading ${path}`)
    return [r.body, r.headers['etag'] ? cleanEtag(r.headers['etag']) : null]
  }

  /** The file's ETag as Nextcloud itself lists it. Null if missing. */
  async fileEtag(path: string): Promise<string | null> {
    const r = await this.http.execute('PROPFIND', await this.fileUrl(path), { Depth: '0' },
      '<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/></d:prop></d:propfind>', XML)
    if (r.code === 404) return null
    this.check(r, `reading ${path}`, 207)
    for (const x of parseMultistatus(r.body)) { const e = x.prop('DAV:', 'getetag')?.textContent?.trim(); if (e) return cleanEtag(e) }
    return null
  }

  /** Saves a file. Returns false if it changed on the server since `etag` (caller retries). */
  async putFile(path: string, body: string | Blob | Uint8Array, etag: string | null, create: boolean,
                contentType = 'application/json; charset=utf-8'): Promise<boolean> {
    const h: Record<string, string> = {}
    if (create) h['If-None-Match'] = '*'; else if (etag) h['If-Match'] = etag
    const r = await this.http.execute('PUT', await this.fileUrl(path), h, body, contentType)
    if (r.code === 412) return false
    if (r.code === 409) {
      const parts = path.split('/').filter(Boolean)
      await this.makeFolders(parts.slice(0, -1).join('/'))
      return this.putFile(path, body, etag, create, contentType)
    }
    this.check(r, `saving ${path}`, 200, 201, 204)
    return true
  }

  /** The names of the .json files in a folder (none if the folder doesn't exist). */
  async jsonFiles(dir: string): Promise<string[]> {
    const url = (await this.fileUrl(dir)).replace(/\/+$/, '') + '/'
    const r = await this.http.execute('PROPFIND', url, { Depth: '1' },
      '<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>', XML)
    if (r.code === 404) return []
    this.check(r, `reading ${dir}`, 207)
    return parseMultistatus(r.body).map(x => decodeURIComponent(x.href.replace(/\/+$/, '').split('/').pop() ?? ''))
      .filter(n => n.endsWith('.json'))
  }

  async deleteFile(path: string) {
    const r = await this.http.execute('DELETE', await this.fileUrl(path))
    if (r.code !== 404) this.check(r, `deleting ${path}`, 200, 204)
  }

  async makeFolders(dir: string) {
    let cur = ''
    for (const part of dir.split('/').filter(Boolean)) {
      cur = cur ? `${cur}/${part}` : part
      const r = await this.http.execute('MKCOL', await this.fileUrl(cur))
      if (r.code !== 201 && r.code !== 405) this.check(r, `creating folder ${cur}`, 201)
    }
  }
}

export function sortEvents(list: CalEvent[]): CalEvent[] {
  return list.slice().sort((a, b) => (Number(!a.allDay) - Number(!b.allDay)) || (a.start.getTime() - b.start.getTime()))
}

function toEvent(ev: ICalComponent, href: string, calHref: string): CalEvent | null {
  const sp = ev.get('DTSTART')
  const st = sp && ICal.toLocal(sp)
  if (!st) return null
  if (ev.text('STATUS') === 'CANCELLED') return null
  let end: Date | null = null
  const ep = ev.get('DTEND')
  if (ep) end = ICal.toLocal(ep)?.time ?? null
  if (!end) {
    const d = ev.text('DURATION')
    const ms = d ? ICal.duration(d) : null
    if (ms != null) end = st.allDay ? new Date(st.time.getFullYear(), st.time.getMonth(), st.time.getDate() + Math.round(ms / 86400000))
      : new Date(st.time.getTime() + ms)
  }
  if (!end) end = st.allDay ? new Date(st.time.getFullYear(), st.time.getMonth(), st.time.getDate() + 1) : st.time
  return {
    href, calendarHref: calHref,
    uid: (ev.text('UID') ?? href) + (ev.get('RECURRENCE-ID')?.value ?? ''),
    title: ev.text('SUMMARY')?.trim() || '(no title)',
    start: st.time,
    end: end < st.time ? st.time : end,
    allDay: st.allDay,
    location: ev.text('LOCATION')?.trim() || null,
    notes: ev.text('DESCRIPTION')?.trim() || null,
    recurring: ev.get('RECURRENCE-ID') != null || ev.get('RRULE') != null,
    recipeId: ev.text('X-HOMEBOARD-RECIPE')?.trim() || null,
    color: readEventColor(ev),
  }
}
