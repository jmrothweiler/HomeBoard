package org.rothweiler.homeboard.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Checks for the non-Android code: iCalendar, WebDAV/CalDAV parsing and the
 * shared house file. Run from JUnit (CoreTest) or directly via main().
 */
object CoreChecks {
    private val CHI: ZoneId = ZoneId.of("America/Chicago")
    private var count = 0

    private fun check(cond: Boolean, msg: String) {
        count++
        if (!cond) throw AssertionError(msg)
    }
    private fun <T> eq(actual: T, expected: T, msg: String) = check(actual == expected, "$msg: expected <$expected> but was <$actual>")

    fun runAll(): Int {
        count = 0
        json(); ical(); multistatus(); calendars(); events(); tasks(); houseFile(); doses(); concurrentSave(); fileUrls(); proxyEtags(); chores(); trash(); recipes(); ingredients(); boards(); favicons(); weather(); asNeeded(); medExport(); medRange(); repeats(); photos(); eventColors(); groceryAgainCheck(); monthLayout(); devices()
        return count
    }

    fun json() {
        val src = """{"a": [1, 2.5, "x\"y\n", true, null], "b": {"c": -3}, "u": "é"}"""
        val v = Json.parse(src).obj()
        eq(v["a"].arr()[0], 1L, "int")
        eq(v["a"].arr()[1], 2.5, "double")
        eq(v["a"].arr()[2], "x\"y\n", "escapes")
        eq(v["b"].obj()["c"], -3L, "negative")
        eq(v.str("u"), "é", "unicode")
        eq(Json.parse(Json.write(v)), v, "round trip")
    }

    fun ical() {
        val text = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VTODO\r\nUID:1\r\nSUMMARY:Buy milk\\, eggs\\; bread and a very long line that will need to be fol\r\n ded when written\r\nCATEGORIES:Dairy,Mom\r\nX-THING;X-P=\"a:b\":keep me\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        val cal = ICal.parse(text).single()
        val t = cal.child("VTODO")!!
        eq(t.text("SUMMARY"), "Buy milk, eggs; bread and a very long line that will need to be folded when written", "unfold+unescape")
        eq(ICal.splitList(t.get("CATEGORIES")!!.value), listOf("Dairy", "Mom"), "categories")
        eq(t.get("X-THING")!!.param("X-P"), "a:b", "quoted param")
        val out = ICal.serialize(cal)
        check(out.split("\r\n").all { it.toByteArray().size <= 75 }, "folded to 75 octets")
        eq(ICal.parse(out).single().child("VTODO")!!.text("SUMMARY"), t.text("SUMMARY"), "serialize round trip")
        check(out.contains("X-THING;X-P=\"a:b\":keep me"), "unknown props kept")

        val utc = ICal.parseLine("DTSTART:20261102T150000Z")!!
        eq(ICal.toLocal(utc, CHI)!!.time, LocalDateTime.of(2026, 11, 2, 9, 0), "UTC -> Chicago (CST)")
        val tz = ICal.parseLine("DTSTART;TZID=Europe/Berlin:20260701T180000")!!
        eq(ICal.toLocal(tz, CHI)!!.time, LocalDateTime.of(2026, 7, 1, 11, 0), "TZID conversion")
        val d = ICal.parseLine("DTSTART;VALUE=DATE:20261231")!!
        eq(ICal.toLocal(d, CHI), ICal.When(LocalDateTime.of(2026, 12, 31, 0, 0), true), "all-day date")
        eq(ICal.duration("PT1H30M")?.toMinutes(), 90L, "duration")
        eq(ICal.duration("P1W")?.toDays(), 7L, "week duration")
    }

    private val PRINCIPAL = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns"><d:response><d:href>/remote.php/dav/</d:href>
<d:propstat><d:prop><d:current-user-principal><d:href>/remote.php/dav/principals/users/jon%20r/</d:href></d:current-user-principal></d:prop>
<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""

    private val HOME = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav"><d:response><d:href>/remote.php/dav/principals/users/jon%20r/</d:href>
<d:propstat><d:prop><cal:calendar-home-set><d:href>/remote.php/dav/calendars/jon%20r/</d:href></cal:calendar-home-set></d:prop>
<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>"""

    private val CALS = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:x1="http://apple.com/ns/ical/">
<d:response><d:href>/remote.php/dav/calendars/jon%20r/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/personal/</d:href><d:propstat><d:prop>
 <d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Personal</d:displayname><x1:calendar-color>#0082C9FF</x1:calendar-color>
 <cs:getctag>http://sabre.io/ns/sync/12</cs:getctag>
 <cal:supported-calendar-component-set><cal:comp name="VEVENT"/></cal:supported-calendar-component-set>
 <d:current-user-privilege-set><d:privilege><d:read/></d:privilege><d:privilege><d:write/></d:privilege></d:current-user-privilege-set>
</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/groceries/</d:href><d:propstat><d:prop>
 <d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Groceries</d:displayname>
 <cal:supported-calendar-component-set><cal:comp name="VTODO"/></cal:supported-calendar-component-set>
 <d:current-user-privilege-set><d:privilege><d:read/></d:privilege><d:privilege><d:write-content/></d:privilege></d:current-user-privilege-set>
</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
<d:propstat><d:prop><x1:calendar-color/></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/holidays_shared_by_mom/</d:href><d:propstat><d:prop>
 <d:resourcetype><d:collection/><cal:calendar/></d:resourcetype><d:displayname>Holidays (Mom)</d:displayname>
 <cal:supported-calendar-component-set><cal:comp name="VEVENT"/><cal:comp name="VTODO"/></cal:supported-calendar-component-set>
 <d:current-user-privilege-set><d:privilege><d:read/></d:privilege></d:current-user-privilege-set>
</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/inbox/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/><cal:schedule-inbox/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>"""

    // What Nextcloud returns for an expanded weekly event plus a timed one and an all-day one.
    private val EVENTS = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">
<d:response><d:href>/remote.php/dav/calendars/jon%20r/personal/piano.ics</d:href><d:propstat><d:prop><d:getetag>"e1"</d:getetag>
<cal:calendar-data>BEGIN:VCALENDAR&#13;
VERSION:2.0&#13;
BEGIN:VEVENT&#13;
UID:piano&#13;
DTSTART:20261103T220000Z&#13;
DTEND:20261103T230000Z&#13;
RECURRENCE-ID:20261103T220000Z&#13;
SUMMARY:Piano lesson&#13;
LOCATION:Music school&#13;
END:VEVENT&#13;
BEGIN:VEVENT&#13;
UID:piano&#13;
DTSTART:20261110T220000Z&#13;
DTEND:20261110T230000Z&#13;
RECURRENCE-ID:20261110T220000Z&#13;
SUMMARY:Piano lesson&#13;
END:VEVENT&#13;
END:VCALENDAR&#13;
</cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/personal/trip.ics</d:href><d:propstat><d:prop><d:getetag>"e2"</d:getetag>
<cal:calendar-data><![CDATA[BEGIN:VCALENDAR
BEGIN:VEVENT
UID:trip
DTSTART;VALUE=DATE:20261105
DTEND;VALUE=DATE:20261108
SUMMARY:Grandma visiting
END:VEVENT
END:VCALENDAR
]]></cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/personal/dentist.ics</d:href><d:propstat><d:prop><d:getetag>"e3"</d:getetag>
<cal:calendar-data>BEGIN:VCALENDAR
BEGIN:VEVENT
UID:dentist
DTSTART:20261104T150000Z
DURATION:PT45M
SUMMARY:Dentist
END:VEVENT
END:VCALENDAR
</cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>"""

    private val TASKS = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">
<d:response><d:href>/remote.php/dav/calendars/jon%20r/groceries/milk.ics</d:href><d:propstat><d:prop><d:getetag>"t1"</d:getetag>
<cal:calendar-data>BEGIN:VCALENDAR
PRODID:-//Nextcloud Tasks v0.16
BEGIN:VTODO
UID:milk
SUMMARY:Milk
CATEGORIES:Dairy
STATUS:NEEDS-ACTION
X-APPLE-SORT-ORDER:12
END:VTODO
END:VCALENDAR
</cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
<d:response><d:href>/remote.php/dav/calendars/jon%20r/groceries/eggs.ics</d:href><d:propstat><d:prop><d:getetag>"t2"</d:getetag>
<cal:calendar-data>BEGIN:VCALENDAR
BEGIN:VTODO
UID:eggs
SUMMARY:Eggs
STATUS:COMPLETED
COMPLETED:20261101T120000Z
DUE;VALUE=DATE:20261103
END:VTODO
END:VCALENDAR
</cal:calendar-data></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
</d:multistatus>"""

    /** A pretend Nextcloud: canned DAV answers plus an in-memory file store with ETags. */
    class FakeNextcloud : Http {
        val files = HashMap<String, Pair<String, Int>>()
        val requests = mutableListOf<String>()
        var interfereOnce: (() -> Unit)? = null
        var proxyMangle: ((String) -> String)? = null   // simulates a web server rewriting ETags
        var calHeaders: Map<String, String> = emptyMap()
        var lastPut: String? = null
        val calObjects = HashMap<String, String>()
        var lastIfMatch: String? = null

