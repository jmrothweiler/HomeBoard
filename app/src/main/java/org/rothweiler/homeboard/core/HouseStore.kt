package org.rothweiler.homeboard.core

/**
 * Reads and writes the shared house file. Writes are read-modify-write with
 * ETag checks, so two devices saving at the same moment never overwrite each
 * other: the loser re-reads and re-applies its change.
 */
class HouseStore(private val dav: DavClient, folder: String) {
    val path = folder.trim('/').ifEmpty { "HomeBoard" } + "/house.json"

    fun load(): House {
        val got = dav.getFile(path) ?: return House()
        return parse(got.first)
    }

    fun update(change: (House) -> House): House {
        repeat(6) { attempt ->
            // After a refused save, take the version tag straight from Nextcloud's file listing
            // instead of the download headers, which some proxies alter.
            val listed = if (attempt > 0) dav.fileEtag(path) else null
            val got = dav.getFile(path)
            val current = got?.let { parse(it.first) } ?: House()
            val next = change(current)
            val etag = listed ?: got?.second
            if (dav.putFile(path, next.toJson(), etag, create = got == null)) return next
            Thread.sleep(150L * (attempt + 1))
        }
        throw DavException("Nextcloud kept refusing to save HomeBoard/house.json (its version check failed every time). Try again in a moment.")
    }

    private fun parse(text: String): House = try {
        if (text.isBlank()) House() else House.fromJson(text)
    } catch (e: Exception) {
        throw DavException("$path in Nextcloud isn't valid HomeBoard data (${e.message}). Fix or delete that file.")
    }
}
