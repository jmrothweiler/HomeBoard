package org.rothweiler.homeboard.core

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

/* ------------------------------------------------------------------ transport */

data class HttpResult(val code: Int, val headers: Map<String, String>, val body: String) {
    fun header(n: String) = headers[n.lowercase()]
}

/** Implemented with OkHttp on Android and with a fake in tests. */
interface Http {
    fun execute(method: String, url: String, headers: Map<String, String> = emptyMap(), body: String? = null,
                contentType: String? = null): HttpResult
}

class DavException(message: String, val code: Int = 0) : Exception(message)

/* ------------------------------------------------------------------ models */

data class CalendarInfo(
    val href: String,
    val name: String,
    val color: String?,
    val components: Set<String>,
    val ctag: String?,
    val readOnly: Boolean,
    val subscribed: Boolean = false,   // a webcal subscription Nextcloud keeps up to date
) {
    val hasEvents get() = components.isEmpty() || "VEVENT" in components
    val hasTasks get() = "VTODO" in components
}

data class CalEvent(
    val href: String,
    val calendarHref: String,
    val uid: String,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String?,
    val notes: String?,
    val recurring: Boolean,
    val recipeId: String? = null,     // set on HomeBoard dinner-plan events
    val color: String? = null,        // the event's own color ("#rrggbb"); null = its calendar's
) {
    fun overlaps(day: LocalDate): Boolean {
        val a = day.atStartOfDay()
        val b = day.plusDays(1).atStartOfDay()
        return start < b && (end > a || (end == start && start >= a))
    }
}

data class TaskItem(
    val href: String,
    val etag: String?,
    val calendar: ICalComponent,   // the whole VCALENDAR, so edits keep everything we don't touch
) {
    val todo: ICalComponent get() = calendar.child("VTODO")!!
    val uid get() = todo.text("UID") ?: href
    val summary get() = todo.text("SUMMARY") ?: ""
    val description get() = todo.text("DESCRIPTION")
    val done get() = todo.text("STATUS") == "COMPLETED" || todo.get("COMPLETED") != null
    val categories: List<String> get() = todo.all("CATEGORIES").flatMap { ICal.splitList(it.value) }
    fun due(zone: ZoneId): LocalDate? = todo.get("DUE")?.let { ICal.toLocal(it, zone)?.time?.toLocalDate() }
    fun completedAt(zone: ZoneId): LocalDateTime? = todo.get("COMPLETED")?.let { ICal.toLocal(it, zone)?.time }
    fun created(zone: ZoneId): LocalDateTime? = todo.get("CREATED")?.let { ICal.toLocal(it, zone)?.time }
}

/* ------------------------------------------------------------------ client */

/**
 * Minimal CalDAV + WebDAV client for Nextcloud.
 * @param baseUrl e.g. https://cloud.example.com or https://example.com/nextcloud
 */
class DavClient(private val http: Http, baseUrl: String) {
    val base = baseUrl.trimEnd('/')
    val davRoot = "$base/remote.php/dav"
    private val origin: String = URI(base).let { u -> "${u.scheme}://${u.authority}" }
    private var principalCache: String? = null
    private var homeCache: String? = null

    fun abs(href: String): String = if (href.startsWith("http://") || href.startsWith("https://")) href else origin + href
    private fun hrefPath(urlOrHref: String): String =
        if (urlOrHref.startsWith("http")) URI(urlOrHref).rawPath else urlOrHref

    /* ---- generic requests */

    private fun check(r: HttpResult, what: String, vararg ok: Int): HttpResult {
        if (r.code in ok || (ok.isEmpty() && r.code in 200..299)) return r
        val msg = when (r.code) {
            401 -> "Nextcloud rejected the user name or app password."
            403 -> "Nextcloud says you don't have permission for this."
            404 -> "Not found on Nextcloud: $what"
            in 500..599 -> "Nextcloud had a server error (${r.code}) while $what."
            else -> "Unexpected response ${r.code} while $what."
        }
        throw DavException(msg, r.code)
    }

    /**
     * Asks Nextcloud to list calendar subscriptions (imported webcal / .ics links) as ordinary read-only
     * calendars it keeps up to date itself. Without it they appear only as links HomeBoard can't read.
     */
    private val WEBCAL = mapOf("X-NC-CalDAV-Webcal-Caching" to "On")

