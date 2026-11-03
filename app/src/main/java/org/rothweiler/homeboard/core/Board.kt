package org.rothweiler.homeboard.core

import java.time.LocalDateTime
import java.util.UUID

/*
 * Whiteboards. Each board lives in HomeBoard/boards/<id>.json. Coordinates are stored
 * relative to a fixed 16:9 canvas (0..10000 on each axis) so drawings line up on every
 * screen size. Every change is applied to the latest copy of the file (with an ETag
 * check), so two people drawing at the same time both keep their work.
 */

const val BOARD_SCALE = 10000
const val BOARD_ASPECT = 16f / 9f

enum class Tool { PEN, HIGHLIGHTER }

data class Stroke(
    val id: String,
    val color: String,       // "#rrggbb"
    val width: Int,          // in thousandths of the board width
    val tool: Tool,
    val points: List<Int>,   // x0, y0, x1, y1, ... each 0..BOARD_SCALE
    val by: String?,
    val at: LocalDateTime?,
)

data class Note(
    val id: String,
    val x: Int, val y: Int,  // top-left, 0..BOARD_SCALE
    val text: String,
    val color: String,
    val by: String?,
    val at: LocalDateTime?,
)

data class BoardInfo(val id: String, val name: String)

data class Board(
    val strokes: List<Stroke> = emptyList(),
    val notes: List<Note> = emptyList(),
    val updatedBy: String? = null,
    val updatedAt: LocalDateTime? = null,
) {
    fun toJson(): String = Json.write(linkedMapOf(
        "version" to 1,
        "updatedBy" to updatedBy,
        "updatedAt" to updatedAt?.toString(),
        "strokes" to strokes.map {
            linkedMapOf("id" to it.id, "color" to it.color, "width" to it.width, "tool" to it.tool.name.lowercase(),
                "by" to it.by, "at" to it.at?.toString(), "points" to it.points)
        },
        "notes" to notes.map {
            linkedMapOf("id" to it.id, "x" to it.x, "y" to it.y, "text" to it.text, "color" to it.color, "by" to it.by, "at" to it.at?.toString())
        },
    ), "") + "\n"

    companion object {
        private fun time(s: String?) = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

        fun fromJson(text: String): Board {
            if (text.isBlank()) return Board()
            val o = Json.parse(text).obj()
            return Board(
                strokes = o["strokes"].arr().map { it.obj() }.mapNotNull { s ->
                    val id = s.str("id") ?: return@mapNotNull null
                    val pts = s["points"].arr().mapNotNull { (it as? Number)?.toInt()?.coerceIn(0, BOARD_SCALE) }
                    if (pts.size < 2) return@mapNotNull null
                    Stroke(id, s.str("color") ?: "#1e2230", s.int("width", 8).coerceIn(1, 80),
                        if (s.str("tool") == "highlighter") Tool.HIGHLIGHTER else Tool.PEN,
                        if (pts.size % 2 == 0) pts else pts.dropLast(1), s.str("by"), time(s.str("at")))
                },
                notes = o["notes"].arr().map { it.obj() }.mapNotNull { n ->
                    val id = n.str("id") ?: return@mapNotNull null
                    Note(id, n.int("x").coerceIn(0, BOARD_SCALE), n.int("y").coerceIn(0, BOARD_SCALE), n.str("text") ?: "",
                        n.str("color") ?: "#fff3a3", n.str("by"), time(n.str("at")))
                },
                updatedBy = o.str("updatedBy"),
                updatedAt = time(o.str("updatedAt")),
            )
        }

        fun newId() = UUID.randomUUID().toString().take(10)
    }
}

/** A change to a board. Applied to whatever the latest saved copy is. */
sealed class BoardOp {
    data class AddStroke(val stroke: Stroke) : BoardOp()
    data class RemoveStrokes(val ids: Set<String>) : BoardOp()
    data class PutNote(val note: Note) : BoardOp()          // add or replace by id
    data class RemoveNote(val id: String) : BoardOp()
    data object Clear : BoardOp()

