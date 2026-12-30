package app.materialbox.books

import app.materialbox.books.manga.Passes
import app.materialbox.books.manga.Through
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import eu.kanade.tachiyomi.network.interceptor.ChallengeInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ProxySelector
import java.net.Socket
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.encoding.Base64

class ThroughTest {
    private var on = true; private var port: Int? = null; private var token = "secret"
    /** Every connection the server made: what it was asked for. */
    private val reached = Collections.synchronizedList(ArrayList<String>())
    @Volatile private var health = MockResponse(code = 404)
    private var solve: (String) -> MockResponse = { MockResponse(code = 503) }; private val solved = Collections.synchronizedList(ArrayList<String>())
    private val site = MockWebServer().apply { start() }
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath == "/api/health") return health
                if (request.headers["Authorization"] != "Bearer secret") return MockResponse(code = 401)
                return when (request.url.encodedPath) { "/api/books/tunnel" -> MockResponse.Builder().webSocketUpgrade(Carrier()).build(); "/api/books/solve" -> { val b = request.body!!.utf8(); solved += b; solve(b) }; else -> MockResponse(code = 404) }
            }
        }; start()
    }
    /** What the real one does: every name is the test's own site. */
    private inner class Carrier : WebSocketListener() {
        private var to: Socket? = null
        override fun onMessage(webSocket: WebSocket, text: String) {
            reached += text; if ("nowhere" in text) { webSocket.send("""{"error":"There's no site at that address"}"""); return }
            val s = Socket("127.0.0.1", site.port); to = s; webSocket.send("{}")
            thread { runCatching { val b = ByteArray(9_000); while (true) { val n = s.getInputStream().read(b); if (n < 0) break; webSocket.send(b.toByteString(0, n)) } }; webSocket.close(1000, null) }
        }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) { runCatching { bytes.write(to!!.getOutputStream()); to!!.getOutputStream().flush() } }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { runCatching { to?.close() }; webSocket.close(1000, null) }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { runCatching { to?.close() } }
    }
    private val before = ProxySelector.getDefault()
    private val account = { "http://127.0.0.1:${server.port}" to token }
    private val through = Through(OkHttpClient(), { on }, account) { port = it; true }
    private val client = through.wrap(OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build())
    @After fun done() { ProxySelector.setDefault(before); runCatching { server.close() }; site.close() }

    private fun get(url: String, with: OkHttpClient = client) = with.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
    private fun fails(url: String, with: OkHttpClient = client) = assertThrows(IOException::class.java) { get(url, with) }.message.orEmpty()

    @Test fun everythingGoesByTheServer() {
        // There's no such name, so looking it up on the phone would fail.
        site.enqueue(MockResponse(body = "hello")); assertEquals("hello", get("http://harbour.invalid:8080/a?b=c"))
        assertEquals("/a?b=c", site.takeRequest().target); assertEquals(listOf("""{"host":"harbour.invalid","port":8080}"""), reached)
        val much = "lighthouse ".repeat(200_000); site.enqueue(MockResponse(body = much)); assertEquals(much, get("http://harbour.invalid:8080/big"))
        assertEquals("There's no site at that address", fails("http://nowhere.invalid/"))
    }

    @Test fun theServerOnlySeesEncryptedPages() {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("harbour.invalid").build()
        site.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory()); site.enqueue(MockResponse(body = "locked"))
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        assertEquals("locked", get("https://harbour.invalid/", client.newBuilder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build())); assertEquals(listOf("""{"host":"harbour.invalid","port":443}"""), reached)
    }

    @Test fun nothingLoadsWithoutTheServer() {
        // The site can be reached directly here, which is what must not happen.
        val direct = "http://localhost:${site.port}/"; site.enqueue(MockResponse(body = "direct"))
        token = "old"; assertEquals("Your server signed this phone out", fails(direct))
        server.close(); assertEquals("Your server can't be reached, so nothing was loaded", fails(direct)); assertEquals(0, site.requestCount)
        assertThrows(IOException::class.java) { runBlocking { through.test() } }
        on = false; assertEquals("direct", get(direct))
    }

    @Test fun turningItOnEndsWhatWasDirect() = runBlocking {
        on = false; val direct = "http://localhost:${site.port}/"; repeat(3) { site.enqueue(MockResponse(body = "$it")) }
        assertEquals("0", get(direct)); assertTrue(reached.isEmpty()); assertNull(port)
        // The connection from before is still open, and would be used again.
        on = true; through.changed(); assertTrue(port!! > 0); assertEquals("1", get(direct)); assertEquals(1, reached.size)
        on = false; through.changed(); assertNull(port); assertEquals("2", get(direct)); assertEquals(1, reached.size)
    }

    @Test fun onlyThisAppGetsIn() = runBlocking {
        through.ready(); site.enqueue(MockResponse.Builder().body("page").onResponseEnd(mockwebserver3.SocketEffect.ShutdownConnection).build()); site.enqueue(MockResponse(body = "page"))
        fun ask(text: String) = Socket("127.0.0.1", port!!).use { s -> s.soTimeout = 10_000; s.getOutputStream().write(text.toByteArray()); s.getInputStream().readBytes().decodeToString() }
        assertTrue("407" in ask("CONNECT localhost:${site.port} HTTP/1.1\r\n\r\n")); assertTrue("407" in ask("GET http://localhost:${site.port}/ HTTP/1.1\r\nProxy-Authorization: Basic ${Base64.encode("mbbooks:guess".toByteArray())}\r\n\r\n")); assertTrue(reached.isEmpty())
        // As the web page asks, without encryption: what's only meant for the proxy stays here.
        val (name, word) = through.signIn; val r = ask("GET http://harbour.invalid/x?y HTTP/1.1\r\nHost: harbour.invalid\r\nProxy-Authorization: Basic ${Base64.encode("$name:$word".toByteArray())}\r\nProxy-Connection: keep-alive\r\n\r\n")
        assertTrue(r, r.startsWith("HTTP/1.1 200") && r.endsWith("page"))
        site.takeRequest().let { assertEquals("/x?y", it.target); assertTrue(it.headers.none { (k, _) -> k.startsWith("Proxy", true) }); assertEquals("close", it.headers["Connection"]) }
        // An extension with a client of its own.
        val own = "http://localhost:${site.port}/"; through.guard(); val asked = site.requestCount
        val x = runCatching { OkHttpClient().newCall(Request.Builder().url(own).build()).execute().use { it.code } }
        assertTrue("$x", x.isFailure || x.getOrNull() == 407); assertEquals(asked, site.requestCount)
        on = false; assertEquals("page", get(own, OkHttpClient()))
    }

    private class Jar : Passes.Jar, CookieJar {
        val all = HashMap<String, String>()
        override fun get(url: String) = all.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifEmpty { null }
        override fun set(url: String, cookie: String) { val (n, v) = cookie.substringBefore(';').split('=', limit = 2); if (v.isEmpty()) all -= n else all[n] = v }
        override fun keep() {}
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {}
        override fun loadForRequest(url: HttpUrl) = all.map { Cookie.Builder().name(it.key).value(it.value).domain(url.host).build() }
    }
    private var clock = 10_000_000L; private val jar = Jar(); private val dir = Files.createTempDirectory("passes").toFile()
    private val passes = Passes(dir, OkHttpClient(), CoroutineScope(Dispatchers.IO), through, account, jar) { clock }
    private val reader = client.newBuilder().cookieJar(jar).addInterceptor(ChallengeInterceptor(passes)).build()
    /** Lets in who has the pass, but only as the browser that got it. */
    private fun guarded(right: String = "good") { site.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = if ("cf_clearance=$right" in request.headers["Cookie"].orEmpty() && request.headers["User-Agent"] == "Solver/1") MockResponse(body = "inside") else MockResponse.Builder().code(403).addHeader("cf-mitigated", "challenge").body(Buffer().writeUtf8("Just a moment")).build() } }
    private fun pass(url: String) = MockResponse(body = """{"userAgent":"Solver/1","cookies":[{"name":"cf_clearance","value":"good","domain":".harbour.invalid","path":"/","expires":4000000000.5,"secure":true,"httpOnly":true},{"name":"other","value":"x","domain":"elsewhere.invalid"}]}""")

    @Test fun theServerPassesTheCheck() = runBlocking {
        guarded(); solve = ::pass; passes.load(); val url = "http://harbour.invalid/s"
        val at = (1..4).map { thread { assertEquals("inside", get(url, reader)) } }; at.forEach { it.join() }
        assertEquals("One check is enough for all", 1, solved.size); assertTrue(url in solved.single()); assertFalse("Another site's", "other" in jar.all)
        // It's kept, also for the site's other addresses, but not for other sites.
        val later = Passes(dir, OkHttpClient(), CoroutineScope(Dispatchers.IO), through, account, jar) { clock }; later.load()
        assertEquals("Solver/1", later.agent(HttpUrl.Builder().scheme("http").host("img.harbour.invalid").build()))
        assertNull(later.agent(HttpUrl.Builder().scheme("http").host("notharbour.invalid").build()))
        passes.forgetAll(); assertNull(passes.agent(HttpUrl.Builder().scheme("http").host("harbour.invalid").build())); assertTrue(jar.all.isEmpty())
    }

    @Test fun otherwiseTheSiteItselfOpens() = runBlocking {
        passes.load(); val url = "http://harbour.invalid/s?q=1"
        fun asks() = (assertThrows(IOException::class.java) { get(url, reader) } as ChallengeException).page
        // FlareSolverr isn't there: it isn't asked again right away.
        guarded(); assertEquals(url, asks()); assertEquals(url, asks()); assertEquals(1, solved.size)
        // The site doesn't take the pass.
        clock += 11 * 60_000; guarded(right = "another"); solve = ::pass; assertEquals(url, asks()); assertEquals(2, solved.size); assertEquals(url, asks()); assertEquals(2, solved.size)
        // Once, not again and again.
        assertTrue(passes.opens(url)); assertFalse(passes.opens(url)); assertTrue(passes.opens("http://elsewhere.invalid/")); clock += 11 * 60_000; assertTrue(passes.opens(url))
        // Directly, the server's pass would be worth nothing.
        on = false; site.dispatcher.let { guarded() }; val direct = "http://localhost:${site.port}/"
        assertTrue(assertThrows(IOException::class.java) { get(direct, reader) } is ChallengeException); assertEquals(2, solved.size)
    }

    private suspend fun tried(mirror: String) = app.materialbox.books.manga.Trial(OkHttpClient(), through, passes, account, mirror).run().toList().last().mapKeys { it.key.name }

    @Test fun triesEveryPart() = runBlocking {
        // What a site is told depends on who comes: the server, or the phone itself.
        val mirror = "http://localhost:${site.port}/trace"; var own = "198.51.100.7"
        site.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse(body = "fl=1\nip=${if (reached.size > seen) { seen = reached.size; "203.0.113.5" } else own}\nloc=US") }
        health = MockResponse(body = """{"ok":true,"version":"1.22.0"}"""); solve = { MockResponse(body = """{"userAgent":"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Safari/537.36","cookies":[]}""") }
        // Before it's turned on as well.
        on = false; tried(mirror).let { r ->
            assertTrue("$r", r.values.all { it.ok == true }); assertTrue("$r", r["SERVER"]!!.said.startsWith("Version 1.22.0 answers in")); assertEquals("FlareSolverr works, with Chrome 152. It can pass many checks, but not all.", r["CHECKS"]!!.said)
            assertEquals("203.0.113.5, which is your server. Without it, sites would see 198.51.100.7.", r["ADDRESS"]!!.said)
        }
        assertTrue("/trace" in solved.single()); assertTrue("Nothing is kept of it", jar.all.isEmpty())
        own = "203.0.113.5"; solve = { MockResponse(code = 503) }; on = true
        tried(mirror).let { r -> assertEquals(false, r["ADDRESS"]!!.ok); assertNull(r["CHECKS"]!!.ok); assertEquals(true, r["SERVER"]!!.ok) }
        solve = { MockResponse(code = 502) }; assertEquals(false, tried(mirror)["CHECKS"]!!.ok)
        token = "old"; assertEquals("Your server signed this phone out", tried(mirror)["SERVER"]!!.said)
        server.close(); tried(mirror).let { r -> assertTrue("$r", r.values.all { it.ok == false }); assertEquals("Your server can't be reached", r["SERVER"]!!.said) }
    }
    private var seen = 0
}
