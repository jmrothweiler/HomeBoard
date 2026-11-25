package org.rothweiler.homeboard.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID

/*
 * The "house file" (HomeBoard/house.json in Nextcloud) holds what CalDAV has no
 * place for: household members, medication schedules, the dose log, and the
 * grocery history behind the "Add again" buttons. Every device reads and writes it.
 */

data class Member(val id: String, val name: String, val color: String)

data class Med(
    val id: String,
    val memberId: String?,
    val name: String,
    val dose: String?,
    val times: List<String>,      // "HH:mm", local time
    val days: Set<Int>,           // 1 = Monday ... 7 = Sunday
    val notes: String?,
    val active: Boolean,
    val created: LocalDate,
    val start: LocalDate? = null,  // first day, for a medicine taken for a set time (null = from when it was added)
    val end: LocalDate? = null,    // last day (null = ongoing)
) {
    /** Whether doses fall on [day]: from the first day (or when it was added) up to the last day, if any. */
    fun runsOn(day: LocalDate) = day >= (start ?: created) && (end == null || day <= end)

    /** A date-range medicine past its last day. */
    fun finished(today: LocalDate) = end != null && today > end
}

enum class DoseState { TAKEN, SKIPPED, SNOOZED }

data class DoseLog(val state: DoseState, val at: LocalDateTime, val by: String?, val snoozeUntil: LocalDateTime?)

data class GroceryUse(val text: String, val aisle: String?, val count: Int, val last: LocalDateTime?, val store: String? = null)

/**
 * Things bought before, to add again from the shopping list's Add box: not already on the list, at [store] when one
 * is chosen, and containing what's been typed ([query]). Names that start with it come first, then newest first.
 * The web app has the same rules (house.ts).
 */
fun groceryAgain(history: Map<String, GroceryUse>, onList: Set<String>, store: String?, query: String, max: Int = 40): List<GroceryUse> {
    val q = query.trim().lowercase()
    return history.entries
        .filter { (k, g) -> k !in onList && (store == null || g.store.equals(store, ignoreCase = true)) && (q.isEmpty() || g.text.lowercase().contains(q)) }
        .map { it.value }
        .sortedWith(compareBy<GroceryUse> { if (q.isNotEmpty() && !it.text.lowercase().startsWith(q)) 1 else 0 }
            .thenByDescending { it.last }.thenByDescending { it.count }.thenBy { it.text.lowercase() })
        .take(max)
}

/** A shop the family buys from. Shopping items are tagged with the store's name. */
data class Store(
    val id: String,
    val name: String,
    val color: String,
    val website: String? = null,
    val icon: String? = null,   // picture inside the HomeBoard folder, e.g. "store-icons/ab12-1730000000.png"
)

