package org.rothweiler.homeboard.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** A multi-day event's bar in one week: from column [col] for [cols] days, in row [lane] at the top of the days. */
data class SpanBar(val event: CalEvent, val col: Int, val cols: Int, val lane: Int, val fromBefore: Boolean, val toAfter: Boolean)

/**
 * One week of the month view: multi-day events as bars across their days ([spans], in [lanes] rows at the top), and
 * each day's own events ([singles], column 0–6). [hidden] counts, per day, bars that didn't fit in [MonthLayout.MAX_LANES].
 */
data class WeekLayout(val spans: List<SpanBar>, val lanes: Int, val singles: List<List<CalEvent>>, val hidden: List<Int>)

/** How the month view lays out a week. The web app has the same rules (monthLayout.ts). */
object MonthLayout {
    const val MAX_LANES = 2

    fun firstDay(e: CalEvent): LocalDate = e.start.toLocalDate()

    /** The last day the event touches (an event ending at midnight ends the day before). */
    fun lastDay(e: CalEvent): LocalDate {
        val d = e.end.toLocalDate()
        return if (e.end > e.start && e.end.toLocalTime() == LocalTime.MIDNIGHT) maxOf(d.minusDays(1), firstDay(e)) else maxOf(d, firstDay(e))
    }

    fun week(events: List<CalEvent>, weekStart: LocalDate, maxLanes: Int = MAX_LANES): WeekLayout {
        val weekEnd = weekStart.plusDays(6)
        val inWeek = events.filter { lastDay(it) >= weekStart && firstDay(it) <= weekEnd }
        fun col(d: LocalDate) = ChronoUnit.DAYS.between(weekStart, d).toInt().coerceIn(0, 6)
        val multi = inWeek.filter { lastDay(it) > firstDay(it) }
            .sortedWith(compareBy<CalEvent>({ maxOf(firstDay(it), weekStart) }, { -ChronoUnit.DAYS.between(firstDay(it), lastDay(it)) }, { it.title.lowercase() }))
        val laneEnds = mutableListOf<Int>()
        val spans = mutableListOf<SpanBar>()
        val hidden = IntArray(7)
        for (e in multi) {
            val c0 = col(firstDay(e)); val c1 = col(lastDay(e))
            var lane = laneEnds.indexOfFirst { it < c0 }
            if (lane == -1) { lane = laneEnds.size; laneEnds += c1 } else laneEnds[lane] = c1
            if (lane < maxLanes) spans += SpanBar(e, c0, c1 - c0 + 1, lane, firstDay(e) < weekStart, lastDay(e) > weekEnd)
            else for (c in c0..c1) hidden[c]++
        }
        val singles = (0..6).map { c ->
            val d = weekStart.plusDays(c.toLong())
            inWeek.filter { firstDay(it) == d && lastDay(it) == d }.sortedWith(compareBy({ !it.allDay }, { it.start }, { it.title.lowercase() }))
        }
        return WeekLayout(spans, spans.maxOfOrNull { it.lane + 1 } ?: 0, singles, hidden.toList())
    }
}
