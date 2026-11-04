/* Works out where a website keeps its icon (port of Favicon.kt). */

/** "aldi.us" or "https://www.aldi.us/en/" → "https://www.aldi.us/" */
export function siteRoot(input) {
  let s = String(input ?? '').trim()
  if (!s) return null
  if (!/^https?:\/\//i.test(s)) s = 'https://' + s
  try {
    const u = new URL(s)
    if (!u.hostname.includes('.')) return null
    return `${u.protocol}//${u.host}/`
  } catch { return null }
}

export function host(input) {
  const r = siteRoot(input)
  return r ? new URL(r).hostname : null
}

const LINK = /<link\b[^>]*>/gi
function attr(tag, name) {
  const m = new RegExp(`\\b${name}\\s*=\\s*("([^"]*)"|'([^']*)'|([^\\s>]+))`, 'i').exec(tag)
  return m ? (m[2] || m[3] || m[4] || '') : null
}

/**
 * Icon addresses to try, best first: large apple-touch icons, then other declared icons
 * (biggest first, SVGs last since they often can't be used), then the usual fixed locations.
 */
export function candidates(pageUrl, html) {
  const found = []
  if (html) {
    for (const m of html.matchAll(LINK)) {
      const tag = m[0]
      const rel = attr(tag, 'rel')?.toLowerCase()
      if (!rel || !rel.includes('icon')) continue
      const href = attr(tag, 'href')?.trim()
      if (!href || href.startsWith('data:')) continue
      let abs
      try { abs = new URL(href.replace(/ /g, '%20'), pageUrl).toString() } catch { continue }
      const sizes = (attr(tag, 'sizes') ?? '').toLowerCase().split(' ').map(s => parseInt(s.split('x')[0], 10)).filter(n => !Number.isNaN(n))
      const size = sizes.length ? Math.max(...sizes) : 0
      const svg = abs.split('?')[0].endsWith('.svg') || (attr(tag, 'type') ?? '').includes('svg') || rel.includes('mask-icon')
      let score = rel.includes('apple-touch') ? 1000 : 500
      score += Math.min(size, 512)
      if (svg) score = 0
      found.push({ url: abs, score })
    }
  }
  const root = siteRoot(pageUrl) ?? pageUrl
  const out = found.sort((a, b) => b.score - a.score).map(c => c.url)
  for (const fixed of ['apple-touch-icon.png', 'favicon.ico']) if (!out.includes(root + fixed)) out.push(root + fixed)
  return Array.from(new Set(out))
}
