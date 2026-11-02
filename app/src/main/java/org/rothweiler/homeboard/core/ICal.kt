package org.rothweiler.homeboard.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** One iCalendar property line, e.g. DTSTART;TZID=America/Chicago:20261102T090000 */
class ICalProp(val name: String, val params: MutableMap<String, String>, var value: String) {
    fun param(n: String) = params[n.uppercase()]
}

/** A BEGIN:X ... END:X block. Keeps every property so unknown ones survive a round trip. */
class ICalComponent(val name: String) {
    val props = mutableListOf<ICalProp>()
    val children = mutableListOf<ICalComponent>()

    fun get(n: String): ICalProp? = props.firstOrNull { it.name == n }
    fun all(n: String): List<ICalProp> = props.filter { it.name == n }
    fun text(n: String): String? = get(n)?.let { ICal.unescape(it.value) }
    fun remove(n: String) { props.removeAll { it.name == n } }
    fun set(n: String, value: String, params: Map<String, String> = emptyMap()) {
        val idx = props.indexOfFirst { it.name == n }
        val p = ICalProp(n, params.toMutableMap(), value)
        if (idx >= 0) { props.removeAll { it.name == n }; props.add(minOf(idx, props.size), p) } else props.add(p)
    }
    fun setText(n: String, value: String?) { if (value.isNullOrEmpty()) remove(n) else set(n, ICal.escape(value)) }
    fun child(n: String): ICalComponent? = children.firstOrNull { it.name == n }
}

object ICal {
    private val UTC_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val LOCAL_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** Parses calendar text into its top-level components (normally one VCALENDAR). */
    fun parse(text: String): List<ICalComponent> {
        val lines = unfold(text)
        val roots = mutableListOf<ICalComponent>()
        val stack = ArrayDeque<ICalComponent>()
        for (line in lines) {
            if (line.isBlank()) continue
            val p = parseLine(line) ?: continue
            when (p.name) {
                "BEGIN" -> {
                    val c = ICalComponent(p.value.trim().uppercase())
                    if (stack.isEmpty()) roots.add(c) else stack.last().children.add(c)
                    stack.addLast(c)
                }
                "END" -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.lastOrNull()?.props?.add(p)
            }
        }
        return roots
    }

    fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        for (raw in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out.last() + raw.substring(1)
            } else out.add(raw)
        }
        return out
    }

    fun parseLine(line: String): ICalProp? {
        // Find the ':' that separates name/params from value, ignoring ones inside quotes.
        var inQuote = false
        var colon = -1
        for (idx in line.indices) {
            val c = line[idx]
            if (c == '"') inQuote = !inQuote
            else if (c == ':' && !inQuote) { colon = idx; break }
        }
        if (colon < 0) return null
        val head = line.substring(0, colon)
        val value = line.substring(colon + 1)
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        inQuote = false
        for (c in head) {
            if (c == '"') { inQuote = !inQuote; continue }
            if (c == ';' && !inQuote) { parts.add(sb.toString()); sb.clear() } else sb.append(c)
        }
        parts.add(sb.toString())
        val params = LinkedHashMap<String, String>()
        for (p in parts.drop(1)) {
            val eq = p.indexOf('=')
            if (eq > 0) params[p.substring(0, eq).uppercase()] = p.substring(eq + 1)
        }
        return ICalProp(parts[0].uppercase(), params, value)
    }

    fun unescape(v: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) {
                when (val n = v[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(n)
                }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    fun escape(v: String): String =
        v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\n").replace("\n", "\\n")

    /** Splits a comma-separated list value (CATEGORIES) respecting escaped commas. */
    fun splitList(v: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) { sb.append(c).append(v[i + 1]); i += 2; continue }
            if (c == ',') { out.add(unescape(sb.toString())); sb.clear() } else sb.append(c)
            i++
        }
        if (sb.isNotEmpty()) out.add(unescape(sb.toString()))
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    fun serialize(c: ICalComponent): String {
        val sb = StringBuilder()
        write(sb, c)
        return sb.toString()
    }

    private fun write(sb: StringBuilder, c: ICalComponent) {
        sb.append("BEGIN:").append(c.name).append("\r\n")
        for (p in c.props) {
            val line = StringBuilder(p.name)
            for ((k, v) in p.params) {
                line.append(';').append(k).append('=')
                if (v.any { it == ':' || it == ';' || it == ',' } && !v.startsWith("\"")) line.append('"').append(v).append('"') else line.append(v)
            }
            line.append(':').append(p.value)
            fold(sb, line.toString())
        }
        for (ch in c.children) write(sb, ch)
        sb.append("END:").append(c.name).append("\r\n")
    }

    /** Lines are folded at 75 octets (UTF-8), never splitting a character. */
    private fun fold(sb: StringBuilder, line: String) {
        var bytes = 0
        var limit = 75
        for (ch in line) {
            val len = ch.toString().toByteArray(Charsets.UTF_8).size
            if (bytes + len > limit) { sb.append("\r\n "); bytes = 1; limit = 75 }
            sb.append(ch)
            bytes += len
        }
        sb.append("\r\n")
    }

    data class When(val time: LocalDateTime, val allDay: Boolean)

    /** Converts DTSTART/DTEND/DUE etc. to device-local wall time. */
    fun toLocal(p: ICalProp, zone: ZoneId): When? {
        val v = p.value.trim()
        return try {
            if (p.param("VALUE") == "DATE" || v.length == 8) {
                When(LocalDate.parse(v.take(8), DATE_FMT).atStartOfDay(), true)
            } else if (v.endsWith("Z")) {
                When(LocalDateTime.ofInstant(Instant.from(UTC_FMT.withZone(ZoneOffset.UTC).parse(v)), zone), false)
            } else {
                val ldt = LocalDateTime.parse(v.take(15), LOCAL_FMT)
                val tz = p.param("TZID")?.let { id -> runCatching { ZoneId.of(id.trim('"')) }.getOrNull() }
                if (tz == null) When(ldt, false) else When(ldt.atZone(tz).withZoneSameInstant(zone).toLocalDateTime(), false)
            }
        } catch (e: Exception) { null }
    }

    fun utc(t: Instant): String = UTC_FMT.withZone(ZoneOffset.UTC).format(t)
    fun utc(t: LocalDateTime, zone: ZoneId): String = utc(t.atZone(zone).toInstant())
    fun date(d: LocalDate): String = DATE_FMT.format(d)

    /** Parses an ISO-8601 duration as used in iCalendar (e.g. PT1H30M, P1D). */
    fun duration(v: String): java.time.Duration? = runCatching {
        val neg = v.startsWith("-")
        val body = v.trimStart('-', '+')
        val weeks = Regex("^P(\\d+)W$").find(body)?.groupValues?.get(1)?.toLong()
        val d = if (weeks != null) java.time.Duration.ofDays(weeks * 7) else java.time.Duration.parse(body)
        if (neg) d.negated() else d
    }.getOrNull()
}
