// The Devices card in Settings: every copy of HomeBoard (tablet, phones, browsers) saves a small check-in file to
// HomeBoard/devices/<id>.json when it opens and every 15 minutes, and Settings lists them. Matches the Android app's Devices.
import { dayOfMonth, monthShort, ymd } from './dates'

export interface DeviceInfo {
  id: string
  name: string
  platform: 'android' | 'web'
  kind: 'phone' | 'tablet' | 'computer'
  version: string        // "1.0.30", or "1.0.30 + 2 changes (abc1234)" for a web app built between releases
  user: string           // the Nextcloud account
  lastSeen: Date
}

export const DEVICES_DIR = 'devices'
export const CHECK_IN_MINUTES = 15
export const ONLINE_MINUTES = 20
export const DROP_AFTER_DAYS = 60

export const devicePath = (folder: string, id: string) => `${folder.replace(/^\/+|\/+$/g, '') || 'HomeBoard'}/${DEVICES_DIR}/${id}.json`

export function deviceToJson(d: DeviceInfo): string {
  return JSON.stringify({ id: d.id, name: d.name, platform: d.platform, kind: d.kind, version: d.version, user: d.user, lastSeen: d.lastSeen.toISOString() }, null, 2)
}

export function deviceFromJson(text: string): DeviceInfo | null {
  try {
    const o = JSON.parse(text) as Record<string, unknown>
    const s = (k: string) => (typeof o[k] === 'string' ? o[k] as string : '')
    const seen = new Date(s('lastSeen'))
    if (!s('id') || isNaN(seen.getTime())) return null
    const platform = s('platform') === 'android' ? 'android' : 'web'
    const kind = (['phone', 'tablet', 'computer'] as const).find(k => k === s('kind')) ?? 'computer'
    return { id: s('id'), name: s('name') || 'Device', platform, kind, version: s('version'), user: s('user'), lastSeen: seen }
  } catch { return null }
}

/** The release numbers of a version ("1.0.30 + 2 changes" → [1, 0, 30]), or null. */
function parts(v: string): number[] | null {
  const m = /(\d+)\.(\d+)\.(\d+)/.exec(v)
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null
}

/** Compares release numbers: negative if a is older than b. Unknown versions count as oldest. */
export function versionCmp(a: string, b: string): number {
  const x = parts(a), y = parts(b)
  if (!x || !y) return (x ? 1 : 0) - (y ? 1 : 0)
  for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] - y[i]
  return 0
}

/** The newest version any device reports. */
export function newestVersion(list: DeviceInfo[]): string | null {
  return list.reduce<string | null>((best, d) => (parts(d.version) && (!best || versionCmp(d.version, best) > 0) ? d.version : best), null)
}

/** Just the release number, for showing: "v1.0.30". */
export const shortVersion = (v: string) => { const p = parts(v); return p ? 'v' + p.join('.') : v || '?' }

export const isOnline = (d: DeviceInfo, now: Date) => now.getTime() - d.lastSeen.getTime() <= ONLINE_MINUTES * 60000

/** Devices seen in the last 60 days: online ones first, then most recently seen. */
export function visibleDevices(list: DeviceInfo[], now: Date): DeviceInfo[] {
  const cut = now.getTime() - DROP_AFTER_DAYS * 86400000
  return list.filter(d => d.lastSeen.getTime() >= cut)
    .sort((a, b) => Number(isOnline(b, now)) - Number(isOnline(a, now)) || b.lastSeen.getTime() - a.lastSeen.getTime())
}

/** "Online", "Last seen 40 min ago", "Last seen 3 hr ago", "Last seen yesterday", "Last seen Dec 19". */
export function lastSeenText(d: DeviceInfo, now: Date): string {
  if (isOnline(d, now)) return 'Online'
  const min = Math.round((now.getTime() - d.lastSeen.getTime()) / 60000)
  if (min < 60) return `Last seen ${min} min ago`
  if (ymd(d.lastSeen) === ymd(now)) return `Last seen ${Math.floor(min / 60)} hr ago`
  const y = new Date(now); y.setDate(y.getDate() - 1)
  if (ymd(d.lastSeen) === ymd(y)) return 'Last seen yesterday'
  const day = ymd(d.lastSeen)
  return `Last seen ${monthShort(day)} ${dayOfMonth(day)}` + (day.slice(0, 4) !== ymd(now).slice(0, 4) ? `, ${day.slice(0, 4)}` : '')
}

/** "Up to date", or what to do to update. */
export function updateHint(d: DeviceInfo, newest: string | null): string | null {
  if (!newest || versionCmp(d.version, newest) >= 0) return null
  return d.platform === 'android' ? 'Update the app' : 'Reopen to update'
}
