package app.materialbox.books.manga

import javax.net.ssl.SSLException
import app.materialbox.common.attempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Tries every part of the way through the server for real, also before it's turned on. */
open class Trial(http: OkHttpClient, private val through: Through, private val passes: Passes, private val account: () -> Pair<String, String>?, /** Tells whoever asks which address they come from. */ private val mirror: String = "https://www.cloudflare.com/cdn-cgi/trace") {
    enum class Part(val title: String) { SERVER("Your server"), ADDRESS("What sites see"), CHECKS("Human checks") }
    /** [ok] is null for something that's missing, but only if you want it. */
    data class Found(val ok: Boolean?, val said: String)
    @Serializable private data class Health(val version: String = "")

    private val http = http.newBuilder().callTimeout(25, TimeUnit.SECONDS).build()
    private val there = through.wrap(this.http, always = true)

    /** What was found so far. */
    open fun run(): Flow<Map<Part, Found>> = channelFlow {
        val all = LinkedHashMap<Part, Found>()
        suspend fun say(p: Part, look: suspend () -> Found) { val f = attempt { look() }.getOrElse { Found(false, it.message ?: "That didn't work") }; synchronized(all) { all[p] = f; LinkedHashMap(all) }.let { send(it) } }
        coroutineScope {
            launch { say(Part.SERVER, ::server) }; launch { say(Part.ADDRESS, ::address) }; launch { say(Part.CHECKS, ::checks) }
        }
    }

    private suspend fun server(): Found {
        val (server, _) = account() ?: return Found(false, "Turn on Sync in Settings first"); val from = System.nanoTime()
        val v = try { json.decodeFromString(Health.serializer(), get(http, "$server/api/health")).version } catch (_: IllegalArgumentException) { throw IOException("That isn't a MaterialBox server") } catch (e: CancellationException) { throw e } catch (_: IOException) { throw IOException("Your server can't be reached") }
        val ms = (System.nanoTime() - from) / 1_000_000; through.test()
        return Found(true, "Version $v answers in $ms ms and lets extensions through")
    }

    private suspend fun address(): Found {
        account() ?: return Found(false, "Turn on Sync in Settings first")
        val theirs = try { ip(there) } catch (_: SSLException) { throw IOException("Your server lets extensions through, but the page that comes back is damaged. Something in between may be blocking it.") }; val mine = attempt { ip(http) }.getOrNull() ?: return Found(true, "$theirs, which is your server. Your phone's own address couldn't be found.")
        return if (theirs == mine) Found(false, "$theirs, both through your server and without it. Your phone and your server are on the same connection, or a VPN is on.") else Found(true, "$theirs, which is your server. Without it, sites would see $mine.")
    }
    private suspend fun ip(with: OkHttpClient) = get(with, mirror).lineSequence().firstOrNull { it.startsWith("ip=") }?.removePrefix("ip=")?.trim()?.ifEmpty { null } ?: throw IOException("The page that tells addresses gave a strange answer")

    private suspend fun checks(): Found = runInterruptible(Dispatchers.IO) { passes.tries(mirror) }.let { browser ->
        if (browser == null) Found(null, "FlareSolverr isn't running on your server. Sites' checks open in the app instead.")
        else Found(true, "FlareSolverr works${Regex("Chrome/(\\d+)").find(browser)?.let { ", with Chrome ${it.groupValues[1]}" }.orEmpty()}. It can pass many checks, but not all.")
    }

    private suspend fun get(with: OkHttpClient, url: String): String = runInterruptible(Dispatchers.IO) { with.newCall(Request.Builder().url(url).header("Cache-Control", "no-store").build()).execute().use { r -> if (!r.isSuccessful) throw IOException("It answered with ${r.code}"); r.body.string() } }
    private companion object { val json = Json { ignoreUnknownKeys = true } }
}
