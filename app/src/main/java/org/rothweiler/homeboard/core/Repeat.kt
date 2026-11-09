package org.rothweiler.homeboard.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

enum class RepeatFreq { DAILY, WEEKLY, MONTHLY, YEARLY }

/**
 * How a new event repeats. [weekdays] (1 = Monday … 7 = Sunday) is for weekly repeats; [monthlyByWeekday] makes a
 * monthly repeat fall on e.g. "the 2nd Tuesday" instead of "the 10th". It stops on [until] (a last day), after
 * [count] times, or never. The web app has the same rules (repeat.ts).
 */
data class Repeat(
    val freq: RepeatFreq,
    val interval: Int = 1,
    val weekdays: Set<Int> = emptySet(),
    val monthlyByWeekday: Boolean = false,
    val until: LocalDate? = null,
    val count: Int? = null,
)

object Repeats {
    private val CODES = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private val UNTIL_UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val LOCAL = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /** Which week of the month a day falls in: 1–4, or -1 for the last one (a 5th week). */
    fun nth(d: LocalDate): Int = ((d.dayOfMonth - 1) / 7 + 1).let { if (it >= 5) -1 else it }

    /** The RRULE for an event starting on [start]; [startTime] null = all day. */
    fun rrule(r: Repeat, start: LocalDate, startTime: LocalTime?, zone: ZoneId): String {
        val parts = mutableListOf("FREQ=${r.freq.name}")
        if (r.interval > 1) parts += "INTERVAL=${r.interval}"
        when (r.freq) {
            RepeatFreq.WEEKLY -> parts += "BYDAY=" + (r.weekdays + start.dayOfWeek.value).sorted().joinToString(",") { CODES[it - 1] }
            RepeatFreq.MONTHLY -> parts += if (r.monthlyByWeekday) "BYDAY=${nth(start)}${CODES[start.dayOfWeek.value - 1]}" else "BYMONTHDAY=${start.dayOfMonth}"
            else -> {}
        }
        when {
            r.count != null -> parts += "COUNT=${r.count}"
            r.until != null -> parts += "UNTIL=" + if (startTime == null) ICal.date(r.until)
                else UNTIL_UTC.format(r.until.atTime(23, 59, 59).atZone(zone).withZoneSameInstant(ZoneOffset.UTC))
        }
        return parts.joinToString(";")
    }

    /** A local date-time for DTSTART/DTEND with a TZID: "20261110T173000". */
    fun local(t: LocalDateTime): String = LOCAL.format(t)

    private fun dayName(n: Int) = DayOfWeek.of(n).getDisplayName(TextStyle.FULL, Locale.US)
    private fun ordinal(n: Int) = n.toString() + when { n % 100 in 11..13 -> "th"; n % 10 == 1 -> "st"; n % 10 == 2 -> "nd"; n % 10 == 3 -> "rd"; else -> "th" }
    private fun join(l: List<String>) = when (l.size) { 0 -> ""; 1 -> l[0]; 2 -> "${l[0]} and ${l[1]}"; else -> l.dropLast(1).joinToString(", ") + ", and " + l.last() }

    /** "Every Tuesday and Thursday", "Every 2 weeks on Monday", "Every month on the 2nd Tuesday", … plus how it ends. */
    fun describe(r: Repeat, start: LocalDate): String {
        val n = r.interval
        fun every(unit: String) = if (n == 1) "Every $unit" else "Every $n ${unit}s"
        val base = when (r.freq) {
            RepeatFreq.DAILY -> if (n == 1) "Every day" else "Every $n days"
            RepeatFreq.WEEKLY -> {
                val days = join((r.weekdays + start.dayOfWeek.value).sorted().map { dayName(it) })
                if (n == 1) "Every $days" else "Every $n weeks on $days"
            }
            RepeatFreq.MONTHLY -> every("month") + " on the " +
                if (r.monthlyByWeekday) (if (nth(start) == -1) "last" else ordinal(nth(start))) + " " + dayName(start.dayOfWeek.value)
                else ordinal(start.dayOfMonth)
            RepeatFreq.YEARLY -> every("year") + " on " + start.format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
        }
        return base + when {
            r.count != null -> ", ${r.count} ${if (r.count == 1) "time" else "times"}"
            r.until != null -> ", until " + r.until.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
            else -> ""
        }
    }

    private fun offset(o: ZoneOffset): String {
        val s = o.totalSeconds
        return (if (s < 0) "-" else "+") + "%02d%02d".format(Math.abs(s) / 3600, Math.abs(s) % 3600 / 60)
    }

    /** A VTIMEZONE for [zone], so repeating events keep their local time across daylight-saving changes. */
    fun vtimezone(zone: ZoneId): ICalComponent {
        val tz = ICalComponent("VTIMEZONE")
        tz.set("TZID", zone.id)
        val rules = zone.rules.transitionRules
        if (rules.isEmpty()) {
            val o = zone.rules.getOffset(java.time.Instant.now())
            val c = ICalComponent("STANDARD")
            c.set("DTSTART", "19700101T000000"); c.set("TZOFFSETFROM", offset(o)); c.set("TZOFFSETTO", offset(o))
            tz.children.add(c)
            return tz
        }
        for (rule in rules) {
            val c = ICalComponent(if (rule.offsetAfter.totalSeconds > rule.offsetBefore.totalSeconds) "DAYLIGHT" else "STANDARD")
            c.set("DTSTART", local(rule.createTransition(1970).dateTimeBefore))
            val ind = rule.dayOfMonthIndicator
            val byDay = rule.dayOfWeek?.let { dow -> (if (ind < 0) "-1" else ((ind - 1) / 7 + 1).toString()) + CODES[dow.value - 1] }
            c.set("RRULE", "FREQ=YEARLY;BYMONTH=${rule.month.value};" + (byDay?.let { "BYDAY=$it" } ?: "BYMONTHDAY=$ind"))
            c.set("TZOFFSETFROM", offset(rule.offsetBefore))
            c.set("TZOFFSETTO", offset(rule.offsetAfter))
            tz.children.add(c)
        }
        return tz
    }
}