data class House(
    val members: List<Member> = emptyList(),
    val stores: List<Store> = emptyList(),
    val meds: List<Med> = emptyList(),
    val log: Map<String, DoseLog> = emptyMap(),           // key: medId|yyyy-MM-dd|HH:mm
    val groceryHistory: Map<String, GroceryUse> = emptyMap(), // key: lower-case item text
    val chores: List<Chore> = emptyList(),
    val choreDone: Map<String, ChoreDone> = emptyMap(),       // key: choreId|yyyy-MM-dd|memberId
    val hiddenTabs: Set<String> = DEFAULT_HIDDEN_TABS,        // tab names switched off for the household
    val trash: TrashPlan = TrashPlan(),
    val boards: List<BoardInfo> = emptyList(),
    val weather: WeatherPlace? = null,                    // where the forecast is for (null = the default place)
    val prnMeds: List<PrnMed> = emptyList(),              // medicines given as needed
    val prnLog: List<PrnDose> = emptyList(),              // as-needed doses given, newest first
    val extra: Map<String, Any?> = emptyMap(),            // unknown keys from newer versions, kept as-is
) {
    fun member(id: String?) = members.firstOrNull { it.id == id }
    fun memberByName(n: String) = members.firstOrNull { it.name.equals(n, ignoreCase = true) }
    fun storeByName(n: String) = stores.firstOrNull { it.name.equals(n, ignoreCase = true) }

    fun toJson(): String {
        val m = LinkedHashMap<String, Any?>(extra)
        m["version"] = 1
        m["members"] = members.map { linkedMapOf("id" to it.id, "name" to it.name, "color" to it.color) }
        m["meds"] = meds.map {
            linkedMapOf(
                "id" to it.id, "memberId" to it.memberId, "name" to it.name, "dose" to it.dose,
                "times" to it.times, "days" to it.days.sorted(), "notes" to it.notes, "active" to it.active,
                "created" to it.created.toString(), "start" to it.start?.toString(), "end" to it.end?.toString(),
            )
        }
        m["log"] = log.toSortedMap().mapValues { (_, l) ->
            linkedMapOf("state" to l.state.name.lowercase(), "at" to l.at.toString(), "by" to l.by,
                "snoozeUntil" to l.snoozeUntil?.toString())
        }
        m["stores"] = stores.map { linkedMapOf("id" to it.id, "name" to it.name, "color" to it.color, "website" to it.website, "icon" to it.icon) }
        m["chores"] = ExtraJson.choresOut(chores)
        m["choreDone"] = ExtraJson.doneOut(choreDone)
        m["hiddenTabs"] = hiddenTabs.sorted()
        m["trash"] = ExtraJson.trashOut(trash)
        m["boards"] = boards.map { linkedMapOf("id" to it.id, "name" to it.name) }
        m["prnMeds"] = AsNeeded.medsOut(prnMeds)
        m["prnLog"] = AsNeeded.logOut(prnLog)
        weather?.let { m["weather"] = linkedMapOf("name" to it.name, "lat" to it.lat, "lon" to it.lon, "query" to it.query) }
        m["groceryHistory"] = groceryHistory.mapValues { (_, g) ->
            linkedMapOf("text" to g.text, "aisle" to g.aisle, "count" to g.count, "last" to g.last?.toString(), "store" to g.store)
        }
        return Json.write(m) + "\n"
    }

    companion object {
        fun fromJson(text: String): House {
            val root = Json.parse(text).obj()
            val known = setOf("version", "members", "stores", "meds", "log", "groceryHistory", "chores", "choreDone", "hiddenTabs", "trash", "boards", "weather", "prnMeds", "prnLog")
            return House(
                members = root["members"].arr().map { it.obj() }.mapNotNull { o ->
                    val id = o.str("id") ?: return@mapNotNull null
                    Member(id, o.str("name") ?: "?", o.str("color") ?: "#7c8799")
                },
                stores = root["stores"].arr().map { it.obj() }.mapNotNull { o ->
                    val id = o.str("id") ?: return@mapNotNull null
                    Store(id, o.str("name") ?: "?", o.str("color") ?: "#2d9cdb", o.str("website")?.ifBlank { null }, o.str("icon")?.ifBlank { null })
                },
                meds = root["meds"].arr().map { it.obj() }.mapNotNull { o ->
                    val id = o.str("id") ?: return@mapNotNull null
                    Med(
                        id = id, memberId = o.str("memberId"), name = o.str("name") ?: "?",
                        dose = o.str("dose"),
                        times = o["times"].arr().mapNotNull { (it as? String)?.let(::normSlot) }.distinct().sorted(),
                        days = o["days"].arr().mapNotNull { (it as? Number)?.toInt() }.filter { it in 1..7 }.toSet()
                            .ifEmpty { (1..7).toSet() },
                        notes = o.str("notes"), active = o.bool("active", true),
                        created = o.str("created")?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.MIN,
                        start = o.str("start")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                        end = o.str("end")?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                    )
                },
                log = root["log"].obj().mapNotNull { (k, v) ->
                    val o = v.obj()
                    val state = runCatching { DoseState.valueOf((o.str("state") ?: "").uppercase()) }.getOrNull() ?: return@mapNotNull null
                    val at = o.str("at")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: return@mapNotNull null
                    k to DoseLog(state, at, o.str("by"), o.str("snoozeUntil")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() })
                }.toMap(),
                groceryHistory = root["groceryHistory"].obj().mapNotNull { (k, v) ->
                    val o = v.obj()
                    k to GroceryUse(o.str("text") ?: k, o.str("aisle"), o.int("count", 1), store = o.str("store"), last =
                        o.str("last")?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() })
                }.toMap(),
                chores = ExtraJson.chores(root["chores"]),
                choreDone = ExtraJson.done(root["choreDone"]),
                hiddenTabs = if ("hiddenTabs" in root) root["hiddenTabs"].arr().mapNotNull { it as? String }.toSet() else DEFAULT_HIDDEN_TABS,
                trash = ExtraJson.trash(root["trash"]),
                boards = root["boards"].arr().map { it.obj() }.mapNotNull { o -> o.str("id")?.let { BoardInfo(it, o.str("name") ?: "Board") } },
                prnMeds = AsNeeded.meds(root["prnMeds"]),
                prnLog = AsNeeded.log(root["prnLog"]),
                weather = root["weather"].obj().let { o ->
                    val lat = (o["lat"] as? Number)?.toDouble(); val lon = (o["lon"] as? Number)?.toDouble()
                    if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) null
                    else WeatherPlace(o.str("name") ?: "Home", lat, lon, o.str("query"))
                },
                extra = root.filterKeys { it !in known },
            )
        }

        fun normSlot(s: String): String? = runCatching {
            val (h, m) = s.trim().split(":").map { it.toInt() }
            LocalTime.of(h, m).toString().take(5)
        }.getOrNull()

        fun newId() = UUID.randomUUID().toString().take(12)
        fun logKey(medId: String, day: LocalDate, slot: String) = "$medId|$day|$slot"
    }

    /* ---- edits (all return a new House) */

    fun withLog(medId: String, day: LocalDate, slot: String, entry: DoseLog?): House {
        val k = logKey(medId, day, slot)
        val newLog = log.toMutableMap()
        if (entry == null) newLog.remove(k) else newLog[k] = entry
        // Keep the file small: drop entries older than a year (exports reach back that far).
        val cutoff = LocalDate.now().minusDays(MedExport.KEEP_DAYS).toString()
        return copy(log = newLog.filterKeys { it.split("|").getOrNull(1).orEmpty() >= cutoff })
    }

    fun withChoreDone(key: String, done: ChoreDone?): House {
        val m = choreDone.toMutableMap()
        if (done == null) m.remove(key) else m[key] = done
        val cutoff = LocalDate.now().minusDays(60).toString()
        return copy(choreDone = m.filterKeys { it.split("|").getOrNull(1).orEmpty() >= cutoff })
    }

    /** Adds or replaces an as-needed dose (same id), dropping doses older than 60 days. */
    fun withPrnDose(d: PrnDose, remove: Boolean = false): House {
        val rest = prnLog.filter { it.id != d.id }
        return copy(prnLog = AsNeeded.pruned(if (remove) rest else rest + d, LocalDateTime.now()))
    }

    fun recordGrocery(text: String, aisle: String?, now: LocalDateTime, store: String? = null): House {
        val k = text.trim().lowercase()
        val old = groceryHistory[k]
        val g = GroceryUse(text.trim(), aisle ?: old?.aisle, (old?.count ?: 0) + 1, now, store ?: old?.store)
        return copy(groceryHistory = groceryHistory + (k to g))
    }
}

