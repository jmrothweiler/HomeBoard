package org.rothweiler.homeboard.data

import android.content.Context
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
