/*
 * HomeBoard web server.
 *
 * - Serves the web app (the built files in ../dist).
 * - Signs people in with Nextcloud's Login Flow v2. The app password Nextcloud issues is kept
 *   here on the server, never in the browser; the browser only gets a random session cookie.
 * - Passes the app's CalDAV/WebDAV and Cookbook requests on to Nextcloud, signed in as that person.
 * - Fetches store icons from websites (browsers can't read other sites directly).
 *
 * Settings (environment variables):
 *   NEXTCLOUD_URL   required, e.g. https://cloud.example.org
 *   PORT            default 8080
 *   HOST            address to listen on, default all (use 127.0.0.1 when the reverse proxy is on this machine)
 *   DATA_DIR        where sessions are kept, default ./data
 *   SESSION_DAYS    how long a browser stays signed in without being used, default 180
 *   COOKIE_SECURE   "false" only for testing over plain http
 */
import http from 'node:http'
import fs from 'node:fs'
import fsp from 'node:fs/promises'
import path from 'node:path'
import { allowedEndpoint, sendPush, vapidKeys } from './push.mjs'
import crypto from 'node:crypto'
import dns from 'node:dns/promises'
import net from 'node:net'
import { Readable } from 'node:stream'
import { fileURLToPath } from 'node:url'
import { candidates, siteRoot, host as siteHost } from './favicon.mjs'

const HERE = path.dirname(fileURLToPath(import.meta.url))
const STATIC = path.resolve(process.env.STATIC_DIR || path.join(HERE, '..', 'dist'))
const PORT = Number(process.env.PORT || 8080)
const HOST = process.env.HOST || undefined
const DATA_DIR = path.resolve(process.env.DATA_DIR || path.join(HERE, '..', 'data'))
const SESSION_DAYS = Number(process.env.SESSION_DAYS || 180)
const COOKIE_SECURE = (process.env.COOKIE_SECURE ?? 'true') !== 'false'
const RAW_NC = (process.env.NEXTCLOUD_URL || '').trim().replace(/\/+$/, '')
const ALLOW_PRIVATE_ICONS = process.env.ALLOW_PRIVATE_ICON_HOSTS === 'true'   // tests only
const PUSH_TEST_ENDPOINTS = process.env.PUSH_TEST_ENDPOINTS === 'true'         // tests only: allow http://localhost push services
const PUSH_EVERY_MS = Number(process.env.PUSH_EVERY_MS || 60000)
const PUSH_SUBJECT = process.env.PUSH_SUBJECT || 'https://github.com/jmrothweiler/HomeBoard'
const HOME_TZ = process.env.TZ || null   // set TZ in the service's environment; otherwise each device's own time zone is used

if (!/^https?:\/\//.test(RAW_NC)) {
  console.error('Set NEXTCLOUD_URL to your Nextcloud address, e.g. NEXTCLOUD_URL=https://cloud.example.org')
  process.exit(1)
}
const NC = new URL(RAW_NC)
const NC_ORIGIN = NC.origin
const NC_PATH = NC.pathname.replace(/\/+$/, '')        // "" or e.g. "/nextcloud"
const NC_BASE = NC_ORIGIN + NC_PATH
const UA = 'HomeBoard (web)'

/* ------------------------------------------------------------------ sessions */

const SESSIONS_FILE = path.join(DATA_DIR, 'sessions.json')
/** id → { login, appPassword, created, seen } */
let sessions = {}
/** pending sign-ins: id → { token, endpoint, started } */
const pending = new Map()

function loadSessions() {
  try { sessions = JSON.parse(fs.readFileSync(SESSIONS_FILE, 'utf8')) } catch { sessions = {} }
}
let saveTimer = null
function saveSessions() {
  clearTimeout(saveTimer)
  saveTimer = setTimeout(async () => {
    try {
      await fsp.mkdir(DATA_DIR, { recursive: true, mode: 0o700 })
      const tmp = SESSIONS_FILE + '.tmp'
      await fsp.writeFile(tmp, JSON.stringify(sessions), { mode: 0o600 })
      await fsp.rename(tmp, SESSIONS_FILE)
    } catch (e) { console.error('Could not save sessions:', e.message) }
  }, 200)
}
function pruneSessions() {
  const cutoff = Date.now() - SESSION_DAYS * 86400000
  let changed = false
  for (const [id, s] of Object.entries(sessions)) if ((s.seen ?? 0) < cutoff) { delete sessions[id]; changed = true }
  for (const [id, p] of pending) if (p.started < Date.now() - 20 * 60000) pending.delete(id)
  if (changed) saveSessions()
}

