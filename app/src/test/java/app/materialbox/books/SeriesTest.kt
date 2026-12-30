package app.materialbox.books

import app.materialbox.books.data.Book
import app.materialbox.books.data.Library
import app.materialbox.books.data.SeriesShelf
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.TorBox
import app.materialbox.books.data.Volumes
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Details
import app.materialbox.books.details.InSeries
import app.materialbox.books.details.Series
import app.materialbox.books.details.SeriesBook
import app.materialbox.books.details.SeriesFinder
import app.materialbox.books.details.SeriesTitle
import app.materialbox.books.details.seriesKey
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesTest {
    private val asked = CopyOnWriteArrayList<String>(); @Volatile private var works = true; @Volatile private var docs = ""
    private fun row(vararg v: Pair<String, String>) = v.joinToString(",", "{", "}") { (k, x) -> """"$k":{"type":"literal","value":"$x"}""" }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val sent = URLDecoder.decode(x.requestBody.readBytes().decodeToString(), "UTF-8"); val e = "http://www.wikidata.org/entity/"
            val body = if (x.requestURI.path == "/sparql") {
                asked += sent
                when {
                    "COUNT" in sent -> listOf(row("s" to "${e}Q1", "n" to "9"), row("s" to "${e}Q2", "n" to "3"))
                    "?t ?aLabel" in sent -> listOf(
                        row("t" to "Low Tide", "aLabel" to "Ivy Lane", "s" to "${e}Q2", "sLabel" to "The Small Harbour", "n" to "2"), row("t" to "Low Tide", "aLabel" to "Ivy Lane", "s" to "${e}Q1", "sLabel" to "The Harbour", "n" to "2"),
                        row("t" to "Low Tide", "aLabel" to "Somebody Else", "s" to "${e}Q3", "sLabel" to "Waters", "n" to "8"), row("t" to "Kites", "aLabel" to "Ivy Lane", "s" to "${e}Q4", "sLabel" to "Q4", "n" to "1"))
                    "wd:Q1" in sent -> listOf(row("b" to "a", "bLabel" to "Salt Road", "n" to "3", "aLabel" to "Ivy Lane", "d" to "2099-05-01T00:00:00Z"), row("b" to "b", "bLabel" to "Night Ferry", "n" to "1", "aLabel" to "A Friend"), row("b" to "b", "bLabel" to "Night Ferry", "n" to "1", "aLabel" to "Ivy Lane", "d" to "2001-02-03T00:00:00Z"),
                        row("b" to "c", "bLabel" to "Low Tide", "n" to "2", "aLabel" to "Ivy Lane"), row("b" to "d", "bLabel" to "The World of the Harbour"), row("b" to "e", "bLabel" to "Q99", "n" to "4"))
                    else -> emptyList()
                }.joinToString(",", """{"results":{"bindings":[""", "]}}")
            } else """{"docs":[$docs]}"""
            x.sendResponseHeaders(if (works) 200 else 500, body.toByteArray().size.toLong()); x.responseBody.use { it.write(body.toByteArray()) }
        }
        start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"; private val http = OkHttpClient(); private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir = Files.createTempDirectory("series").toFile(); private val library = Library(dir, scope); private var clock = 1_000_000_000_000L
    private val finder = SeriesFinder(http, Details(http, home, home, home, home), home); private val shelf = SeriesShelf(dir, finder, library, scope) { clock }
    @After fun stop() { scope.cancel(); server.stop(0) }
    private val tide = BookInfo("Low Tide", "Ivy Lane")

    @Test fun titlesThatNameTheirSeries() {
        fun s(t: String) = SeriesTitle.split(t).let { (a, b) -> Triple(a, b?.name, b?.number) }
        assertEquals(Triple("Low Tide", "The Harbour", 2.0), s("Low Tide (The Harbour, Book 2)")); assertEquals(Triple("Low Tide: A Novel", "The Harbour", 2.5), s("Low Tide: A Novel (The Harbour Book 2.5)"))
        assertEquals(Triple("Low Tide", "Harbour", 3.0), s("Low Tide (Harbour #3)")); assertEquals(Triple("Harbour Lights 11: A Tale", "Harbour Lights", 11.0), s("Harbour Lights 11: A Tale: Harbour Lights, Book 11"))
        assertEquals(Triple("Low Tide", "Harbour", 1.0), s("Low Tide: Book One of The Harbour Series"))
        for (t in listOf("Low Tide", "Low Tide: A Novel", "Book 2", "The Harbour, Book 2", "Low Tide (A Memoir)", "Catch 22", "Night Ferry: 3 Stories")) assertEquals(t to null, SeriesTitle.split(t))
        assertEquals(seriesKey("The Harbour Trilogy", "Ivy Lane"), seriesKey("Harbour", "I. Lane"))
    }

    @Test fun findsTheSeriesAndAllOfIt() = runBlocking {
        val found = finder.find(listOf(tide, BookInfo("Kites", "Ivy Lane"), BookInfo("Say \"Sea\" \\", "Ivy Lane")))
        assertEquals("The larger one, of this author, with a name", mapOf(tide.key to InSeries("The Harbour", 2.0, "wd:Q1")), found); assertTrue("\"Say \\\"Sea\\\" \\\\\"@en" in asked.first())
        docs = """{"title":"Night Ferry","author_name":["Ivy Lane"],"cover_i":7}"""
        val all = finder.whole(found.getValue(tide.key), "Ivy Lane")!!; assertEquals(listOf(1.0 to "Night Ferry", 2.0 to "Low Tide", 3.0 to "Salt Road"), all.books.map { it.number to it.info.title })
        assertEquals("$home/b/id/7-L.jpg", all.books[0].info.cover); assertEquals("Ivy Lane", all.books[0].info.author); assertEquals(2001, all.books[0].info.year); assertEquals("2099-05-01", all.books[2].out)
    }

    /** Nobody else knows it, but the titles do. */
    @Test fun putsAListTogetherFromTitles() = runBlocking {
        docs = listOf("Tower 2: A Tale (Tower, Book 2)", "Tower", "Tower 3: A Tale", "An Analysis of Tower", "Tower 4 (Tower, Book 4)").joinToString(",") { """{"title":"$it","author_name":["${if ("Analysis" in it) "Some Body" else "Moss Hill"}"]}""" }
        val b = BookInfo("Tower 2", "Moss Hill"); assertEquals(emptyMap<String, InSeries>(), finder.find(listOf(b))); val s = finder.said(b)!!; assertEquals(InSeries("Tower", 2.0), s)
        assertEquals(listOf(1.0, 2.0, 3.0, 4.0), finder.whole(s, "Moss Hill")!!.books.map { it.number })
        assertEquals("Its own title says it", InSeries("Tower", 9.0), finder.said(BookInfo("Tower 9: The End", "Moss Hill"))); assertNull(finder.said(BookInfo("Area 51", "Moss Hill")))
        docs = """{"title":"Kites","author_name":["Ivy Lane"],"series_name":["Winds"],"series_position":["3"],"series_key":["OL5L"]}"""; assertEquals(InSeries("Winds", 3.0, "ol:OL5L"), finder.said(BookInfo("Kites", "Ivy Lane")))
    }

    @Test fun looksUpTheLibraryOnce() = runBlocking {
        library.add(tide); library.add(BookInfo("Night Ferry", "Ivy Lane")); library.add(BookInfo("Salt Road", "Ivy Lane")); shelf.set("salt road/lane", " My own ", 7.0); works = false
        assertTrue(runCatching { shelf.look() }.isFailure); works = true; shelf.look()
        assertEquals(InSeries("The Harbour", 2.0, "wd:Q1"), library.book(tide.key)!!.series); assertEquals("From the list", 1.0, library.book("night ferry/lane")!!.series!!.number!!, 0.0); assertEquals(InSeries("My own", 7.0, mine = true), library.book("salt road/lane")!!.series)
        val before = asked.size; shelf.look(); assertEquals(before, asked.size)
        // New books come out, and no connection doesn't lose what was there.
        clock += 20 * 86_400_000L; works = false; assertEquals(3, shelf.list(InSeries("Harbour", null), "Ivy Lane")!!.books.size); assertTrue(asked.size > before)
        assertEquals(3.0, shelf.of(BookInfo("Low Tide", "Ivy Lane"))!!.number!! + 1, 0.0)
        shelf.set(tide.key, "", null); assertNull(shelf.of(tide)); assertFalse(library.book(tide.key)!!.series!!.known)
    }

    @Test fun whatComesNext() {
        val today = LocalDate.of(2026, 6, 1); fun info(t: String) = BookInfo(t, "Ivy Lane")
        val list = listOf(1.0 to "One", 1.5 to "Between", 2.0 to "Two", 3.0 to "Three").map { (n, t) -> SeriesBook(info(t), n, if (n == 3.0) "2027-01-01" else null) }
        fun b(t: String, n: Double?, shelf: ShelfKind, opened: Long = 0) = info(t).let { Book(it.key, it, shelf, opened = opened, series = n?.let { x -> InSeries("Harbour", x) }) }
        val kept = SeriesShelf.Kept(lists = mapOf(seriesKey("Harbour", "Ivy Lane") to SeriesShelf.Listed(0, Series("Harbour", list)))); val one = b("One", 1.0, ShelfKind.FINISHED, 5)
        fun next(of: Book, vararg all: Book, k: SeriesShelf.Kept? = kept) = SeriesShelf.next(of, all.toList(), k, today)
        assertEquals("Whole numbers first", "Two", next(one, one)!!.info.title); assertNull(next(one, one)!!.book); assertEquals(2.0, next(one, one)!!.series.number!!, 0.0)
        val two = b("Two", 2.0, ShelfKind.WANT); assertEquals(two, next(one, one, two)!!.book)
        assertEquals("The third isn't out", "Between", next(one, one, two.copy(shelf = ShelfKind.FINISHED))!!.info.title); assertNull(next(two, one, two)); assertNull(next(b("Alone", null, ShelfKind.FINISHED)))
        assertEquals("Without a list, by what's in the library", two, next(one, one, two, k = null)!!.book)
        assertEquals(listOf("Two"), SeriesShelf.nexts(listOf(one, two), kept).map { it.info.title }); assertEquals("In another one already", 0, SeriesShelf.nexts(listOf(one, two.copy(shelf = ShelfKind.READING)), kept).size)
        assertEquals(0, SeriesShelf.nexts(listOf(one), kept.copy(passed = setOf(two.id))).size)
    }

    @Test fun collectionsTellTheirSeries() {
        fun v(vararg names: String) = Volumes.split(names.mapIndexed { i, n -> TorBox.RemoteFile(i.toLong(), n, 900_000_000) }, true, "Ivy Lane")
        assertEquals(listOf("Tide" to 1, "Tide" to 2), v("Tide Books 1-2/Tide 1 - Night Ferry.m4b", "Tide Books 1-2/Tide 2 - Low Water.m4b").map { it.series to it.number })
        assertEquals(listOf("The Harbour", "The Harbour"), v("All/Ivy Lane - The Harbour Book 1 - Night Ferry.m4b", "All/Ivy Lane - The Harbour Book 2 - Low Water.m4b").map { it.series })
        assertEquals(listOf(null, null), v("All/01 Night Ferry.m4b", "All/02 Low Water.m4b").map { it.series })
    }
}
