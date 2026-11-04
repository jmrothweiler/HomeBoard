/*
 * Whiteboards (port of Board.kt). Each board is HomeBoard/boards/<id>.json; coordinates are
 * 0..10000 on a fixed 16:9 canvas so drawings line up on every screen.
 */
import { parseStamp, stamp } from './dates'
import { uuid } from './dav'

export const BOARD_SCALE = 10000
export const BOARD_ASPECT = 16 / 9

export type Tool = 'pen' | 'highlighter'
export interface Stroke { id: string; color: string; width: number; tool: Tool; points: number[]; by: string | null; at: Date | null }
export interface Note { id: string; x: number; y: number; text: string; color: string; by: string | null; at: Date | null }
export interface Board { strokes: Stroke[]; notes: Note[]; updatedBy: string | null; updatedAt: Date | null }

export const emptyBoard = (): Board => ({ strokes: [], notes: [], updatedBy: null, updatedAt: null })
export const newBoardId = () => uuid().slice(0, 10)

type O = Record<string, unknown>
const obj = (v: unknown): O => (v && typeof v === 'object' && !Array.isArray(v) ? v as O : {})
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
const str = (o: O, k: string) => (typeof o[k] === 'string' ? o[k] as string : null)
const int = (o: O, k: string, d = 0) => (typeof o[k] === 'number' ? Math.trunc(o[k] as number) : d)
const clamp = (v: number, a: number, b: number) => Math.min(b, Math.max(a, v))

export function boardFromJson(text: string): Board {
  if (!text.trim()) return emptyBoard()
  const o = obj(JSON.parse(text))
  return {
    strokes: arr(o.strokes).map(obj).flatMap(s => {
      const id = str(s, 'id')
      if (!id) return []
      let pts = arr(s.points).filter((x): x is number => typeof x === 'number').map(x => clamp(Math.trunc(x), 0, BOARD_SCALE))
      if (pts.length < 2) return []
      if (pts.length % 2) pts = pts.slice(0, -1)
      return [{ id, color: str(s, 'color') ?? '#1e2230', width: clamp(int(s, 'width', 8), 1, 80),
        tool: (str(s, 'tool') === 'highlighter' ? 'highlighter' : 'pen') as Tool, points: pts, by: str(s, 'by'), at: parseStamp(str(s, 'at')) }]
    }),
    notes: arr(o.notes).map(obj).flatMap(n => {
      const id = str(n, 'id')
      return id ? [{ id, x: clamp(int(n, 'x'), 0, BOARD_SCALE), y: clamp(int(n, 'y'), 0, BOARD_SCALE), text: str(n, 'text') ?? '',
        color: str(n, 'color') ?? '#fff3a3', by: str(n, 'by'), at: parseStamp(str(n, 'at')) }] : []
    }),
    updatedBy: str(o, 'updatedBy'),
    updatedAt: parseStamp(str(o, 'updatedAt')),
  }
}

export function boardToJson(b: Board): string {
  return JSON.stringify({
    version: 1,
    updatedBy: b.updatedBy,
    updatedAt: b.updatedAt ? stamp(b.updatedAt) : null,
    strokes: b.strokes.map(s => ({ id: s.id, color: s.color, width: s.width, tool: s.tool, by: s.by, at: s.at ? stamp(s.at) : null, points: s.points })),
    notes: b.notes.map(n => ({ id: n.id, x: n.x, y: n.y, text: n.text, color: n.color, by: n.by, at: n.at ? stamp(n.at) : null })),
  }) + '\n'
}

export type BoardOp =
  | { kind: 'addStroke'; stroke: Stroke }
  | { kind: 'removeStrokes'; ids: string[] }
  | { kind: 'putNote'; note: Note }
  | { kind: 'removeNote'; id: string }
  | { kind: 'clear' }

export function applyOp(b: Board, op: BoardOp): Board {
  switch (op.kind) {
    case 'addStroke': return b.strokes.some(s => s.id === op.stroke.id) ? b : { ...b, strokes: [...b.strokes, op.stroke] }
    case 'removeStrokes': return { ...b, strokes: b.strokes.filter(s => !op.ids.includes(s.id)) }
    case 'putNote': return { ...b, notes: b.notes.some(n => n.id === op.note.id) ? b.notes.map(n => (n.id === op.note.id ? op.note : n)) : [...b.notes, op.note] }
    case 'removeNote': return { ...b, notes: b.notes.filter(n => n.id !== op.id) }
    case 'clear': return { ...b, strokes: [], notes: [] }
  }
}

