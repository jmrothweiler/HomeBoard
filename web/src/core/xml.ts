/*
 * A small namespace-aware XML reader, enough for WebDAV replies. Works the same in every
 * browser and in tests (no DOM needed).
 */

export class XNode {
  children: XNode[] = []
  attrs: Record<string, string> = {}
  private textParts: string[] = []
  constructor(public namespaceURI: string, public localName: string, public parent: XNode | null) {}

  get textContent(): string {
    let s = this.textParts.join('')
    if (this.children.length) {
      // Mixed content is rare in DAV; keep document order roughly by appending child text.
      s += this.children.map(c => c.textContent).join('')
    }
    return s
  }
  addText(t: string) { this.textParts.push(t) }
  getAttribute(name: string): string | null { return this.attrs[name] ?? null }
  descendants(): XNode[] {
    const out: XNode[] = []
    const walk = (n: XNode) => { for (const c of n.children) { out.push(c); walk(c) } }
    walk(this)
    return out
  }
}

const ENT: Record<string, string> = { lt: '<', gt: '>', amp: '&', quot: '"', apos: "'" }
export function decodeEntities(s: string): string {
  return s.replace(/&(#x[0-9a-fA-F]+|#\d+|\w+);/g, (m, e: string) => {
    if (e[0] === '#') {
      const code = e[1] === 'x' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10)
      return Number.isFinite(code) ? String.fromCodePoint(code) : m
    }
    return ENT[e] ?? m
  })
}

const ATTR = /([^\s=/>]+)\s*=\s*("([^"]*)"|'([^']*)')/g

/** Parses XML text and returns the root element. Throws on badly broken input. */
export function parseXml(text: string): XNode {
  const doc = new XNode('', '#document', null)
  let cur = doc
  const nsStack: Record<string, string>[] = [{ xml: 'http://www.w3.org/XML/1998/namespace' }]
  let i = 0
  const n = text.length
  while (i < n) {
    const lt = text.indexOf('<', i)
    if (lt < 0) { if (cur !== doc) cur.addText(decodeEntities(text.slice(i))); break }
    if (lt > i && cur !== doc) cur.addText(decodeEntities(text.slice(i, lt)))
    if (text.startsWith('<!--', lt)) { const e = text.indexOf('-->', lt + 4); i = e < 0 ? n : e + 3; continue }
    if (text.startsWith('<![CDATA[', lt)) {
      const e = text.indexOf(']]>', lt + 9)
      if (cur !== doc) cur.addText(text.slice(lt + 9, e < 0 ? n : e))
      i = e < 0 ? n : e + 3
      continue
    }
    if (text.startsWith('<?', lt)) { const e = text.indexOf('?>', lt + 2); i = e < 0 ? n : e + 2; continue }
    if (text.startsWith('<!', lt)) { const e = text.indexOf('>', lt + 2); i = e < 0 ? n : e + 1; continue }
    // Find the end of the tag, ignoring '>' inside quoted attribute values.
    let j = lt + 1, q = ''
    while (j < n) {
      const c = text[j]
      if (q) { if (c === q) q = '' } else if (c === '"' || c === "'") q = c; else if (c === '>') break
      j++
    }
    if (j >= n) throw new Error('Unterminated tag')
    const raw = text.slice(lt + 1, j)
    i = j + 1
    if (raw.startsWith('/')) {
      if (cur.parent) { cur = cur.parent; nsStack.pop() }
      continue
    }
    const selfClose = raw.endsWith('/')
    const body = selfClose ? raw.slice(0, -1) : raw
    const sp = body.search(/\s/)
    const qname = sp < 0 ? body : body.slice(0, sp)
    const attrText = sp < 0 ? '' : body.slice(sp)
    const scope = { ...nsStack[nsStack.length - 1] }
    const attrs: Record<string, string> = {}
    for (const m of attrText.matchAll(ATTR)) {
      const v = decodeEntities(m[3] ?? m[4] ?? '')
      if (m[1] === 'xmlns') scope[''] = v
      else if (m[1].startsWith('xmlns:')) scope[m[1].slice(6)] = v
      else attrs[m[1].includes(':') ? m[1].slice(m[1].indexOf(':') + 1) : m[1]] = v
    }
    const colon = qname.indexOf(':')
    const prefix = colon < 0 ? '' : qname.slice(0, colon)
    const local = colon < 0 ? qname : qname.slice(colon + 1)
    const el = new XNode(scope[prefix] ?? '', local, cur)
    el.attrs = attrs
    cur.children.push(el)
    if (!selfClose) { cur = el; nsStack.push(scope) }
  }
  const root = doc.children[0]
  if (!root) throw new Error('Empty XML')
  return root
}
