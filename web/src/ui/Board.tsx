import { useEffect, useRef, useState } from 'preact/hooks'
import {
  addBoard, boardList, canUndo, changeBoard, deleteBoard, downloadBoardPicture, loadBoard, noteAuthor, renameBoard, saveBoardPicture, undo, useApp,
} from '../app'
import { BOARD_SCALE, drawStroke, emptyBoard, hitStrokes, newBoardId, simplify, type Board, type Note, type Stroke, type Tool } from '../core/board'
import { clock } from '../core/dates'
import { Btn, C, Chip, ColorPicker, Dialog } from './common'

const INKS = ['#1e2230', '#f0444f', '#ff7a3d', '#ffc24b', '#22b573', '#2d9cdb', '#8b5cf6', '#ec4899']
const NOTE_COLORS = ['#fff3a3', '#c9f2d8', '#cfe8ff', '#ffd6e7', '#e6dcff']
const SIZES = [4, 8, 16]
type Mode = 'pen' | 'highlighter' | 'eraser' | 'note'

/** Draws strokes onto a canvas that fills its box, at the screen's pixel density. */
function useStrokeCanvas(board: Board, extra: Stroke | null, hidden: string[]) {
  const ref = useRef<HTMLCanvasElement>(null)
  useEffect(() => {
    const c = ref.current
    if (!c) return
    const draw = () => {
      const r = c.getBoundingClientRect()
      const dpr = window.devicePixelRatio || 1
      if (c.width !== Math.round(r.width * dpr)) { c.width = Math.round(r.width * dpr); c.height = Math.round(r.height * dpr) }
      const ctx = c.getContext('2d')!
      ctx.clearRect(0, 0, c.width, c.height)
      for (const s of board.strokes) if (!hidden.includes(s.id)) drawStroke(ctx, s, c.width, c.height)
      if (extra) drawStroke(ctx, extra, c.width, c.height)
    }
    draw()
    const ro = new ResizeObserver(draw)
    ro.observe(c)
    return () => ro.disconnect()
  })
  return ref
}

/** Small read-only view of a board (used on Today). */
export function BoardPreview({ id, onClick }: { id: string; onClick: () => void }) {
  const s = useApp()
  useEffect(() => { loadBoard(id) }, [id])
  const b = s.boards[id] ?? emptyBoard()
  const ref = useStrokeCanvas(b, null, [])
  return (
    <div class="preview" onClick={onClick}>
      <canvas ref={ref} />
      {b.notes.map(n => (
        <div key={n.id} class="note" style={{ left: n.x / 100 + '%', top: n.y / 100 + '%', background: n.color, fontSize: '.6rem', padding: '.3rem', cursor: 'pointer' }}>{n.text}</div>
      ))}
    </div>
  )
}

