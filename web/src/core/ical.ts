/* Minimal iCalendar (RFC 5545) reading and writing. Unknown properties survive a round trip. */

export interface ICalProp { name: string; params: Record<string, string>; value: string }

export class ICalComponent {
  props: ICalProp[] = []
  children: ICalComponent[] = []
  constructor(public name: string) {}

  get(n: string): ICalProp | undefined { return this.props.find(p => p.name === n) }
  all(n: string): ICalProp[] { return this.props.filter(p => p.name === n) }
  text(n: string): string | null { const p = this.get(n); return p ? ICal.unescape(p.value) : null }
  remove(n: string) { this.props = this.props.filter(p => p.name !== n) }
  set(n: string, value: string, params: Record<string, string> = {}) {
    const idx = this.props.findIndex(p => p.name === n)
    const p = { name: n, params: { ...params }, value }
    if (idx >= 0) {
      this.props = this.props.filter(x => x.name !== n)
      this.props.splice(Math.min(idx, this.props.length), 0, p)
    } else this.props.push(p)
  }
  setText(n: string, value: string | null | undefined) {
    if (!value) this.remove(n); else this.set(n, ICal.escape(value))
  }
  child(n: string): ICalComponent | undefined { return this.children.find(c => c.name === n) }
}

export interface When { time: Date; allDay: boolean }

const enc = new TextEncoder()

/** Offset of a time zone from UTC (ms) at a given instant. */
function tzOffset(utcMs: number, tz: string): number {
  const f = new Intl.DateTimeFormat('en-US', {
    timeZone: tz, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit',
  })
  const parts: Record<string, number> = {}
  for (const p of f.formatToParts(new Date(utcMs))) if (p.type !== 'literal') parts[p.type] = Number(p.value)
  const asUtc = Date.UTC(parts.year, parts.month - 1, parts.day, parts.hour % 24, parts.minute, parts.second)
  return asUtc - Math.floor(utcMs / 1000) * 1000
}

/** The instant when the wall clock in `tz` shows the given time. */
export function zonedTime(y: number, mo: number, d: number, h: number, mi: number, s: number, tz: string): Date {
  const guess = Date.UTC(y, mo - 1, d, h, mi, s)
  let t = guess - tzOffset(guess, tz)
  t = guess - tzOffset(t, tz)
  return new Date(t)
}

function validZone(tz: string): boolean {
  try { new Intl.DateTimeFormat('en-US', { timeZone: tz }); return true } catch { return false }
}

const pad = (n: number, w = 2) => String(n).padStart(w, '0')

