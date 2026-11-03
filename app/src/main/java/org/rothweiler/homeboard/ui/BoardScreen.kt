package org.rothweiler.homeboard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.rothweiler.homeboard.core.BOARD_ASPECT
import org.rothweiler.homeboard.core.BOARD_SCALE
import org.rothweiler.homeboard.core.Board
import org.rothweiler.homeboard.core.BoardGeometry
import org.rothweiler.homeboard.core.BoardOp
import org.rothweiler.homeboard.core.Note
import org.rothweiler.homeboard.core.Stroke
import org.rothweiler.homeboard.core.Tool
import java.time.LocalDateTime
import kotlin.math.roundToInt

private val INKS = listOf("#1e2230", "#f0444f", "#ff7a3d", "#ffc24b", "#22b573", "#2d9cdb", "#8b5cf6", "#ec4899")
private val NOTE_COLORS = listOf("#fff3a3", "#c9f2d8", "#cfe8ff", "#ffd6e7", "#e6dcff")
private val SIZES = listOf(4, 8, 16)   // thousandths of the board width

private enum class Mode { PEN, HIGHLIGHTER, ERASER, NOTE }

/* ---------------------------------------------------------------- drawing (shared by screen, preview and PNG) */

private fun strokeColor(s: Stroke): Color {
    val c = hexColor(s.color, Color(0xFF1E2230))
    return if (s.tool == Tool.HIGHLIGHTER) c.copy(alpha = 0.35f) else c
}

private fun widthPx(s: Stroke, w: Float) = s.width / 1000f * w * (if (s.tool == Tool.HIGHLIGHTER) 3f else 1f)

private fun DrawScope.drawStroke(s: Stroke) {
    val w = size.width; val h = size.height
    val pts = s.points
    val px = { i: Int -> pts[i] / BOARD_SCALE.toFloat() * w }
    val py = { i: Int -> pts[i + 1] / BOARD_SCALE.toFloat() * h }
    val sw = widthPx(s, w)
    if (pts.size == 2) { drawCircle(strokeColor(s), sw / 2, Offset(px(0), py(0))); return }
    val path = Path().apply {
        moveTo(px(0), py(0))
        var i = 2
        while (i + 1 < pts.size) {
            // Smooth curve through the midpoints.
            val mx = (px(i - 2) + px(i)) / 2; val my = (py(i - 2) + py(i)) / 2
            quadraticBezierTo(px(i - 2), py(i - 2), mx, my)
            i += 2
        }
        lineTo(px(pts.size - 2), py(pts.size - 2))
    }
    drawPath(path, strokeColor(s), style = DrawStroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawDots(color: Color) {
    val step = size.width / 48f
    var y = step / 2
    while (y < size.height) {
        var x = step / 2
        while (x < size.width) { drawCircle(color, 1.4f, Offset(x, y)); x += step }
        y += step
    }
}

/** Renders a board to PNG bytes (for "Save as picture"). */
object BoardRender {
    fun png(b: Board, width: Int): ByteArray {
        val height = (width / BOARD_ASPECT).roundToInt()
        val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
        }
        fun x(v: Int) = v / BOARD_SCALE.toFloat() * width
        fun y(v: Int) = v / BOARD_SCALE.toFloat() * height
        for (s in b.strokes) {
            val col = android.graphics.Color.parseColor(s.color.take(7))
            paint.color = col
            paint.alpha = if (s.tool == Tool.HIGHLIGHTER) 90 else 255
            paint.strokeWidth = s.width / 1000f * width * (if (s.tool == Tool.HIGHLIGHTER) 3f else 1f)
            val p = android.graphics.Path()
            val pts = s.points
            p.moveTo(x(pts[0]), y(pts[1]))
            var i = 2
            while (i + 1 < pts.size) {
                p.quadTo(x(pts[i - 2]), y(pts[i - 1]), (x(pts[i - 2]) + x(pts[i])) / 2, (y(pts[i - 1]) + y(pts[i + 1])) / 2)
                i += 2
            }
            p.lineTo(x(pts[pts.size - 2]), y(pts[pts.size - 1]))
            if (pts.size == 2) { paint.style = android.graphics.Paint.Style.FILL; c.drawCircle(x(pts[0]), y(pts[1]), paint.strokeWidth / 2, paint); paint.style = android.graphics.Paint.Style.STROKE }
            else c.drawPath(p, paint)
        }
        // Sticky notes
        val noteW = width * 0.19f
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val text = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E2230.toInt(); textSize = width * 0.017f }
        for (n in b.notes) {
            val left = x(n.x); val top = y(n.y)
            val layout = android.text.StaticLayout.Builder.obtain(n.text, 0, n.text.length, text, (noteW - width * 0.02f).toInt()).build()
            val h = maxOf(width * 0.11f, layout.height + width * 0.03f)
            fill.color = android.graphics.Color.parseColor(n.color.take(7))
            c.drawRoundRect(left, top, left + noteW, top + h, 8f, 8f, fill)
            c.save(); c.translate(left + width * 0.01f, top + width * 0.012f); layout.draw(c); c.restore()
        }
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}

/** Read-only small view of a board (used on Today). */
@Composable
fun BoardPreview(vm: HomeViewModel, id: String, modifier: Modifier = Modifier) {
    LaunchedEffect(id) { vm.loadBoard(id) }
    val b = vm.boardContents[id] ?: Board()
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(BOARD_ASPECT).clip(RoundedCornerShape(10.dp)).background(Color.White).border(1.dp, HB.line, RoundedCornerShape(10.dp))) {
        val w = maxWidth
        Canvas(Modifier.fillMaxSize()) { b.strokes.forEach { drawStroke(it) } }
        b.notes.forEach { n ->
            Box(Modifier.offset(x = w * (n.x / BOARD_SCALE.toFloat()), y = w / BOARD_ASPECT * (n.y / BOARD_SCALE.toFloat()))
                .width(w * 0.19f).heightIn(min = w * 0.11f).background(hexColor(n.color, Color(0xFFFFF3A3)), RoundedCornerShape(3.dp)).padding(3.dp)) {
                Text(n.text, fontSize = (w.value * 0.016f).sp, color = Color(0xFF1E2230), lineHeight = (w.value * 0.02f).sp)
            }
        }
        if (b.strokes.isEmpty() && b.notes.isEmpty()) Text("Empty — tap to draw", color = HB.faint, modifier = Modifier.align(Alignment.Center))
    }
}