/* ------------------------------------------------------------------ dose schedule */

enum class DoseStatus { TAKEN, SKIPPED, UPCOMING, SNOOZED, DUE, MISSED }

data class Dose(
    val med: Med,
    val day: LocalDate,
    val slot: String,
    val status: DoseStatus,
    val log: DoseLog?,
) {
    val at: LocalDateTime get() = day.atTime(LocalTime.parse(slot))
    val key get() = House.logKey(med.id, day, slot)
}

object Doses {
    /** How long a dose keeps alerting before it counts as missed. */
    const val ALERT_WINDOW_MINUTES = 240L

    fun forDay(house: House, day: LocalDate, now: LocalDateTime): List<Dose> {
        val out = mutableListOf<Dose>()
        for (m in house.meds) {
            if (!m.active || day.dayOfWeek.value !in m.days || !m.runsOn(day)) continue
            for (slot in m.times) {
                val at = day.atTime(LocalTime.parse(slot))
                val lg = house.log[House.logKey(m.id, day, slot)]
                val status = when {
                    lg?.state == DoseState.TAKEN -> DoseStatus.TAKEN
                    lg?.state == DoseState.SKIPPED -> DoseStatus.SKIPPED
                    at > now -> DoseStatus.UPCOMING
                    lg?.state == DoseState.SNOOZED && lg.snoozeUntil != null && lg.snoozeUntil > now -> DoseStatus.SNOOZED
                    ChronoUnit.MINUTES.between(at, now) > ALERT_WINDOW_MINUTES -> DoseStatus.MISSED
                    else -> DoseStatus.DUE
                }
                out.add(Dose(m, day, slot, status, lg))
            }
        }
        return out.sortedWith(compareBy({ it.slot }, { it.med.name }))
    }

