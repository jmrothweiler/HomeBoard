package org.rothweiler.homeboard.core

import java.net.URI
import java.net.URLDecoder
import kotlin.random.Random

/** A photo in the user's Nextcloud files. [path] is relative to their files ("Photos/Family/beach.jpg"). */
data class PhotoFile(val path: String, val fileId: String?, val type: String)

/** A folder's direct contents, for the folder picker. */
data class FolderListing(val folders: List<String>, val photos: List<PhotoFile>)

/**
 * The wall display's photo screensaver: finds the photos in a Nextcloud folder and picks them in a random order
 * that shows every photo once before any repeats. The web app has the same rules (photos.ts).
 */
object Photos {
    /** Types the screensaver shows. Nextcloud makes JPEG previews of all of them (HEIC needs its preview app on). */
    val TYPES = setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif")
    private val EXT = mapOf("jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp",
        "gif" to "image/gif", "heic" to "image/heic", "heif" to "image/heif")

    /** At most this many photos are collected, and folders this deep, so a huge library doesn't stall the tablet. */
    const val MAX_PHOTOS = 5000
    const val MAX_DEPTH = 8

    const val PROPS = "<d:resourcetype/><d:getcontenttype/><oc:fileid/>"

    fun typeOf(name: String, reported: String?): String? {
        val t = reported?.substringBefore(';')?.trim()?.lowercase()
        if (t != null && t in TYPES) return t
        return EXT[name.substringAfterLast('.', "").lowercase()]
    }

    /** Percent-decodes a WebDAV href without turning "+" into a space. */
    fun decode(s: String): String = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")

    /**
     * Turns a Depth: 1 PROPFIND of [folder] into its subfolders and photos. [filesRoot] is the decoded path of the
     * user's files ("/remote.php/dav/files/jon/"). Hidden names (starting with ".") are skipped.
     */
    fun listing(responses: List<DavClient.DavResponse>, filesRoot: String, folder: String): FolderListing {
        val self = folder.trim('/')
        val folders = mutableListOf<String>()
        val photos = mutableListOf<PhotoFile>()
        for (r in responses) {
            val p = decode(if (r.href.startsWith("http")) URI(r.href).rawPath else r.href)
            if (!p.startsWith(filesRoot)) continue
            val rel = p.removePrefix(filesRoot).trim('/')
            if (rel == self) continue
            val name = rel.substringAfterLast('/')
            if (name.startsWith(".")) continue
            val isFolder = r.prop("DAV:", "resourcetype")?.let { rt -> DavClient.children(rt).any { it.localName == "collection" } } == true
            if (isFolder) { folders += rel; continue }
            val type = typeOf(name, r.prop("DAV:", "getcontenttype")?.textContent) ?: continue
            photos += PhotoFile(rel, r.prop("http://owncloud.org/ns", "fileid")?.textContent?.trim()?.ifEmpty { null }, type)
        }
        val byName = compareBy<String, String>(String.CASE_INSENSITIVE_ORDER) { it.substringAfterLast('/') }
        return FolderListing(folders.sortedWith(byName), photos.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.path }))
    }

    /** All photos in [folder] (and its subfolders when [subfolders]), walking one folder at a time. */
    fun collect(list: (String) -> FolderListing, folder: String, subfolders: Boolean): List<PhotoFile> {
        val out = mutableListOf<PhotoFile>()
        val queue = ArrayDeque(listOf(folder.trim('/') to 0))
        while (queue.isNotEmpty() && out.size < MAX_PHOTOS) {
            val (f, depth) = queue.removeFirst()
            // A subfolder that can't be read is skipped; the chosen folder itself must work.
            val l = try { list(f) } catch (e: Exception) { if (depth == 0) throw e else continue }
            out += l.photos.take(MAX_PHOTOS - out.size)
            if (subfolders && depth < MAX_DEPTH) l.folders.forEach { queue.addLast(it to depth + 1) }
        }
        return out
    }

    /** "Photos/Family" → "Family"; "" → "All files" */
    fun folderName(path: String) = path.trim('/').substringAfterLast('/').ifEmpty { "All files" }

    /** "Photos/Family/Summer" → ["", "Photos", "Photos/Family", "Photos/Family/Summer"] for the picker's path. */
    fun crumbs(path: String): List<String> {
        val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
        return listOf("") + parts.indices.map { parts.subList(0, it + 1).joinToString("/") }
    }

    /** "1 photo", "86 photos · 6 folders" */
    fun countText(photos: Int, folders: Int): String {
        val p = if (photos == 1) "1 photo" else "%,d photos".format(photos)
        return when (folders) { 0 -> p; 1 -> "$p · 1 folder"; else -> "$p · $folders folders" }
    }
}

/**
 * Deals photos in a random order: every photo once, then a fresh shuffle (never starting with the one just shown).
 * A new list keeps the place for photos still in it.
 */
class PhotoDeck(private val random: Random = Random.Default) {
    private var all: List<PhotoFile> = emptyList()
    private var order = ArrayDeque<PhotoFile>()
    private var last: PhotoFile? = null

    val size get() = all.size

    fun setPhotos(photos: List<PhotoFile>) {
        val keep = photos.toSet()
        all = photos
        order = ArrayDeque(order.filter { it in keep })
    }

    fun next(): PhotoFile? {
        if (all.isEmpty()) return null
        if (order.isEmpty()) {
            val s = all.shuffled(random).toMutableList()
            if (s.size > 1 && s.first() == last) s.add(s.removeAt(0))
            order = ArrayDeque(s)
        }
        return order.removeFirst().also { last = it }
    }
}