/** Strokes touched by an eraser circle at (x, y) with radius r (board units). */
export function hitStrokes(strokes: Stroke[], x: number, y: number, r: number): string[] {
  return strokes.filter(s => {
    const p = s.points
    const pad = Math.trunc(s.width * BOARD_SCALE / 1000 / 2)
    const lim = Math.max(r * r, (r + pad) * (r + pad))
    for (let i = 0; i + 1 < p.length; i += 2) {
      const x1 = p[i], y1 = p[i + 1]
      const x2 = i + 3 < p.length ? p[i + 2] : x1
      const y2 = i + 3 < p.length ? p[i + 3] : y1
      if (distSqToSegment(x, y, x1, y1, x2, y2) <= lim) return true
    }
    return false
  }).map(s => s.id)
}

function distSqToSegment(px: number, py: number, x1: number, y1: number, x2: number, y2: number) {
  const dx = x2 - x1, dy = y2 - y1
  const len = dx * dx + dy * dy
  const t = len === 0 ? 0 : clamp(((px - x1) * dx + (py - y1) * dy) / len, 0, 1)
  const ex = px - (x1 + t * dx), ey = py - (y1 + t * dy)
  return ex * ex + ey * ey
}

/** Drops points closer than minGap to the previous kept one. */
export function simplify(points: number[], minGap = 12): number[] {
  if (points.length <= 4) return points
  const out = [points[0], points[1]]
  let lx = points[0], ly = points[1]
  for (let i = 2; i + 1 < points.length; i += 2) {
    const x = points[i], y = points[i + 1]
    const last = i + 2 >= points.length
    if (last || Math.abs(x - lx) + Math.abs(y - ly) >= minGap) { out.push(x, y); lx = x; ly = y }
  }
  return out
}

/** Draws a whole board (strokes and notes) for saving as a picture. Same layout as the Android app. */
export function drawBoard(ctx: CanvasRenderingContext2D, b: Board, w: number, h: number) {
  ctx.save()
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, w, h)
  for (const s of b.strokes) drawStroke(ctx, s, w, h)
  const noteW = w * 0.19
  const fs = w * 0.017
  ctx.textBaseline = 'top'
  ctx.font = `600 ${fs}px "Segoe Print", "Comic Sans MS", cursive`
  for (const n of b.notes) {
    const x = n.x / BOARD_SCALE * w, y = n.y / BOARD_SCALE * h
    const lines = wrapLines(ctx, n.text, noteW - w * 0.02)
    const nh = Math.max(w * 0.11, lines.length * fs * 1.25 + w * 0.03)
    ctx.fillStyle = n.color
    roundRect(ctx, x, y, noteW, nh, 8)
    ctx.fill()
    ctx.fillStyle = '#1e2230'
    lines.forEach((l, i) => ctx.fillText(l, x + w * 0.01, y + w * 0.012 + i * fs * 1.25))
  }
  ctx.restore()
}

/** Stroke width in pixels on a board drawn `w` pixels wide. */
export const strokePx = (s: Stroke, w: number) => s.width / 1000 * w * (s.tool === 'highlighter' ? 3 : 1)

export function drawStroke(ctx: CanvasRenderingContext2D, s: Stroke, w: number, h: number) {
  const X = (v: number) => v / BOARD_SCALE * w, Y = (v: number) => v / BOARD_SCALE * h
  const p = s.points
  ctx.save()
  ctx.strokeStyle = ctx.fillStyle = s.color
  ctx.globalAlpha = s.tool === 'highlighter' ? 90 / 255 : 1
  ctx.lineWidth = strokePx(s, w)
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
  if (p.length === 2) {
    ctx.beginPath(); ctx.arc(X(p[0]), Y(p[1]), ctx.lineWidth / 2, 0, Math.PI * 2); ctx.fill()
  } else {
    ctx.beginPath()
    ctx.moveTo(X(p[0]), Y(p[1]))
    for (let i = 2; i + 1 < p.length; i += 2) {
      ctx.quadraticCurveTo(X(p[i - 2]), Y(p[i - 1]), (X(p[i - 2]) + X(p[i])) / 2, (Y(p[i - 1]) + Y(p[i + 1])) / 2)
    }
    ctx.lineTo(X(p[p.length - 2]), Y(p[p.length - 1]))
    ctx.stroke()
  }
  ctx.restore()
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  ctx.beginPath()
  ctx.moveTo(x + r, y); ctx.arcTo(x + w, y, x + w, y + h, r); ctx.arcTo(x + w, y + h, x, y + h, r)
  ctx.arcTo(x, y + h, x, y, r); ctx.arcTo(x, y, x + w, y, r); ctx.closePath()
}

function wrapLines(ctx: CanvasRenderingContext2D, text: string, maxW: number): string[] {
  const out: string[] = []
  for (const para of text.split('\n')) {
    let line = ''
    for (const word of para.split(' ')) {
      const t = line ? line + ' ' + word : word
      if (ctx.measureText(t).width > maxW && line) { out.push(line); line = word } else line = t
    }
    out.push(line)
  }
  return out
}