    fun propfind(url: String, depth: String, propXml: String): List<DavResponse> {
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:ic="http://apple.com/ns/ical/" xmlns:oc="http://owncloud.org/ns">
<d:prop>$propXml</d:prop></d:propfind>"""
        val r = check(http.execute("PROPFIND", abs(url), mapOf("Depth" to depth) + WEBCAL, body, XML), "reading $url", 207)
        return parseMultistatus(r.body)
    }

    /** The user's internal Nextcloud id (may differ from the login name). */
    fun userId(): String {
        val p = principal()
        return URLDecoder.decode(p.trimEnd('/').substringAfterLast('/'), "UTF-8")
    }

    fun principal(): String {
        principalCache?.let { return it }
        val r = propfind("$davRoot/", "0", "<d:current-user-principal/>")
        val href = r.firstNotNullOfOrNull { it.prop("DAV:", "current-user-principal")?.let(::childHref) }
            ?: throw DavException("Couldn't find your account on this server. Is the address right?")
        principalCache = href
        return href
    }

    fun calendarHome(): String {
        homeCache?.let { return it }
        val r = propfind(principal(), "0", "<c:calendar-home-set/>")
        val href = r.firstNotNullOfOrNull { it.prop(CALDAV, "calendar-home-set")?.let(::childHref) }
            ?: throw DavException("This server doesn't offer calendars (CalDAV).")
        homeCache = href
        return href
    }

    fun listCalendars(): List<CalendarInfo> {
        val home = calendarHome()
        val rs = propfind(home, "1", "<d:resourcetype/><d:displayname/><ic:calendar-color/><cs:getctag/>" +
                "<c:supported-calendar-component-set/><d:current-user-privilege-set/>")
        return rs.filter { r -> r.prop("DAV:", "resourcetype")?.let { hasChild(it, CALDAV, "calendar") } == true }
            .map { r ->
                val comps = r.prop(CALDAV, "supported-calendar-component-set")?.let { el ->
                    children(el).filter { it.localName == "comp" }.mapNotNull { it.getAttribute("name").ifEmpty { null } }.toSet()
                } ?: emptySet()
                val privs = r.prop("DAV:", "current-user-privilege-set")
                val canWrite = privs == null || descendants(privs).any { it.localName in setOf("write", "write-content", "all", "bind") }
                CalendarInfo(
                    href = r.href,
                    name = r.prop("DAV:", "displayname")?.textContent?.trim().orEmpty().ifEmpty { r.href.trimEnd('/').substringAfterLast('/') },
                    color = r.prop("http://apple.com/ns/ical/", "calendar-color")?.textContent?.trim()?.let(::normColor),
                    components = comps,
                    ctag = r.prop("http://calendarserver.org/ns/", "getctag")?.textContent?.trim(),
                    readOnly = !canWrite,
                    subscribed = r.prop("DAV:", "resourcetype")?.let { hasChild(it, "http://calendarserver.org/ns/", "subscribed") } == true,
                )
            }
            .filter { !it.href.contains("/inbox") && !it.href.contains("/outbox") && !it.href.contains("/trashbin") }
    }

    /** Events overlapping [from, to). Recurring events are expanded by the server. */
    fun events(cal: CalendarInfo, from: Instant, to: Instant, zone: ZoneId): List<CalEvent> {
        val s = ICal.utc(from)
        val e = ICal.utc(to)
        val body = """<?xml version="1.0" encoding="utf-8"?>
<c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
<d:prop><d:getetag/><c:calendar-data><c:expand start="$s" end="$e"/></c:calendar-data></d:prop>
<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VEVENT"><c:time-range start="$s" end="$e"/></c:comp-filter></c:comp-filter></c:filter>
</c:calendar-query>"""
        val r = check(http.execute("REPORT", abs(cal.href), mapOf("Depth" to "1") + WEBCAL, body, XML), "loading ${cal.name}", 207)
        val out = mutableListOf<CalEvent>()
        for (resp in parseMultistatus(r.body)) {
            val data = resp.prop(CALDAV, "calendar-data")?.textContent ?: continue
            for (vcal in ICal.parse(data)) for (ev in vcal.children.filter { it.name == "VEVENT" }) {
                toEvent(ev, resp.href, cal.href, zone)?.let(out::add)
            }
        }
        return out.sortedWith(compareBy({ !it.allDay }, { it.start }))
    }

    fun tasks(cal: CalendarInfo): List<TaskItem> {
        val body = """<?xml version="1.0" encoding="utf-8"?>
<c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
<d:prop><d:getetag/><c:calendar-data/></d:prop>
<c:filter><c:comp-filter name="VCALENDAR"><c:comp-filter name="VTODO"/></c:comp-filter></c:filter>
</c:calendar-query>"""
        val r = check(http.execute("REPORT", abs(cal.href), mapOf("Depth" to "1") + WEBCAL, body, XML), "loading ${cal.name}", 207)
        return parseMultistatus(r.body).mapNotNull { resp ->
            val data = resp.prop(CALDAV, "calendar-data")?.textContent ?: return@mapNotNull null
            val vcal = ICal.parse(data).firstOrNull { it.name == "VCALENDAR" } ?: return@mapNotNull null
            // Skip recurring-task overrides and anything that isn't a plain single VTODO.
            if (vcal.children.count { it.name == "VTODO" } != 1) return@mapNotNull null
            TaskItem(resp.href, resp.prop("DAV:", "getetag")?.textContent?.trim(), vcal)
        }
    }

    /** Creates or replaces a calendar object. Returns the new ETag if the server sent one. */
    fun putCalendarObject(href: String, ical: String, etag: String? = null, create: Boolean = false): String? {
        val h = mutableMapOf<String, String>()
        if (create) h["If-None-Match"] = "*" else if (etag != null) h["If-Match"] = etag
        val r = http.execute("PUT", abs(href), h, ical, "text/calendar; charset=utf-8")
        if (r.code == 412) throw DavException("Someone else changed this item. Refresh and try again.", 412)
        check(r, "saving", 200, 201, 204)
        return r.header("etag")
    }

    fun delete(href: String, etag: String? = null) {
        val r = http.execute("DELETE", abs(href), if (etag != null) mapOf("If-Match" to etag) else emptyMap())
        if (r.code == 404) return
        if (r.code == 412) throw DavException("Someone else changed this item. Refresh and try again.", 412)
        check(r, "deleting", 200, 204)
    }

    fun newObjectHref(cal: CalendarInfo, uid: String) = cal.href.trimEnd('/') + "/" + enc(uid) + ".ics"

    fun createEvent(cal: CalendarInfo, title: String, start: LocalDateTime, end: LocalDateTime, allDay: Boolean,
                    location: String?, notes: String?, zone: ZoneId, extra: Map<String, String> = emptyMap(), repeat: Repeat? = null,
                    color: String? = null): String {
        val uid = UUID.randomUUID().toString()
        val ev = ICalComponent("VEVENT")
        ev.set("UID", uid)
        ev.set("DTSTAMP", ICal.utc(Instant.now()))
        ev.set("CREATED", ICal.utc(Instant.now()))
        ev.setText("SUMMARY", title)
        if (allDay) {
            ev.set("DTSTART", ICal.date(start.toLocalDate()), mapOf("VALUE" to "DATE"))
            ev.set("DTEND", ICal.date(end.toLocalDate()), mapOf("VALUE" to "DATE"))
        } else if (repeat != null) {
            // Local time with the time zone, so a repeating 5:30 PM event stays at 5:30 PM after the clocks change.
            ev.set("DTSTART", Repeats.local(start), mapOf("TZID" to zone.id))
            ev.set("DTEND", Repeats.local(end), mapOf("TZID" to zone.id))
        } else {
            ev.set("DTSTART", ICal.utc(start, zone))
            ev.set("DTEND", ICal.utc(end, zone))
        }
        if (repeat != null) ev.set("RRULE", Repeats.rrule(repeat, start.toLocalDate(), if (allDay) null else start.toLocalTime(), zone))
        ev.setText("LOCATION", location)
        ev.setText("DESCRIPTION", notes)
        for ((k, v) in extra) ev.setText(k, v)
        EventColors.write(ev, color)
        val href = newObjectHref(cal, uid)
        val vcal = wrap(ev)
        if (repeat != null && !allDay) vcal.children.add(0, Repeats.vtimezone(zone))
        putCalendarObject(href, ICal.serialize(vcal), create = true)
        return href
    }

    fun createTask(cal: CalendarInfo, summary: String, due: LocalDate?, categories: List<String>, description: String?): TaskItem {
        val uid = UUID.randomUUID().toString()
        val t = ICalComponent("VTODO")
        t.set("UID", uid)
        t.set("DTSTAMP", ICal.utc(Instant.now()))
        t.set("CREATED", ICal.utc(Instant.now()))
        t.set("LAST-MODIFIED", ICal.utc(Instant.now()))
        t.setText("SUMMARY", summary)
        t.set("STATUS", "NEEDS-ACTION")
        if (due != null) t.set("DUE", ICal.date(due), mapOf("VALUE" to "DATE"))
        if (categories.isNotEmpty()) t.set("CATEGORIES", categories.joinToString(",") { ICal.escape(it) })
        t.setText("DESCRIPTION", description)
        val vcal = wrap(t)
        val href = newObjectHref(cal, uid)
        val etag = putCalendarObject(href, ICal.serialize(vcal), create = true)
        return TaskItem(href, etag, vcal)
    }

    /** Sets (or with null, clears) an event's own color, on every occurrence of a repeating event. */
    fun setEventColor(href: String, color: String?) {
        val r = http.execute("GET", abs(href), mapOf("Accept-Encoding" to "identity"))
        check(r, "reading the event", 200)
        val vcal = ICal.parse(r.body).firstOrNull() ?: throw DavException("The event couldn't be read.")
        val events = vcal.children.filter { it.name == "VEVENT" }
        if (events.isEmpty()) throw DavException("The event couldn't be read.")
        for (ev in events) {
            EventColors.write(ev, color)
            ev.set("DTSTAMP", ICal.utc(Instant.now()))
            ev.set("LAST-MODIFIED", ICal.utc(Instant.now()))
            ev.text("SEQUENCE")?.toIntOrNull()?.let { ev.set("SEQUENCE", (it + 1).toString()) }
        }
        putCalendarObject(href, ICal.serialize(vcal), r.header("etag")?.let(::cleanEtag))
    }

    /** Applies [change] to the task's VTODO and saves it, keeping all other properties. */
    fun updateTask(task: TaskItem, change: (ICalComponent) -> Unit): TaskItem {
        val vcal = ICal.parse(ICal.serialize(task.calendar)).first()   // work on a copy
        val todo = vcal.child("VTODO")!!
        change(todo)
        todo.set("LAST-MODIFIED", ICal.utc(Instant.now()))
        todo.set("DTSTAMP", ICal.utc(Instant.now()))
        val seq = todo.text("SEQUENCE")?.toIntOrNull()
        if (seq != null) todo.set("SEQUENCE", (seq + 1).toString())
        val etag = putCalendarObject(task.href, ICal.serialize(vcal), task.etag)
        return TaskItem(task.href, etag, vcal)
    }

    fun setTaskDone(task: TaskItem, done: Boolean): TaskItem = updateTask(task) { t ->
        if (done) {
            t.set("STATUS", "COMPLETED")
            t.set("COMPLETED", ICal.utc(Instant.now()))
            t.set("PERCENT-COMPLETE", "100")
        } else {
            t.set("STATUS", "NEEDS-ACTION")
            t.remove("COMPLETED")
            t.remove("PERCENT-COMPLETE")
        }
    }

    /** Creates a new task list (or calendar) in the user's account. */
    fun makeCalendar(name: String, components: List<String>, color: String? = null): CalendarInfo {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "list" } + "-" +
                UUID.randomUUID().toString().take(6)
        val href = calendarHome().trimEnd('/') + "/" + slug + "/"
        val comps = components.joinToString("") { "<c:comp name=\"$it\"/>" }
        val body = """<?xml version="1.0" encoding="utf-8"?>
<c:mkcalendar xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:ic="http://apple.com/ns/ical/">
<d:set><d:prop><d:displayname>${xmlEsc(name)}</d:displayname>
${if (color != null) "<ic:calendar-color>$color</ic:calendar-color>" else ""}
<c:supported-calendar-component-set>$comps</c:supported-calendar-component-set></d:prop></d:set></c:mkcalendar>"""
        check(http.execute("MKCALENDAR", abs(href), emptyMap(), body, XML), "creating $name", 201)
        return CalendarInfo(href, name, color, components.toSet(), null, false)
    }

    /**
     * Changes a calendar's colour in Nextcloud ("#RRGGBB"). Works for subscriptions too; on a calendar shared with
     * the user, Nextcloud keeps the colour for this user only.
     */
    fun setCalendarColor(cal: CalendarInfo, color: String) {
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:propertyupdate xmlns:d="DAV:" xmlns:ic="http://apple.com/ns/ical/">
<d:set><d:prop><ic:calendar-color>${xmlEsc(color)}</ic:calendar-color></d:prop></d:set></d:propertyupdate>"""
        val r = check(http.execute("PROPPATCH", abs(cal.href), emptyMap(), body, XML), "changing the colour of ${cal.name}", 207)
        if (parseMultistatus(r.body).none { it.prop("http://apple.com/ns/ical/", "calendar-color") != null }) {
            throw DavException("Nextcloud didn't save the colour of ${cal.name}.")
        }
    }