export function BoardScreen() {
  const s = useApp()
  const boards = boardList()
  const [current, setCurrent] = useState(boards[0].id)
  const id = boards.some(b => b.id === current) ? current : boards[0].id
  const [mode, setMode] = useState<Mode>('pen')
  const [ink, setInk] = useState(INKS[0])
  const [size, setSize] = useState(SIZES[1])
  const [noteAt, setNoteAt] = useState<[number, number] | null>(null)
  const [editNote, setEditNote] = useState<Note | null>(null)
  const [confirmClear, setConfirmClear] = useState(false)
  const [nameDialog, setNameDialog] = useState<'new' | 'edit' | null>(null)

  // Pick up other people's drawing every few seconds while the board is open.
  useEffect(() => {
    loadBoard(id)
    const t = setInterval(() => { if (document.visibilityState === 'visible') loadBoard(id) }, 8000)
    return () => clearInterval(t)
  }, [id])

  useEffect(() => {
    const k = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key === 'z' && !(e.target as HTMLElement)?.closest?.('input, textarea')) { e.preventDefault(); undo(id) }
    }
    window.addEventListener('keydown', k)
    return () => window.removeEventListener('keydown', k)
  }, [id])

  const b = s.boards[id]
  const info = boards.find(x => x.id === id)!
  return (
    <>
      <div class="page-head" style={{ marginBottom: '.7rem' }}>
        <h1 style={{ flex: 'none', marginRight: '.6rem' }}>Whiteboard</h1>
        <div class="chips" style={{ flex: 1 }}>
          {boards.map(x => <Chip key={x.id} color={C.board} on={x.id === id} onClick={() => (x.id === id ? setNameDialog('edit') : setCurrent(x.id))}>{x.name}</Chip>)}
          <Chip color="var(--muted)" dashed onClick={() => setNameDialog('new')}>+ Board</Chip>
        </div>
      </div>
      <div class="sec tools" style={{ padding: '.5rem', '--c': C.board }}>
        {([['pen', '✏️ Pen'], ['highlighter', '🖍 Highlighter'], ['eraser', '🩹 Eraser'], ['note', '🗒 Note']] as [Mode, string][])
          .map(([m, l]) => <Chip key={m} color={C.board} on={mode === m} onClick={() => setMode(m)}>{l}</Chip>)}
        {(mode === 'pen' || mode === 'highlighter') && <>
          <span style={{ width: '.4rem' }} />
          <ColorPicker value={ink} onChange={setInk} options={INKS} />
          <span style={{ width: '.4rem' }} />
          {SIZES.map(sz => <button key={sz} class={sz === size ? 'sizebtn on' : 'sizebtn'} onClick={() => setSize(sz)} aria-label={`Size ${sz}`}><i style={{ width: sz / 3 + 3 + 'px', height: sz / 3 + 3 + 'px' }} /></button>)}
        </>}
        {mode === 'note' && <span style={{ color: 'var(--muted)' }}>Click the board where the note should go.</span>}
        <span style={{ flex: 1 }} />
        <Btn sm onClick={() => undo(id)} disabled={!canUndo(id)} title="Undo (Ctrl+Z)">↶ Undo</Btn>
        <Btn sm onClick={() => saveBoardPicture(id)}>Save to Nextcloud</Btn>
        <Btn sm onClick={() => downloadBoardPicture(id)}>Download</Btn>
        <Btn sm kind="danger" onClick={() => setConfirmClear(true)}>Clear…</Btn>
      </div>
      <BoardCanvas id={id} mode={mode} ink={ink} size={size} onNoteAt={(x, y) => setNoteAt([x, y])} onEditNote={setEditNote} />
      {b?.updatedAt && <div style={{ color: 'var(--faint)', fontSize: '.85rem', marginTop: '.5rem' }}>Saved in Nextcloud · last change {clock(b.updatedAt)}{b.updatedBy ? ` by ${b.updatedBy}` : ''}</div>}

      {noteAt && <NoteDialog note={null} onClose={() => setNoteAt(null)} onSave={(text, color) =>
        changeBoard(id, { kind: 'putNote', note: { id: newBoardId(), x: noteAt[0], y: noteAt[1], text, color, by: noteAuthor(), at: new Date() } })} />}
      {editNote && <NoteDialog note={editNote} onClose={() => setEditNote(null)} onDelete={() => changeBoard(id, { kind: 'removeNote', id: editNote.id })}
        onSave={(text, color) => changeBoard(id, { kind: 'putNote', note: { ...editNote, text, color } })} />}
      {confirmClear && (
        <Dialog title="Clear this board?" onClose={() => setConfirmClear(false)} color={C.board} footer={<>
          <Btn onClick={() => setConfirmClear(false)}>Cancel</Btn>
          <Btn onClick={async () => { await saveBoardPicture(id); changeBoard(id, { kind: 'clear' }); setConfirmClear(false) }}>Save picture, then clear</Btn>
          <Btn kind="pri" color="var(--bad)" onClick={() => { changeBoard(id, { kind: 'clear' }); setConfirmClear(false) }}>Clear</Btn>
        </>}>
          <p style={{ margin: 0, color: 'var(--muted)' }}>Everything on it is erased on every device. Tip: save a picture first to keep a copy in Nextcloud.</p>
        </Dialog>
      )}
      {nameDialog && <BoardNameDialog initial={nameDialog === 'edit' ? info.name : ''} canDelete={nameDialog === 'edit' && boards.length > 1}
        onDelete={() => deleteBoard(id)} onClose={() => setNameDialog(null)}
        onSave={async name => {
          if (nameDialog === 'new') { const nid = await addBoard(name); if (nid) setCurrent(nid) } else if (name !== info.name) renameBoard(id, name)
        }} />}
    </>
  )
}

