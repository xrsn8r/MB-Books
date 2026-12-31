package app.materialbox.books

import app.materialbox.books.addons.AddonException
import app.materialbox.books.addons.AddonMemory
import app.materialbox.books.addons.AddonRuntime
import app.materialbox.books.addons.AddonWeb
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AddonRuntimeTest {
    private val asked = ArrayList<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            synchronized(asked) { asked += "${x.requestMethod} ${x.requestURI} ${x.requestHeaders.getFirst("X-Key")} ${x.requestBody.readBytes().decodeToString()}" }
            val body = when (x.requestURI.path) {
                "/shelf" -> """<div class="book"><a href="/b/1">Night  Ferry</a><i>Ivy Lane</i></div><div class="book"><a href="../b/2">Low Tide</a></div>"""
                "/feed" -> """<feed xmlns:dc="x"><entry><title>Kites</title><author><name>Moss</name></author><dc:date>1911</dc:date><link rel="http://opds-spec.org/acquisition" type="application/epub+zip" href="/k.epub"/></entry></feed>"""
                else -> "hello"
            }.toByteArray()
            x.sendResponseHeaders(if (x.requestURI.path == "/gone") 404 else 200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"
    private val kept = HashMap<String, String>()
    private val memory = object : AddonMemory { override fun get(key: String) = kept[key]; override fun set(key: String, value: String?) { if (value == null) kept -= key else kept[key] = value } }
    private fun runtime(vararg own: String) = AddonRuntime(AddonWeb(OkHttpClient(), { own.toSet() }))
    @After fun stop() = server.stop(0)

    private fun value(js: String, runtime: AddonRuntime = runtime("127.0.0.1")) = runBlocking { runtime.call("__cinderExport = { async go(a, b) { $js } };", memory, "go", JsonPrimitive("one"), JsonPrimitive(2)) }

    @Test fun readsAPage() {
        val v = value("""const r = await cinder.fetch("$home/shelf", { headers: { "X-Key": "k" } }); const d = cinder.parseHTML(r.data);
            return { status: r.status, books: d.querySelectorAll(".book").map(b => [cinder.normalizeText(b.querySelector("a").text()), b.querySelector("a").attr("href"), b.querySelector("i")?.text(), b.querySelector("a").attr("nope")]) };""")!!.jsonObject
        assertEquals("200", v["status"].toString())
        assertEquals("""[["Night Ferry","/b/1","Ivy Lane",null],["Low Tide","../b/2",null,null]]""", v["books"].toString())
        assertEquals("GET /shelf k ", asked.single())
    }

    @Test fun readsACatalog() {
        val v = value("""const x = cinder.parseXML((await cinder.fetch("$home/feed")).data); const e = x.querySelector("entry");
            return [e.querySelector("title").text(), e.querySelector("author > name").text(), e.querySelector("dc\\:date").text(), e.querySelectorAll("link[rel*='acquisition']")[0].attr("href"), x.querySelector("nothing"), e.tagName];""")
        assertEquals("""["Kites","Moss","1911","/k.epub",null,"entry"]""", v.toString())
    }

    @Test fun sendsForms() {
        value("""await cinder.fetch("$home/x", { method: "POST", bodyEncoding: "form", body: { q: "a b", n: 1 } }); await cinder.fetch("$home/y", { method: "POST", body: new URLSearchParams({ a: "1&2" }) });""")
        assertEquals(listOf("POST /x null q=a+b&n=1", "POST /y null a=1%262"), asked)
        assertEquals("404", value("""return (await cinder.fetch("$home/gone")).status""").toString())
    }

    @Test fun knowsAddresses() {
        assertEquals("""["https://a.org/x/c.epub?b=1#t","a.org:8080","?q=a+b&p=2","https://a.org/y?z=1","https://a.org","urn:btih:00","caught"]""", value("""
            const u = new URL("https://a.org/s?q=1"); u.searchParams.set("q", "a b"); u.searchParams.append("p", 2);
            let bad = "no"; try { new URL("nope"); } catch (e) { bad = "caught"; }
            return [new URL("../c.epub?b=1#t", "https://a.org/x/y/z").href, new URL("http://A.org:8080/").host, u.search, cinder.resolveUrl("?z=1", "https://a.org/y?q=2"), new URL("https://a.org:443/k").origin, new URL("magnet:?xt=urn:btih:00").searchParams.get("xt"), bad];""").toString())
    }

    @Test fun remembersAndWaits() {
        assertEquals("""[null,{"a":[1]},"aGk=","hi",["late","one",2]]""", value("""
            const before = await cinder.store.get("k") ?? null; await cinder.store.set("k", { a: [1] });
            const late = await new Promise(r => { setTimeout(r, 30, "late"); const c = setTimeout(() => r("never"), 5); clearTimeout(c); });
            return [before, await cinder.store.get("k"), btoa("hi"), atob("aGk="), [late, a, b]];""").toString())
        assertEquals("""{"a":[1]}""", value("""return await cinder.store.get("k")""").toString())
        assertEquals("""{"a":[1]}""", kept["s:k"])
    }

    @Test fun problemsAreSaid() = runBlocking {
        for ((script, message) in listOf("__cinderExport = { go() { throw new Error('No luck') } }" to "No luck", "this is not JavaScript" to "doesn't work", "__cinderExport = { async go() { for (;;) await new Promise(r => setTimeout(r, 5)); } }" to "too long")) {
            try { runtime().call(script, memory, "go", patienceMs = 1500); fail(script) } catch (e: AddonException) { assertTrue(e.message!!, message in e.message!!) }
        }
        assertNull(runtime().call("__cinderExport = {}", memory, "go"))
    }

    @Test fun anEndlessAddonHoldsNobodyUp() = runBlocking {
        val script = "__cinderExport = { go() { for (;;) {} } }"; val began = System.nanoTime()
        // Those of other tests can still be waiting for theirs.
        val others = Thread.getAllStackTraces().keys; fun on() = Thread.getAllStackTraces().keys.any { it.name == "addon" && it !in others }
        try { runtime().call(script, memory, "go", patienceMs = 500); fail() } catch (e: AddonException) { assertTrue(e.message!!, "too long" in e.message!!) }
        // Its thread needs a moment to end. One that went on would still be there at the end, however busy the computer is.
        val end = System.nanoTime() + 20_000_000_000; while (System.nanoTime() < end && on()) Thread.sleep(20)
        assertTrue("It goes on in the background", !on())
        assertTrue((System.nanoTime() - began) / 1e9 < 25)
        assertEquals("fine", value("return 'fine'")!!.jsonPrimitive.content)
    }

    @Test fun staysInside() {
        assertEquals("""["undefined","undefined","undefined","undefined","undefined","undefined"]""", value("return [typeof require, typeof process, typeof fetch, typeof java, typeof __fetch, typeof __store]").toString())
        // The home network is closed until its address is in the addon's settings.
        assertEquals("closed", value("""try { await cinder.fetch("$home/shelf"); return "open"; } catch (e) { return "closed"; }""", runtime())!!.jsonPrimitive.content)
        assertEquals("closed", value("""try { await cinder.fetch("file:///etc/hosts"); return "open"; } catch (e) { return "closed"; }""")!!.jsonPrimitive.content)
        assertEquals("closed", value("""try { await cinder.fetch("${home.replace("127.0.0.1", "localhost")}/shelf"); return "open"; } catch (e) { return "closed"; }""", runtime())!!.jsonPrimitive.content)
        assertTrue(asked.isEmpty())
    }

    @Test fun severalAtOnce() = runBlocking {
        val r = runtime("127.0.0.1")
        val all = (1..6).map { n -> async { r.call("""__cinderExport = { async go(n) { const x = await Promise.all([1, 2, 3].map(i => cinder.fetch("$home/" + n + i))); return x.length + n; } }""", memory, "go", JsonPrimitive(n)) } }.awaitAll()
        assertEquals((4..9).map { "$it" }, all.map { it.toString() }); assertEquals(18, asked.size)
    }
}