        override fun execute(method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?): HttpResult {
            requests.add("$method $url")
            val path = url.removePrefix("https://cloud.example.com")
            fun ms(x: String) = HttpResult(207, emptyMap(), x)
            return when {
                method == "PROPFIND" && path == "/remote.php/dav/" -> ms(PRINCIPAL)
                method == "PROPFIND" && path.startsWith("/remote.php/dav/principals/") -> ms(HOME)
                method == "PROPFIND" && path == "/remote.php/dav/calendars/jon%20r/" -> { calHeaders = headers; ms(CALS) }
                method == "PROPPATCH" && path.endsWith("/personal/") -> { calHeaders = headers + ("body" to body.orEmpty()); ms(propstat(path, "200 OK")) }
                method == "PROPPATCH" -> ms(propstat(path, "403 Forbidden"))
                method == "REPORT" && path.endsWith("/personal/") -> ms(EVENTS)
                method == "REPORT" && path.endsWith("/groceries/") -> ms(TASKS)
                method == "PUT" && path.startsWith("/remote.php/dav/calendars/") -> {
                    lastPut = body; calObjects[path] = body.orEmpty(); lastIfMatch = headers["If-Match"]
                    HttpResult(201, mapOf("etag" to "\"new\""), "")
                }
                method == "GET" && path.startsWith("/remote.php/dav/calendars/") ->
                    calObjects[path]?.let { HttpResult(200, mapOf("etag" to "\"c1\""), it) } ?: HttpResult(404, emptyMap(), "")
                path.startsWith("/remote.php/dav/files/") -> fileOp(method, path, headers, body)
                else -> HttpResult(404, emptyMap(), "")
            }
        }

        private fun fileOp(method: String, path: String, headers: Map<String, String>, body: String?): HttpResult {
            val cur = files[path]
            return when (method) {
                "GET" -> if (cur == null) HttpResult(404, emptyMap(), "") else {
                    val tag = "\"v${cur.second}\""
                    HttpResult(200, mapOf("etag" to (proxyMangle?.invoke(tag) ?: tag)), cur.first)
                }
                "PROPFIND" -> if (cur == null) HttpResult(404, emptyMap(), "") else HttpResult(207, emptyMap(),
                    "<d:multistatus xmlns:d=\"DAV:\"><d:response><d:href>$path</d:href><d:propstat><d:prop><d:getetag>\"v${cur.second}\"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>")
                "PUT" -> {
                    interfereOnce?.let { interfereOnce = null; it() }
                    val now = files[path]
                    val im = headers["If-Match"]
                    if (headers["If-None-Match"] == "*" && now != null) return HttpResult(412, emptyMap(), "")
                    if (im != null && (now == null || im != "\"v${now.second}\"")) return HttpResult(412, emptyMap(), "")
                    if (!files.containsKey(path.substringBeforeLast('/') + "/") && path.count { it == '/' } > 6) {
                        return HttpResult(409, emptyMap(), "")
                    }
                    files[path] = body!! to ((now?.second ?: 0) + 1)
                    HttpResult(if (now == null) 201 else 204, emptyMap(), "")
                }
                "DELETE" -> { files.remove(path); HttpResult(204, emptyMap(), "") }
                "MKCOL" -> { files[path.trimEnd('/') + "/"] = "" to 0; HttpResult(201, emptyMap(), "") }
                else -> HttpResult(405, emptyMap(), "")
            }
        }
    }

    fun repeats() {
        val z = java.time.ZoneId.of("America/Chicago")
        val tue = LocalDate.of(2026, 11, 10)
        val t = java.time.LocalTime.of(17, 30)
        val weekly = Repeat(RepeatFreq.WEEKLY, weekdays = setOf(4), until = LocalDate.of(2026, 12, 17))
        eq(Repeats.rrule(weekly, tue, t, z), "FREQ=WEEKLY;BYDAY=TU,TH;UNTIL=20261218T055959Z", "weekly until (end of that day, in UTC)")
        eq(Repeats.describe(weekly, tue), "Every Tuesday and Thursday, until Thu, Dec 17", "weekly words")
        val monthly = Repeat(RepeatFreq.MONTHLY, monthlyByWeekday = true, count = 10)
        eq(Repeats.rrule(monthly, tue, t, z), "FREQ=MONTHLY;BYDAY=2TU;COUNT=10", "2nd Tuesday")
        eq(Repeats.describe(monthly, tue), "Every month on the 2nd Tuesday, 10 times", "monthly words")
        eq(Repeats.rrule(Repeat(RepeatFreq.MONTHLY), tue, t, z), "FREQ=MONTHLY;BYMONTHDAY=10", "the 10th")
        eq(Repeats.describe(Repeat(RepeatFreq.MONTHLY, monthlyByWeekday = true), LocalDate.of(2026, 11, 30)), "Every month on the last Monday", "last weekday")
        eq(Repeats.rrule(Repeat(RepeatFreq.YEARLY, until = LocalDate.of(2030, 1, 1)), tue, null, z), "FREQ=YEARLY;UNTIL=20300101", "all-day until is a date")
        eq(Repeats.describe(Repeat(RepeatFreq.DAILY, interval = 2), tue), "Every 2 days", "every 2 days")
        eq(Repeats.describe(Repeat(RepeatFreq.WEEKLY, interval = 2), tue), "Every 2 weeks on Tuesday", "every 2 weeks")
        val tz = ICal.serialize(Repeats.vtimezone(z))
        check("TZID:America/Chicago" in tz && "BEGIN:DAYLIGHT" in tz && "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=2SU" in tz &&
            "RRULE:FREQ=YEARLY;BYMONTH=11;BYDAY=1SU" in tz && "TZOFFSETTO:-0500" in tz && "TZOFFSETTO:-0600" in tz, "VTIMEZONE: $tz")
        check("BEGIN:STANDARD" in ICal.serialize(Repeats.vtimezone(java.time.ZoneId.of("Asia/Tokyo"))), "zone without daylight saving")
        // What gets written to Nextcloud.
        val fake = FakeNextcloud()
        val dav = DavClient(fake, "https://cloud.example.com/")
        val cal = dav.listCalendars().first { it.hasEvents && !it.readOnly }
        dav.createEvent(cal, "Soccer practice", tue.atTime(t), tue.atTime(19, 0), false, null, null, z, repeat = weekly)
        val ics = fake.lastPut ?: ""
        check("DTSTART;TZID=America/Chicago:20261110T173000" in ics && "DTEND;TZID=America/Chicago:20261110T190000" in ics &&
            "RRULE:FREQ=WEEKLY;BYDAY=TU,TH;UNTIL=20261218T055959Z" in ics && ics.indexOf("BEGIN:VTIMEZONE") < ics.indexOf("BEGIN:VEVENT"), "repeating event: $ics")
        dav.createEvent(cal, "Dentist", tue.atTime(t), tue.atTime(18, 0), false, null, null, z)
        check("DTSTART:20261110T233000Z" in (fake.lastPut ?: "") && "RRULE" !in (fake.lastPut ?: ""), "one-off event unchanged")
    }

    fun monthLayout() {
        fun ev(t: String, s: LocalDateTime, e: LocalDateTime, allDay: Boolean = false) = CalEvent("h$t", "c", t, t, s, e, allDay, null, null, false)
        val ws = LocalDate.of(2026, 12, 13)   // a Sunday
        val d = { day: Int -> LocalDate.of(2026, 12, day) }
        val trip = ev("Trip", d(16).atStartOfDay(), d(19).atStartOfDay(), allDay = true)          // Wed–Fri
        val late = ev("Late", d(11).atTime(20, 0), d(14).atTime(9, 0))                            // from last week to Mon
        val camp = ev("Camp", d(18).atStartOfDay(), d(22).atStartOfDay(), allDay = true)          // Fri – next Mon
        val party = ev("Party", d(18).atTime(18, 0), d(18).atTime(22, 0))
        val bday = ev("Bday", d(18).atStartOfDay(), d(19).atStartOfDay(), allDay = true)
        val third = ev("Third", d(16).atStartOfDay(), d(17).atStartOfDay().plusDays(1), allDay = true)  // Wed–Thu
        val fair = ev("Fair", d(16).atStartOfDay(), d(19).atStartOfDay(), allDay = true)          // Wed–Fri too
        val l = MonthLayout.week(listOf(trip, late, camp, party, bday, third, fair), ws)
        eq(MonthLayout.lastDay(trip), d(18), "all-day end is exclusive")
        eq(MonthLayout.lastDay(party), d(18), "same-day timed event")
        val bars = l.spans.associate { it.event.title to Triple(it.col, it.cols, it.lane) }
        eq(bars["Late"], Triple(0, 2, 0), "continues from last week: ${l.spans}")
        eq(bars["Fair"], Triple(3, 3, 0), "Wed–Fri reuses lane 0 after Late ends")
        eq(bars["Trip"], Triple(3, 3, 1), "an overlapping bar goes below")
        check("Third" !in bars && "Camp" !in bars, "bars past the second row don't fit")
        eq(l.hidden, listOf(0, 0, 0, 1, 1, 1, 1), "counted on their days instead")
        check(l.spans.first { it.event.title == "Late" }.fromBefore, "marked as continuing")
        eq(l.lanes, 2, "two rows of bars")
        eq(l.singles[5].map { it.title }, listOf("Bday", "Party"), "a day's own events: all-day first")
        eq(MonthLayout.week(listOf(camp), ws).spans.single().let { it.col to it.toAfter }, 5 to true, "runs into next week")
    }