function BoardCanvas({ id, mode, ink, size, onNoteAt, onEditNote }: { id: string; mode: Mode; ink: string; size: number; onNoteAt: (x: number, y: number) => void; onEditNote: (n: Note) => void }) {
  const s = useApp()
  const board = s.boards[id] ?? emptyBoard()
  const [live, setLive] = useState<number[]>([])
  const [erased, setErased] = useState<string[]>([])
  const wrap = useRef<HTMLDivElement>(null)
  const drawing = useRef(false)
  const tool: Tool = mode === 'highlighter' ? 'highlighter' : 'pen'
  const liveStroke: Stroke | null = live.length >= 2 ? { id: 'live', color: ink, width: size, tool, points: live, by: null, at: null } : null
  const ref = useStrokeCanvas(board, liveStroke, erased)

  const toBoard = (e: PointerEvent): [number, number] => {
    const r = wrap.current!.getBoundingClientRect()
    const cl = (v: number) => Math.max(0, Math.min(BOARD_SCALE, Math.round(v)))
    return [cl((e.clientX - r.left) / r.width * BOARD_SCALE), cl((e.clientY - r.top) / r.height * BOARD_SCALE)]
  }
  const erase = (x: number, y: number) => {
    const hit = hitStrokes(board.strokes, x, y, 180)
    if (hit.length) setErased(prev => Array.from(new Set([...prev, ...hit])))
  }
  const down = (e: PointerEvent) => {
    if ((e.target as HTMLElement).closest('.note')) return
    const [x, y] = toBoard(e)
    if (mode === 'note') { onNoteAt(x, y); return }
    drawing.current = true
    wrap.current!.setPointerCapture(e.pointerId)
    if (mode === 'eraser') erase(x, y); else setLive([x, y])
  }
  const move = (e: PointerEvent) => {
    if (!drawing.current) return
    const pts = (e.getCoalescedEvents?.() ?? [e]) as PointerEvent[]
    if (mode === 'eraser') { const [x, y] = toBoard(e); erase(x, y); return }
    setLive(l => { const n = [...l]; for (const p of pts) n.push(...toBoard(p)); return n })
  }
  const up = () => {
    if (!drawing.current) return
    drawing.current = false
    if (mode === 'eraser') {
      if (erased.length) changeBoard(id, { kind: 'removeStrokes', ids: erased })
      setErased([])
    } else if (live.length >= 2) {
      changeBoard(id, { kind: 'addStroke', stroke: { id: newBoardId(), color: ink, width: size, tool, points: simplify(live), by: noteAuthor(), at: new Date() } })
      setLive([])
    }
  }
  const cursor = mode === 'note' ? 'copy' : mode === 'eraser' ? 'cell' : 'crosshair'
  return (
    <div ref={wrap} class="boardwrap dots" style={{ cursor }} onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={() => { drawing.current = false; setLive([]); setErased([]) }}>
      <canvas ref={ref} />
      {board.notes.map(n => <StickyNote key={n.id} id={id} n={n} wrap={wrap} onEdit={() => onEditNote(n)} />)}
      {!board.strokes.length && !board.notes.length && !live.length && <div class="board-hint">Draw with the mouse or a pen, or pick Note to stick a note on the board</div>}
    </div>
  )
}