    /* ---- plain files (for the shared house file) */

    fun fileUrl(path: String): String =
        "$davRoot/files/${enc(userId())}/" + path.trim('/').split('/').filter { it.isNotEmpty() }.joinToString("/") { enc(it) }

    /* ---- photos (the wall display's screensaver) */

    /** The decoded path of the user's files, e.g. "/remote.php/dav/files/jon/". */
    fun filesRoot(): String = Photos.decode(hrefPath(fileUrl(""))).trimEnd('/') + "/"

    /** A folder's subfolders and photos ("" = the top of the user's files). */
    fun listFolder(path: String): FolderListing =
        Photos.listing(propfind(fileUrl(path).trimEnd('/') + "/", "1", Photos.PROPS), filesRoot(), path)

    /** A screen-sized JPEG of the photo, made by Nextcloud (null if Nextcloud didn't say the file's id). */
    fun previewUrl(p: PhotoFile, w: Int, h: Int): String? =
        p.fileId?.let { "$base/index.php/core/preview?fileId=${enc(it)}&x=$w&y=$h&a=1&forceIcon=0" }

    /** Returns (text, etag) or null when the file doesn't exist. */
    fun getFile(path: String): Pair<String, String?>? {
        // Ask for no compression: web servers that gzip a response also rewrite its ETag,
        // and Nextcloud then rejects that tag when we save.
        val r = http.execute("GET", fileUrl(path), mapOf("Accept-Encoding" to "identity"))
        if (r.code == 404) return null
        check(r, "reading $path")
        return r.body to r.header("etag")?.let(::cleanEtag)
    }

