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
    }
    setCookie(res, 'hb_session', '', 0)
    return send(res, 200, { ok: true })
  }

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

const ALLOWED = [/^\/remote\.php\/dav\//, /^\/index\.php\/apps\/cookbook\/api\//]
const PASS_REQ = ['depth', 'x-nc-caldav-webcal-caching', 'if-match', 'if-none-match', 'content-type', 'accept', 'destination', 'overwrite']
const PASS_RES = ['content-type', 'etag', 'last-modified', 'content-length', 'dav', 'oc-etag', 'oc-fileid', 'content-disposition']

async function proxy(req, res, url) {
  const s = sessionOf(req)
  if (!s) return send(res, 401, { error: 'Not signed in' })
  if (!fromApp(req) && req.method !== 'GET') return send(res, 403, { error: 'Missing app header' })
  const rest = url.pathname.slice('/nc'.length)
  if (!ALLOWED.some(r => r.test(rest)) || rest.includes('/../')) return send(res, 404, { error: 'Not available' })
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
