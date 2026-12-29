package app.materialbox.books.addons

import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString

/**
 * The internet, as far as addons may see it: web addresses only, up to [LARGEST] an answer, and nothing on your home
 * network except a server whose address you typed into that addon's settings yourself.
 */
internal class AddonWeb(http: OkHttpClient, private val ownHosts: () -> Set<String>) {
    // Asked once connected, so it also covers redirects and addresses written as numbers. Nothing has been sent by then.
    private val http = http.newBuilder().addNetworkInterceptor { chain ->
        val host = chain.request().url.host.lowercase()
        if (host !in ownHosts() && chain.connection()?.route()?.socketAddress?.address?.let(::atHome) == true) throw IOException("Addons can't reach your home network. Put the server's address in this addon's settings first.")
        chain.proceed(chain.request())
    }.build()

    /** [base64] is for files that aren't text. */
    suspend fun fetch(url: String, options: JsonObject, base64: Boolean): JsonObject {
        val address = url.toHttpUrlOrNull() ?: throw IOException("That isn't a web address")
        val headers = (options["headers"] as? JsonObject).orEmpty()
        val method = (options["method"] as? JsonPrimitive)?.contentOrNull?.uppercase() ?: "GET"
        val body: RequestBody? = if (method == "GET" || method == "HEAD") null else when (val b = options["body"]) {
            is JsonObject -> if ((options["bodyEncoding"] as? JsonPrimitive)?.contentOrNull == "form") FormBody.Builder().apply { b.forEach { (k, v) -> add(k, (v as? JsonPrimitive)?.contentOrNull ?: v.toString()) } }.build() else b.toString().toRequestBody()
            is JsonPrimitive -> b.contentOrNull.orEmpty().toRequestBody()
            else -> "".toRequestBody()
        }
        val request = Request.Builder().url(address).method(method, body).apply {
            header("User-Agent", AGENT)
            if ((options["bodyEncoding"] as? JsonPrimitive)?.contentOrNull == "form") header("Content-Type", "application/x-www-form-urlencoded")
            headers.forEach { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { runCatching { header(k, it) } } }
        }.build()
        val wait = (options["timeout"] as? JsonPrimitive)?.longOrNull?.coerceIn(1_000, 30_000) ?: 20_000
        val client = http.newBuilder().callTimeout(wait, TimeUnit.MILLISECONDS).followRedirects((options["redirect"] as? JsonPrimitive)?.contentOrNull != "manual").build()
        return runInterruptible(Dispatchers.IO) {
            client.newCall(request).execute().use { r ->
                val source = r.body.source()
                if (source.request(LARGEST + 1)) throw IOException("The answer is too large")
                buildJsonObject {
                    put("status", r.code); put("url", r.request.url.toString())
                    putJsonObject("headers") { r.headers.names().forEach { put(it.lowercase(), r.headers.values(it).joinToString(", ")) } }
                    val bytes = source.buffer.readByteArray()
                    put("data", if (base64) bytes.toByteString().base64() else bytes.toString(r.body.contentType()?.charset() ?: Charsets.UTF_8))
                }
            }
        }
    }

    private fun atHome(a: InetAddress) = a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || (a.address.size == 16 && a.address[0].toInt() and 0xfe == 0xfc)

    private companion object {
        const val LARGEST = 8L * 1024 * 1024
        const val AGENT = "Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    }
}
