package org.rothweiler.homeboard.core

import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * As-needed ("PRN") medicines, like fever reducers or allergy pills: nothing is scheduled; the household
 * records each dose when it's given. A medicine can have an optional wait between doses and an optional
 * most-doses-in-24-hours, copied from its label, so HomeBoard can say "OK now" or "Next OK 1:40 PM".
 * HomeBoard never suggests amounts or limits itself.
 */

/** One amount of a medicine and who gets it, e.g. "5 mL" for Leo and Ava. No people = anyone. */
data class PrnAmount(val amount: String?, val memberIds: List<String> = emptyList())

/** A medicine the household gives as needed, with a dose per person (or group of people). */
data class PrnMed(
    val id: String,
    val name: String,
    val doses: List<PrnAmount>,
    val waitMinutes: Int?,        // shortest time between doses, from the label
    val maxPerDay: Int?,          // most doses in any 24 hours, from the label
    val active: Boolean = true,
) {
    /** Everyone with their own dose, in the order they were set up. */
    val people: List<String> get() = doses.flatMap { it.memberIds }.distinct()
    /** True when one of the doses is for anyone. */
    val forAnyone: Boolean get() = doses.isEmpty() || doses.any { it.memberIds.isEmpty() }
}

/** One dose given. [medId] null for a one-off medicine that isn't set up. */
data class PrnDose(
    val id: String,
    val medId: String?,
    val name: String,
    val amount: String?,
    val memberId: String?,
    val at: LocalDateTime,
    val by: String?,
    val note: String?,
)

/**
 * Where a medicine stands for one person. [nextOk] is when the wait or the 24-hour limit allows the next dose
 * (null when the medicine has no limits or hasn't been given). [okNow] is true once that time has passed.
 */
data class PrnStatus(val last: PrnDose?, val nextOk: LocalDateTime?, val okNow: Boolean, val in24h: Int, val limited: Boolean)

object AsNeeded {
    private val CLOCK = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    const val KEEP_DAYS = MedExport.KEEP_DAYS

    /** Doses of this medicine: by id, or one-off doses with the same name. */
    fun matches(d: PrnDose, m: PrnMed) = d.medId == m.id || (d.medId == null && d.name.equals(m.name, ignoreCase = true))

    /**
     * The doses [memberId] can have: the ones naming them, else the ones for anyone. A person can be in more than
     * one dose (e.g. 5 mL or 7.5 mL). With nobody chosen, every dose.
     */
    fun dosesFor(m: PrnMed, memberId: String?): List<PrnAmount> =
        if (memberId == null) m.doses
        else m.doses.filter { memberId in it.memberIds }.ifEmpty { m.doses.filter { it.memberIds.isEmpty() } }

    /** The dose to fill in for [memberId]: only when exactly one fits. */
    fun doseFor(m: PrnMed, memberId: String?): PrnAmount? = dosesFor(m, memberId).singleOrNull()

    /** Whether [memberId] can be given [m] (nobody chosen yet counts as yes). */
    fun canGive(m: PrnMed, memberId: String?) = memberId == null || m.doses.isEmpty() || dosesFor(m, memberId).isNotEmpty()

    /** Whoever had a medicine most recently (for a dose that's for anyone). */
    fun personFor(m: PrnMed, log: List<PrnDose>): String? =
        m.people.singleOrNull()?.takeIf { !m.forAnyone } ?: log.filter { matches(it, m) }.maxByOrNull { it.at }?.memberId

    fun status(m: PrnMed, memberId: String?, log: List<PrnDose>, now: LocalDateTime, excludeId: String? = null): PrnStatus {
        val mine = log.filter { matches(it, m) && it.memberId == memberId && it.id != excludeId && !it.at.isAfter(now) }
        val last = mine.maxByOrNull { it.at }
        val window = mine.filter { it.at.isAfter(now.minusHours(24)) }.sortedBy { it.at }
        val limited = (m.waitMinutes ?: 0) > 0 || (m.maxPerDay ?: 0) > 0
        var next: LocalDateTime? = null
        if (last != null && (m.waitMinutes ?: 0) > 0) next = last.at.plusMinutes(m.waitMinutes!!.toLong())
        val max = m.maxPerDay ?: 0
        if (max > 0 && window.size >= max) {
            val freeAt = window[window.size - max].at.plusHours(24)
            if (next == null || freeAt.isAfter(next)) next = freeAt
        }
        return PrnStatus(last, next, next == null || !next.isAfter(now), window.size, limited)
    }

    /**
     * A warning for giving [m] to [memberId] at [at], or null when it's fine. [editingId] leaves out the dose
     * being changed. Only uses the limits the household entered.
     */
    fun warning(m: PrnMed, memberId: String?, at: LocalDateTime, log: List<PrnDose>, who: String?, editingId: String? = null): String? {
        val s = status(m, memberId, log, at, editingId)
        if (s.okNow || s.last == null && (m.maxPerDay ?: 0) == 0) return null
        val name = who ?: "They"
        val max = m.maxPerDay ?: 0
        if (max > 0 && s.in24h >= max) {
            return "$name already had $max dose${if (max == 1) "" else "s"} of ${m.name} in the 24 hours before then. You set at most $max a day."
        }
        val last = s.last ?: return null
        return "$name had ${m.name} at ${last.at.format(CLOCK)} (${ago(Duration.between(last.at, at))}). You set every ${waitText(m.waitMinutes ?: 0)}."
    }

