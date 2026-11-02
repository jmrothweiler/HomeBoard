package org.rothweiler.homeboard.core

/**
 * Small JSON reader/writer so the shared house file can be handled the same
 * way on Android and in plain JVM tests. Objects become LinkedHashMap,
 * arrays List, numbers Long or Double.
 */
object Json {
    fun parse(text: String): Any? = Parser(text).run {
        val v = value()
        skipWs()
        if (i != s.length) error("Trailing characters at $i")
        v
    }

    fun write(v: Any?, indent: String = "  "): String = StringBuilder().also { write(it, v, indent, "") }.toString()

    private fun write(sb: StringBuilder, v: Any?, indent: String, cur: String) {
        when (v) {
            null -> sb.append("null")
            is String -> quote(sb, v)
            is Boolean -> sb.append(v)
            is Int, is Long -> sb.append(v.toString())
            is Number -> {
                val d = v.toDouble()
                if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) sb.append(d.toLong()) else sb.append(d)
            }
            is Map<*, *> -> {
                if (v.isEmpty()) { sb.append("{}"); return }
                val next = cur + indent
                sb.append("{\n")
                var first = true
                for ((k, value) in v) {
                    if (!first) sb.append(",\n")
                    first = false
                    sb.append(next); quote(sb, k.toString()); sb.append(": ")
                    write(sb, value, indent, next)
                }
                sb.append("\n").append(cur).append("}")
            }
            is Iterable<*> -> {
                val list = v.toList()
                if (list.isEmpty()) { sb.append("[]"); return }
                // Short lists of scalars stay on one line.
                if (list.all { it == null || it is String || it is Number || it is Boolean } && list.size <= 12) {
                    sb.append("[")
                    list.forEachIndexed { idx, x -> if (idx > 0) sb.append(", "); write(sb, x, indent, cur) }
                    sb.append("]")
                    return
                }
                val next = cur + indent
                sb.append("[\n")
                list.forEachIndexed { idx, x ->
                    if (idx > 0) sb.append(",\n")
                    sb.append(next); write(sb, x, indent, next)
                }
                sb.append("\n").append(cur).append("]")
            }
            else -> quote(sb, v.toString())
        }
    }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
        sb.append('"')
    }

    private class Parser(val s: String) {
        var i = 0
        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            skipWs()
            if (i >= s.length) error("Unexpected end of JSON")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("Unexpected '$c' at $i")
            }
        }
        fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) error("Bad literal at $i")
            i += word.length
            return v
        }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++; skipWs()
            if (s[i] == '}') { i++; return m }
            while (true) {
                skipWs()
                val k = str()
                skipWs()
                if (s[i] != ':') error("Expected ':' at $i")
                i++
                m[k] = value()
                skipWs()
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> error("Expected ',' or '}' at $i")
                }
            }
        }
        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++; skipWs()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l.add(value())
                skipWs()
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> error("Expected ',' or ']' at $i")
                }
            }
        }
        fun str(): String {
            if (s[i] != '"') error("Expected string at $i")
            i++
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun num(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val t = s.substring(start, i)
            return if (t.any { it in ".eE" }) t.toDouble() else t.toLong()
        }
    }
}

/* Convenience accessors for parsed JSON. */
@Suppress("UNCHECKED_CAST")
fun Any?.obj(): Map<String, Any?> = (this as? Map<String, Any?>) ?: emptyMap()
fun Any?.arr(): List<Any?> = (this as? List<Any?>) ?: emptyList()
fun Map<String, Any?>.str(k: String): String? = this[k] as? String
fun Map<String, Any?>.int(k: String, def: Int = 0): Int = (this[k] as? Number)?.toInt() ?: def
fun Map<String, Any?>.bool(k: String, def: Boolean = false): Boolean = (this[k] as? Boolean) ?: def
