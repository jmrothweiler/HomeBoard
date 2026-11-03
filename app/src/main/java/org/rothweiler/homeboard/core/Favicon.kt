package org.rothweiler.homeboard.core

import java.net.URI

/** Works out where a website keeps its icon. */
object Favicon {
    /** "aldi.us" or "https://www.aldi.us/en/" → "https://www.aldi.us/" */
    fun siteRoot(input: String): String? {
        var s = input.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return runCatching {
            val u = URI(s)
            val host = u.host ?: return null
            if (!host.contains('.')) return null
            "${u.scheme}://$host/"
        }.getOrNull()
    }

    fun host(input: String): String? = siteRoot(input)?.let { URI(it).host }

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private fun attr(tag: String, name: String): String? =
        Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)?.let { m ->
            m.groupValues[2].ifEmpty { m.groupValues[3] }.ifEmpty { m.groupValues[4] }
        }

    /**
     * Icon addresses to try, best first: large apple-touch icons, then other declared icons
     * (biggest first, SVGs last since they can't be shown), then the usual fixed locations.
     */
    fun candidates(pageUrl: String, html: String?): List<String> {
        data class C(val url: String, val score: Int)
        val found = mutableListOf<C>()
        if (html != null) {
            for (m in LINK.findAll(html)) {
                val tag = m.value
                val rel = attr(tag, "rel")?.lowercase() ?: continue
                if (!rel.contains("icon")) continue
                val href = attr(tag, "href")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("data:") } ?: continue
                val abs = runCatching { URI(pageUrl).resolve(href.replace(" ", "%20")).toString() }.getOrNull() ?: continue
                val size = attr(tag, "sizes")?.lowercase()?.split(' ')?.mapNotNull { it.substringBefore('x').toIntOrNull() }?.maxOrNull() ?: 0
                val svg = abs.substringBefore('?').endsWith(".svg") || attr(tag, "type")?.contains("svg") == true || rel.contains("mask-icon")
                var score = if (rel.contains("apple-touch")) 1000 else 500
                score += minOf(size, 512)
                if (svg) score = 0
                found.add(C(abs, score))
            }
        }
        val root = siteRoot(pageUrl) ?: pageUrl
        val out = found.sortedByDescending { it.score }.map { it.url }.toMutableList()
        for (fixed in listOf("apple-touch-icon.png", "favicon.ico")) {
            val u = root + fixed
            if (u !in out) out.add(u)
        }
        return out.distinct()
    }
}

/** Finds the most prominent color in an image (for matching a store's color to its logo). */
object DominantColor {
    /**
     * [argb] is the image's pixels. Transparent pixels and near-white backgrounds are ignored, and
     * colorful pixels count more than greys, so a red logo on white gives red, not white.
     * Returns "#rrggbb", or null if the image is empty.
     */
    fun of(argb: IntArray): String? {
        data class Bin(var n: Double = 0.0, var r: Double = 0.0, var g: Double = 0.0, var b: Double = 0.0)
        val bins = HashMap<Int, Bin>()
        val greys = Bin()
        for (p in argb) {
            val a = (p ushr 24) and 0xFF
            if (a < 128) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            if (mn > 235) continue                                  // white / paper background
            val sat = if (mx == 0) 0.0 else (mx - mn) / mx.toDouble()
            if (sat < 0.18 || mx < 40) {                            // grey or near-black
                greys.n += 1.0; greys.r += r; greys.g += g; greys.b += b
                continue
            }
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            val w = 0.5 + sat                                       // prefer vivid colors
            val bin = bins.getOrPut(key) { Bin() }
            bin.n += w; bin.r += r * w; bin.g += g * w; bin.b += b * w
        }
        // Merge each bin with its neighbours so slight shading counts as one color.
        val best = bins.entries.maxByOrNull { (k, v) ->
            var total = v.n
            for (d in listOf(1, -1, 16, -16, 256, -256)) total += (bins[k + d]?.n ?: 0.0) * 0.5
            total
        }?.value
        val colorful = bins.values.sumOf { it.n }
        val pick = when {
            best != null && colorful >= greys.n * 0.15 -> Triple(best.r / best.n, best.g / best.n, best.b / best.n)
            greys.n > 0 -> Triple(greys.r / greys.n, greys.g / greys.n, greys.b / greys.n)
            else -> return null
        }
        return String.format("#%02x%02x%02x", pick.first.toInt().coerceIn(0, 255), pick.second.toInt().coerceIn(0, 255), pick.third.toInt().coerceIn(0, 255))
    }
}
