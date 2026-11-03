package org.rothweiler.homeboard.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/* ------------------------------------------------------------------ chores */

enum class ChoreFreq { DAILY, DAYS, WEEKLY, BIWEEKLY, MONTHLY }

/**
 * A household chore.
 * - DAILY: every day. DAYS: on the chosen weekdays.
 * - WEEKLY / BIWEEKLY: on [start]'s weekday, every 1 or 2 weeks from [start].
 * - MONTHLY: on [start]'s day of the month (clamped to short months).
 * With [rotate] and several members, each occurrence goes to the next person in turn;
 * otherwise every listed member does it.
 */
data class Chore(
    val id: String,
    val name: String,
    val memberIds: List<String>,
    val rotate: Boolean,
    val freq: ChoreFreq,
    val days: Set<Int>,          // ISO weekdays for DAYS
    val start: LocalDate,
    val stars: Int,              // 0 = no stars
    val active: Boolean = true,
)

data class ChoreDone(val at: LocalDateTime, val by: String?)

/** One person's chore on one day. */
data class ChoreTask(val chore: Chore, val day: LocalDate, val memberId: String, val done: ChoreDone?) {
    val key get() = Chores.key(chore.id, day, memberId)
}

object Chores {
    fun key(choreId: String, day: LocalDate, memberId: String) = "$choreId|$day|$memberId"

    fun occursOn(c: Chore, d: LocalDate): Boolean {
        if (!c.active || d < c.start) return false
        return when (c.freq) {
            ChoreFreq.DAILY -> true
            ChoreFreq.DAYS -> d.dayOfWeek.value in c.days
            ChoreFreq.WEEKLY -> d.dayOfWeek == c.start.dayOfWeek
            ChoreFreq.BIWEEKLY -> d.dayOfWeek == c.start.dayOfWeek && ChronoUnit.WEEKS.between(c.start, d) % 2 == 0L
            ChoreFreq.MONTHLY -> d.dayOfMonth == minOf(c.start.dayOfMonth, d.lengthOfMonth())
        }
    }

    /** How many times the chore has come up before [d] (for taking turns). */
    fun occurrencesBefore(c: Chore, d: LocalDate): Long = when (c.freq) {
        ChoreFreq.DAILY -> ChronoUnit.DAYS.between(c.start, d)
        ChoreFreq.WEEKLY -> ChronoUnit.WEEKS.between(c.start, d)
        ChoreFreq.BIWEEKLY -> ChronoUnit.WEEKS.between(c.start, d) / 2
        ChoreFreq.MONTHLY -> ChronoUnit.MONTHS.between(c.start.withDayOfMonth(1), d.withDayOfMonth(1))
        ChoreFreq.DAYS -> {
            // Whole weeks first, then the remaining days one by one.
            val days = ChronoUnit.DAYS.between(c.start, d)
            val weeks = days / 7
            var n = weeks * c.days.size
            var x = c.start.plusWeeks(weeks)
            while (x < d) { if (x.dayOfWeek.value in c.days) n++; x = x.plusDays(1) }
            n
        }
    }.coerceAtLeast(0)

    fun forDay(house: House, d: LocalDate): List<ChoreTask> {
        val out = mutableListOf<ChoreTask>()
        for (c in house.chores) {
            if (!occursOn(c, d)) continue
            val people = c.memberIds.filter { id -> house.members.any { it.id == id } }
            if (people.isEmpty()) continue
            val who = if (c.rotate && people.size > 1) listOf(people[(occurrencesBefore(c, d) % people.size).toInt()]) else people
            for (m in who) out.add(ChoreTask(c, d, m, house.choreDone[key(c.id, d, m)]))
        }
        return out.sortedWith(compareBy({ it.done != null }, { it.chore.name.lowercase() }))
    }

    fun weekStart(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value % 7).toLong())   // Sunday

    /** Stars a person earned in the week (Sunday–Saturday) containing [d]. */
    fun starsThisWeek(house: House, memberId: String, d: LocalDate): Int {
        val ws = weekStart(d)
        return (0L..6L).sumOf { i -> forDay(house, ws.plusDays(i)).filter { it.memberId == memberId && it.done != null }.sumOf { it.chore.stars } }
    }
}

/* ------------------------------------------------------------------ trash & recycling */

data class Pickup(val weekday: Int, val everyOther: Boolean, val anchor: LocalDate?) {
    /** True if the regular schedule has a pickup on [d] (before any holiday delay). */
    fun scheduled(d: LocalDate): Boolean {
        if (d.dayOfWeek.value != weekday) return false
        if (!everyOther || anchor == null) return true
        // Compare calendar weeks (Sunday-based) so the anchor doesn't have to fall on the pickup weekday.
        val weeks = ChronoUnit.WEEKS.between(Chores.weekStart(anchor), Chores.weekStart(d))
        return Math.floorMod(weeks, 2L) == 0L
    }
}

