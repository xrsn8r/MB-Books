package app.materialbox.books.manga

import okhttp3.Response
import kotlinx.coroutines.runBlocking
import android.webkit.CookieManager
import app.materialbox.books.data.Store
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.network.interceptor.Checks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Sites' checks for humans. FlareSolverr on your server can pass them, when extensions go through it: a pass only
 * counts for the address it was given to. Otherwise the site itself opens, once, and closes when it lets you in.
 */
class Passes(dir: File, http: OkHttpClient, private val scope: CoroutineScope, private val through: Through, private val account: () -> Pair<String, String>?, private val cookies: Jar = WebCookies, private val now: () -> Long = System::currentTimeMillis) : Checks {
    interface Jar { fun get(url: String): String?; fun set(url: String, cookie: String); fun keep() }
    object WebCookies : Jar {
        private val all by lazy { CookieManager.getInstance() }
        override fun get(url: String): String? = all.getCookie(url)
        override fun set(url: String, cookie: String) = all.setCookie(url, cookie)
        override fun keep() = all.flush()
    }
    @Serializable private data class Biscuit(val name: String, val value: String, val domain: String? = null, val path: String? = null, val expires: Double? = null, val secure: Boolean = false, val httpOnly: Boolean = false)
    @Serializable private data class Solved(val userAgent: String, val cookies: List<Biscuit> = emptyList())
    @Serializable private data class Page(val url: String)
    @Serializable data class Kept(/** The browser that passed, by site. */ val agents: Map<String, String> = emptyMap())

    private val http = http.newBuilder().readTimeout(75, TimeUnit.SECONDS).build()
    private val store = Store(File(dir, "passes.json"), Kept.serializer(), Kept())
    suspend fun load() { store.get() }

    private val busy = HashMap<String, Deferred<Boolean>>(); private val passed = HashMap<String, Long>(); private val failed = HashMap<String, Long>(); private val shown = HashMap<String, Long>(); private var missing = 0L

    override fun agent(url: HttpUrl) = store.value.value?.agents?.entries?.firstOrNull { (site, _) -> url.host == site || url.host.endsWith(".$site") }?.value

    override fun pass(page: String, call: Call): Boolean {
        val url = page.toHttpUrlOrNull() ?: return false; if (!through.isOn) return false
        val work = synchronized(busy) {
            // Several pictures ask at once, and some of them only hear of it once the pass is there.
            if (now() - (passed[url.host] ?: 0) < 60_000) return true
            if (now() - (failed[url.host] ?: 0) < REST || now() - missing < REST) return false
            busy.getOrPut(url.host) { scope.async(Dispatchers.IO) { attempt { solve(url) }.getOrDefault(false).also { ok -> synchronized(busy) { busy -= url.host; if (ok) passed[url.host] = now() else failed[url.host] = now() } } } }
        }
        // Whoever stops waiting doesn't stop it: the pass is there for the next try.
        while (!work.isCompleted) { if (call.isCanceled()) throw IOException("Canceled"); Thread.sleep(100) }
        return runBlocking { work.await() }
    }
    override fun refused(page: String) { val url = page.toHttpUrlOrNull() ?: return; synchronized(busy) { passed -= url.host; failed[url.host] = now() }; scope.launch { forget(url) } }

    private fun ask(url: String): Response? {
        val (server, token) = account() ?: return null; val body = json.encodeToString(Page.serializer(), Page(url)).toRequestBody("application/json".toMediaType())
        return http.newCall(Request.Builder().url("$server/api/books/solve").header("Authorization", "Bearer $token").post(body).build()).execute()
    }
    /** Lets FlareSolverr open a page. What it says it is, or null when it isn't there. */
    fun tries(page: String): String? = (ask(page) ?: throw IOException("Turn on Sync in Settings first")).use { r ->
        when { r.code == 503 -> null; r.code == 404 -> throw IOException("Update your server first: it can't do this yet"); !r.isSuccessful -> throw IOException("FlareSolverr runs, but couldn't open a page"); else -> { synchronized(busy) { missing = 0 }; json.decodeFromString(Solved.serializer(), r.body.string()).userAgent } }
    }

    private suspend fun solve(url: HttpUrl): Boolean {
        val s = (ask("$url") ?: return false).use { r ->
            if (r.code == 503 || r.code == 404) synchronized(busy) { missing = now() }
            if (!r.isSuccessful) return false; json.decodeFromString(Solved.serializer(), r.body.string())
        }
        val given = s.cookies.mapNotNull { c -> runCatching { cookie(url, c) }.getOrNull() }
        given.forEach { cookies.set("$url", "$it") }; cookies.keep()
        val site = given.firstOrNull { it.name == PASS }?.domain ?: url.host
        store.update { it.copy(agents = it.agents + (site to s.userAgent)) }; return true
    }
    private fun cookie(url: HttpUrl, c: Biscuit) = Cookie.Builder().name(c.name).value(c.value).path(c.path?.takeIf { it.startsWith("/") } ?: "/").apply {
        val d = c.domain?.trim('.')?.takeIf { url.host == it || url.host.endsWith(".$it") } ?: throw IllegalArgumentException("Of another site")
        if (c.domain.startsWith(".")) domain(d) else hostOnlyDomain(d)
        if (c.expires != null && c.expires > 0) expiresAt((c.expires * 1000).toLong()); if (c.secure) secure(); if (c.httpOnly) httpOnly()
    }.build()

    /** What was passed by one browser doesn't count for another. */
    suspend fun forget(url: HttpUrl) {
        val site = store.get().agents.keys.firstOrNull { url.host == it || url.host.endsWith(".$it") } ?: return
        store.update { it.copy(agents = it.agents - site) }; withContext(Dispatchers.IO) { drop("https://$site/", site) }
    }
    /** The address changed, so no pass counts any more. */
    suspend fun forgetAll() {
        val all = store.get().agents.keys; synchronized(busy) { passed.clear(); failed.clear(); shown.clear(); missing = 0 }
        store.update { Kept() }; withContext(Dispatchers.IO) { for (site in all) drop("https://$site/", site) }
    }
    private fun drop(url: String, site: String) { cookies.set(url, "$PASS=; Max-Age=0; Path=/; Secure"); cookies.set(url, "$PASS=; Max-Age=0; Path=/; Secure; Domain=$site"); cookies.keep() }

    /** What the site has given the web page so far, to see when that changes. */
    fun pass(url: String) = cookies.get(url)?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$PASS=") }
    fun keep() = cookies.keep()

    /** Whether to open the site by itself. Only once in a while, so it can't keep getting in your way. */
    fun opens(page: String): Boolean = synchronized(busy) { val host = page.toHttpUrlOrNull()?.host ?: return false; (now() - (shown[host] ?: 0) >= REST).also { if (it) shown[host] = now() } }

    private companion object { const val REST = 10 * 60_000L; const val PASS = "cf_clearance"; val json = Json { ignoreUnknownKeys = true } }
}