    /** The file's ETag as Nextcloud itself reports it (never altered by a proxy). Null if missing. */
    fun fileEtag(path: String): String? {
        val r = http.execute("PROPFIND", fileUrl(path), mapOf("Depth" to "0"),
            """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:getetag/></d:prop></d:propfind>""", XML)
        if (r.code == 404) return null
        check(r, "reading $path", 207)
        return parseMultistatus(r.body).firstNotNullOfOrNull { it.prop("DAV:", "getetag")?.textContent?.trim() }?.let(::cleanEtag)
    }

    /** Saves a file. Returns false if it changed on the server since [etag] (caller should retry). */
    fun putFile(path: String, text: String, etag: String?, create: Boolean): Boolean {
        val h = mutableMapOf<String, String>()
        if (create) h["If-None-Match"] = "*" else if (etag != null) h["If-Match"] = etag
        val r = http.execute("PUT", fileUrl(path), h, text, "application/json; charset=utf-8")
        if (r.code == 412) return false
        if (r.code == 409) {   // parent folder missing
            makeFolders(path.trim('/').substringBeforeLast('/', ""))
            return putFile(path, text, etag, create)
        }
        check(r, "saving $path", 200, 201, 204)
        return true
    }

    /** The names of the .json files in a folder (none if the folder doesn't exist). */
    fun jsonFiles(dir: String): List<String> {
        val r = http.execute("PROPFIND", fileUrl(dir).trimEnd('/') + "/", mapOf("Depth" to "1"),
            """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>""", XML)
        if (r.code == 404) return emptyList()
        check(r, "reading $dir", 207)
        return parseMultistatus(r.body).map { URLDecoder.decode(it.href.trimEnd('/').substringAfterLast('/'), "UTF-8") }
            .filter { it.endsWith(".json") }
    }