    fun groceryAgainCheck() {
        val t = LocalDateTime.of(2026, 11, 25, 12, 0)
        val h = mapOf(
            "coffee" to GroceryUse("Coffee", null, 3, t.minusDays(5), "Costco"),
            "taco shells" to GroceryUse("Taco shells", null, 1, t.minusDays(1), null),
            "cottage cheese" to GroceryUse("Cottage cheese", null, 2, t.minusDays(9), "Aldi"),
            "bread" to GroceryUse("Bread", null, 9, t, "Aldi"),
        )
        eq(groceryAgain(h, setOf("bread"), null, "").map { it.text }, listOf("Taco shells", "Coffee", "Cottage cheese"), "newest first, not on the list")
        eq(groceryAgain(h, emptySet(), null, "co").map { it.text }, listOf("Coffee", "Cottage cheese", "Taco shells"), "starts-with first, then contains")
        eq(groceryAgain(h, emptySet(), "aldi", "").map { it.text }, listOf("Bread", "Cottage cheese"), "one store")
        eq(groceryAgain(h, emptySet(), null, "zz"), emptyList<GroceryUse>(), "no matches")
    }

    fun eventColors() {
        eq(EventColors.nameFor("#1e90ff"), "dodgerblue", "exact name")
        eq(EventColors.nameFor("#2d9cdb"), EventColors.nameFor("#2d9cdb"), "nearest name is stable")
        check(EventColors.nameFor("#ec4899") in setOf("hotpink", "palevioletred", "deeppink", "mediumvioletred"), "pink → a pink: ${EventColors.nameFor("#ec4899")}")
        eq(EventColors.hexOf("DodgerBlue"), "#1e90ff", "name to hex")
        eq(EventColors.hexOf("#ABCDEF"), "#abcdef", "hex color value")
        eq(EventColors.hexOf("not-a-color"), null, "unknown")
        val ev = ICalComponent("VEVENT")
        EventColors.write(ev, "#2D9CDB")
        eq(EventColors.read(ev), "#2d9cdb", "exact color kept")
        check(ev.text("COLOR") == EventColors.nameFor("#2d9cdb"), "standard COLOR written")
        ev.set("COLOR", "crimson")   // changed in Nextcloud's calendar
        eq(EventColors.read(ev), "#dc143c", "a color changed elsewhere wins")
        EventColors.write(ev, null)
        check(ev.get("COLOR") == null && ev.get(EventColors.EXACT) == null, "cleared")
        val plain = ICalComponent("VEVENT"); plain.set("COLOR", "teal")
        eq(EventColors.read(plain), "#008080", "COLOR alone (from Nextcloud)")

        val fake = FakeNextcloud()
        val dav = DavClient(fake, "https://cloud.example.com/")
        val cal = dav.listCalendars().first { it.hasEvents && !it.readOnly }
        val z = java.time.ZoneId.of("America/Chicago")
        val t = LocalDateTime.of(2026, 11, 26, 16, 30)
        val href = dav.createEvent(cal, "Piano", t, t.plusHours(1), false, null, null, z, color = "#ff69b4")
        check("COLOR:hotpink" in (fake.lastPut ?: "") && "X-HOMEBOARD-COLOR:#ff69b4" in (fake.lastPut ?: ""), "new event colored: ${fake.lastPut}")
        dav.createEvent(cal, "Plain", t, t.plusHours(1), false, null, null, z)
        check("COLOR" !in (fake.lastPut ?: ""), "no color unless picked")
        // A repeating event with a changed occurrence: every part gets the color.
        val path = href.removePrefix("https://cloud.example.com")
        fake.calObjects[path] = fake.calObjects[path]!!.replace("END:VCALENDAR",
            "BEGIN:VEVENT\r\nUID:x\r\nRECURRENCE-ID:20261203T223000Z\r\nDTSTART:20261203T233000Z\r\nSUMMARY:Piano (late)\r\nEND:VEVENT\r\nEND:VCALENDAR")
        dav.setEventColor(href, "#3cb371")
        val saved = fake.lastPut ?: ""
        eq(Regex("COLOR:mediumseagreen").findAll(saved).count(), 2, "both parts recolored")
        eq(fake.lastIfMatch, "\"c1\"", "saved only if unchanged since read")
        dav.setEventColor(href, null)
        check("COLOR" !in (fake.lastPut ?: ""), "back to the calendar's color")
        // Reading events: the color comes through.
        val evs = dav.events(cal, java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.Instant.parse("2027-01-01T00:00:00Z"), z)
        check(evs.all { it.color == null }, "events without colors")
    }

    fun medRange() {
        val now = LocalDateTime.of(2026, 11, 9, 10, 0)
        val amox = Med("am", "leo", "Amoxicillin", "5 mL", listOf("08:00", "20:00"), (1..7).toSet(), null, true, LocalDate.of(2026, 11, 1),
            start = LocalDate.of(2026, 11, 9), end = LocalDate.of(2026, 11, 18))
        val h = House(meds = listOf(amox))
        eq(Doses.forDay(h, LocalDate.of(2026, 11, 8), now).size, 0, "nothing before the first day")
        eq(Doses.forDay(h, LocalDate.of(2026, 11, 18), now).size, 2, "doses on the last day")
        eq(Doses.forDay(h, LocalDate.of(2026, 11, 19), now).size, 0, "nothing after the last day")
        eq(Doses.course(amox.start!!, amox.end!!, amox.days, amox.times), Doses.Course(10, 20, LocalDateTime.of(2026, 11, 18, 20, 0)), "course")
        eq(Doses.course(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 15), setOf(1, 3, 5), listOf("08:00")).doses, 3, "course on some weekdays")
        eq(Doses.rangeTag(amox, LocalDate.of(2026, 11, 9)), "Nov 9 – Nov 18 · 10 days left", "days left")
        eq(Doses.rangeTag(amox, LocalDate.of(2026, 11, 5)), "Starts Nov 9 · 10 days", "not started")
        eq(Doses.rangeTag(amox, LocalDate.of(2026, 11, 18)), "Nov 9 – Nov 18 · last day today", "last day")
        eq(Doses.rangeTag(amox, LocalDate.of(2026, 11, 20)), "Nov 9 – Nov 18", "finished")
        check(amox.finished(LocalDate.of(2026, 11, 19)) && !amox.finished(LocalDate.of(2026, 11, 18)), "finished after the last day")
        eq(Doses.rangeTag(amox.copy(end = null), LocalDate.of(2026, 11, 9)), null, "ongoing")
        val back = House.fromJson(h.toJson()).meds.single()
        eq(back.start to back.end, amox.start to amox.end, "dates round trip")
        eq(House.fromJson(House(meds = listOf(amox.copy(start = null, end = null))).toJson()).meds.single().end, null, "ongoing round trip")
    }

    fun devices() {
        val now = LocalDateTime.of(2026, 12, 28, 12, 0)
        fun dev(id: String, v: String, minsAgo: Long, platform: String = "android") =
            DeviceInfo(id, id, platform, "phone", v, "jon", now.minusMinutes(minsAgo))
        val d = dev("tab", "1.0.30", 5)
        eq(Devices.fromJson(Devices.toJson(d)), d, "device round trip")
        eq(Devices.fromJson("not json"), null, "bad json")
        check(Devices.versionCmp("1.0.9", "1.0.30") < 0, "1.0.9 older than 1.0.30")
        eq(Devices.versionCmp("1.0.30 + 2 changes (abc1234)", "1.0.30"), 0, "build between releases")
        eq(Devices.newest(listOf(dev("a", "1.0.28", 1), dev("b", "1.0.30", 1), dev("c", "", 1))), "1.0.30", "newest")
        eq(Devices.updateHint(dev("a", "1.0.28", 1, "web"), "1.0.30"), "Reopen to update", "web hint")
        eq(Devices.updateHint(dev("a", "1.0.30", 1), "1.0.30"), null, "up to date")
        eq(Devices.visible(listOf(dev("old", "1", 61 * 1440), dev("away", "1", 300), dev("on", "1", 3)), now).map { it.id }, listOf("on", "away"), "visible")
        eq(Devices.lastSeenText(dev("x", "1", 40), now), "Last seen 40 min ago", "minutes")
        eq(Devices.lastSeenText(dev("x", "1", 300), now), "Last seen 5 hr ago", "hours")
        eq(Devices.lastSeenText(dev("x", "1", 1440), now), "Last seen yesterday", "yesterday")
        eq(Devices.lastSeenText(dev("x", "1", 9 * 1440), now), "Last seen Dec 19", "date")
    }

