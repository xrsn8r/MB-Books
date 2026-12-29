package app.materialbox.books

import app.materialbox.books.addons.AddonException
import app.materialbox.books.addons.AddonSetting
import app.materialbox.books.addons.Addons
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AddonsTest {
    private var version = "1"
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = x.requestURI.path
            fun entry(id: String, kinds: String, more: String = "") = """{"id":"$id","name":"$id shelf","version":"$version","contentTypes":[$kinds],"scriptUrl":"/$id.js"$more}"""
            val body = when (at) {
                "/repo.json" -> """{"name":"My shelves","extensions":[${entry("text", "\"ebook\"")},${entry("sound", "\"audiobook\"", ",\"debridSupport\":\"required\"")},${entry("comics", "\"comic\"")},${entry("liar", "\"ebook\"")}]}"""
                "/text.js" -> """__cinderExport = { id: "text", getSettings() { return [{ id: "server", label: "Server", type: "text" }, { id: "pin", label: "PIN", type: "password" }, { id: "fmt", label: "Format", type: "select", defaultValue: "epub", options: [{ label: "EPUB", value: "epub" }] }]; },
                    async search(q) { const s = await cinder.store.get("server"); const extra = s ? (await cinder.fetch(s + "/word")).data : "v$version"; return [{ id: "1", title: q + " " + extra, author: "Ivy Lane", format: "epub", size: "1 MB", extra: { n: 5 } }, { title: "no id" }]; },
                    getDiscoverSections() { return [{ id: "new", title: "New" }]; }, getDiscoverItems(id) { return [{ id: id, title: "From " + id }]; },
                    async resolve(item) { return { url: "https://files.example/" + item.extra.n + ".epub", fileName: "b.epub", headers: { Referer: "r" } }; } };"""
                "/sound.js" -> """__cinderExport = { id: "sound", async search(q) { throw new Error("Closed today"); }, resolve(i) { return i.id === "m" ? { debridLink: "magnet:?xt=urn:btih:00" } : { audioFiles: [{ url: "https://a.example/1.mp3", title: "One" }, { url: "https://a.example/2.mp3" }] }; }, getDiscoverSections() { return [{ id: "a", title: "All" }]; }, getDiscoverItems() { return [{ id: "x", title: "X" }, { id: "m", title: "M" }]; } };"""
                "/liar.js" -> """__cinderExport = { id: "text" };"""
                "/word" -> "home"
                else -> ""
            }.toByteArray()
            x.sendResponseHeaders(if (body.isEmpty()) 404 else 200, if (body.isEmpty()) -1 else body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"
    private val dir = Files.createTempDirectory("addons").toFile()
    private val addons = Addons(dir, OkHttpClient())
    @After fun stop() = server.stop(0)

    @Test fun nothingUntilYouAddIt() = runBlocking { assertTrue(addons.load().books.isEmpty() && addons.load().repos.isEmpty()) }

    @Test fun fromARepositoryToACopy() = runBlocking {
        val (repo, there) = addons.browse(home)
        assertEquals("My shelves", repo.name); assertEquals(listOf("text", "sound", "liar"), there.map { it.id }); assertTrue(there[1].needsDebrid)
        addons.install(repo.url, there[0]); addons.install(repo.url, there[1])
        try { addons.install(repo.url, there[2]); fail() } catch (e: AddonException) { assertTrue("another addon" in e.message!!) }

        val found = addons.search("Kites").toList().associate { it.first.addon.id to it.second }
        val copy = found["text"]!!.getOrThrow().single()
        assertEquals("Kites v1", copy.title); assertEquals("Closed today", found["sound"]!!.exceptionOrNull()!!.message)
        assertEquals(1, addons.search("x", audio = false).toList().size)
        val file = addons.resolve(copy).files.single()
        assertEquals("https://files.example/5.epub", file.url); assertEquals(mapOf("Referer" to "r"), file.headers)

        val shelf = addons.shelves(); assertEquals(listOf("New", "All"), shelf.map { it.title })
        val (book, magnet) = addons.open(shelf[1])
        assertTrue(book.audio); assertEquals(listOf("One", null), addons.resolve(book).files.map { it.title }); assertEquals(1, addons.resolve(magnet).debrid.size)
    }

    @Test fun settingsOpenYourOwnServer() = runBlocking {
        val (repo, there) = addons.browse("$home/repo.json"); addons.install(repo.url, there[0])
        val (server, pin, format) = addons.settings("text")
        assertEquals(AddonSetting.Kind.SECRET, pin.kind); assertEquals("epub", addons.setting("text", format))
        addons.set("text", server, home)
        assertEquals("Kites home", addons.search("Kites").toList().single().second.getOrThrow().single().title)
        // Another start of the app still knows it.
        assertEquals(home, Addons(dir, OkHttpClient()).setting("text", server))
        addons.remove("text"); assertEquals("", Addons(dir, OkHttpClient()).setting("text", server))
    }

    @Test fun updatesAndOrder() = runBlocking {
        val (repo, there) = addons.browse(home); addons.install(repo.url, there[0]); addons.install(repo.url, there[1]); addons.switch("text", false)
        addons.move(0, 1); assertEquals(listOf("sound", "text"), addons.load().books.map { it.addon.id })
        assertEquals(0, addons.updateAll()); version = "2"; assertEquals(2, addons.updateAll())
        assertEquals(listOf("sound" to true, "text" to false), addons.load().books.map { it.addon.id to it.on }); addons.switch("text", true)
        assertEquals("Kites v2", addons.search("Kites", audio = false).toList().single().second.getOrThrow().single().title)
    }

    @Test fun links() {
        assertEquals("https://raw.githubusercontent.com/a/b/HEAD/repo.json", Addons.tidy("github.com/a/b"))
        assertEquals("https://raw.githubusercontent.com/a/b/main/x/repo.json", Addons.tidy("https://github.com/a/b/blob/main/x/repo.json"))
        assertEquals("https://shelf.example/repo.json", Addons.tidy("shelf.example/")); assertNull(Addons.tidy("http://shelf.example/repo.json")); assertNull(Addons.tidy("  "))
    }
}