data class TrashPlan(
    val trash: Pickup? = null,
    val recycling: Pickup? = null,
    val eveningBefore: Boolean = true,
    val morning: Boolean = true,
    val delayed: Set<LocalDate> = emptySet(),   // regular pickup dates pushed back one day
    val done: Set<LocalDate> = emptySet(),      // pickup dates when someone put the bins out
) {
    val configured get() = trash != null || recycling != null

    private fun on(p: Pickup?, d: LocalDate): Boolean {
        if (p == null) return false
        val regularToday = p.scheduled(d) && d !in delayed
        val delayedFromYesterday = p.scheduled(d.minusDays(1)) && d.minusDays(1) in delayed
        return regularToday || delayedFromYesterday
    }

    /** Which bins go out on [d]. */
    fun binsOn(d: LocalDate): Bins = Bins(on(trash, d), on(recycling, d))

    /** The next day on or after [from] with any pickup. */
    fun nextPickup(from: LocalDate): LocalDate? = (0L..20L).map { from.plusDays(it) }.firstOrNull { binsOn(it).any }

    /** What the Today screen should say right now, if anything. */
    fun alert(now: LocalDateTime): TrashAlert? {
        val today = now.toLocalDate()
        val t = binsOn(today)
        if (morning && t.any && today !in done && now.toLocalTime() < LocalTime.of(18, 0)) return TrashAlert(today, t, tomorrow = false)
        val tm = binsOn(today.plusDays(1))
        if (eveningBefore && tm.any && today.plusDays(1) !in done && now.toLocalTime() >= LocalTime.of(17, 0)) return TrashAlert(today.plusDays(1), tm, tomorrow = true)
        return null
    }

    /** Keeps only recent dates so the file stays small. */
    fun pruned(today: LocalDate) = copy(delayed = delayed.filter { it >= today.minusDays(14) }.toSet(), done = done.filter { it >= today.minusDays(14) }.toSet())
}

data class Bins(val trash: Boolean, val recycling: Boolean) { val any get() = trash || recycling }
data class TrashAlert(val day: LocalDate, val bins: Bins, val tomorrow: Boolean)

/* ------------------------------------------------------------------ JSON for the house file */

internal object ExtraJson {
    fun chores(v: Any?): List<Chore> = v.arr().map { it.obj() }.mapNotNull { o ->
        val id = o.str("id") ?: return@mapNotNull null
        Chore(
            id = id, name = o.str("name") ?: "?",
            memberIds = o["memberIds"].arr().mapNotNull { it as? String },
            rotate = o.bool("rotate"),
            freq = runCatching { ChoreFreq.valueOf((o.str("freq") ?: "DAILY").uppercase()) }.getOrDefault(ChoreFreq.DAILY),
            days = o["days"].arr().mapNotNull { (it as? Number)?.toInt() }.filter { it in 1..7 }.toSet(),
            start = o.str("start")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.of(2026, 1, 4),
            stars = o.int("stars").coerceIn(0, 3),
            active = o.bool("active", true),
        )
    }

    fun choresOut(l: List<Chore>) = l.map {
        linkedMapOf("id" to it.id, "name" to it.name, "memberIds" to it.memberIds, "rotate" to it.rotate,
            "freq" to it.freq.name.lowercase(), "days" to it.days.sorted(), "start" to it.start.toString(),
            "stars" to it.stars, "active" to it.active)
    }

    fun done(v: Any?): Map<String, ChoreDone> = v.obj().mapNotNull { (k, x) ->
        val o = x.obj()
        val at = o.str("at")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
        k to ChoreDone(at, o.str("by"))
    }.toMap()

    fun doneOut(m: Map<String, ChoreDone>) = m.toSortedMap().mapValues { (_, d) -> linkedMapOf("at" to d.at.toString(), "by" to d.by) }

    private fun pickup(v: Any?): Pickup? {
        val o = v as? Map<*, *> ?: return null
        @Suppress("UNCHECKED_CAST") val m = o as Map<String, Any?>
        val wd = (m["weekday"] as? Number)?.toInt()?.takeIf { it in 1..7 } ?: return null
        return Pickup(wd, m.bool("everyOther"), m.str("anchor")?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    }

    private fun pickupOut(p: Pickup?) = p?.let { linkedMapOf("weekday" to it.weekday, "everyOther" to it.everyOther, "anchor" to it.anchor?.toString()) }

    private fun dates(v: Any?) = v.arr().mapNotNull { (it as? String)?.let { s -> runCatching { LocalDate.parse(s) }.getOrNull() } }.toSet()

    fun trash(v: Any?): TrashPlan {
        val o = v.obj()
        return TrashPlan(pickup(o["trash"]), pickup(o["recycling"]), o.bool("eveningBefore", true), o.bool("morning", true),
            dates(o["delayed"]), dates(o["done"]))
    }

    fun trashOut(t: TrashPlan) = linkedMapOf(
        "trash" to pickupOut(t.trash), "recycling" to pickupOut(t.recycling),
        "eveningBefore" to t.eveningBefore, "morning" to t.morning,
        "delayed" to t.delayed.sorted().map { it.toString() }, "done" to t.done.sorted().map { it.toString() },
    )
}

/** Tabs that can be switched off for the whole household. Chores starts switched off. */
val DEFAULT_HIDDEN_TABS = setOf("chores")
