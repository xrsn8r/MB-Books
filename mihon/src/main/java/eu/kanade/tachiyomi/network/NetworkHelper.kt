// Written for MB Books in place of Mihon's, with the same members.
package eu.kanade.tachiyomi.network

import eu.kanade.tachiyomi.network.interceptor.Checks
import android.content.Context
import android.webkit.WebSettings
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import okhttp3.Cache
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** What extensions load pages with. Its cookies are the ones of the app's web page, so signing in or a check there counts here too. */
class NetworkHelper(private val context: Context, jar: CookieJar? = null, private val checks: Checks? = null, /** Which way everything goes. */ private val way: (OkHttpClient) -> OkHttpClient = { it }) {
    val cookieJar = AndroidCookieJar()

    /** Extensions look for these interceptors by name, move them and add their own unpacking, so they're the same ones as Mihon's and nothing more. */
    val client: OkHttpClient by lazy {
        way(OkHttpClient()).newBuilder().cookieJar(jar ?: cookieJar)
            .connectTimeout(30, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(2, TimeUnit.MINUTES)
            .cache(Cache(File(context.cacheDir, "extension-pages"), 5L * 1024 * 1024))
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
            .addInterceptor(CloudflareInterceptor(checks))
            .build()
    }

    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    private val agent by lazy { runCatching { WebSettings.getDefaultUserAgent(context) }.getOrDefault("Mozilla/5.0 (Linux; Android 16; K) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/140.0.0.0 Mobile Safari/537.36") }

    /** The web page's own, as a check only counts for the browser it was made in. */
    fun defaultUserAgentProvider(): String = agent
}
