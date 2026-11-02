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