const hashId = id => crypto.createHash('sha256').update(id).digest('hex')

function cookies(req) {
  const out = {}
  for (const part of (req.headers.cookie || '').split(';')) {
    const i = part.indexOf('=')
    if (i > 0) out[part.slice(0, i).trim()] = decodeURIComponent(part.slice(i + 1).trim())
  }
  return out
}

function setCookie(res, name, value, maxAgeSec) {
  const parts = [`${name}=${encodeURIComponent(value)}`, 'Path=/', 'HttpOnly', 'SameSite=Strict', `Max-Age=${maxAgeSec}`]
  if (COOKIE_SECURE) parts.push('Secure')
  const prev = res.getHeader('Set-Cookie')
  res.setHeader('Set-Cookie', [...(Array.isArray(prev) ? prev : prev ? [prev] : []), parts.join('; ')])
}

/** The session for this request (sessions are stored under a hash of the cookie value). */
function sessionOf(req) {
  const id = cookies(req).hb_session
  if (!id) return null
  const s = sessions[hashId(id)]
  if (!s) return null
  if (Date.now() - (s.seen ?? 0) > 3600000) { s.seen = Date.now(); saveSessions() }
  return s
}

const basic = s => 'Basic ' + Buffer.from(`${s.login}:${s.appPassword}`).toString('base64')

/* ------------------------------------------------------------------ helpers */

function send(res, code, body, type = 'application/json; charset=utf-8', extra = {}) {
  const data = typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body)
  res.writeHead(code, { 'Content-Type': type, 'Cache-Control': 'no-store', ...extra })
  res.end(data)
}

async function readBody(req, limit = 25 * 1024 * 1024) {
  const chunks = []
  let n = 0
  for await (const c of req) {
    n += c.length
    if (n > limit) throw Object.assign(new Error('Request too large'), { status: 413 })
    chunks.push(c)
  }
  return Buffer.concat(chunks)
}

/** Requests from the app carry this header; a form on another site can't add it. */
const fromApp = req => req.headers['x-homeboard'] === '1'

/** Login Flow addresses can come back as http:// behind a proxy; keep the scheme we were configured with. */
function sameScheme(u) {
  try {
    const x = new URL(u)
    if (x.host === NC.host) x.protocol = NC.protocol
    return x.toString()
  } catch { return u }
}

/* ------------------------------------------------------------------ API */