    /** Doses needing attention now, including late-evening ones from yesterday. */
    /** For a date range: how many days, how many doses, and when the last dose is. */
    data class Course(val days: Int, val doses: Int, val last: LocalDateTime?)

    fun course(start: LocalDate, end: LocalDate, weekdays: Set<Int>, times: List<String>): Course {
        if (end < start) return Course(0, 0, null)
        var n = 0
        var lastDay: LocalDate? = null
        var d = start
        while (d <= end) {
            if (d.dayOfWeek.value in weekdays) { n += times.size; lastDay = d }
            d = d.plusDays(1)
        }
        val last = lastDay?.let { day -> times.maxOrNull()?.let { day.atTime(LocalTime.parse(it)) } }
        return Course(ChronoUnit.DAYS.between(start, end).toInt() + 1, n, last)
    }

    /** "Nov 9 – Nov 18 · 10 days left", "Starts Nov 12 · 5 days", "Last day today", "Oct 20 – Oct 29" (finished); null if ongoing. */
    fun rangeTag(m: Med, today: LocalDate): String? {
        val end = m.end ?: return null
        val start = m.start ?: m.created
        val md = java.time.format.DateTimeFormatter.ofPattern("MMM d")
        val total = ChronoUnit.DAYS.between(start, end) + 1
        return when {
            today > end -> "${start.format(md)} – ${end.format(md)}"
            today < start -> "Starts ${start.format(md)} · $total ${if (total == 1L) "day" else "days"}"
            today == end -> "${start.format(md)} – ${end.format(md)} · last day today"
            else -> { val left = ChronoUnit.DAYS.between(today, end) + 1; "${start.format(md)} – ${end.format(md)} · $left days left" }
        }
    }

    fun due(house: House, now: LocalDateTime): List<Dose> =
        (forDay(house, now.toLocalDate().minusDays(1), now) + forDay(house, now.toLocalDate(), now))
            .filter { it.status == DoseStatus.DUE }

    /**
     * The next moment something about reminders changes for these members:
     * a dose becoming due or a snooze running out. Null when nothing is scheduled.
     */
    fun nextChange(house: House, now: LocalDateTime, members: Set<String>?): LocalDateTime? {
        fun wanted(m: Med) = members == null || (m.memberId ?: "") in members || (m.memberId == null && members.isNotEmpty())
        var best: LocalDateTime? = null
        for (d in 0..7) {
            val day = now.toLocalDate().plusDays(d.toLong())
            for (dose in forDay(house, day, now)) {
                if (!wanted(dose.med)) continue
                val t = when (dose.status) {
                    DoseStatus.UPCOMING -> dose.at
                    DoseStatus.SNOOZED -> dose.log?.snoozeUntil
                    else -> null
                } ?: continue
                if (t > now && (best == null || t < best)) best = t
            }
            if (best != null && d >= 1) break
        }
        return best
    }
}