function StickyNote({ id, n, wrap, onEdit }: { id: string; n: Note; wrap: { current: HTMLDivElement | null }; onEdit: () => void }) {
  const [drag, setDrag] = useState<[number, number] | null>(null)
  const start = useRef<{ x: number; y: number; moved: boolean } | null>(null)
  let h = 0
  for (const ch of n.id) h = (h * 31 + ch.charCodeAt(0)) | 0
  const tilt = ((h % 5 + 5) % 5 - 2) * 0.8
  const down = (e: PointerEvent) => {
    e.stopPropagation()
    start.current = { x: e.clientX, y: e.clientY, moved: false }
    ;(e.currentTarget as HTMLElement).setPointerCapture(e.pointerId)
  }
  const move = (e: PointerEvent) => {
    const st = start.current
    if (!st) return
    const dx = e.clientX - st.x, dy = e.clientY - st.y
    if (Math.abs(dx) + Math.abs(dy) > 4) st.moved = true
    if (st.moved) setDrag([dx, dy])
  }
  const up = (e: PointerEvent) => {
    e.stopPropagation()
    const st = start.current
    start.current = null
    if (!st) return
    if (!st.moved) { setDrag(null); onEdit(); return }
    const r = wrap.current!.getBoundingClientRect()
    const nx = Math.max(0, Math.min(BOARD_SCALE - 500, Math.round(n.x + (e.clientX - st.x) / r.width * BOARD_SCALE)))
    const ny = Math.max(0, Math.min(BOARD_SCALE - 500, Math.round(n.y + (e.clientY - st.y) / r.height * BOARD_SCALE)))
    setDrag(null)
    changeBoard(id, { kind: 'putNote', note: { ...n, x: nx, y: ny } })
  }
  const who = [n.by, n.at && clock(n.at)].filter(Boolean).join(' · ')
  return (
    <div class="note" onPointerDown={down} onPointerMove={move} onPointerUp={up}
      style={{ left: n.x / 100 + '%', top: n.y / 100 + '%', background: n.color, transform: `translate(${drag?.[0] ?? 0}px, ${drag?.[1] ?? 0}px) rotate(${tilt}deg)`, zIndex: drag ? 5 : 1 }}>
      {n.text}
      {who && <small>{who}</small>}
    </div>
  )
}

function NoteDialog({ note, onSave, onDelete, onClose }: { note: Note | null; onSave: (text: string, color: string) => void; onDelete?: () => void; onClose: () => void }) {
  const [text, setText] = useState(note?.text ?? '')
  const [color, setColor] = useState(note?.color ?? NOTE_COLORS[0])
  return (
    <Dialog title={note ? 'Edit note' : 'New note'} onClose={onClose} color={C.board} footer={<>
      {onDelete && <Btn kind="danger" class="left" onClick={() => { onDelete(); onClose() }}>Delete</Btn>}
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.board} disabled={!text.trim()} onClick={() => { onSave(text.trim(), color); onClose() }}>Save</Btn>
    </>}>
      <div class="form">
        <textarea class="field" rows={4} placeholder="Note" aria-label="Note" value={text} onInput={e => setText(e.currentTarget.value)} autoFocus style={{ background: color, color: '#1e2230' }} />
        <ColorPicker value={color} onChange={setColor} options={NOTE_COLORS} round={false} />
      </div>
    </Dialog>
  )
}

function BoardNameDialog({ initial, canDelete, onSave, onDelete, onClose }: { initial: string; canDelete: boolean; onSave: (n: string) => void; onDelete: () => void; onClose: () => void }) {
  const [name, setName] = useState(initial)
  const ok = name.trim()
  return (
    <Dialog title={initial ? 'Board' : 'New board'} onClose={onClose} color={C.board} footer={<>
      {canDelete && <Btn kind="danger" class="left" onClick={() => { onDelete(); onClose() }}>Delete board</Btn>}
      <Btn onClick={onClose}>Cancel</Btn>
      <Btn kind="pri" color={C.board} disabled={!ok} onClick={() => { onSave(name.trim()); onClose() }}>Save</Btn>
    </>}>
      <input class="field" placeholder="Board name" aria-label="Board name" value={name} onInput={e => setName(e.currentTarget.value)} autoFocus
        onKeyDown={e => { if (e.key === 'Enter' && ok) { onSave(name.trim()); onClose() } }} />
    </Dialog>
  )
}
