package app.materialbox.books

import android.app.Application
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Copy
import app.materialbox.books.data.AudioProbe
import app.materialbox.books.data.BestCopy
import app.materialbox.books.data.Fetching
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Library
import app.materialbox.books.data.Reads
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.TorBox
import app.materialbox.books.data.Way
import app.materialbox.books.details.Named
import app.materialbox.books.details.Print
import app.materialbox.books.details.Tome
import app.materialbox.books.details.Work
import app.materialbox.books.details.Works
import app.materialbox.books.details.at
import app.materialbox.books.details.numberOf
import app.materialbox.books.details.print
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.books.text.Comic
import app.materialbox.books.ui.spreads
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class WorksTest {
    private val asked = CopyOnWriteArrayList<String>(); @Volatile private var busy = false; private val pack by lazy { Told.cbz().readBytes() }; @Volatile private var files = ""
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = x.requestURI.path; asked += at; val sent = x.requestBody.readBytes().decodeToString()
            val body = when {
                at == "/ani" -> Told.anilist(sent, home).toByteArray(); at.startsWith("/rn/") -> Told.ranobe(at.removePrefix("/rn/")).toByteArray()
                at == "/repo.json" -> """{"extensions":[{"id":"s","name":"Shelf","version":"1","contentTypes":["ebook"],"scriptUrl":"/s.js"}]}""".toByteArray()
                at == "/s.js" -> """__cinderExport = { id: "s", resolve(i) { return i.id == "magnet" ? { debridLink: "magnet:?xt=urn:btih:00" } : { url: "$home/" + i.id }; }, search() { return []; } }""".toByteArray()
                at == "/torrents/createtorrent" -> """{"success":true,"data":{"torrent_id":7}}""".toByteArray()
                at == "/torrents/mylist" -> """{"success":true,"data":{"id":7,"cached":true,"files":[$files]}}""".toByteArray()
                at == "/torrents/requestdl" -> """{"success":true,"data":"$home/book.cbz"}""".toByteArray()
                at == "/book.cbz" -> pack; at == "/set.zip" -> Books.zip("Lantern Street v01.cbz" to Told.cbz(3, null).readBytes(), "Lantern Street v02.cbz" to pack).readBytes()
                at == "/old.cbr" -> "Rar!\u001a\u0007\u0000xxxxxxxx".toByteArray(Charsets.ISO_8859_1); else -> ByteArray(0)
            }
            if (busy && at == "/ani") { x.responseHeaders.add("Retry-After", "30"); x.sendResponseHeaders(429, -1); x.close(); return@createContext }
            if (body.isEmpty()) { x.sendResponseHeaders(404, -1); x.close(); return@createContext }
            x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        executor = java.util.concurrent.Executors.newCachedThreadPool(); start()
    }
    private val home: String get() = "http://127.0.0.1:${server.address.port}"
    private val http = OkHttpClient(); private val dir = Files.createTempDirectory("works").toFile(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); private var clock = 1_000_000_000_000L
    private val works = Works(http, "$home/ani", "$home/rn", "$home/p"); private val library = Library(dir, scope); private val reads = Reads(dir, works, library, scope) { clock }
    private val addons = Addons(dir, http); private val fetching = Fetching(library, addons, TorBox(http, home) { "t" }, http, AudioProbe { null }, scope, number = reads::number)
    @Before fun graphics() { android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.IntBuffer.allocate(1)) }
    @After fun stop() { scope.cancel(); server.stop(0) }

    private val lantern = Work("manga|al:100", Print.MANGA, "Lantern Street", "Lantern Street no Uta", "Ren Hoshino", volumes = 4)

    @Test fun namesOfVolumes() {
        fun n(t: String) = Named.of(t).let { listOf(it.series, it.number, it.to, it.part, it.chapter) }
        assertEquals(listOf("Lantern Street", 3.0, null, null, false), n("Lantern Street v03 (2019) (Digital) [Group].cbz")); assertEquals(listOf("Lantern Street", 3.0, null, null, false), n("x/y/Lantern_Street_-_Vol._3.cbz"))
        assertEquals(listOf("Lantern Street", 1.0, 12.0, null, false), n("Lantern Street v01-12 (2019)")); assertEquals(listOf("Lantern Street", 1.0, 12.0, null, false), n("Lantern Street (Vol. 1-12)".replace("(", "").replace(")", "")))
        assertEquals(listOf("The Tide Mage", 1.0, null, 2, false), n("The Tide Mage: Part 2 Volume 1")); assertEquals(listOf("Lantern Street", 10.5, null, null, false), n("Lantern Street Volume 10.5"))
        assertEquals(listOf("Lantern Street", null, null, null, true), n("Lantern Street c012.cbz")); assertEquals(listOf("Lantern Street", 2.0, null, null, false), n("Lantern Street v02 c008.cbz"))
        assertEquals(listOf("Lantern Street", 7.0, null, null, false), n("Lantern Street 7.cbz")); assertEquals(listOf("Seven Rivers", null, null, null, false), n("Seven Rivers (2019).cbz")); assertEquals(null, Named.of("Lantern Street 2019").number)
    }

    @Test fun volumesOfASeries() {
        val i = lantern.info(3.0); assertEquals("Lantern Street, Vol. 3", i.title); assertEquals("manga|al:100|3", i.key); assertEquals("manga|al:100", i.workId); assertEquals(3.0, i.volume!!, 0.0); assertEquals(Print.MANGA, i.print)
        assertEquals("Lantern Street, Vol. 1.5" to "manga|al:100|1.5", i.at(1.5).let { it.title to it.key })
        val parts = lantern.copy(tomes = listOf(Tome(1.0, "The Tide Mage Part 1 Volume 1"), Tome(2.0, "The Tide Mage Part 1 Volume 2"), Tome(3.0, "The Tide Mage Part 2 Volume 1")))
        assertEquals(3.0, parts.numberOf(Named.of("The Tide Mage - Part 2 Vol 1.epub"))!!, 0.0); assertEquals(2.0, lantern.numberOf(Named.of("Lantern Street 2"))!!, 0.0)
    }

    @Test fun looksThemUp() = runBlocking {
        val w = works.search(Print.MANGA, "lantern").single(); assertEquals(listOf("manga|al:100", "Lantern Street", "Ren Hoshino", 4, false, "JP", 8.8), listOf(w.id, w.title, w.author, w.volumes, w.running, w.from, w.rating)); assertTrue(w.about!!.contains("day.\n\nOne night"))
        val (now, all) = works.front(Print.NOVEL); assertEquals(3, now.size); assertEquals(now.last().id, all.first().id); assertEquals("novel|al:200", now.first().id)
        // One that AniList told about gets the volumes RanobeDB knows.
        val n = works.whole(now.first()); assertEquals("novel|rn:9" to 200, n.id to n.anilist); assertEquals("Aki Mori", n.author); assertEquals(listOf(1.0, 2.0, 3.0, 4.0), n.tomes.map { it.number }); assertEquals("The Tide Mage Part 1 Volume 1", n.tomes[0].title); assertEquals("2016-03-01", n.tomes[0].out); assertFalse(n.tomes[3].english)
        assertTrue(n.about!!, n.about!!.endsWith("[From A Press]") || "https" !in n.about!!); assertTrue(n.running)
        val found = works.search(Print.NOVEL, "tide"); assertEquals("$home/p/5.jpg" to null, found[0].cover to found[1].cover)
        // Asked for a break, it doesn't ask again until that's over.
        busy = true; val before = asked.count { it == "/ani" }; repeat(3) { runCatching { works.search(Print.MANGA, "salt") }.let { assertTrue("break" in it.exceptionOrNull()!!.message!!) } }; assertEquals(before + 1, asked.count { it == "/ani" })
    }

    @Test fun pagesInOrder() {
        Comic(Told.cbz(12)).use { c -> assertEquals((1..12).map { "ch1/page $it.png" }, c.pages.map { it.name }); assertTrue(c.pages[5].wide); assertEquals(840, c.picture(5, 100, 100).single().width.let { if (it < 300) 840 else 0 }) }
        // A long strip comes in pieces that a phone can draw.
        Comic(Books.zip("1.png" to Told.page(1, 80, 9_000, plain = true))).use { c -> val p = c.picture(0, 1080, 1); assertTrue(p.size > 2); assertEquals(9_000, p.sumOf { it.height }); assertTrue(p.all { it.height <= 4096 && it.width == 80 }) }
        val pages = Comic(Told.cbz(9)).use { it.pages }; assertEquals(listOf(0..0, 1..2, 3..4, 5..5, 6..7, 8..8), spreads(pages, true)); assertEquals(9, spreads(pages, false).size)
        assertEquals(Comic.About("Lantern Street", 2.0, "Ren Hoshino"), Comic.about(Books.zip("ComicInfo.xml" to "<ComicInfo><Series>Lantern Street</Series><Volume>2</Volume><Writer>Ren Hoshino, A Friend</Writer></ComicInfo>")))
    }

    private fun copy(id: String, title: String = "Lantern Street v02", format: String? = "cbz", audio: Boolean = false) = Copy("s", "Shelf", id, title, null, null, null, format, null, audio, JsonObject(mapOf("id" to JsonPrimitive(id))))
    private suspend fun get(id: String, n: Double = 2.0): String? {
        if (addons.load().books.isEmpty()) addons.browse(home).let { (r, a) -> addons.install(r.url, a.single()) }
        val f = reads.add(lantern); val b = library.add(f.work.info(n)); fetching.get(b, copy(id)); return withTimeout(20_000) { fetching.state.first { s -> s.values.none { it.busy } } }[fetching.key(b.id, false)]?.problem
    }

    @Test fun getsAVolume() = runBlocking {
        assertNull(get("book.cbz")); val b = library.load().single(); assertEquals(9, b.comic!!.pages); assertEquals(9, b.readOf); assertTrue(File(java.net.URI(b.ownCover!!)).length() > 100); assertTrue(library.file(b.id, false, "book.cbz").exists()); assertTrue(b.here)
        library.read(b.id, 4); assertEquals(ShelfKind.READING, library.load().single().shelf); library.read(b.id, 7, 8); assertEquals(ShelfKind.FINISHED, library.load().single().shelf)
        assertTrue("CBR" in get("old.cbr")!!); assertNotNull("What was there stays", library.load().single().comic)
        library.removeFiles(b.id, false); assertEquals(7 to 9, library.load().single().let { it.readTo to it.textLength })
        // The right one from a file with several.
        assertNull(get("set.zip", 1.0)); assertEquals(3, library.book("manga|al:100|1")!!.comic!!.pages); assertTrue("none is clearly" in get("set.zip", 4.0)!!)
    }

    @Test fun aWholeSeriesThroughTorBox() = runBlocking {
        files = listOf("LS/Lantern Street v10.cbz", "LS/Lantern Street v02.cbz", "LS/Lantern Street v01.epub", "LS/Lantern Street v01.cbz", "LS/cover.jpg").mapIndexed { i, n -> """{"id":$i,"name":"$n","size":${100 + i}}""" }.joinToString(",")
        assertNull(get("magnet")); val (key, f) = fetching.state.value.entries.single(); assertEquals(listOf(1.0, 2.0, 10.0), f.volumes.map { it.of }); assertTrue(f.volumes[0].files.single().name.endsWith(".cbz"))
        fetching.choose(key, f.volumes.take(2)) { _, _ -> error("Nobody has to look these up") }; withTimeout(20_000) { fetching.state.first { it.isEmpty() } }
        assertEquals(mapOf("manga|al:100|2" to 9, "manga|al:100|1" to 9), library.load().associate { it.id to it.comic!!.pages })
    }

    @Test fun filesOfYourOwn() = runBlocking {
        val work = Files.createTempDirectory("in").toFile(); fun put(n: String, b: ByteArray) = n to File(work, n).apply { writeBytes(b) }
        val b = fetching.import(listOf(put("Lantern Street v02.cbz", pack), put("Lantern Street v03.cbz", pack)), null, reads::place) { _, _ -> null }
        assertEquals("manga|al:100|2", b.id); assertEquals(2, library.load().size); assertEquals("Ren Hoshino", reads.load().single().work.author)
        fetching.import(listOf(put("set.zip", Books.zip("Harbour Cats v1.cbz" to pack, "Harbour Cats v2.cbz" to pack).readBytes())), Print.MANGA, reads::place) { _, _ -> null }
        assertEquals(listOf(1.0, 2.0), library.load().filter { it.info.workId == "manga|my:harbour cats" }.map { it.info.volume })
        val n = fetching.import(listOf(put("The Tide Mage Part 2 Volume 1.epub", Books.simple.readBytes())), Print.NOVEL, reads::place) { _, _ -> null }; assertEquals("novel|rn:9|3", n.id); assertNotNull(n.text)
        // Without choosing the section, a book is a book.
        assertNull(fetching.import(listOf(put("a.epub", Books.simple.readBytes())), null, reads::place) { _, _ -> null }.info.code)
    }

    @Test fun bestCopies() {
        fun s(t: String, format: String? = "cbz", n: Double = 2.0) = BestCopy.score(copy("x", t, format), lantern, n)
        val good = listOf("Lantern Street v02", "Lantern Street v01-04", "Lantern Street"); assertEquals(good, good.shuffled().sortedByDescending { s(it) }); assertTrue(good.all { s(it) > 0 })
        for (t in listOf("Lantern Street v03", "Lantern Street v05-08", "Other Street v02", "Lantern Street c002", "Lantern Street v02 (light novel)".replace("(", "").replace(")", ""))) assertTrue(t, s(t) <= 15 && s(t) < s("Lantern Street") + 1)
        assertTrue(s("Lantern Street v02", "pdf") < 15); assertTrue(s("Lantern Street v02", "cbr") < 15)
    }

    @Test fun whereYouAre() = runBlocking {
        reads.start(); val f = reads.add(lantern.copy(volumes = 2)); fun now() = runBlocking { reads.load().single() }
        suspend fun mine() = library.load()
        assertEquals(1.0, Reads.current(f.work, f, mine())!!, 0.0); library.add(f.work.info(1.0)); library.change("manga|al:100|1") { it.copy(readOf = 10) }
        library.read("manga|al:100|1", 3); withTimeout(5_000) { reads.kept.first { it!!.works.single().shelf == ShelfKind.READING } }; assertEquals(1.0, Reads.current(f.work, now(), mine())!!, 0.0)
        reads.seen(f.work, 1.0, true); assertEquals(2.0, Reads.current(f.work, now(), mine())!!, 0.0); assertEquals(2.0, Reads.next(library.book("manga|al:100|1")!!, reads.load(), mine())!!.series.number!!, 0.0)
        reads.seen(f.work, 2.0, true); assertEquals(ShelfKind.FINISHED, now().shelf); assertNull(Reads.current(f.work, now(), mine())); assertEquals(2, mine().size)
        reads.seen(f.work, 1.0, false); assertEquals(ShelfKind.WANT, now().shelf); assertEquals(1.0, Reads.current(f.work, now(), mine())!!, 0.0)
        // Nobody counted this one: there's always one more to choose.
        val open = lantern.copy(id = "manga|al:101", volumes = null, running = true, anilist = 101); val g = reads.add(open); reads.most(open.id, 24); assertEquals(25, Reads.count(open, reads.load().last(), emptyList())); assertEquals(1, Reads.count(open, g, emptyList()))
        assertEquals(Way.RIGHT, Followed(open.copy(from = "JP")).turns); assertEquals(Way.STRIP, Followed(open.copy(from = "KR")).turns)
        reads.remove(lantern.id); assertTrue(mine().isEmpty()); assertEquals(1, reads.load().size)
    }
}