export const ICal = {
  parse(text: string): ICalComponent[] {
    const roots: ICalComponent[] = []
    const stack: ICalComponent[] = []
    for (const line of ICal.unfold(text)) {
      if (!line.trim()) continue
      const p = ICal.parseLine(line)
      if (!p) continue
      if (p.name === 'BEGIN') {
        const c = new ICalComponent(p.value.trim().toUpperCase())
        if (stack.length === 0) roots.push(c); else stack[stack.length - 1].children.push(c)
        stack.push(c)
      } else if (p.name === 'END') {
        stack.pop()
      } else if (stack.length) stack[stack.length - 1].props.push(p)
    }
    return roots
  },

  unfold(text: string): string[] {
    const out: string[] = []
    for (const raw of text.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n')) {
      if ((raw.startsWith(' ') || raw.startsWith('\t')) && out.length) out[out.length - 1] += raw.slice(1)
      else out.push(raw)
    }
    return out
  },

  parseLine(line: string): ICalProp | null {
    let inQuote = false
    let colon = -1
    for (let i = 0; i < line.length; i++) {
      const c = line[i]
      if (c === '"') inQuote = !inQuote
      else if (c === ':' && !inQuote) { colon = i; break }
    }
    if (colon < 0) return null
    const head = line.slice(0, colon)
    const value = line.slice(colon + 1)
    const parts: string[] = []
    let sb = ''
    inQuote = false
    for (const c of head) {
      if (c === '"') { inQuote = !inQuote; continue }
      if (c === ';' && !inQuote) { parts.push(sb); sb = '' } else sb += c
    }
    parts.push(sb)
    const params: Record<string, string> = {}
    for (const p of parts.slice(1)) {
      const eq = p.indexOf('=')
      if (eq > 0) params[p.slice(0, eq).toUpperCase()] = p.slice(eq + 1)
    }
    return { name: parts[0].toUpperCase(), params, value }
  },

  unescape(v: string): string {
    let out = ''
    for (let i = 0; i < v.length; i++) {
      const c = v[i]
      if (c === '\\' && i + 1 < v.length) {
        const n = v[i + 1]
        out += n === 'n' || n === 'N' ? '\n' : n
        i++
      } else out += c
    }
    return out
  },

  escape(v: string): string {
    return v.replace(/\\/g, '\\\\').replace(/;/g, '\\;').replace(/,/g, '\\,').replace(/\r\n/g, '\n').replace(/\n/g, '\\n')
  },

  /** Splits a comma-separated list value (CATEGORIES), respecting escaped commas. */
  splitList(v: string): string[] {
    const out: string[] = []
    let sb = ''
    for (let i = 0; i < v.length; i++) {
      const c = v[i]
      if (c === '\\' && i + 1 < v.length) { sb += c + v[i + 1]; i++; continue }
      if (c === ',') { out.push(ICal.unescape(sb)); sb = '' } else sb += c
    }
    if (sb) out.push(ICal.unescape(sb))
    return out.map(s => s.trim()).filter(Boolean)
  },

  serialize(c: ICalComponent): string {
    let out = ''
    const write = (x: ICalComponent) => {
      out += `BEGIN:${x.name}\r\n`
      for (const p of x.props) {
        let line = p.name
        for (const [k, v] of Object.entries(p.params)) {
          line += `;${k}=`
          line += /[:;,]/.test(v) && !v.startsWith('"') ? `"${v}"` : v
        }
        line += ':' + p.value
        out += ICal.fold(line)
      }
      x.children.forEach(write)
      out += `END:${x.name}\r\n`
    }
    write(c)
    return out
  },

  /** Lines are folded at 75 octets (UTF-8), never splitting a character. */
  fold(line: string): string {
    let out = ''
    let bytes = 0
    for (const ch of line) {
      const len = enc.encode(ch).length
      if (bytes + len > 75) { out += '\r\n '; bytes = 1 }
      out += ch
      bytes += len
    }
    return out + '\r\n'
  },

  /** DTSTART/DTEND/DUE etc. as a time in the browser's zone. */
  toLocal(p: ICalProp): When | null {
    const v = p.value.trim()
    const m = /^(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})(\d{2})(Z)?)?/.exec(v)
    if (!m) return null
    const [y, mo, d] = [+m[1], +m[2], +m[3]]
    if (p.params.VALUE === 'DATE' || !m[4]) return { time: new Date(y, mo - 1, d), allDay: true }
    const [h, mi, s] = [+m[4], +m[5], +m[6]]
    if (m[7]) return { time: new Date(Date.UTC(y, mo - 1, d, h, mi, s)), allDay: false }
    const tz = p.params.TZID?.replace(/^"|"$/g, '')
    if (tz && validZone(tz)) return { time: zonedTime(y, mo, d, h, mi, s, tz), allDay: false }
    return { time: new Date(y, mo - 1, d, h, mi, s), allDay: false }
  },

  utc(t: Date): string {
    return `${t.getUTCFullYear()}${pad(t.getUTCMonth() + 1)}${pad(t.getUTCDate())}T${pad(t.getUTCHours())}${pad(t.getUTCMinutes())}${pad(t.getUTCSeconds())}Z`
  },

  /** "2026-11-03" → "20261103" */
  date(s: string): string { return s.replace(/-/g, '') },

  /** ISO-8601 duration as used in iCalendar (PT1H30M, P1D, P2W), in milliseconds. */
  duration(v: string): number | null {
    const m = /^([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$/.exec(v.trim())
    if (!m || v.trim() === 'P' || v.trim().endsWith('T')) return null
    const ms = ((+(m[2] || 0) * 7 + +(m[3] || 0)) * 86400 + +(m[4] || 0) * 3600 + +(m[5] || 0) * 60 + +(m[6] || 0)) * 1000
    return m[1] === '-' ? -ms : ms
  },
}