    fun medExport() {
        val now = LocalDateTime.of(2026, 11, 9, 10, 0)
        val leo = Member("leo", "Leo", "#ff7a3d")
        val sara = Member("sara", "Sara", "#ec4899")
        val drops = Med("dr", "leo", "Allergy drops", "2 drops", listOf("07:30"), (1..7).toSet(), null, true, LocalDate.of(2026, 11, 1))
        val vit = Med("vd", "sara", "Vitamin D", "1 capsule", listOf("08:00"), (1..7).toSet(), null, true, LocalDate.of(2026, 11, 7))
        val ty = PrnMed("ty", "Children's Tylenol", listOf(PrnAmount("5 mL", listOf("leo"))), 240, 5)
        var h = House(members = listOf(leo, sara), meds = listOf(drops, vit), prnMeds = listOf(ty))
        h = h.withLog("dr", LocalDate.of(2026, 11, 8), "07:30", DoseLog(DoseState.TAKEN, LocalDateTime.of(2026, 11, 8, 7, 31), "Sara", null))
        h = h.withLog("dr", LocalDate.of(2026, 11, 9), "07:30", DoseLog(DoseState.SKIPPED, LocalDateTime.of(2026, 11, 9, 7, 40), "Jon", null))
        h = h.withLog("vd", LocalDate.of(2026, 11, 8), "08:00", DoseLog(DoseState.TAKEN, LocalDateTime.of(2026, 11, 8, 8, 2), null, null))
        h = h.withPrnDose(PrnDose("p1", "ty", "Children's Tylenol", "5 mL", "leo", LocalDateTime.of(2026, 11, 8, 22, 30), "Kitchen PC", "fever, 101.4°"))
        h = h.withPrnDose(PrnDose("p2", null, "=Cough drops", "1", "leo", LocalDateTime.of(2026, 10, 30, 9, 0), null, null))
        val o = MedExportOptions(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 9), "leo")
        eq(MedExport.rows(h, o, now).map { it.medicine + "/" + it.status }, listOf("Allergy drops/Given", "Children's Tylenol/Given"), "Leo, given only")
        val all = MedExport.rows(h, o.copy(memberId = null, skippedAndMissed = true), now).map { it.at.toLocalDate().dayOfMonth.toString() + " " + it.medicine + "/" + it.status }
        check("8 Vitamin D/Given" in all && "9 Allergy drops/Skipped" in all && "7 Vitamin D/Missed" in all && "9 Vitamin D/Missed" !in all, "skipped and missed (a dose still due isn't missed): $all")
        eq(all.count { it.endsWith("/Missed") && it.contains("Allergy") }, 7, "missed Nov 1-7")
        eq(MedExport.rows(h, o.copy(scheduled = false), now).size, 1, "as-needed only")
        val onlyMissed = MedExport.rows(h, o.copy(memberId = null, scheduled = false, asNeeded = false, skippedAndMissed = true), now)
        check(onlyMissed.isNotEmpty() && onlyMissed.all { it.status != "Given" } && onlyMissed.any { it.status == "Skipped" }, "missed only: $onlyMissed")
        eq(MedExport.rows(h, o.copy(newestFirst = true), now).map { it.medicine }, listOf("Children's Tylenol", "Allergy drops"), "newest first")
        eq(MedExport.rows(h, o.copy(from = LocalDate.of(2026, 10, 1)), now).size, 3, "earlier one-off in a wider range")
        val csv = MedExport.csv(MedExport.rows(h, o.copy(from = LocalDate.of(2026, 10, 1)), now))
        check(csv.startsWith("\uFEFFDate,Time,Person"), "csv header")
        check(csv.contains("2026-11-08,22:30,Leo,Children's Tylenol,5 mL,As needed,Given,,\"fever, 101.4°\",Kitchen PC"), "csv quoting: $csv")
        check(csv.contains(",'=Cough drops,"), "no formulas in csv")
        val html = MedExport.html(h, o, MedExport.rows(h, o, now), now)
        check(html.contains("Medications given — Leo") && html.contains("Nov 1 – Nov 9, 2026") && !html.contains("<th>Person</th>"), "html")
        eq(MedExport.fileName(h, o), "homeboard-medications-leo-2026-11-01-to-2026-11-09", "file name")
    }

    private fun propstat(path: String, status: String) = "<d:multistatus xmlns:d=\"DAV:\" xmlns:ic=\"http://apple.com/ns/ical/\"><d:response><d:href>$path</d:href>" +
        "<d:propstat><d:prop><ic:calendar-color/></d:prop><d:status>HTTP/1.1 $status</d:status></d:propstat></d:response></d:multistatus>"

    fun multistatus() {
        val r = DavClient.parseMultistatus(CALS)
        eq(r.size, 5, "responses")
        check(r[2].prop("http://apple.com/ns/ical/", "calendar-color") == null, "404 propstat ignored")
    }

    fun calendars() {
        val fake = FakeNextcloud()
        val dav = DavClient(fake, "https://cloud.example.com/")
        eq(dav.userId(), "jon r", "user id decoded from principal")
        val cals = dav.listCalendars()
        eq(cals.map { it.name }, listOf("Personal", "Groceries", "Holidays (Mom)"), "calendars (inbox skipped)")
        eq(cals[0].color, "#0082c9", "color normalised")
        check(cals[0].hasEvents && !cals[0].hasTasks && !cals[0].readOnly, "personal: events, writable")
        check(cals[1].hasTasks && !cals[1].hasEvents && !cals[1].readOnly, "groceries: tasks, writable")
        check(cals[2].readOnly, "shared read-only calendar")
        eq(fake.calHeaders["X-NC-CalDAV-Webcal-Caching"], "On", "asks for subscriptions as calendars")
        dav.setCalendarColor(cals[0], "#14b8a6")
        check(fake.calHeaders["body"]!!.contains("<ic:calendar-color>#14b8a6</ic:calendar-color>"), "colour sent")
        check(runCatching { dav.setCalendarColor(cals[1], "#14b8a6") }.isFailure, "refused colour reported")
    }

    fun events() {
        val dav = DavClient(FakeNextcloud(), "https://cloud.example.com")
        val cal = dav.listCalendars().first()
        val evs = dav.events(cal, Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"), CHI)
        eq(evs.size, 4, "expanded instances")
        val trip = evs.first { it.title == "Grandma visiting" }
        check(trip.allDay && trip.overlaps(LocalDate.of(2026, 11, 7)) && !trip.overlaps(LocalDate.of(2026, 11, 8)), "all-day range")
        val piano = evs.filter { it.title == "Piano lesson" }
        eq(piano.map { it.start }, listOf(LocalDateTime.of(2026, 11, 3, 16, 0), LocalDateTime.of(2026, 11, 10, 16, 0)), "recurring instances in local time")
        check(piano.all { it.recurring } && piano[0].uid != piano[1].uid, "instances distinct")
        eq(evs.first { it.title == "Dentist" }.end, LocalDateTime.of(2026, 11, 4, 9, 45), "DURATION end")
        eq(evs.first { it.title == "Dentist" }.href, "/remote.php/dav/calendars/jon%20r/personal/dentist.ics", "href")
    }

    fun tasks() {
        val fake = FakeNextcloud()
        val dav = DavClient(fake, "https://cloud.example.com")
        val list = dav.listCalendars().first { it.name == "Groceries" }
        val tasks = dav.tasks(list)
        eq(tasks.map { it.summary }, listOf("Milk", "Eggs"), "tasks")
        check(!tasks[0].done && tasks[1].done, "done flags")
        eq(tasks[0].categories, listOf("Dairy"), "aisle category")
        eq(tasks[1].due(CHI), LocalDate.of(2026, 11, 3), "due date")
        val updated = dav.setTaskDone(tasks[0], true)
        check(updated.done, "marked done")
        check(ICal.serialize(updated.calendar).contains("X-APPLE-SORT-ORDER:12"), "other properties preserved on edit")
        check(fake.requests.last() == "PUT https://cloud.example.com/remote.php/dav/calendars/jon%20r/groceries/milk.ics", "PUT to same href")
        val created = dav.createTask(list, "Oat milk, unsweetened", null, listOf("Dairy"), "2 cartons")
        check(created.href.startsWith("/remote.php/dav/calendars/jon%20r/groceries/") && created.href.endsWith(".ics"), "new task href")
        eq(created.summary, "Oat milk, unsweetened", "comma survives")
        eq(created.description, "2 cartons", "description")
    }

    fun houseFile() {
        val h = House(
            members = listOf(Member("a", "Mom", "#f28cc4"), Member("b", "Dad", "#5aa9f2")),
            meds = listOf(Med("m1", "b", "Lisinopril", "10 mg", listOf("08:00", "21:00"), setOf(1, 2, 3, 4, 5, 6, 7), "with water", true, LocalDate.of(2026, 10, 1))),
            extra = mapOf("futureThing" to listOf(1L, 2L)),
        ).withLog("m1", LocalDate.now(), "08:00", DoseLog(DoseState.TAKEN, LocalDateTime.of(2026, 11, 2, 8, 5), "Kitchen tablet", null))
            .recordGrocery("Milk", "Dairy", LocalDateTime.of(2026, 11, 1, 10, 0), "Aldi")
            .copy(stores = listOf(Store("s1", "Aldi", "#ff7a3d", "aldi.us", "store-icons/s1-1.png"), Store("s2", "Costco", "#2d9cdb")))
        val back = House.fromJson(h.toJson())
        eq(back.members, h.members, "members round trip")
        eq(back.meds, h.meds, "meds round trip")
        eq(back.log, h.log, "log round trip")
        eq(back.groceryHistory, h.groceryHistory, "grocery history round trip")
        eq(back.stores, h.stores, "stores round trip")
        eq(back.groceryHistory["milk"]?.store, "Aldi", "last store remembered")
        eq(House.fromJson(House.fromJson("{\"members\": []}").toJson()).stores, emptyList<Store>(), "older files without stores still load")
        eq(back.extra["futureThing"], listOf(1L, 2L), "unknown keys kept")
        val old = h.withLog("m1", LocalDate.now().minusDays(400), "08:00", DoseLog(DoseState.TAKEN, LocalDateTime.now(), null, null))
            .withLog("m1", LocalDate.now(), "21:00", null)
        check(old.log.keys.any { it.contains(LocalDate.now().minusDays(400).toString()) }, "medication history is kept for good")
    }

    fun doses() {
        val created = LocalDate.of(2026, 10, 1)
        val med = Med("m1", "b", "Lisinopril", "10 mg", listOf("08:00", "13:00", "21:00"), (1..7).toSet(), null, true, created)
        val weekdays = Med("m2", "a", "Vitamin", null, listOf("07:00"), setOf(1, 2, 3, 4, 5), null, true, created)
        val day = LocalDate.of(2026, 11, 2)   // a Monday
        val now = day.atTime(13, 30)
        var h = House(meds = listOf(med, weekdays))
        h = h.withLog("m1", day, "08:00", DoseLog(DoseState.TAKEN, day.atTime(8, 2), null, null))
        val st = Doses.forDay(h, day, now).associate { "${it.med.id} ${it.slot}" to it.status }
        eq(st["m1 08:00"], DoseStatus.TAKEN, "taken")
        eq(st["m1 13:00"], DoseStatus.DUE, "due")
        eq(st["m1 21:00"], DoseStatus.UPCOMING, "upcoming")
        eq(st["m2 07:00"], DoseStatus.MISSED, "missed after window")
        eq(Doses.forDay(h, day.plusDays(5), now).count { it.med.id == "m2" }, 0, "weekday-only med skipped Saturday")
        eq(Doses.forDay(h, created.minusDays(1), now).size, 0, "nothing before med was created")

        h = h.withLog("m1", day, "13:00", DoseLog(DoseState.SNOOZED, now, null, now.plusMinutes(10)))
        eq(Doses.forDay(h, day, now).first { it.slot == "13:00" }.status, DoseStatus.SNOOZED, "snoozed")
        eq(Doses.forDay(h, day, now.plusMinutes(11)).first { it.slot == "13:00" }.status, DoseStatus.DUE, "snooze ended")
        eq(Doses.nextChange(h, now, setOf("b")), now.plusMinutes(10), "next change = snooze end")
        eq(Doses.nextChange(h, now, setOf("a")), day.plusDays(1).atTime(7, 0), "next change for other member")
        eq(Doses.nextChange(h, now, emptySet()), null, "no members followed")

        // A 23:30 dose is still due just after midnight.
        val late = House(meds = listOf(med.copy(times = listOf("23:30"))))
        eq(Doses.due(late, day.plusDays(1).atTime(0, 15)).size, 1, "late dose carries past midnight")
    }

    fun concurrentSave() {
        val fake = FakeNextcloud()
        val dav = DavClient(fake, "https://cloud.example.com")
        val store = HouseStore(dav, "HomeBoard")
        store.update { it.copy(members = listOf(Member("a", "Mom", "#fff000"))) }
        // Another device adds a member between our read and our write.
        fake.interfereOnce = {
            val k = fake.files.keys.first { it.endsWith("house.json") }
            val other = House.fromJson(fake.files[k]!!.first)
            fake.files[k] = other.copy(members = other.members + Member("b", "Dad", "#000fff")).toJson() to (fake.files[k]!!.second + 1)
        }
        store.update { it.copy(members = it.members + Member("c", "Ava", "#00ff00")) }
        eq(store.load().members.map { it.name }, listOf("Mom", "Dad", "Ava"), "both changes kept after conflict")
    }

    fun proxyEtags() {
        eq(DavClient.cleanEtag("W/\"abc\""), "\"abc\"", "weak etag")
        eq(DavClient.cleanEtag("\"abc-gzip\""), "\"abc\"", "apache gzip etag")
        eq(DavClient.cleanEtag("\"abc\""), "\"abc\"", "plain etag untouched")
        // A server that mangles download ETags in a way we can't undo, even with compression off.
        for (mangle in listOf<(String) -> String>({ "W/$it" }, { it.dropLast(1) + "-gzip\"" }, { "\"zz" + it.drop(1) })) {
            val fake = FakeNextcloud()
            val store = HouseStore(DavClient(fake, "https://cloud.example.com"), "HomeBoard")
            store.update { it.copy(members = listOf(Member("a", "Mom", "#fff000"))) }
            fake.proxyMangle = mangle
            val k = fake.files.keys.first { it.endsWith("house.json") }
            // Make GET ignore the identity request, as a stubborn proxy would.
            val orig = fake.files[k]!!
            store.update { it.copy(members = it.members + Member("b", "Dad", "#000fff")) }
            store.update { it.copy(members = it.members + Member("c", "Ava", "#00ff00")) }
            eq(store.load().members.size, 3, "saves keep working when a proxy rewrites ETags")
            check(fake.files[k]!!.second > orig.second, "file really updated")
        }
    }

    fun chores() {
        val mon = LocalDate.of(2026, 11, 2)   // Monday
        val kids = listOf(Member("a", "Ava", "#0f0"), Member("l", "Leo", "#f80"))
        val dog = Chore("dog", "Feed the dog", listOf("a", "l"), rotate = true, freq = ChoreFreq.DAILY, days = emptySet(), start = mon, stars = 1)
        val bed = Chore("bed", "Make bed", listOf("a", "l"), rotate = false, freq = ChoreFreq.DAILY, days = emptySet(), start = mon, stars = 1)
        val trash = Chore("t", "Trash", listOf("a"), false, ChoreFreq.DAYS, setOf(2, 5), mon, 0)
        val mow = Chore("m", "Mow", listOf("a", "l"), true, ChoreFreq.BIWEEKLY, emptySet(), mon.plusDays(5), 3)
        val rent = Chore("r", "Pay rent", listOf("a"), false, ChoreFreq.MONTHLY, emptySet(), LocalDate.of(2026, 1, 31), 0)
        var h = House(members = kids, chores = listOf(dog, bed, trash, mow, rent))
        eq(Chores.forDay(h, mon).filter { it.chore.id == "dog" }.map { it.memberId }, listOf("a"), "rotation day 0")
        eq(Chores.forDay(h, mon.plusDays(1)).filter { it.chore.id == "dog" }.map { it.memberId }, listOf("l"), "rotation day 1")
        eq(Chores.forDay(h, mon.plusDays(2)).filter { it.chore.id == "dog" }.map { it.memberId }, listOf("a"), "rotation day 2")
        eq(Chores.forDay(h, mon).count { it.chore.id == "bed" }, 2, "non-rotating: everyone")
        eq((0L..6L).count { Chores.forDay(h, mon.plusDays(it)).any { t -> t.chore.id == "t" } }, 2, "some days: Tue + Fri")
        eq(Chores.occurrencesBefore(trash, mon.plusDays(14)), 4L, "some-days occurrence count")
        check(Chores.forDay(h, mon.plusDays(5)).any { it.chore.id == "m" } && Chores.forDay(h, mon.plusDays(19)).any { it.chore.id == "m" }, "biweekly on")
        check(Chores.forDay(h, mon.plusDays(12)).none { it.chore.id == "m" }, "biweekly off week")
        eq(Chores.forDay(h, mon.plusDays(19)).first { it.chore.id == "m" }.memberId, "l", "biweekly rotates")
        check(Chores.occursOn(rent, LocalDate.of(2026, 2, 28)) && Chores.occursOn(rent, LocalDate.of(2026, 4, 30)), "monthly clamps to month end")
        check(Chores.forDay(h, mon.minusDays(1)).isEmpty(), "nothing before start")
        h = h.withChoreDone(Chores.key("bed", mon, "a"), ChoreDone(mon.atTime(7, 0), "tablet"))
            .withChoreDone(Chores.key("dog", mon, "a"), ChoreDone(mon.atTime(7, 5), "tablet"))
        eq(Chores.starsThisWeek(h, "a", mon.plusDays(3)), 2, "stars this week")
        eq(Chores.starsThisWeek(h, "a", mon.plusDays(7)), 0, "stars reset Sunday")
        eq(Chores.forDay(h, mon).first { it.memberId == "a" && it.chore.id == "bed" }.done?.by, "tablet", "done recorded")
        val back = House.fromJson(h.toJson())
        eq(back.chores, h.chores, "chores round trip"); eq(back.choreDone, h.choreDone, "chore log round trip")
        eq(House.fromJson("{}").hiddenTabs, setOf("chores"), "chores tab off by default")
        eq(House.fromJson(House().copy(hiddenTabs = emptySet()).toJson()).hiddenTabs, emptySet<String>(), "tabs turned on are kept")
    }

    fun trash() {
        val tue = LocalDate.of(2026, 11, 3)
        val plan = TrashPlan(trash = Pickup(2, false, null), recycling = Pickup(2, true, tue))
        eq(plan.binsOn(tue), Bins(true, true), "both on anchor week")
        eq(plan.binsOn(tue.plusDays(7)), Bins(true, false), "recycling every other week")
        eq(plan.binsOn(tue.plusDays(14)), Bins(true, true), "recycling back")
        eq(plan.binsOn(tue.minusDays(14)), Bins(true, true), "works before the anchor too")
        eq(plan.binsOn(tue.plusDays(1)), Bins(false, false), "not on other days")
        eq(plan.alert(tue.atTime(7, 30))?.tomorrow, false, "morning alert")
        eq(plan.alert(tue.minusDays(1).atTime(17, 15))?.day, tue, "evening-before alert")
        eq(plan.alert(tue.minusDays(1).atTime(15, 0)), null, "no alert in the afternoon before")
        eq(plan.copy(done = setOf(tue)).alert(tue.atTime(7, 30)), null, "cleared when bins are out")
        eq(plan.copy(done = setOf(tue)).alert(tue.minusDays(1).atTime(20, 0)), null, "clearing the night before also clears morning")
        val delayed = plan.copy(delayed = setOf(tue))
        eq(delayed.binsOn(tue), Bins(false, false), "holiday: not on the usual day")
        eq(delayed.binsOn(tue.plusDays(1)), Bins(true, true), "holiday: a day later")
        eq(plan.nextPickup(tue.plusDays(1)), tue.plusDays(7), "next pickup")
        val back = House.fromJson(House(trash = delayed).toJson()).trash
        eq(back, delayed, "trash plan round trip")
    }

    fun recipes() {
        val list = Cookbook.parseList("""[{"recipe_id":"12","name":"Tacos","keywords":"quick,kids","category":"Dinner"},{"id":3,"name":"Chili","keywords":""}]""")
        eq(list.map { it.id to it.name }, listOf("3" to "Chili", "12" to "Tacos"), "recipe list")
        eq(list[1].keywords, listOf("quick", "kids"), "keywords")
        val r = Cookbook.parseRecipe("12", """{"id":"12","name":"Tacos","recipeIngredient":["1 lb chicken thighs","8 small tortillas"],
            "recipeInstructions":[{"@type":"HowToStep","text":"Season."},"Cook.",{"@type":"HowToSection","itemListElement":[{"text":"Serve."}]}],
            "totalTime":"PT25M","recipeYield":4,"url":"https://example.com/tacos"}""")
        eq(r.steps, listOf("Season.", "Cook.", "Serve."), "steps of all shapes")
        eq(r.minutes, 25, "total time"); eq(r.servings, "4", "servings"); eq(r.ingredients.size, 2, "ingredients")
        eq(Cookbook.parseRecipe("1", """{"name":"x","prepTime":"PT10M","cookTime":"PT1H"}""").minutes, 70, "no total time: prep + cook")
        // Editing: the fields round-trip, and anything the editor doesn't know about is kept.
        val d = RecipeDraft("Chicken tacos", "Weeknight tacos", "Dinner", "tacos, kid favorite", "4", 10, 25,
            listOf("1 lb chicken thighs", " 8 tortillas ", ""), listOf("Season.", "Cook 20 minutes."), "", "")
        val o = Cookbook.applyDraft(mapOf("nutrition" to mapOf("calories" to "400"), "image" to "/apps/cookbook/x.jpg"), d)
        eq(listOf(o["prepTime"], o["cookTime"], o["totalTime"], o["keywords"], o["recipeYield"]), listOf("PT0H10M0S", "PT0H25M0S", "PT0H35M0S", "tacos,kid favorite", 4), "saved fields")
        eq(o["recipeIngredient"], listOf("1 lb chicken thighs", "8 tortillas"), "blank lines dropped")
        eq((o["nutrition"] as Map<*, *>)["calories"], "400", "other fields kept")
        val back = Cookbook.draftFrom(Json.parse(Json.write(o, "")).obj())
        eq(listOf(back.prepMinutes, back.cookMinutes, back.keywords, back.servings, back.steps.size, back.image), listOf(10, 25, "tacos, kid favorite", "4", 2, ""), "draft back")
        eq(Cookbook.parseRecipe("1", Json.write(Cookbook.applyDraft(o, d.copy(prepMinutes = null)), "")).minutes, 25, "cleared prep time")
    }

    fun ingredients() {
        fun p(s: String) = Ingredients.parse(s).let { it.amount to it.item }
        eq(p("1 lb chicken thighs, diced"), "1 lb" to "chicken thighs", "amount + unit + note")
        eq(p("8 small tortillas"), "8 small" to "tortillas", "size word")
        eq(p("1 1/2 cups shredded cheese"), "1 1/2 cups" to "shredded cheese", "mixed number")
        eq(p("½ cup salsa"), "½ cup" to "salsa", "unicode fraction")
        eq(p("2 (15 oz) cans black beans"), "2 cans" to "black beans", "parenthetical size")
        eq(p("Salt and pepper to taste"), null to "salt and pepper to taste", "no amount")
        eq(p("2 limes"), "2" to "limes", "count only")
        eq(p("3 cloves of garlic"), "3 cloves" to "garlic", "of")
        check(Ingredients.onList("limes", listOf("Lime")), "plural matches list")
        check(Ingredients.onList("shredded cheese", listOf("Cheese")), "partial match")
        check(!Ingredients.onList("salsa", listOf("Milk", "Eggs")), "not on list")
    }

    fun boards() {
        val st = Stroke("s1", "#ff0000", 8, Tool.PEN, listOf(0, 0, 5000, 5000, 10000, 0), "Mom", LocalDateTime.of(2026, 11, 3, 8, 0))
        val note = Note("n1", 100, 200, "Pizza, Friday?\nYes", "#fff3a3", "Mom", null)
        val b = Board(listOf(st), listOf(note))
        val back = Board.fromJson(b.toJson())
        eq(back.strokes, b.strokes, "strokes round trip"); eq(back.notes, b.notes, "notes round trip")
        eq(BoardGeometry.hit(listOf(st), 2500, 2600, 150), setOf("s1"), "eraser hits the line")
        eq(BoardGeometry.hit(listOf(st), 9000, 9000, 150), emptySet<String>(), "eraser misses")
        eq(BoardGeometry.simplify(listOf(0, 0, 1, 1, 2, 2, 100, 100, 101, 101)), listOf(0, 0, 100, 100, 101, 101), "simplify keeps ends")
        // Two devices drawing at once: both strokes survive.
        val fake = FakeNextcloud()
        val store = BoardStore(DavClient(fake, "https://cloud.example.com"), "HomeBoard")
        store.apply("family", listOf(BoardOp.AddStroke(st)), "tablet")
        fake.interfereOnce = {
            val k = fake.files.keys.first { it.endsWith("family.json") }
            val other = BoardOp.AddStroke(st.copy(id = "s2")).apply(Board.fromJson(fake.files[k]!!.first))
            fake.files[k] = other.toJson() to (fake.files[k]!!.second + 1)
        }
        store.apply("family", listOf(BoardOp.PutNote(note)), "phone")
        val merged = store.load("family")
        eq(merged.strokes.map { it.id }, listOf("s1", "s2"), "concurrent strokes kept")
        eq(merged.notes.size, 1, "note kept"); eq(merged.updatedBy, "phone", "who changed it")
        eq(store.apply("family", listOf(BoardOp.RemoveStrokes(setOf("s1")), BoardOp.PutNote(note.copy(text = "Moved", x = 9000))), null).let { it.strokes.size to it.notes[0].text }, 1 to "Moved", "remove + edit")
        eq(store.apply("family", listOf(BoardOp.Clear), null).strokes, emptyList<Stroke>(), "clear")
        store.delete("family")
        eq(store.load("family"), Board(), "deleted board loads empty")
        eq(House.fromJson(House(boards = listOf(BoardInfo("family", "Family board"))).toJson()).boards.map { it.name }, listOf("Family board"), "board list round trip")
    }

    fun favicons() {
        eq(Favicon.siteRoot("aldi.us"), "https://aldi.us/", "bare domain")
        eq(Favicon.siteRoot("https://www.costco.com/warehouse?x=1"), "https://www.costco.com/", "full address")
        eq(Favicon.siteRoot("not a site"), null, "junk")
        val html = """<head><link rel="icon" href="/favicon-32.png" sizes="32x32"><link rel='apple-touch-icon' sizes='180x180' href='img/touch.png'>
            <link rel="mask-icon" href="/safari.svg"><link rel="stylesheet" href="/a.css"><link href="https://cdn.x.com/i192.png" rel="icon" sizes="192x192"></head>"""
        eq(Favicon.candidates("https://www.target.com/", html), listOf(
            "https://www.target.com/img/touch.png", "https://cdn.x.com/i192.png", "https://www.target.com/favicon-32.png",
            "https://www.target.com/safari.svg", "https://www.target.com/apple-touch-icon.png", "https://www.target.com/favicon.ico"), "icon order")
        eq(Favicon.candidates("https://aldi.us/", null), listOf("https://aldi.us/apple-touch-icon.png", "https://aldi.us/favicon.ico"), "fallbacks only")
        // Red logo on white with a little black text: red wins.
        val px = IntArray(1000) { i -> when { i < 600 -> 0xFFFFFFFF.toInt(); i < 900 -> 0xFFCC0000.toInt() + (i % 3); else -> 0xFF111111.toInt() } }
        eq(DominantColor.of(px), "#cc0001", "logo color, not the white background")
        eq(DominantColor.of(IntArray(50) { 0x00000000 }), null, "fully transparent")
        eq(DominantColor.of(IntArray(50) { 0xFF202020.toInt() }), "#202020", "all-black logo stays black")
        val blueOnTransparent = IntArray(400) { i -> if (i < 300) 0 else 0xFF0071CE.toInt() }
        eq(DominantColor.of(blueOnTransparent), "#0071ce", "transparent background ignored")
        eq(House.fromJson(House(stores = listOf(Store("a", "Aldi", "#ff7a3d", "aldi.us", "store-icons/a-1.png"))).toJson()).stores[0].icon,
            "store-icons/a-1.png", "store icon round trip")
    }

    /** Sample Open-Meteo replies, shared with the web app's tests. */
    private fun fixture(name: String): String =
        listOf("web/test/fixtures/$name", "../web/test/fixtures/$name").map { java.io.File(it) }.first { it.exists() }.readText()

    fun weather() {
        val f = Weather.parseForecast(fixture("forecast.json"))
        eq(f.now.temp, 54, "current temperature rounded")
        eq(f.now.feels, 52, "feels like")
        eq(f.now.sky, Sky.PARTLY, "current sky")
        eq(f.now.day, true, "daytime")
        eq(f.days.size, 7, "seven days")
        eq(f.days[1].sky, Sky.RAIN, "tomorrow rain")
        eq(f.days[1].high to f.days[1].low, 52 to 44, "tomorrow high/low")
        eq(f.days[0].sunset, java.time.LocalDateTime.of(2026, 11, 5, 16, 48), "sunset")
        val next = f.nextHours(java.time.LocalDateTime.of(2026, 11, 5, 10, 30))
        eq(next.size, 12, "twelve hours")
        eq(next.first().time.hour, 10, "starts with the current hour")
        eq(next.last().time, java.time.LocalDateTime.of(2026, 11, 5, 21, 0), "ends 11 hours later")
        val today = java.time.LocalDate.of(2026, 11, 5)
        eq(f.heads(today), "🌧️ Rain tomorrow (80%) · 52° / 44°", "heads-up line")
        eq(f.heads(today.plusDays(2)), null, "nothing notable Sat-Mon")
        eq(f.heads(today.plusDays(3)), "⛈️ Storms Tuesday (60%) · 64° / 50°", "storm by weekday name")
        eq(Sky.of(0).icon(false), "clear_night", "moon at night")
        eq(Sky.of(0).labelFor(true), "Sunny", "clear day is sunny")
        eq(Sky.of(86), Sky.SNOW_SHOWERS, "snow showers code")
        val places = Weather.parseGeocode(fixture("geocode.json"), " 65806 ")
        eq(places.map { it.name }, listOf("Springfield, MO", "Springfield, IL", "Toronto, Ontario, Canada"), "place names")
        eq(places[0].query, "65806", "query kept")
        check(Weather.geocodeUrl("65806").endsWith("&countryCode=US"), "ZIP searches the US")
        check(!Weather.geocodeUrl("Paris").contains("countryCode"), "town searches everywhere")
        check(Weather.forecastUrl(DEFAULT_WEATHER_PLACE).contains("latitude=37.2153&longitude=-93.2982"), "forecast URL uses a dot decimal")
        check(Weather.geocodeUrl("St. Louis, MO").contains("name=St.+Louis%2C+MO"), "query encoded")
        val h = House(weather = WeatherPlace("Springfield, MO", 37.22, -93.3, "65806"))
        eq(House.fromJson(h.toJson()).weather, h.weather, "weather place round trip")
        eq(House.fromJson("{}").weather, null, "no place yet")
        eq(House.fromJson("{\"weather\": {\"lat\": 200, \"lon\": 1}}").weather, null, "bad coordinates ignored")
        check(runCatching { Weather.parseForecast("{\"error\": true, \"reason\": \"Latitude out of range\"}") }.exceptionOrNull()?.message == "Latitude out of range", "service error message")
    }

    fun asNeeded() {
        val t = LocalDateTime.of(2026, 11, 5, 11, 0)
        val tylenol = PrnMed("ty", "Children's Tylenol", listOf(PrnAmount("5 mL", listOf("leo")), PrnAmount("7.5 mL", listOf("ava"))), waitMinutes = 240, maxPerDay = 5)
        val ibu = PrnMed("ib", "Ibuprofen", listOf(PrnAmount("200 mg")), waitMinutes = 360, maxPerDay = null)
        val zyr = PrnMed("zy", "Zyrtec", listOf(PrnAmount("5 mg", listOf("ava"))), waitMinutes = null, maxPerDay = null)
        fun d(id: String, m: PrnMed?, who: String?, at: LocalDateTime, name: String = m?.name ?: "?") =
            PrnDose(id, m?.id, name, m?.let { AsNeeded.doseFor(it, who)?.amount }, who, at, "Sara", null)
        // Today's list keeps recent doses past midnight.
        run {
            val now = LocalDateTime.of(2026, 11, 9, 10, 0)
            val y = now.toLocalDate().minusDays(1)
            val l = listOf(
                d("ty-late", tylenol, "leo", y.atTime(23, 0)),   // OK at 3 AM, stays until 11 AM
                d("ty-early", tylenol, "leo", y.atTime(19, 0)),  // not the latest
                d("ib", ibu, "jon", y.atTime(9, 0)),             // OK at 3 PM yesterday, gone at 11 PM
                d("zy", zyr, "ava", y.atTime(20, 0)),            // no wait: 8 hours from the dose, gone at 4 AM
                d("drops", null, "ava", now.minusHours(9), "Cough drops"), // today
            )
            eq(AsNeeded.forToday(listOf(tylenol, ibu, zyr), l, now).map { it.id }, listOf("drops", "ty-late"), "Today's list after midnight")
            eq(AsNeeded.forToday(listOf(tylenol, ibu, zyr), l, now.withHour(2)).map { it.id }, listOf("drops", "ty-late", "zy"), "not OK yet / just OK")
            eq(AsNeeded.forToday(listOf(tylenol, ibu, zyr), l, now.withHour(11)).map { it.id }, listOf("drops"), "8 hours after OK it goes")
        }
        // Per-person doses.
        eq(AsNeeded.doseFor(tylenol, "ava")?.amount, "7.5 mL", "Ava's dose")
        eq(AsNeeded.doseFor(tylenol, "jon"), null, "no dose for Jon")
        eq(AsNeeded.canGive(tylenol, "jon") to AsNeeded.canGive(tylenol, "leo"), false to true, "who can have it")
        eq(AsNeeded.canGive(ibu, "jon"), true, "anyone dose")
        eq(AsNeeded.doseFor(zyr, null)?.amount, "5 mg", "only dose with nobody chosen")
        val motrin = PrnMed("mo", "Motrin", listOf(PrnAmount("5 mL", listOf("leo", "ava")), PrnAmount("7.5 mL", listOf("ava"))), null, null)
        eq(AsNeeded.dosesFor(motrin, "ava").map { it.amount }, listOf("5 mL", "7.5 mL"), "one person in two doses")
        eq(AsNeeded.doseFor(motrin, "ava"), null, "two doses: nothing filled in")
        eq(AsNeeded.doseFor(motrin, "leo")?.amount, "5 mL", "one dose: filled in")
        val old = AsNeeded.meds(listOf(mapOf("id" to "o", "name" to "Old", "amount" to "1 tab", "memberId" to "leo")))
        eq(old.single().doses, listOf(PrnAmount("1 tab", listOf("leo"))), "older house files read as one dose")
        eq(AsNeeded.medsOut(listOf(zyr)).single()["memberId"], "ava", "single person still written for older apps")
        val log = listOf(
            d("1", tylenol, "leo", t.withHour(9).withMinute(40)),
            d("2", ibu, "jon", t.withHour(7).withMinute(5)),
            d("3", ibu, "sara", t.minusDays(2)),
            d("4", null, "leo", t.minusDays(1), name = "children's tylenol"),
        )
        val s = AsNeeded.status(tylenol, "leo", log, t)
        eq(s.last?.id, "1", "latest dose")
        eq(s.nextOk, t.withHour(13).withMinute(40), "next OK after the wait")
        eq(s.okNow, false, "not yet")
        eq(AsNeeded.status(tylenol, "leo", log, t.withHour(13).withMinute(40)).okNow, true, "OK exactly at the wait")
        eq(AsNeeded.status(tylenol, "ava", log, t).okNow, true, "other person unaffected")
        eq(AsNeeded.personFor(ibu, log), "jon", "anyone-medicine follows the latest person")
        eq(AsNeeded.status(ibu, "jon", log, t).nextOk, t.withHour(13).withMinute(5), "ibuprofen for Jon")
        val z = AsNeeded.status(zyr, "ava", log, t)
        eq(z.limited to z.okNow, false to true, "no limits = always OK")
        // One-off doses with the same name count toward the medicine.
        eq(AsNeeded.status(tylenol, "leo", log, t.minusHours(12)).last?.id, "4", "one-off counted by name")
        // Daily limit: 5 doses in 24 hours blocks until the oldest of them is 24 hours old.
        val busy = (0 until 5).map { d("b$it", tylenol, "leo", t.minusHours(20L - it * 4)) }
        val sb = AsNeeded.status(tylenol, "leo", busy, t)
        eq(sb.in24h, 5, "five in a day")
        eq(sb.nextOk, t.plusHours(4), "limit frees up 24 h after the first")
        check(AsNeeded.warning(tylenol, "leo", t, busy, "Leo")!!.contains("at most 5 a day"), "limit warning")
        eq(AsNeeded.warning(tylenol, "leo", t, log, "Leo"), "Leo had Children's Tylenol at 9:40 AM (1 hr 20 min earlier). You set every 4 hours.", "wait warning")
        eq(AsNeeded.warning(tylenol, "leo", t.withHour(14), log, "Leo"), null, "fine later")
        eq(AsNeeded.warning(tylenol, "leo", t, log, "Leo", editingId = "1"), null, "editing the same dose")
        eq(AsNeeded.warning(zyr, "ava", t, log, "Ava"), null, "no limits, no warning")
        eq(AsNeeded.limitsText(tylenol), "Every 4 hr · max 5/day", "limits label")
        eq(AsNeeded.limitsText(PrnMed("x", "X", listOf(PrnAmount(null)), 1440, null)), "Once a day", "once a day")
        eq(AsNeeded.limitsText(zyr), null, "no limits label")
        eq(AsNeeded.waitText(90), "1 hr 30 min", "wait text")
        val h = House(prnMeds = listOf(tylenol, ibu), prnLog = log).withPrnDose(d("old", ibu, "jon", LocalDateTime.now().minusDays(367)))
        val back = House.fromJson(h.toJson())
        eq(back.prnMeds, h.prnMeds, "medicines round trip")
        check(back.prnLog.any { it.id == "old" } && back.prnLog.size == 5, "doses over a year old kept")
        eq(House.fromJson(House(prnLog = log).toJson()).prnLog, log.sortedByDescending { it.at }, "doses round trip, newest first")
        eq(House.fromJson(House(prnLog = log).withPrnDose(log[0], remove = true).toJson()).prnLog.any { it.id == "1" }, false, "remove a dose")
    }

    fun photos() {
        fun resp(href: String, folder: Boolean, type: String? = null, id: String? = null) =
            "<d:response><d:href>$href</d:href><d:propstat><d:prop><d:resourcetype>${if (folder) "<d:collection/>" else ""}</d:resourcetype>" +
                (type?.let { "<d:getcontenttype>$it</d:getcontenttype>" } ?: "") + (id?.let { "<oc:fileid>$it</oc:fileid>" } ?: "") +
                "</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"
        val root = "/remote.php/dav/files/jon%20r/"
        val tree = mapOf(
            "Photos/Family/" to listOf(resp("${root}Photos/Family/", true), resp("${root}Photos/Family/Summer%20%2B%20Lake/", true),
                resp("${root}Photos/Family/b.JPG", false, "image/jpeg", "11"), resp("${root}Photos/Family/a.heic", false, "application/octet-stream", "12"),
                resp("${root}Photos/Family/notes.txt", false, "text/plain", "13"), resp("${root}Photos/Family/.hidden.jpg", false, "image/jpeg", "14"),
                resp("https://cloud.example.com${root}Photos/Family/Private/", true)),
            "Photos/Family/Summer + Lake/" to listOf(resp("${root}Photos/Family/Summer%20%2B%20Lake/", true),
                resp("${root}Photos/Family/Summer%20%2B%20Lake/c.png", false, "image/png", "21")),
        )
        val seen = mutableListOf<String>()
        val http = object : Http {
            override fun execute(method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?): HttpResult {
                val path = url.removePrefix("https://cloud.example.com")
                if (path == "/remote.php/dav/") return HttpResult(207, emptyMap(), PRINCIPAL)
                val rel = Photos.decode(path.removePrefix(root))
                seen += "$method $rel ${headers["Depth"]}"
                val rs = tree[rel] ?: return HttpResult(403, emptyMap(), "")
                return HttpResult(207, emptyMap(), """<d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">${rs.joinToString("")}</d:multistatus>""")
            }
        }
        val dav = DavClient(http, "https://cloud.example.com")
        eq(dav.filesRoot(), "/remote.php/dav/files/jon r/", "files root decoded")
        val l = dav.listFolder("Photos/Family")
        eq(l.folders, listOf("Photos/Family/Private", "Photos/Family/Summer + Lake"), "subfolders, + kept, sorted")
        eq(l.photos.map { it.path to it.type }, listOf("Photos/Family/a.heic" to "image/heic", "Photos/Family/b.JPG" to "image/jpeg"), "photos by type or name; text and hidden skipped")
        check(seen.all { it.endsWith(" 1") }, "one level at a time")
        val all = Photos.collect(dav::listFolder, "Photos/Family", true)
        eq(all.map { it.fileId }, listOf("12", "11", "21"), "subfolders walked; unreadable one skipped")
        eq(Photos.collect(dav::listFolder, "Photos/Family", false).size, 2, "without subfolders")
        check(runCatching { Photos.collect(dav::listFolder, "Nope", true) }.isFailure, "missing folder reported")
        eq(dav.previewUrl(all[0], 1920, 1080), "https://cloud.example.com/index.php/core/preview?fileId=12&x=1920&y=1080&a=1&forceIcon=0", "preview url")
        eq(Photos.crumbs("Photos/Family"), listOf("", "Photos", "Photos/Family"), "crumbs")
        eq(Photos.countText(1240, 14), "1,240 photos · 14 folders", "count text")
        eq(Photos.folderName(""), "All files", "top folder name")

        val ps = (1..5).map { PhotoFile("p$it.jpg", "$it", "image/jpeg") }
        val deck = PhotoDeck(kotlin.random.Random(7))
        deck.setPhotos(ps)
        val round1 = (1..5).map { deck.next()!! }
        eq(round1.toSet(), ps.toSet(), "each photo once per round")
        val round2 = (1..5).map { deck.next()!! }
        eq(round2.toSet(), ps.toSet(), "then a fresh round")
        check(round2[0] != round1[4], "no repeat across rounds")
        deck.next(); deck.setPhotos(ps.take(2))
        check((1..4).map { deck.next()!! }.all { it in ps.take(2) }, "removed photos aren't shown")
        val one = PhotoDeck(); one.setPhotos(ps.take(1)); eq(one.next(), one.next(), "a single photo repeats")
        eq(PhotoDeck().next(), null, "no photos")
    }

    fun fileUrls() {
        val dav = DavClient(FakeNextcloud(), "https://cloud.example.com")
        eq(dav.fileUrl("/Home Board/house.json"), "https://cloud.example.com/remote.php/dav/files/jon%20r/Home%20Board/house.json", "file URL encoding")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        println("OK: ${runAll()} checks passed")
    }
}
