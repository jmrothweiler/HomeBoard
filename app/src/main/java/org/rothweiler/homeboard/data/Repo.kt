package org.rothweiler.homeboard.data

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.rothweiler.homeboard.core.DavClient
import org.rothweiler.homeboard.core.DavException
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.HouseStore
import java.io.File

/** App-wide access to Nextcloud and the per-device settings. */
object Repo {
    lateinit var prefs: Prefs
        private set
    private lateinit var cacheFile: File
    private var davCache: Pair<String, DavClient>? = null

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = Prefs(ctx.applicationContext)
        cacheFile = File(ctx.applicationContext.filesDir, "house-cache.json")
    }

    val dav: DavClient
        get() {
            val p = prefs
            if (!p.signedIn) throw DavException("Not signed in to Nextcloud.")
            val key = "${p.server}|${p.login}|${p.appPassword}"
            davCache?.let { if (it.first == key) return it.second }
            val c = DavClient(OkHttpTransport(p.login!!, p.appPassword!!), p.server!!)
            davCache = key to c
            return c
        }

    val store: HouseStore get() = HouseStore(dav, prefs.houseFolder)

    val cookbook: org.rothweiler.homeboard.core.Cookbook
        get() = org.rothweiler.homeboard.core.Cookbook(OkHttpTransport(prefs.login!!, prefs.appPassword!!), prefs.server!!)

    private val images = object : android.util.LruCache<String, android.graphics.Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount
    }
    private val missingImages = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Downloads (and remembers) a picture that needs the Nextcloud sign-in, e.g. a recipe photo. */
    suspend fun image(url: String): android.graphics.Bitmap? {
        images.get(url)?.let { return it }
        if (url in missingImages) return null
        return withContext(Dispatchers.IO) {
            val p = prefs
            val req = okhttp3.Request.Builder().url(url)
                .header("Authorization", okhttp3.Credentials.basic(p.login ?: "", p.appPassword ?: "", Charsets.UTF_8))
                .header("User-Agent", USER_AGENT).build()
            runCatching {
                httpClient.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) { missingImages.add(url); return@use null }
                    val bytes = r.body?.bytes() ?: return@use null
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()?.also { images.put(url, it) }
        }
    }

    val boards: org.rothweiler.homeboard.core.BoardStore get() = org.rothweiler.homeboard.core.BoardStore(dav, prefs.houseFolder)

    /** Uploads a binary file (e.g. a PNG) into the user's Nextcloud files. */
    suspend fun putBytes(path: String, bytes: ByteArray, contentType: String) = withContext(Dispatchers.IO) {
        val d = dav
        d.makeFolders(path.trim('/').substringBeforeLast('/', ""))
        val p = prefs
        val req = okhttp3.Request.Builder().url(d.fileUrl(path))
            .header("Authorization", okhttp3.Credentials.basic(p.login ?: "", p.appPassword ?: "", Charsets.UTF_8))
            .header("User-Agent", USER_AGENT)
            .put(bytes.toRequestBody(contentType.toMediaType()))
            .build()
        try {
            httpClient.newCall(req).execute().use { r ->
                if (r.code !in 200..299) throw DavException("Nextcloud answered ${r.code} while saving the picture.")
            }
        } catch (e: java.io.IOException) {
            throw DavException("Couldn't reach Nextcloud. Check the Wi-Fi connection.")
        }
    }

    /** Runs Nextcloud work off the main thread. */
    suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    suspend fun loadHouse(): House = io {
        val h = store.load()
        cache(h)
        h
    }

    suspend fun updateHouse(change: (House) -> House): House = io {
        val h = store.update(change)
        cache(h)
        h
    }

    fun cache(h: House) {
        runCatching { cacheFile.writeText(h.toJson()) }
    }

    /** Last copy seen, for reminders while offline. */
    fun cachedHouse(): House = runCatching { House.fromJson(cacheFile.readText()) }.getOrElse { House() }

    fun signOut() {
        prefs.signOut()
        davCache = null
        runCatching { cacheFile.delete() }
    }
}
