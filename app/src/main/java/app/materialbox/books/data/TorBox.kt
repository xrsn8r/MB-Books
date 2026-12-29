package app.materialbox.books.data

import app.materialbox.books.addons.number
import app.materialbox.books.addons.text
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/** [error] is TorBox's own name for the problem. The message is fit to show. */
class TorBoxException(message: String, val error: String? = null) : IOException(message)

/** The parts of TorBox the app uses: signing in, having it fetch something an addon found, and getting links to the files. */
class TorBox(private val http: OkHttpClient, private val base: String = "https://api.torbox.app/v1/api", private val token: () -> String?) {
    data class SignIn(val device: String, val code: String, val page: String, val everySeconds: Long, val forSeconds: Long)
    data class RemoteFile(val id: Long, val name: String, val size: Long)

    suspend fun startSignIn(): SignIn {
        val d = call(url("user/auth/device/start") { addQueryParameter("app", "MBBooks") }).jsonObject
        return SignIn(d.text("device_code")!!, d.text("code")!!, d.text("verification_url_complete") ?: d.text("verification_url")!!, (d.number("interval") ?: 5).coerceIn(2, 30), d.number("expires_in") ?: 600)
    }

    /** The account's token once the code was entered; null while it hasn't been. */
    suspend fun finishSignIn(s: SignIn): String? = try {
        call(url("user/auth/device/token"), buildJsonObject { put("device_code", s.device) }.toString().toRequestBody("application/json".toMediaType())).jsonObject.text("access_token")
    } catch (e: TorBoxException) { if (e.error == "DEVICE_CODE_NOT_USED") null else throw e }

    /** Has TorBox fetch a magnet link, and waits until it has. */
    suspend fun fetch(magnet: String, progress: (Float) -> Unit): Pair<Long, List<RemoteFile>> {
        // Unless told not to, TorBox zips what has many files.
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("magnet", magnet).addFormDataPart("allow_zip", "false").build()
        val id = (call(url("torrents/createtorrent"), form, true) as? JsonObject)?.number("torrent_id") ?: throw TorBoxException("TorBox put this in its queue. Try again in a while.")
        while (true) {
            val d = (call(url("torrents/mylist") { addQueryParameter("id", "$id"); addQueryParameter("bypass_cache", "true") }, auth = true)).let { it as? JsonObject ?: (it as? JsonArray)?.firstOrNull() as? JsonObject } ?: throw TorBoxException("TorBox doesn't have this any more")
            fun flag(k: String) = (d[k] as? JsonPrimitive)?.booleanOrNull == true
            if (flag("cached") || flag("download_finished")) return id to (d["files"] as? JsonArray).orEmpty().mapNotNull { f -> (f as? JsonObject)?.let { RemoteFile(it.number("id") ?: return@mapNotNull null, it.text("name") ?: return@mapNotNull null, it.number("size") ?: 0) } }
            val state = d.text("download_state").orEmpty().lowercase()
            if ("fail" in state || "error" in state) throw TorBoxException("TorBox couldn't fetch this copy")
            progress((d["progress"] as? JsonPrimitive)?.doubleOrNull?.toFloat() ?: 0f)
            delay(5_000)
        }
    }

    /** Works for three hours, so it's asked for just before it's needed. */
    suspend fun link(download: Long, file: Long): String = (call(url("torrents/requestdl") { addQueryParameter("token", token() ?: throw signedOut()); addQueryParameter("torrent_id", "$download"); addQueryParameter("file_id", "$file") }) as? JsonPrimitive)?.contentOrNull
        ?: throw TorBoxException("TorBox didn't give a link to this file")

    private fun signedOut() = TorBoxException("This copy needs TorBox. Sign in to it under Settings → Addons first.")
    private fun url(path: String, block: HttpUrl.Builder.() -> Unit = {}) = "$base/$path".toHttpUrl().newBuilder().apply(block).build()

    private suspend fun call(url: HttpUrl, body: RequestBody? = null, auth: Boolean = false): JsonElement = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url)
        if (auth) request.header("Authorization", "Bearer ${token() ?: throw signedOut()}")
        if (body != null) request.post(body)
        val (status, text) = try { http.newCall(request.build()).execute().use { it.code to it.body.string() } } catch (e: IOException) {
            // Never pass the original on: its message can hold the address, and that holds the token.
            throw TorBoxException("Can't reach TorBox. Check your connection.")
        }
        val answer = runCatching { AppJson.parseToJsonElement(text).jsonObject }.getOrNull()
        if (answer == null || status !in 200..299 || (answer["success"] as? JsonPrimitive)?.booleanOrNull != true)
            throw TorBoxException(if (status == 429) "TorBox is getting too many requests. Try again in a minute." else answer?.text("detail") ?: "TorBox isn't answering properly (error $status).", answer?.text("error"))
        answer["data"] ?: JsonNull
    }
}