    fun ago(d: Duration): String {
        val m = d.toMinutes().coerceAtLeast(0)
        return when {
            m < 1 -> "just before"
            m < 60 -> "$m min earlier"
            m % 60 == 0L || m >= 600 -> "${(m + 30) / 60} hr earlier"
            else -> "${m / 60} hr ${m % 60} min earlier"
        }
    }

    /** 240 → "4 hours", 90 → "1 hr 30 min", 1440 → "24 hours" */
    fun waitText(minutes: Int): String = when {
        minutes % 60 == 0 -> "${minutes / 60} hour${if (minutes == 60) "" else "s"}"
        minutes > 60 -> "${minutes / 60} hr ${minutes % 60} min"
        else -> "$minutes min"
    }

    /** Short label for a medicine's limits, e.g. "Every 4 hr · max 5/day". */
    fun limitsText(m: PrnMed): String? = listOfNotNull(
        m.waitMinutes?.takeIf { it > 0 }?.let { if (it == 1440) "Once a day" else "Every " + waitText(it).replace(" hours", " hr").replace(" hour", " hr") },
        m.maxPerDay?.takeIf { it > 0 }?.let { "max $it/day" },
    ).joinToString(" · ").ifEmpty { null }

    /** How long a medicine stays on Today's list after it becomes OK to give again. */
    const val SHOW_AFTER_OK_HOURS = 8L

    /**
     * The doses for Today's list, newest first: everything given today, plus each person's latest dose of a
     * medicine while it isn't OK to give again yet, and for [SHOW_AFTER_OK_HOURS] after it becomes OK
     * (for a medicine without a wait, that's counted from the dose).
     */
    fun forToday(meds: List<PrnMed>, log: List<PrnDose>, now: LocalDateTime): List<PrnDose> {
        val today = now.toLocalDate()
        val latest = log.groupBy { (it.medId ?: it.name.lowercase()) to it.memberId }.values.map { l -> l.maxBy { it.at } }.map { it.id }.toSet()
        return log.filter { d ->
            if (d.at.toLocalDate() == today) return@filter true
            if (d.id !in latest || d.at.isAfter(now)) return@filter false
            val m = meds.firstOrNull { matches(d, it) }
            val okAt = m?.let { status(it, d.memberId, log, now).nextOk } ?: d.at
            now.isBefore(maxOf(okAt, d.at).plusHours(SHOW_AFTER_OK_HOURS))
        }.sortedByDescending { it.at }
    }

    /** The log without doses older than [KEEP_DAYS], newest first. */
    fun pruned(log: List<PrnDose>, now: LocalDateTime): List<PrnDose> =
        log.filter { it.at.isAfter(now.minusDays(KEEP_DAYS)) }.sortedByDescending { it.at }

    /* ---- house file JSON */

    // "amount" and "memberId" are still written (first dose, single person) for app versions before per-person doses.
    fun medsOut(list: List<PrnMed>) = list.map {
        linkedMapOf("id" to it.id, "name" to it.name,
            "doses" to it.doses.map { d -> linkedMapOf("amount" to d.amount, "memberIds" to d.memberIds) },
            "amount" to it.doses.firstOrNull()?.amount, "memberId" to it.people.singleOrNull()?.takeIf { _ -> !it.forAnyone },
            "waitMinutes" to it.waitMinutes, "maxPerDay" to it.maxPerDay, "active" to it.active)
    }

    fun logOut(list: List<PrnDose>) = list.map {
        linkedMapOf("id" to it.id, "medId" to it.medId, "name" to it.name, "amount" to it.amount, "memberId" to it.memberId,
            "at" to it.at.toString(), "by" to it.by, "note" to it.note)
    }

    private fun posInt(o: Map<String, Any?>, k: String) = (o[k] as? Number)?.toInt()?.takeIf { it > 0 }

    fun meds(v: Any?): List<PrnMed> = v.arr().map { it.obj() }.mapNotNull { o ->
        val id = o.str("id") ?: return@mapNotNull null
        val doses = if (o["doses"] is List<*>) o["doses"].arr().map { it.obj() }.map { d ->
            PrnAmount(d.str("amount")?.ifBlank { null }, d["memberIds"].arr().filterIsInstance<String>().distinct())
        } else listOf(PrnAmount(o.str("amount")?.ifBlank { null }, listOfNotNull(o.str("memberId"))))
        PrnMed(id, o.str("name") ?: "?", doses.ifEmpty { listOf(PrnAmount(null)) },
            posInt(o, "waitMinutes"), posInt(o, "maxPerDay"), o.bool("active", true))
    }

    fun log(v: Any?): List<PrnDose> = v.arr().map { it.obj() }.mapNotNull { o ->
        val id = o.str("id") ?: return@mapNotNull null
        val at = o.str("at")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
        PrnDose(id, o.str("medId"), o.str("name") ?: "?", o.str("amount")?.ifBlank { null }, o.str("memberId"), at,
            o.str("by"), o.str("note")?.ifBlank { null })
    }.sortedByDescending { it.at }
}