    fun deleteFile(path: String) {
        val r = http.execute("DELETE", fileUrl(path))
        if (r.code != 404) check(r, "deleting $path", 200, 204)
    }

    fun makeFolders(dir: String) {
        var cur = ""
        for (part in dir.split('/').filter { it.isNotEmpty() }) {
            cur = if (cur.isEmpty()) part else "$cur/$part"
            val r = http.execute("MKCOL", fileUrl(cur))
            if (r.code !in setOf(201, 405)) check(r, "creating folder $cur", 201)
        }
    }

    /* ---- parsing helpers */

    class DavResponse(val href: String, private val props: List<Element>) {
        fun prop(ns: String, local: String): Element? = props.firstOrNull { it.namespaceURI == ns && it.localName == local }
    }

    private fun toEvent(ev: ICalComponent, href: String, calHref: String, zone: ZoneId): CalEvent? {
        val st = ev.get("DTSTART")?.let { ICal.toLocal(it, zone) } ?: return null
        val end = ev.get("DTEND")?.let { ICal.toLocal(it, zone)?.time }
            ?: ev.text("DURATION")?.let { d -> ICal.duration(d)?.let { st.time.plus(it) } }
            ?: if (st.allDay) st.time.plusDays(1) else st.time
        if (ev.text("STATUS") == "CANCELLED") return null
        return CalEvent(
            href = href, calendarHref = calHref,
            uid = (ev.text("UID") ?: href) + (ev.get("RECURRENCE-ID")?.value ?: ""),
            title = ev.text("SUMMARY")?.ifBlank { null } ?: "(no title)",
            start = st.time, end = maxOf(end, st.time), allDay = st.allDay,
            location = ev.text("LOCATION")?.ifBlank { null },
            notes = ev.text("DESCRIPTION")?.ifBlank { null },
            recurring = ev.get("RECURRENCE-ID") != null || ev.get("RRULE") != null,
            recipeId = ev.text("X-HOMEBOARD-RECIPE")?.ifBlank { null },
            color = EventColors.read(ev),
        )
    }