/* ---------------------------------------------------------------- the Board tab */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoardScreen(vm: HomeViewModel, wide: Boolean, initialBoard: String? = null) {
    val boards = vm.boardList()
    var current by rememberSaveable { mutableStateOf(initialBoard ?: boards.first().id) }
    if (boards.none { it.id == current }) current = boards.first().id
    var mode by rememberSaveable { mutableStateOf(Mode.PEN) }
    var ink by rememberSaveable { mutableStateOf(INKS[0]) }
    var size by rememberSaveable { mutableStateOf(SIZES[1]) }
    var newNoteAt by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var editNote by remember { mutableStateOf<Note?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var addingBoard by remember { mutableStateOf(false) }
    var editingBoard by remember { mutableStateOf(false) }

    // Pick up other devices' drawing every few seconds while the board is open.
    LaunchedEffect(current) { while (true) { vm.loadBoard(current); delay(8000) } }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Whiteboard", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 12.dp))
            boards.forEach { b ->
                ChipButton(b.name, on = b.id == current, color = HB.board) { if (b.id == current) editingBoard = true else current = b.id }
            }
            ChipButton("+ Board") { addingBoard = true }
        }
        // Toolbar
        FlowRow(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(HB.panel).border(1.dp, HB.line, RoundedCornerShape(16.dp)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(Mode.PEN to "✏️ Pen", Mode.HIGHLIGHTER to "🖍 Highlighter", Mode.ERASER to "🩹 Eraser", Mode.NOTE to "🗒 Note").forEach { (m, l) ->
                ChipButton(l, on = mode == m, color = HB.board) { mode = m }
            }
            if (mode == Mode.PEN || mode == Mode.HIGHLIGHTER) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(46.dp)) {
                    INKS.forEach { c ->
                        Box(Modifier.size(34.dp).clip(CircleShape).background(hexColor(c))
                            .border(if (c == ink) 3.dp else 0.dp, if (c == ink) HB.text else Color.Transparent, CircleShape).clickable { ink = c })
                    }
                    CustomColorSwatch(ink, INKS, 34.dp) { ink = it }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(46.dp)) {
                    SIZES.forEach { sz ->
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(if (sz == size) HB.board.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { size = sz }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size((sz + 3).dp).clip(CircleShape).background(HB.text))
                        }
                    }
                }
            }
            if (mode == Mode.NOTE) Text("Tap the board where the note should go.", color = HB.muted, modifier = Modifier.align(Alignment.CenterVertically))
            Box(Modifier.weight(1f))
            PlainButton("↶ Undo") { vm.undo(current) }
            PlainButton("Save as picture") { vm.saveBoardPicture(current) }
            PlainButton("Clear…", color = HB.bad) { confirmClear = true }
        }
        BoardCanvas(vm, current, mode, ink, size, onNoteAt = { newNoteAt = it }, onEditNote = { editNote = it })
        val b = vm.boardContents[current]
        if (b?.updatedAt != null) Text("Saved in Nextcloud · last change ${fmtTime(b.updatedAt.toLocalTime())}${b.updatedBy?.let { " by $it" } ?: ""}",
            color = HB.faint, fontSize = 13.sp)
    }

    newNoteAt?.let { (x, y) ->
        NoteDialog(null) { text, color ->
            if (text != null) vm.changeBoard(current, BoardOp.PutNote(Note(Board.newId(), x, y, text, color, vm.noteAuthor(), LocalDateTime.now())))
            newNoteAt = null
        }
    }
    editNote?.let { n ->
        NoteDialog(n, onDelete = { vm.changeBoard(current, BoardOp.RemoveNote(n.id)); editNote = null }) { text, color ->
            if (text != null) vm.changeBoard(current, BoardOp.PutNote(n.copy(text = text, color = color)))
            editNote = null
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear this board?") },
        text = { Text("Everything on it is erased on every device. Tip: \"Save as picture\" first to keep a copy in Nextcloud.") },
        confirmButton = { TextButton(onClick = { vm.changeBoard(current, BoardOp.Clear); confirmClear = false }) { Text("Clear", color = HB.bad) } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.saveBoardPicture(current); vm.changeBoard(current, BoardOp.Clear); confirmClear = false }) { Text("Save picture, then clear") }
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        },
    )
    if (addingBoard) BoardNameDialog(null, onDelete = null) { name -> if (name != null) vm.addBoard(name) { current = it }; addingBoard = false }
    if (editingBoard) {
        val info = boards.first { it.id == current }
        BoardNameDialog(info.name, onDelete = if (boards.size > 1) ({ vm.deleteBoard(info.id); editingBoard = false }) else null) { name ->
            if (name != null && name != info.name) vm.renameBoard(info.id, name)
            editingBoard = false
        }
    }
}

