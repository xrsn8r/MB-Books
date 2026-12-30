// Written for MB Books. Mihon solves these checks in a hidden page; here your server can, or you do on the site itself.
package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** The site first wants to know that you're human. [page] is where it asks. */
class ChallengeException(val page: String) : IOException("The site wants to check that you're human")

/** Someone who can pass such a check. */
interface Checks {
    /** The browser that passed the site's check, as its pass only counts together with that name. */
    fun agent(url: HttpUrl): String?
    /** Tries to pass it, and waits for that. The pass is among the cookies then. */
    fun pass(page: String, call: Call): Boolean
    /** The site doesn't accept the pass. */
    fun refused(page: String)
}

/** Has Mihon's name, as extensions look for it by that. */
class CloudflareInterceptor(private val checks: Checks? = null) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request(); val url = request.url
        ask(chain, request)?.let { return it }
        val page = if (request.method == "GET") "$url" else "${url.newBuilder().encodedPath("/").query(null).fragment(null).build()}"
        if (checks?.pass(page, chain.call()) == true) { ask(chain, request)?.let { return it }; checks.refused(page) }
        throw ChallengeException(page)
    }

    /** Null when the site asks for a check instead. */
    private fun ask(chain: Interceptor.Chain, request: Request): Response? {
        val agent = checks?.agent(request.url)
        val response = chain.proceed(if (agent == null) request else request.newBuilder().header("User-Agent", agent).build())
        // https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/
        if (response.header("cf-mitigated") != "challenge") return response
        response.close(); return null
    }
}