    companion object {
        const val CALDAV = "urn:ietf:params:xml:ns:caldav"
        private const val XML = "application/xml; charset=utf-8"

        /** Undoes proxy changes to an ETag: weak "W/" marks and Apache's -gzip / -br suffixes. */
        fun cleanEtag(e: String): String {
            var t = e.trim().removePrefix("W/")
            for (suffix in listOf("-gzip", "-br", "-deflate", ";gzip")) {
                if (t.endsWith("$suffix\"")) t = t.dropLast(suffix.length + 1) + "\""
            }
            if (!t.startsWith("\"")) t = "\"$t\""
            return t
        }

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        fun xmlEsc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        fun normColor(c: String): String? {
            val m = Regex("^#?([0-9a-fA-F]{6})").find(c.trim()) ?: return null
            return "#" + m.groupValues[1].lowercase()
        }

        fun parseMultistatus(xml: String): List<DavResponse> {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = true
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
            val out = mutableListOf<DavResponse>()
            for (resp in descendants(doc.documentElement).filter { it.namespaceURI == "DAV:" && it.localName == "response" }) {
                val href = children(resp).firstOrNull { it.localName == "href" }?.textContent?.trim() ?: continue
                val props = mutableListOf<Element>()
                for (ps in children(resp).filter { it.localName == "propstat" }) {
                    val status = children(ps).firstOrNull { it.localName == "status" }?.textContent ?: ""
                    if (!status.contains(" 200")) continue
                    children(ps).filter { it.localName == "prop" }.forEach { props.addAll(children(it)) }
                }
                out.add(DavResponse(href, props))
            }
            return out
        }

        fun children(e: Element): List<Element> {
            val out = mutableListOf<Element>()
            val nl = e.childNodes
            for (i in 0 until nl.length) { val n = nl.item(i); if (n.nodeType == Node.ELEMENT_NODE) out.add(n as Element) }
            return out
        }

        fun descendants(e: Element): List<Element> {
            val out = mutableListOf<Element>()
            fun walk(x: Element) { for (c in children(x)) { out.add(c); walk(c) } }
            walk(e)
            return out
        }

        private fun hasChild(e: Element, ns: String, local: String) = children(e).any { it.namespaceURI == ns && it.localName == local }
        private fun childHref(e: Element): String? = children(e).firstOrNull { it.localName == "href" }?.textContent?.trim()

        fun wrap(c: ICalComponent): ICalComponent {
            val cal = ICalComponent("VCALENDAR")
            cal.set("VERSION", "2.0")
            cal.set("PRODID", "-//HomeBoard//Android//EN")
            cal.children.add(c)
            return cal
        }
    }
}

/** Default length for a new event. */
val DEFAULT_EVENT_LENGTH: Duration = Duration.ofHours(1)