@Composable
private fun BoardCanvas(vm: HomeViewModel, id: String, mode: Mode, ink: String, size: Int,
                        onNoteAt: (Pair<Int, Int>) -> Unit, onEditNote: (Note) -> Unit) {
    val board = vm.boardContents[id] ?: Board()
    val live = remember { mutableStateListOf<Int>() }        // points of the stroke being drawn
    val erased = remember { mutableStateListOf<String>() }   // strokes the eraser has touched so far
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(BOARD_ASPECT).shadow(2.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
            .background(Color.White).border(1.dp, HB.line, RoundedCornerShape(16.dp))
    ) {
        val wPx = with(density) { maxWidth.toPx() }
        val hPx = with(density) { maxHeight.toPx() }
        fun toBoard(o: Offset) = Pair((o.x / wPx * BOARD_SCALE).roundToInt().coerceIn(0, BOARD_SCALE), (o.y / hPx * BOARD_SCALE).roundToInt().coerceIn(0, BOARD_SCALE))

        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(mode, ink, size, id) {
                    if (mode == Mode.NOTE) {
                        detectTapGestures { o -> onNoteAt(toBoard(o)) }
                    } else {
                        detectDragGestures(
                            onDragStart = { o ->
                                val (x, y) = toBoard(o)
                                val cur = vm.boardContents[id] ?: Board()
                                if (mode == Mode.ERASER) erased.addAll(BoardGeometry.hit(cur.strokes, x, y, 180) - erased.toSet())
                                else { live.clear(); live.add(x); live.add(y) }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val (x, y) = toBoard(change.position)
                                if (mode == Mode.ERASER) {
                                    val cur = vm.boardContents[id] ?: Board()
                                    erased.addAll(BoardGeometry.hit(cur.strokes, x, y, 180) - erased.toSet())
                                } else { live.add(x); live.add(y) }
                            },
                            onDragEnd = {
                                if (mode == Mode.ERASER) {
                                    if (erased.isNotEmpty()) vm.changeBoard(id, BoardOp.RemoveStrokes(erased.toSet()))
                                    erased.clear()
                                } else if (live.size >= 2) {
                                    val s = Stroke(Board.newId(), ink, size, if (mode == Mode.HIGHLIGHTER) Tool.HIGHLIGHTER else Tool.PEN,
                                        BoardGeometry.simplify(live.toList()), vm.noteAuthor(), LocalDateTime.now())
                                    vm.changeBoard(id, BoardOp.AddStroke(s))
                                    live.clear()
                                }
                            },
                            onDragCancel = { live.clear(); erased.clear() },
                        )
                    }
                }
        ) {
            drawDots(Color(0xFFE8E1D6))
            board.strokes.forEach { s -> if (s.id !in erased) drawStroke(s) }
            if (live.size >= 2) drawStroke(Stroke("live", ink, size, if (mode == Mode.HIGHLIGHTER) Tool.HIGHLIGHTER else Tool.PEN, live.toList(), null, null))
        }
        // Sticky notes on top; drag to move, tap to edit.
        board.notes.forEach { n -> StickyNote(vm, id, n, maxWidth, wPx, hPx, onEditNote) }
        if (board.strokes.isEmpty() && board.notes.isEmpty() && live.isEmpty())
            Text("Draw with your finger, or pick Note to stick a note on the board", color = HB.faint, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
private fun StickyNote(vm: HomeViewModel, boardId: String, n: Note, boardW: androidx.compose.ui.unit.Dp, wPx: Float, hPx: Float, onEdit: (Note) -> Unit) {
    var drag by remember(n.id, n.x, n.y) { mutableStateOf(Offset.Zero) }
    val baseX = n.x / BOARD_SCALE.toFloat() * wPx
    val baseY = n.y / BOARD_SCALE.toFloat() * hPx
    val tilt = ((n.id.hashCode() % 5) - 2) * 0.8f
    Column(
        Modifier
            .offset { IntOffset((baseX + drag.x).roundToInt(), (baseY + drag.y).roundToInt()) }
            .width(boardW * 0.19f)
            .heightIn(min = boardW * 0.11f)
            .rotate(tilt)
            .shadow(4.dp, RoundedCornerShape(6.dp))
            .background(hexColor(n.color, Color(0xFFFFF3A3)), RoundedCornerShape(6.dp))
            .pointerInput(n.id) {
                detectDragGestures(
                    onDrag = { change, amount -> change.consume(); drag += amount },
                    onDragEnd = {
                        val nx = ((baseX + drag.x) / wPx * BOARD_SCALE).roundToInt().coerceIn(0, BOARD_SCALE - 500)
                        val ny = ((baseY + drag.y) / hPx * BOARD_SCALE).roundToInt().coerceIn(0, BOARD_SCALE - 500)
                        vm.changeBoard(boardId, BoardOp.PutNote(n.copy(x = nx, y = ny)))
                    },
                )
            }
            .pointerInput(n.id, "tap") { detectTapGestures { onEdit(n) } }
            .padding(12.dp)
    ) {
        Text(n.text, color = Color(0xFF1E2230), fontSize = 18.sp, fontFamily = FontFamily.Cursive, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
        val who = listOfNotNull(n.by, n.at?.let { fmtTime(it.toLocalTime()) }).joinToString(" · ")
        if (who.isNotEmpty()) Text(who, color = Color(0x99000000), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteDialog(note: Note?, onDelete: (() -> Unit)? = null, onDone: (String?, String) -> Unit) {
    var text by remember { mutableStateOf(note?.text ?: "") }
    var color by remember { mutableStateOf(note?.color ?: NOTE_COLORS[0]) }
    AlertDialog(
        onDismissRequest = { onDone(null, color) },
        title = { Text(if (note == null) "New note" else "Edit note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Note") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NOTE_COLORS.forEach { c ->
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(hexColor(c))
                            .border(3.dp, if (c == color) HB.text else Color.Transparent, RoundedCornerShape(8.dp)).clickable { color = c })
                    }
                    CustomColorSwatch(color, NOTE_COLORS, 44.dp, RoundedCornerShape(8.dp)) { color = it }
                }
            }
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onDone(text.trim(), color) }) { Text("Save", color = HB.board) } },
        dismissButton = {
            Row {
                if (onDelete != null) ConfirmButton("Remove") { onDelete() }
                TextButton(onClick = { onDone(null, color) }) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun BoardNameDialog(name: String?, onDelete: (() -> Unit)?, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(name ?: "") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(if (name == null) "New board" else "Board") },
        text = { OutlinedTextField(text, { text = it }, label = { Text("Board name") }, singleLine = true, modifier = Modifier.fillMaxWidth().widthIn(min = 260.dp)) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onDone(text.trim()) }) { Text(if (name == null) "Create" else "Save", color = HB.board) } },
        dismissButton = {
            Row {
                if (onDelete != null) ConfirmButton("Delete board") { onDelete() }
                TextButton(onClick = { onDone(null) }) { Text("Cancel") }
            }
        },
    )
}