async function api(req, res, url) {
  const route = url.pathname.slice('/api/'.length)

  if (route === 'session' && req.method === 'GET') {
    const s = sessionOf(req)
    return send(res, 200, s ? { signedIn: true, login: s.login, ncPath: NC_PATH, nextcloud: NC_BASE } : { signedIn: false, nextcloud: NC_BASE })
  }

  if (!fromApp(req)) return send(res, 403, { error: 'Missing app header' })

  if (route === 'login/start' && req.method === 'POST') {
    const r = await fetch(NC_BASE + '/index.php/login/v2', { method: 'POST', headers: { 'User-Agent': UA, Accept: 'application/json' } })
    if (!r.ok) return send(res, 502, { error: `Nextcloud answered ${r.status} when starting sign-in.` })
    const j = await r.json()
    const id = crypto.randomBytes(24).toString('base64url')
    pending.set(hashId(id), { token: j.poll.token, endpoint: sameScheme(j.poll.endpoint), started: Date.now() })
    setCookie(res, 'hb_pending', id, 20 * 60)
    return send(res, 200, { loginUrl: sameScheme(j.login) })
  }

  if (route === 'login/poll' && req.method === 'POST') {
    const id = cookies(req).hb_pending
    const p = id && pending.get(hashId(id))
    if (!p) return send(res, 410, { error: 'This sign-in expired. Start again.' })
    // Only ever send the poll token to our own Nextcloud.
    if (new URL(p.endpoint).origin !== NC_ORIGIN) return send(res, 502, { error: 'Nextcloud gave an unexpected sign-in address.' })
    const r = await fetch(p.endpoint, {
      method: 'POST',
      headers: { 'User-Agent': UA, 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' },
      body: 'token=' + encodeURIComponent(p.token),
    })
    if (r.status === 404) return send(res, 200, { done: false })
    if (!r.ok) return send(res, 502, { error: `Nextcloud answered ${r.status} while finishing sign-in.` })
    const j = await r.json()
    pending.delete(hashId(id))
    const sid = crypto.randomBytes(32).toString('base64url')
    sessions[hashId(sid)] = { login: j.loginName, appPassword: j.appPassword, created: Date.now(), seen: Date.now() }
    saveSessions()
    setCookie(res, 'hb_pending', '', 0)
    setCookie(res, 'hb_session', sid, SESSION_DAYS * 86400)
    return send(res, 200, { done: true, login: j.loginName })
  }

  if (route === 'logout' && req.method === 'POST') {
    const id = cookies(req).hb_session
    const s = id && sessions[hashId(id)]
    if (s) {
      // Revoke the app password so it stops working in Nextcloud too.
      try {
        await fetch(NC_BASE + '/ocs/v2.php/core/apppassword', {
          method: 'DELETE', headers: { Authorization: basic(s), 'OCS-APIRequest': 'true', 'User-Agent': UA },
        })
      } catch { /* signing out locally is what matters */ }
      delete sessions[hashId(id)]
      saveSessions()
      dropPushFor(hashId(id))
    }
    setCookie(res, 'hb_session', '', 0)
    return send(res, 200, { ok: true })
  }

  if (route.startsWith('push/')) return pushApi(req, res, route)

  if (route === 'favicon' && req.method === 'GET') {
    if (!sessionOf(req)) return send(res, 401, { error: 'Not signed in' })
    const got = await fetchFavicon(url.searchParams.get('site') || '')
    if (!got) return send(res, 404, { error: "Couldn't find an icon on that website." })
    return send(res, 200, got.bytes, got.type)
  }

  return send(res, 404, { error: 'Unknown request' })
}

/* ------------------------------------------------------------------ store icons */

function isPrivateAddress(ip) {
  if (net.isIPv4(ip)) {
    const [a, b] = ip.split('.').map(Number)
    return a === 10 || a === 127 || a === 0 || (a === 169 && b === 254) || (a === 172 && b >= 16 && b <= 31) ||
      (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127) || a >= 224
  }
  const x = ip.toLowerCase()
  if (x.startsWith('::ffff:')) return isPrivateAddress(x.slice(7))
  return x === '::1' || x === '::' || x.startsWith('fc') || x.startsWith('fd') || x.startsWith('fe80')
}

/** Fetches a public web address (no addresses inside the home network), following up to 4 redirects. */
async function publicFetch(u, maxBytes) {
  let cur = u
  for (let hop = 0; hop < 5; hop++) {
    const x = new URL(cur)
    if (x.protocol !== 'https:' && x.protocol !== 'http:') return null
    if (!ALLOW_PRIVATE_ICONS) {
      const addrs = await dns.lookup(x.hostname, { all: true }).catch(() => [])
      if (!addrs.length || addrs.some(a => isPrivateAddress(a.address))) return null
    }
    const r = await fetch(cur, {
      redirect: 'manual', signal: AbortSignal.timeout(8000),
      headers: { 'User-Agent': 'Mozilla/5.0 (compatible; HomeBoard icon fetcher)', Accept: '*/*' },
    })
    if (r.status >= 300 && r.status < 400 && r.headers.get('location')) { cur = new URL(r.headers.get('location'), cur).toString(); continue }
    if (!r.ok || !r.body) return null
    const chunks = []
    let n = 0
    for await (const c of r.body) { n += c.length; if (n > maxBytes) return null; chunks.push(Buffer.from(c)) }
    return { url: cur, type: (r.headers.get('content-type') || '').split(';')[0].trim().toLowerCase(), bytes: Buffer.concat(chunks) }
  }
  return null
}

function looksLikeImage(b, type) {
  if (b.length < 16) return null
  if (b[0] === 0x89 && b[1] === 0x50) return 'image/png'
  if (b[0] === 0xff && b[1] === 0xd8) return 'image/jpeg'
  if (b.slice(0, 4).toString() === 'GIF8') return 'image/gif'
  if (b.slice(0, 4).toString() === 'RIFF' && b.slice(8, 12).toString() === 'WEBP') return 'image/webp'
  if (b[0] === 0 && b[1] === 0 && b[2] === 1 && b[3] === 0) return 'image/x-icon'
  if (type === 'image/svg+xml') return null   // SVGs can carry scripts; the browser makes a PNG from the others
  return null
}

async function fetchFavicon(site) {
  const root = siteRoot(site)
  if (!root) return null
  let html = null, pageUrl = root
  try {
    const typed = /^https?:\/\//i.test(site.trim()) ? site.trim() : 'https://' + site.trim()
    const page = await publicFetch(typed, 2_000_000)
    if (page && page.type.includes('html')) { html = page.bytes.toString('utf8'); pageUrl = page.url }
  } catch { /* use the fixed locations */ }
  const list = candidates(pageUrl, html)
  const h = siteHost(site)
  if (h) list.push(`https://icons.duckduckgo.com/ip3/${h}.ico`)
  for (const c of list.slice(0, 8)) {
    try {
      const got = await publicFetch(c, 1_000_000)
      const type = got && looksLikeImage(got.bytes, got.type)
      if (type) return { bytes: got.bytes, type }
    } catch { /* try the next one */ }
  }
  return null
}

/* ------------------------------------------------------------------ Nextcloud pass-through */

const ALLOWED = [/^\/remote\.php\/dav\//, /^\/index\.php\/apps\/cookbook\/api\//, /^\/index\.php\/core\/preview$/]  // previews: screen-sized photos for the screensaver
const PASS_REQ = ['depth', 'x-nc-caldav-webcal-caching', 'if-match', 'if-none-match', 'content-type', 'accept', 'destination', 'overwrite']
const PASS_RES = ['content-type', 'etag', 'last-modified', 'content-length', 'dav', 'oc-etag', 'oc-fileid', 'content-disposition']

async function proxy(req, res, url) {
  const s = sessionOf(req)
  if (!s) return send(res, 401, { error: 'Not signed in' })
  if (!fromApp(req) && req.method !== 'GET') return send(res, 403, { error: 'Missing app header' })
  const rest = url.pathname.slice('/nc'.length)
  if (!ALLOWED.some(r => r.test(rest)) || rest.includes('/../')) return send(res, 404, { error: 'Not available' })
  if (rest.startsWith('/index.php/core/') && req.method !== 'GET') return send(res, 405, { error: 'Method not allowed' })
  const headers = { Authorization: basic(s), 'User-Agent': UA, 'Accept-Encoding': 'identity', 'OCS-APIRequest': 'true' }
  for (const h of PASS_REQ) if (req.headers[h]) headers[h] = req.headers[h]
  if (headers.destination) {
    // MOVE/COPY targets come as app addresses; turn them into Nextcloud ones.
    const d = new URL(headers.destination, 'http://x')
    headers.destination = NC_BASE + d.pathname.replace(/^\/nc/, '')
  }
  const hasBody = !['GET', 'HEAD', 'DELETE'].includes(req.method)
  const body = hasBody ? await readBody(req) : undefined
  let r
  try {
    r = await fetch(NC_BASE + rest + url.search, { method: req.method, headers, body, redirect: 'manual' })
  } catch (e) {
    return send(res, 502, { error: "HomeBoard's server couldn't reach Nextcloud: " + e.message })
  }
  const out = { 'Cache-Control': 'no-store' }
  for (const h of PASS_RES) { const v = r.headers.get(h); if (v) out[h] = v }
  // Images (recipe photos, store icons) may be cached by the browser for a while.
  if ((out['content-type'] || '').startsWith('image/') && req.method === 'GET') out['Cache-Control'] = 'private, max-age=3600'
  res.writeHead(r.status, out)
  if (r.body && req.method !== 'HEAD') Readable.fromWeb(r.body).pipe(res); else res.end()
}

/* ------------------------------------------------------------------ static files */

const TYPES = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml', '.png': 'image/png', '.ico': 'image/x-icon', '.json': 'application/json',
  '.webmanifest': 'application/manifest+json', '.woff2': 'font/woff2', '.txt': 'text/plain',
}

async function serveStatic(req, res, url) {
  let p = decodeURIComponent(url.pathname)
  if (p.includes('\0')) return send(res, 400, 'Bad request', 'text/plain')
  let file = path.join(STATIC, path.normalize(p).replace(/^(\.\.[/\\])+/, ''))
  if (!file.startsWith(STATIC)) return send(res, 404, 'Not found', 'text/plain')
  let st = await fsp.stat(file).catch(() => null)
  if (!st || st.isDirectory()) { file = path.join(STATIC, 'index.html'); st = await fsp.stat(file).catch(() => null) }
  if (!st) return send(res, 404, 'HomeBoard has not been built yet (run npm run build).', 'text/plain')
  const ext = path.extname(file)
  const immutable = p.startsWith('/assets/')
  res.writeHead(200, {
    'Content-Type': TYPES[ext] || 'application/octet-stream',
    'Content-Length': st.size,
    'Cache-Control': immutable ? 'public, max-age=31536000, immutable' : 'no-cache',
  })
  if (req.method === 'HEAD') return res.end()
  fs.createReadStream(file).pipe(res)
}

/* ------------------------------------------------------------------ push notifications */
// A device that turns notifications on sends its push subscription here. Every minute the server reads that
// household's house.json (with the signed-in session's app password) and sends any medication or trash reminders
// that are due, once each. The rules are the web app's own (src/core/push.ts, bundled into server/gen/core.mjs).

const PUSH_FILE = path.join(DATA_DIR, 'push.json')
let push = { subs: {}, sent: {} }
try { push = { subs: {}, sent: {}, ...JSON.parse(fs.readFileSync(PUSH_FILE, 'utf8')) } } catch { /* none yet */ }
let pushKeys = null
const keys = () => (pushKeys ??= vapidKeys(DATA_DIR))

function savePush() {
  try {
    fs.mkdirSync(DATA_DIR, { recursive: true })
    fs.writeFileSync(PUSH_FILE + '.tmp', JSON.stringify(push), { mode: 0o600 })
    fs.renameSync(PUSH_FILE + '.tmp', PUSH_FILE)
  } catch (e) { console.error('Could not save push subscriptions:', e.message) }
}

function dropPushFor(sessionHash) {
  let changed = false
  for (const [id, sub] of Object.entries(push.subs)) if (sub.session === sessionHash) { delete push.subs[id]; delete push.sent[id]; changed = true }
  if (changed) savePush()
}

const subId = endpoint => crypto.createHash('sha256').update(endpoint).digest('hex').slice(0, 32)
const okEndpoint = u => allowedEndpoint(u) || (PUSH_TEST_ENDPOINTS && /^http:\/\/(localhost|127\.0\.0\.1):\d+\//.test(u))
const HOUSE_PATH = /^\/remote\.php\/dav\/files\/[^/]+\/(?:[^/]+\/)*house\.json$/

async function pushApi(req, res, route) {
  const id = cookies(req).hb_session
  const s = id && sessions[hashId(id)]
  if (!s) return send(res, 401, { error: 'Not signed in' })
  if (route === 'push/key' && req.method === 'GET') return send(res, 200, { publicKey: keys().publicKey })
  if (req.method !== 'POST') return send(res, 405, { error: 'Method not allowed' })
  let b
  try { b = JSON.parse((await readBody(req, 64 * 1024)).toString('utf8')) } catch { return send(res, 400, { error: 'Bad request' }) }
  const endpoint = String(b?.subscription?.endpoint ?? b?.endpoint ?? '')
  if (!okEndpoint(endpoint)) return send(res, 400, { error: "That isn't a push service HomeBoard knows." })
  const sid = subId(endpoint)

  if (route === 'push/subscribe') {
    const k = b.subscription?.keys ?? {}
    const houseUrl = String(b.houseUrl ?? '')
    if (!k.p256dh || !k.auth || !HOUSE_PATH.test(houseUrl)) return send(res, 400, { error: 'Bad subscription' })
    const plan = b.plan ?? {}
    push.subs[sid] = {
      session: hashId(id), endpoint, keys: { p256dh: String(k.p256dh), auth: String(k.auth) }, houseUrl,
      plan: { meds: plan.meds !== false, trash: plan.trash !== false, members: Array.isArray(plan.members) ? plan.members.map(String).slice(0, 50) : [] },
      tz: typeof b.tz === 'string' && /^[A-Za-z_]+(\/[A-Za-z0-9_+-]+)*$/.test(b.tz) ? b.tz : null,
      device: typeof b.device === 'string' ? b.device.slice(0, 60) : '', updated: Date.now(),
    }
    push.sent[sid] ??= {}
    savePush()
    return send(res, 200, { ok: true })
  }
  if (route === 'push/unsubscribe') {
    if (push.subs[sid]?.session === hashId(id)) { delete push.subs[sid]; delete push.sent[sid]; savePush() }
    return send(res, 200, { ok: true })
  }
  if (route === 'push/test') {
    const sub = push.subs[sid]
    if (!sub || sub.session !== hashId(id)) return send(res, 404, { error: 'Turn notifications on first.' })
    const code = await sendPush(sub, { title: 'HomeBoard', body: 'Notifications are working on this device.', url: '/#settings', tag: 'test' }, keys(), PUSH_SUBJECT)
    if (code === 404 || code === 410) { delete push.subs[sid]; savePush() }
    return code >= 200 && code < 300 ? send(res, 200, { ok: true }) : send(res, 502, { error: `The push service answered ${code}.` })
  }
  return send(res, 404, { error: 'Unknown request' })
}

let core = null, coreProblem = false
async function pushTick() {
  const subs = Object.entries(push.subs)
  if (!subs.length) return
  try { core ??= await import('./gen/core.mjs') } catch (e) {
    if (!coreProblem) console.error('Push notifications are off: run "npm run build" to make server/gen/core.mjs.', e.message)
    coreProblem = true
    return
  }
  const houses = new Map()   // one read of each house file per tick
  let changed = false
  for (const [sid, sub] of subs) {
    const s = sessions[sub.session]
    if (!s) { delete push.subs[sid]; delete push.sent[sid]; changed = true; continue }
    const key = sub.session + ' ' + sub.houseUrl
    if (!houses.has(key)) {
      houses.set(key, (async () => {
        const r = await fetch(NC_BASE + sub.houseUrl, { headers: { Authorization: basic(s), 'User-Agent': UA, 'Cache-Control': 'no-cache' } })
        return r.ok ? r.text() : null
      })().catch(() => null))
    }
    const text = await houses.get(key)
    if (!text) continue
    if (!HOME_TZ && sub.tz) process.env.TZ = sub.tz
    let due = []
    try { due = core.remindersFromText(text, new Date(), sub.plan) } catch (e) { console.error('Push: could not read the house file:', e.message); continue }
    const sent = (push.sent[sid] ??= {})
    for (const r of due) {
      if (sent[r.key]) continue
      sent[r.key] = Date.now(); changed = true
      try {
        const code = await sendPush(sub, { title: r.title, body: r.body, url: r.url, tag: r.key }, keys(), PUSH_SUBJECT)
        if (code === 404 || code === 410) { delete push.subs[sid]; delete push.sent[sid]; break }
        if (code >= 400) console.error(`Push: the push service answered ${code}`)
      } catch (e) { console.error('Push failed:', e.message) }
    }
    for (const [k, t] of Object.entries(sent)) if (Date.now() - t > 3 * 86400000) { delete sent[k]; changed = true }
  }
  if (!HOME_TZ) delete process.env.TZ
  if (changed) savePush()
}
setInterval(() => { pushTick().catch(e => console.error('Push:', e.message)) }, PUSH_EVERY_MS).unref()

/* ------------------------------------------------------------------ server */

const SECURITY = {
  'X-Content-Type-Options': 'nosniff',
  'Referrer-Policy': 'same-origin',
  'X-Frame-Options': 'DENY',
  'Content-Security-Policy': "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; " +
    "connect-src 'self' https://api.open-meteo.com https://geocoding-api.open-meteo.com; frame-ancestors 'none'; base-uri 'none'; form-action 'self'; object-src 'none'",
  'Permissions-Policy': 'camera=(), microphone=(), geolocation=()',
}

loadSessions()
setInterval(pruneSessions, 3600000).unref()

const server = http.createServer(async (req, res) => {
  for (const [k, v] of Object.entries(SECURITY)) res.setHeader(k, v)
  if (COOKIE_SECURE) res.setHeader('Strict-Transport-Security', 'max-age=31536000')
  try {
    const url = new URL(req.url, 'http://local')
    if (url.pathname === '/healthz') return send(res, 200, 'ok', 'text/plain')
    if (url.pathname.startsWith('/api/')) return await api(req, res, url)
    if (url.pathname.startsWith('/nc/')) return await proxy(req, res, url)
    if (req.method !== 'GET' && req.method !== 'HEAD') return send(res, 405, 'Method not allowed', 'text/plain')
    return await serveStatic(req, res, url)
  } catch (e) {
    console.error(e)
    if (!res.headersSent) send(res, e.status || 500, { error: e.message || 'Server error' })
    else res.end()
  }
})
server.listen(PORT, HOST, () => console.log(`HomeBoard web on ${HOST ?? ''}:${PORT} → ${NC_BASE}`))