    fun apply(b: Board): Board = when (this) {
        is AddStroke -> if (b.strokes.any { it.id == stroke.id }) b else b.copy(strokes = b.strokes + stroke)
        is RemoveStrokes -> b.copy(strokes = b.strokes.filter { it.id !in ids })
        is PutNote -> b.copy(notes = if (b.notes.any { it.id == note.id }) b.notes.map { if (it.id == note.id) note else it } else b.notes + note)
        is RemoveNote -> b.copy(notes = b.notes.filter { it.id != id })
        Clear -> b.copy(strokes = emptyList(), notes = emptyList())
    }
}

class BoardStore(private val dav: DavClient, folder: String) {
    private val dir = folder.trim('/').ifEmpty { "HomeBoard" } + "/boards"
    fun path(id: String) = "$dir/$id.json"

    fun load(id: String): Board = dav.getFile(path(id))?.let { Board.fromJson(it.first) } ?: Board()

    fun apply(id: String, ops: List<BoardOp>, by: String?): Board {
        val p = path(id)
        repeat(6) { attempt ->
            val listed = if (attempt > 0) dav.fileEtag(p) else null
            val got = dav.getFile(p)
            val cur = got?.let { Board.fromJson(it.first) } ?: Board()
            val next = ops.fold(cur) { b, op -> op.apply(b) }.copy(updatedBy = by, updatedAt = LocalDateTime.now())
            if (dav.putFile(p, next.toJson(), listed ?: got?.second, create = got == null)) return next
            Thread.sleep(120L * (attempt + 1))
        }
        throw DavException("Nextcloud kept refusing to save the board. Try again in a moment.")
    }

    fun delete(id: String) {
        runCatching { dav.deleteFile(path(id)) }
    }
}

object BoardGeometry {
    /** Strokes touched by an eraser circle at (x, y) with radius r (board units). */
    fun hit(strokes: List<Stroke>, x: Int, y: Int, r: Int): Set<String> {
        val r2 = r.toLong() * r
        return strokes.filter { s ->
            val pts = s.points
            val pad = (s.width * BOARD_SCALE / 1000 / 2).toLong()
            val rr = (r + pad) * (r + pad)
            var hit = false
            var i = 0
            while (i + 1 < pts.size && !hit) {
                val x1 = pts[i]; val y1 = pts[i + 1]
                val x2 = if (i + 3 < pts.size) pts[i + 2] else x1
                val y2 = if (i + 3 < pts.size) pts[i + 3] else y1
                if (distSqToSegment(x, y, x1, y1, x2, y2) <= maxOf(r2, rr)) hit = true
                i += 2
            }
            hit
        }.map { it.id }.toSet()
    }

    private fun distSqToSegment(px: Int, py: Int, x1: Int, y1: Int, x2: Int, y2: Int): Long {
        val dx = (x2 - x1).toDouble(); val dy = (y2 - y1).toDouble()
        val len = dx * dx + dy * dy
        val t = if (len == 0.0) 0.0 else (((px - x1) * dx + (py - y1) * dy) / len).coerceIn(0.0, 1.0)
        val cx = x1 + t * dx; val cy = y1 + t * dy
        val ex = px - cx; val ey = py - cy
        return (ex * ex + ey * ey).toLong()
    }

    /** Drops points that are closer than [minGap] to the previous kept one (keeps files small). */
    fun simplify(points: List<Int>, minGap: Int = 12): List<Int> {
        if (points.size <= 4) return points
        val out = ArrayList<Int>(points.size)
        out.add(points[0]); out.add(points[1])
        var lx = points[0]; var ly = points[1]
        var i = 2
        while (i + 1 < points.size) {
            val x = points[i]; val y = points[i + 1]
            val last = i + 2 >= points.size
            if (last || Math.abs(x - lx) + Math.abs(y - ly) >= minGap) { out.add(x); out.add(y); lx = x; ly = y }
            i += 2
        }
        return out
    }
}
