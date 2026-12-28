package org.rothweiler.homeboard.core

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** One copy of HomeBoard (tablet, phone, browser) as it last checked in. */
data class DeviceInfo(
    val id: String,
    val name: String,
    val platform: String,     // "android" or "web"
    val kind: String,         // "phone", "tablet" or "computer"
    val version: String,      // "1.0.30" (a web app built between releases: "1.0.30 + 2 changes (abc1234)")
    val user: String,         // the Nextcloud account
    val lastSeen: LocalDateTime,
)

/**
 * The Devices card in Settings: every copy of HomeBoard saves a small check-in file to HomeBoard/devices/<id>.json
 * when it opens and every 15 minutes, and Settings lists them. The web app matches it.
 */
object Devices {
    const val DIR = "devices"
    const val CHECK_IN_MINUTES = 15L
    const val ONLINE_MINUTES = 20L
    const val DROP_AFTER_DAYS = 60L

    fun dir(folder: String) = "${folder.trim('/').ifBlank { "HomeBoard" }}/$DIR"
    fun path(folder: String, id: String) = "${dir(folder)}/$id.json"

    fun toJson(d: DeviceInfo, zone: ZoneId = ZoneId.systemDefault()): String = Json.write(linkedMapOf(
        "id" to d.id, "name" to d.name, "platform" to d.platform, "kind" to d.kind, "version" to d.version, "user" to d.user,
        "lastSeen" to DateTimeFormatter.ISO_INSTANT.format(d.lastSeen.atZone(zone).toInstant().truncatedTo(ChronoUnit.MILLIS)),
    ))

    fun fromJson(text: String, zone: ZoneId = ZoneId.systemDefault()): DeviceInfo? = runCatching {
        val o = Json.parse(text) as? Map<*, *> ?: return null
        fun s(k: String) = o[k] as? String ?: ""
        val seen = LocalDateTime.ofInstant(Instant.parse(s("lastSeen")), zone)
        if (s("id").isEmpty()) return null
        DeviceInfo(s("id"), s("name").ifEmpty { "Device" }, if (s("platform") == "android") "android" else "web",
            s("kind").takeIf { it in setOf("phone", "tablet", "computer") } ?: "computer", s("version"), s("user"), seen)
    }.getOrNull()

    private fun parts(v: String): List<Int>? =
        Regex("""(\d+)\.(\d+)\.(\d+)""").find(v)?.groupValues?.drop(1)?.map { it.toInt() }

    /** Negative if [a] is an older release than [b]. Unknown versions count as oldest. */
    fun versionCmp(a: String, b: String): Int {
        val x = parts(a); val y = parts(b)
        if (x == null || y == null) return (if (x != null) 1 else 0) - (if (y != null) 1 else 0)
        for (i in 0..2) if (x[i] != y[i]) return x[i] - y[i]
        return 0
    }

    /** The newest version any device reports. */
    fun newest(list: List<DeviceInfo>): String? =
        list.filter { parts(it.version) != null }.map { it.version }.maxWithOrNull { a, b -> versionCmp(a, b) }

    /** Just the release number, for showing: "v1.0.30". */
    fun short(v: String) = parts(v)?.let { "v" + it.joinToString(".") } ?: v.ifEmpty { "?" }

    fun online(d: DeviceInfo, now: LocalDateTime) = ChronoUnit.MINUTES.between(d.lastSeen, now) <= ONLINE_MINUTES

    /** Devices seen in the last 60 days: online ones first, then most recently seen. */
    fun visible(list: List<DeviceInfo>, now: LocalDateTime): List<DeviceInfo> =
        list.filter { !it.lastSeen.isBefore(now.minusDays(DROP_AFTER_DAYS)) }
            .sortedWith(compareByDescending<DeviceInfo> { online(it, now) }.thenByDescending { it.lastSeen })

    /** "Online", "Last seen 40 min ago", "Last seen 3 hr ago", "Last seen yesterday", "Last seen Dec 19". */
    fun lastSeenText(d: DeviceInfo, now: LocalDateTime): String {
        if (online(d, now)) return "Online"
        val min = ChronoUnit.MINUTES.between(d.lastSeen, now)
        if (min < 60) return "Last seen $min min ago"
        val day = d.lastSeen.toLocalDate()
        if (day == now.toLocalDate()) return "Last seen ${min / 60} hr ago"
        if (day == now.toLocalDate().minusDays(1)) return "Last seen yesterday"
        return "Last seen " + day.format(DateTimeFormatter.ofPattern(if (day.year == now.year) "MMM d" else "MMM d, yyyy"))
    }

    /** Null when up to date, otherwise what to do to update. */
    fun updateHint(d: DeviceInfo, newest: String?): String? =
        if (newest == null || versionCmp(d.version, newest) >= 0) null
        else if (d.platform == "android") "Update the app" else "Reopen to update"
}
