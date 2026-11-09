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

    /**
     * A photo for the screensaver, sized for a [w] × [h] screen: Nextcloud's preview when it can make one, otherwise
     * the file itself, decoded at a reduced size. Null if neither works.
     */
    suspend fun photo(p: org.rothweiler.homeboard.core.PhotoFile, w: Int, h: Int): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        val d = runCatching { dav }.getOrNull() ?: return@withContext null
        val urls = listOfNotNull(d.previewUrl(p, w, h), d.fileUrl(p.path))
        for (url in urls) {
            val bytes = runCatching { fetchBytes(url) }.getOrNull() ?: continue
            val bmp = decodeSized(bytes, w, h) ?: continue
            // Nextcloud's previews are already turned upright; a camera file may only say so in its EXIF data.
            return@withContext if (url == urls.last() && p.type == "image/jpeg") upright(bmp, bytes) else bmp
        }
        null
    }

    private fun upright(bmp: android.graphics.Bitmap, bytes: ByteArray): android.graphics.Bitmap {
        val deg = runCatching {
            when (android.media.ExifInterface(bytes.inputStream()).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (deg == 0f) return bmp
        val m = android.graphics.Matrix().apply { postRotate(deg) }
        return android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
    }

    private fun fetchBytes(url: String): ByteArray? {
        val p = prefs
        val req = okhttp3.Request.Builder().url(url)
            .header("Authorization", okhttp3.Credentials.basic(p.login ?: "", p.appPassword ?: "", Charsets.UTF_8))
            .header("User-Agent", USER_AGENT).build()
        return httpClient.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
    }

    /** Decodes a picture no bigger than needed for a [w] × [h] screen (camera files can be 50+ megapixels). */
    private fun decodeSized(bytes: ByteArray, w: Int, h: Int): android.graphics.Bitmap? {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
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

    /** Reads a public web address as text (used for the weather service, which needs no sign-in). */
    suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        try {
            httpClient.newCall(req).execute().use { r ->
                val body = r.body?.string() ?: ""
                if (!r.isSuccessful && !body.contains("\"error\"")) throw DavException("The weather service answered ${r.code}.")
                body
            }
        } catch (e: java.io.IOException) {
            throw DavException("Couldn't reach the weather service.")
        }
    }

    /**
     * Finds a website's icon and returns it as a 128×128 PNG. Tries the icons the page declares,
     * then the usual /apple-touch-icon.png and /favicon.ico, then DuckDuckGo's icon service.
     */
    suspend fun fetchFavicon(site: String): ByteArray = withContext(Dispatchers.IO) {
        val root = org.rothweiler.homeboard.core.Favicon.siteRoot(site) ?: throw DavException("That doesn't look like a website address.")
        val host = org.rothweiler.homeboard.core.Favicon.host(site)!!
        val browser = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
        fun readAll(url: String, limit: Long): Pair<String, ByteArray>? = runCatching {
            val req = okhttp3.Request.Builder().url(url).header("User-Agent", browser).build()
            httpClient.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val bytes = r.body?.byteStream()?.use { ins ->
                    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); var n: Int
                    while (ins.read(buf).also { n = it } > 0) { out.write(buf, 0, n); if (out.size() > limit) break }
                    out.toByteArray()
                } ?: return@use null
                r.request.url.toString() to bytes
            }
        }.getOrNull()
        val page = readAll(root, 600_000)
        val html = page?.second?.toString(Charsets.UTF_8)
        val tries = org.rothweiler.homeboard.core.Favicon.candidates(page?.first ?: root, html) +
            "https://icons.duckduckgo.com/ip3/$host.ico"
        for (u in tries) {
            val bytes = readAll(u, 3_000_000)?.second ?: continue
            val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            if (bmp.width < 16 || bmp.height < 16) continue
            // Fit into a 128×128 square on a transparent background.
            val size = 128
            val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(out)
            val scale = minOf(size.toFloat() / bmp.width, size.toFloat() / bmp.height)
            val w = bmp.width * scale; val h = bmp.height * scale
            c.drawBitmap(bmp, null, android.graphics.RectF((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2),
                android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG))
            val png = java.io.ByteArrayOutputStream()
            out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png)
            return@withContext png.toByteArray()
        }
        throw DavException("Couldn't find an icon on $host.")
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
