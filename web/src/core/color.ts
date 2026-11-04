/** Finds the most prominent color in an image (port of DominantColor in Favicon.kt). */
export function dominantColor(rgba: Uint8ClampedArray | number[]): string | null {
  interface Bin { n: number; r: number; g: number; b: number }
  const bins = new Map<number, Bin>()
  const greys: Bin = { n: 0, r: 0, g: 0, b: 0 }
  for (let i = 0; i + 3 < rgba.length; i += 4) {
    const r = rgba[i], g = rgba[i + 1], b = rgba[i + 2], a = rgba[i + 3]
    if (a < 128) continue
    const mx = Math.max(r, g, b), mn = Math.min(r, g, b)
    if (mn > 235) continue
    const sat = mx === 0 ? 0 : (mx - mn) / mx
    if (sat < 0.18 || mx < 40) { greys.n++; greys.r += r; greys.g += g; greys.b += b; continue }
    const key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4)
    const w = 0.5 + sat
    let bin = bins.get(key)
    if (!bin) { bin = { n: 0, r: 0, g: 0, b: 0 }; bins.set(key, bin) }
    bin.n += w; bin.r += r * w; bin.g += g * w; bin.b += b * w
  }
  let best: Bin | null = null, bestScore = -1
  for (const [k, v] of bins) {
    let total = v.n
    for (const d of [1, -1, 16, -16, 256, -256]) total += (bins.get(k + d)?.n ?? 0) * 0.5
    if (total > bestScore) { bestScore = total; best = v }
  }
  let colorful = 0
  for (const v of bins.values()) colorful += v.n
  let pick: [number, number, number]
  if (best && colorful >= greys.n * 0.15) pick = [best.r / best.n, best.g / best.n, best.b / best.n]
  else if (greys.n > 0) pick = [greys.r / greys.n, greys.g / greys.n, greys.b / greys.n]
  else return null
  return '#' + pick.map(v => Math.max(0, Math.min(255, Math.trunc(v))).toString(16).padStart(2, '0')).join('')
}

/** Picks readable ink (dark or white) for text on a colored background. */
export function inkOn(hex: string): string {
  const m = /^#?([0-9a-f]{6})/i.exec(hex)
  if (!m) return '#ffffff'
  const n = parseInt(m[1], 16)
  const lin = (c: number) => { c /= 255; return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4 }
  const L = 0.2126 * lin(n >> 16) + 0.7152 * lin((n >> 8) & 255) + 0.0722 * lin(n & 255)
  return L > 0.45 ? '#1e2230' : '#ffffff'
}
