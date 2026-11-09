/* Talks to HomeBoard's own server, which signs requests in to Nextcloud. */
import type { Http, HttpResult } from './core/dav'

export const NC_PREFIX = '/nc'

/** Called when the server says the browser is no longer signed in. */
let onSignedOut: () => void = () => {}
export function whenSignedOut(fn: () => void) { onSignedOut = fn }

export const http: Http = {
  async execute(method, url, headers = {}, body = null, contentType = null): Promise<HttpResult> {
    const h: Record<string, string> = { 'X-HomeBoard': '1', ...headers }
    if (contentType) h['Content-Type'] = contentType
    let r: Response
    try {
      r = await fetch(url, { method, headers: h, body: body as BodyInit | null, credentials: 'same-origin', cache: 'no-store' })
    } catch {
      throw new Error("Can't reach HomeBoard's server. Check your connection.")
    }
    if (r.status === 401 && r.headers.get('content-type')?.includes('application/json')) {
      const j = await r.clone().json().catch(() => null)
      if (j?.error === 'Not signed in') onSignedOut()
    }
    const out: Record<string, string> = {}
    r.headers.forEach((v, k) => { out[k.toLowerCase()] = v })
    return { code: r.status, headers: out, body: await r.text() }
  },
}

async function api<T>(path: string, method = 'GET', body?: unknown): Promise<T> {
  const r = await fetch('/api/' + path, {
    method, headers: body === undefined ? { 'X-HomeBoard': '1' } : { 'X-HomeBoard': '1', 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body), credentials: 'same-origin', cache: 'no-store',
  })
  const j = await r.json().catch(() => ({}))
  if (!r.ok) throw new Error(j.error || `HomeBoard's server answered ${r.status}.`)
  return j as T
}

export interface Session { signedIn: boolean; login?: string; ncPath?: string; nextcloud: string }
export const getSession = () => api<Session>('session')
export const loginStart = () => api<{ loginUrl: string }>('login/start', 'POST')
export const loginPoll = () => api<{ done: boolean; login?: string }>('login/poll', 'POST')
export const logout = () => api<{ ok: boolean }>('logout', 'POST')

/** Downloads a website's icon through HomeBoard's server; returns the image bytes. */
export async function fetchFavicon(site: string): Promise<Blob> {
  const r = await fetch('/api/favicon?site=' + encodeURIComponent(site), { headers: { 'X-HomeBoard': '1' }, credentials: 'same-origin' })
  if (!r.ok) {
    const j = await r.json().catch(() => ({}))
    throw new Error(j.error || "Couldn't get the icon from that website.")
  }
  return r.blob()
}

/** Scales any image to a square PNG (transparent padding), like the Android app's 128px icons. */
export async function toPng(blob: Blob, size = 128): Promise<{ png: Blob; pixels: Uint8ClampedArray }> {
  const url = URL.createObjectURL(blob)
  try {
    const img = new Image()
    img.src = url
    await img.decode()
    const c = document.createElement('canvas')
    c.width = c.height = size
    const ctx = c.getContext('2d')!
    const s = Math.min(size / img.naturalWidth, size / img.naturalHeight)
    const w = img.naturalWidth * s, h = img.naturalHeight * s
    ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(img, (size - w) / 2, (size - h) / 2, w, h)
    const pixels = ctx.getImageData(0, 0, size, size).data
    const png = await new Promise<Blob>((res, rej) => c.toBlob(b => (b ? res(b) : rej(new Error('Could not make a picture'))), 'image/png'))
    return { png, pixels }
  } catch {
    throw new Error("That website's icon isn't a picture HomeBoard can use.")
  } finally {
    URL.revokeObjectURL(url)
  }
}

/** Pixels of an image already in Nextcloud (for "use the icon's color"). */
export async function imagePixels(url: string): Promise<Uint8ClampedArray> {
  const r = await fetch(url, { credentials: 'same-origin' })
  if (!r.ok) throw new Error("Couldn't load the icon.")
  return (await toPng(await r.blob(), 64)).pixels
}

/* ---- push notifications (the server sends them; see server/push.mjs) */
export const pushKey = () => api<{ publicKey: string }>('push/key')
export const pushSubscribe = (b: unknown) => api<{ ok: true }>('push/subscribe', 'POST', b)
export const pushUnsubscribe = (endpoint: string) => api<{ ok: true }>('push/unsubscribe', 'POST', { endpoint })
export const pushTest = (endpoint: string) => api<{ ok: true }>('push/test', 'POST', { endpoint })
