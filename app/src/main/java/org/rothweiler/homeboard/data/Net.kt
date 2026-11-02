package org.rothweiler.homeboard.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.rothweiler.homeboard.core.DavException
import org.rothweiler.homeboard.core.Http
import org.rothweiler.homeboard.core.HttpResult
import org.rothweiler.homeboard.core.Json
import org.rothweiler.homeboard.core.obj
import org.rothweiler.homeboard.core.str
import java.io.IOException
import java.util.concurrent.TimeUnit

val httpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}

const val USER_AGENT = "HomeBoard (Android)"

class OkHttpTransport(private val user: String, private val password: String) : Http {
    private val auth = Credentials.basic(user, password, Charsets.UTF_8)

    override fun execute(method: String, url: String, headers: Map<String, String>, body: String?, contentType: String?): HttpResult {
        val rb = body?.toRequestBody((contentType ?: "application/octet-stream").toMediaType())
        val req = Request.Builder()
            .url(url)
            .method(method, rb)
            .header("Authorization", auth)
            .header("User-Agent", USER_AGENT)
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        try {
            httpClient.newCall(req).execute().use { r ->
                val h = HashMap<String, String>()
                for ((k, v) in r.headers) h[k.lowercase()] = v
                return HttpResult(r.code, h, r.body?.string() ?: "")
            }
        } catch (e: IOException) {
            throw DavException("Couldn't reach Nextcloud. Check the Wi-Fi connection. (${e.message})")
        }
    }
}

/** Nextcloud "Login Flow v2": the user approves in a browser and we receive an app password. */
object LoginFlow {
    data class Start(val loginUrl: String, val pollEndpoint: String, val token: String)
    data class Result(val server: String, val login: String, val appPassword: String)

    fun normalizeServer(input: String): String {
        var s = input.trim().trimEnd('/')
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        s = s.removeSuffix("/index.php").removeSuffix("/remote.php/dav").trimEnd('/')
        return s
    }

    /**
     * Behind a reverse proxy, Nextcloud sometimes hands back http:// links even though the site is https.
     * Android refuses plain http, so keep the scheme the user's address uses when the host matches.
     */
    fun sameScheme(url: String, server: String): String {
        val want = server.substringBefore("://")
        val have = url.substringBefore("://")
        if (want == have) return url
        val host = server.substringAfter("://").substringBefore('/')
        val urlHost = url.substringAfter("://").substringBefore('/')
        return if (host.equals(urlHost, ignoreCase = true)) want + "://" + url.substringAfter("://") else url
    }

    fun start(server: String): Start {
        val req = Request.Builder().url("$server/index.php/login/v2")
            .header("User-Agent", USER_AGENT)
            .post(ByteArray(0).toRequestBody(null)).build()
        try {
            httpClient.newCall(req).execute().use { r ->
                if (r.code != 200) throw DavException("That address didn't answer like a Nextcloud server (${r.code}).")
                val j = Json.parse(r.body!!.string()).obj()
                val poll = j["poll"].obj()
                return Start(sameScheme(j.str("login")!!, server), sameScheme(poll.str("endpoint")!!, server), poll.str("token")!!)
            }
        } catch (e: IOException) {
            throw DavException("Couldn't reach $server. Check the address and your connection. (${e.message})")
        } catch (e: DavException) { throw e
        } catch (e: Exception) {
            throw DavException("That address didn't answer like a Nextcloud server.")
        }
    }

    /** Asks Nextcloud once whether the user has approved yet. Null = not yet. Runs on a background thread. */
    private suspend fun pollOnce(s: Start, server: String): Result? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(s.pollEndpoint).header("User-Agent", USER_AGENT)
            .post(FormBody.Builder().add("token", s.token).build()).build()
        httpClient.newCall(req).execute().use { r ->
            when (r.code) {
                200 -> {
                    val j = Json.parse(r.body!!.string()).obj()
                    Result(sameScheme(j.str("server")!!.trimEnd('/'), server), j.str("loginName")!!, j.str("appPassword")!!)
                }
                404 -> null   // not approved yet
                else -> throw IOException("Nextcloud answered ${r.code} while waiting for approval")
            }
        }
    }

    /**
     * Polls until the user approves in the browser (up to 20 minutes).
     * [checkNow] lets the app poll at once when it returns to the foreground.
     */
    suspend fun await(s: Start, server: String, checkNow: kotlinx.coroutines.channels.ReceiveChannel<Unit>? = null): Result {
        val deadline = System.currentTimeMillis() + 20 * 60_000
        var failures = 0
        var lastProblem: String? = null
        while (System.currentTimeMillis() < deadline) {
            if (checkNow != null) withTimeoutOrNull(2000) { checkNow.receive() } else delay(2000)
            try {
                pollOnce(s, server)?.let { return it }
                failures = 0
            } catch (e: IOException) {
                failures++
                lastProblem = e.message
                // Brief Wi-Fi hiccups are fine; a steady failure means something is really wrong.
                if (failures >= 15) throw DavException("Couldn't finish signing in: ${lastProblem ?: "no answer from Nextcloud"}.")
            }
        }
        throw DavException("Sign-in timed out. Please try again.")
    }
}
