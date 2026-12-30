package app.materialbox.books.manga

import android.os.Handler
import android.os.Looper
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.security.SecureRandom
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64

/**
 * Lets everything extensions load go through your own server, so the network you're on only sees that server: not
 * what you look at, nor its name. When the server can't be reached nothing loads, instead of going there directly.
 *
 * It's a proxy inside the app. Each connection to it becomes a connection to the server, which goes on to the site.
 * Other apps on the phone could connect to it too, so it asks for a password that only this app knows.
 */
class Through(http: OkHttpClient, /** Whether it's turned on. */ private val on: () -> Boolean, /** The server and this phone's token for it. */ private val account: () -> Pair<String, String>?, private val web: suspend (port: Int?) -> Boolean = ::webViews) {
    @Serializable private data class Wanted(val host: String, val port: Int)
    @Serializable private data class Said(val error: String? = null)

    private val password = random(); /** How it asks the web page for the password. Sites can't know it, so they can't ask for it. */ val realm = random()
    private val sockets = http.newBuilder().dispatcher(Dispatcher().apply { maxRequests = 200; maxRequestsPerHost = 200 }).readTimeout(0, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).pingInterval(25, TimeUnit.SECONDS).build()
    private val open = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Socket, Boolean>()))
    private val door by lazy {
        ServerSocket(0, 64, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))).also { s -> thread(isDaemon = true, name = "through") { while (true) { val c = try { s.accept() } catch (_: IOException) { break }; thread(isDaemon = true, name = "through a site") { serve(c) } } } }
    }
    private val login get() = "Basic " + Base64.encode("$NAME:$password".toByteArray())
    /** For the web page, when it's asked with [realm]. */
    val signIn get() = NAME to password
    val isOn get() = on()

    /** A client that goes the way you chose. Names of sites aren't looked up here then either. */
    fun wrap(http: OkHttpClient, /** To try it before it's turned on. */ always: Boolean = false): OkHttpClient = http.newBuilder().socketFactory(Sockets(always)).proxySelector(selector(always) { Proxy.NO_PROXY })
        .dns { host -> if (always || on()) listOf(InetAddress.getByAddress(host, NOWHERE)) else Dns.SYSTEM.lookup(host) }.build()

    /** Extensions that don't use the app's own client end up at the door without the password, rather than at the site. */
    fun guard() { ProxySelector.setDefault(selector { Proxy(Proxy.Type.HTTP, InetSocketAddress(door.inetAddress, door.localPort)) }) }
    private fun selector(always: Boolean = false, there: () -> Proxy) = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = if (always || on()) listOf(there()) else system?.select(uri) ?: listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, sa: SocketAddress?, e: IOException?) { if (!on()) system?.connectFailed(uri, sa, e) }
    }

    /** Makes web pages in the app go the same way. */
    suspend fun ready() { val o = on(); if (!web(if (o) withContext(Dispatchers.IO) { door.localPort } else null) && o) throw IOException("Update Android System WebView first, as the one you have can't go through your server") }
    /** After it was turned on or off: nothing goes on the old way. */
    suspend fun changed() { synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }; ready() }

    /** Whether the server can do this at all. */
    suspend fun test() = withContext(Dispatchers.IO) {
        val there = CompletableFuture<Unit>()
        val s = sockets.newWebSocket(ask(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { there.complete(Unit) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { there.completeExceptionally(why(response)) }
        })
        try { there.await(20_000) } finally { s.close(1000, null) }
    }

    private fun ask(): Request { val (server, token) = account() ?: throw IOException("Sign in to your server first, or turn off “Through your server”"); return Request.Builder().url("$server/api/books/tunnel").header("Authorization", "Bearer $token").build() }
    private fun why(r: Response?) = IOException(when (r?.code) { 404 -> "Update your server first: it can't do this yet"; 401 -> "Your server signed this phone out"; else -> "Your server can't be reached, so nothing was loaded" })

    /** What's behind the door. */
    private fun serve(c: Socket) {
        try {
            c.use {
                c.tcpNoDelay = true; c.soTimeout = 30_000; val from = BufferedInputStream(c.getInputStream(), 16 * 1024)
                val head = head(from) ?: return; val lines = head.split("\r\n"); val (method, target) = lines[0].split(' ').also { if (it.size < 3) return }
                fun answer(code: String, more: String = "") = c.getOutputStream().write("HTTP/1.1 $code\r\n${more}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                if (lines.none { it.startsWith("Proxy-Authorization:", true) && it.substringAfter(':').trim() == login }) return answer("407 Password needed", "Proxy-Authenticate: Basic realm=\"$realm\"\r\n")
                val connects = method == "CONNECT"; val to = if (connects) URI("tcp://$target") else URI(target)
                val host = to.host?.trim('[', ']') ?: return answer("400 Bad request"); val port = if (to.port > 0) to.port else 80
                // Without encryption the request itself comes here, and it goes on as if there were no proxy.
                val first = if (connects) null else (listOf("$method ${to.rawPath.orEmpty().ifEmpty { "/" }}${to.rawQuery?.let { "?$it" }.orEmpty()} HTTP/1.1") + lines.drop(1).filter { l -> l.isNotEmpty() && !l.startsWith("Proxy-", true) && !l.startsWith("Connection:", true) } + "Connection: close" + "" + "").joinToString("\r\n").toByteArray()
                val there = CompletableFuture<Unit>(); val out = c.getOutputStream()
                val s = try { sockets.newWebSocket(ask(), object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(json.encodeToString(Wanted.serializer(), Wanted(host, port))) }
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        val e = runCatching { json.decodeFromString(Said.serializer(), text).error }.getOrDefault("Your server gave a strange answer")
                        if (e != null) { there.completeExceptionally(IOException(e)); return }
                        try { if (connects) out.write("HTTP/1.1 200 OK\r\n\r\n".toByteArray()); there.complete(Unit) } catch (x: IOException) { there.completeExceptionally(x) }
                    }
                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) { try { bytes.write(out) } catch (_: IOException) { webSocket.cancel() } }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); end(IOException("Your server ended the connection")) }
                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = end(why(response))
                    private fun end(e: IOException) { if (!there.completeExceptionally(e) && !there.isCompletedExceptionally) runCatching { c.close() } }
                }) } catch (e: IOException) { return answer("502 ${e.message}") }
                try {
                    try { there.await(25_000) } catch (e: IOException) { return answer("502 ${e.message.orEmpty().replace(Regex("[\r\n]"), " ")}") }
                    // How long a quiet connection may stay is up to whoever uses it, and to the server.
                    c.soTimeout = 0; first?.let { s.send(it.toByteString()) }
                    val room = ByteArray(16 * 1024)
                    while (true) { val n = from.read(room); if (n < 0) break; while (s.queueSize() > 512 * 1024) Thread.sleep(5); if (!s.send(room.toByteString(0, n))) break }
                    s.close(1000, null)
                } catch (e: IOException) { s.cancel() }
            }
        } catch (_: IOException) { } catch (_: IllegalArgumentException) { } catch (_: java.net.URISyntaxException) { }
    }

    private inner class Sockets(private val always: Boolean) : SocketFactory() {
        override fun createSocket(): Socket = Way(always).also { open += it }
        override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
    }
    /** Decides where it goes when it's used, not before. */
    private inner class Way(private val always: Boolean) : Socket() {
        override fun connect(endpoint: SocketAddress, timeout: Int) {
            if (!always && !on()) return super.connect(endpoint, timeout)
            val to = endpoint as InetSocketAddress; super.connect(InetSocketAddress(door.inetAddress, door.localPort), timeout)
            val name = to.hostString.let { if (':' in it) "[$it]" else it }
            soTimeout = 30_000; getOutputStream().write("CONNECT $name:${to.port} HTTP/1.1\r\nHost: $name:${to.port}\r\nProxy-Authorization: $login\r\n\r\n".toByteArray())
            val said = head(getInputStream())?.lineSequence()?.first() ?: throw IOException("Your server can't be reached, so nothing was loaded")
            if (said.split(' ').getOrNull(1) != "200") { close(); throw IOException(said.split(' ', limit = 3).last()) }
            soTimeout = 0
        }
    }

    companion object {
        private const val NAME = "mbbooks"
        private val json = Json { ignoreUnknownKeys = true }
        /** Kept for examples, so nobody is there. */
        private val NOWHERE = byteArrayOf(192.toByte(), 0, 2, 1)
        /** As it was before the app changed it. */
        val system: ProxySelector? by lazy { ProxySelector.getDefault() }
        private fun random() = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** Up to the empty line, and not a byte more. */
        private fun head(from: InputStream): String? {
            val b = StringBuilder(); while (true) { val c = from.read(); if (c < 0 || b.length > 64 * 1024) return null; b.append(c.toChar()); if (c == '\n'.code && b.endsWith("\r\n\r\n")) return b.toString() }
        }
        private fun CompletableFuture<Unit>.await(ms: Long) { try { get(ms, TimeUnit.MILLISECONDS) } catch (e: ExecutionException) { throw e.cause as? IOException ?: IOException(e.cause) } catch (_: TimeoutException) { throw IOException("Your server took too long to answer") } }

        private var set = false
        /** False when the phone's web pages can't use a proxy. */
        private suspend fun webViews(port: Int?): Boolean = withContext(Dispatchers.Main) {
            if (port == null && !set) return@withContext true
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return@withContext false
            val main = Handler(Looper.getMainLooper())
            suspendCancellableCoroutine { k ->
                val done = Runnable { if (k.isActive) k.resume(true) }
                // Also what's on the phone itself, which it would leave out by itself.
                if (port != null) { set = true; ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule("http://127.0.0.1:$port").removeImplicitRules().build(), { main.post(it) }, done) }
                else { set = false; ProxyController.getInstance().clearProxyOverride({ main.post(it) }, done) }
            }
        }
    }
}
