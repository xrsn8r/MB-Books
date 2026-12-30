// Written for MB Books. Mihon solves these checks in the background; here you make them yourself, on the site.
package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** The site first wants to know that you're human. [page] is where it asks. */
class ChallengeException(val page: String) : IOException("The site wants to check that you're human")

class ChallengeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        // https://developers.cloudflare.com/cloudflare-challenges/challenge-types/challenge-pages/detect-response/
        if (response.header("cf-mitigated") != "challenge") return response
        response.close()
        val url = chain.request().url
        throw ChallengeException(if (chain.request().method == "GET") "$url" else "${url.newBuilder().encodedPath("/").query(null).fragment(null).build()}")
    }
}
