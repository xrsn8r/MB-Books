package app.materialbox.books

import app.materialbox.books.details.Details
import app.materialbox.books.details.Origin
import app.materialbox.books.details.Origins
import app.materialbox.books.details.Print
import app.materialbox.books.details.SeriesFinder
import app.materialbox.books.details.Works
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginsTest {
    private val asked = CopyOnWriteArrayList<String>(); @Volatile private var works = true
    private fun row(vararg v: Pair<String, String>) = v.joinToString(",", "{", "}") { (k, x) -> """"$k":{"value":"$x"}""" }
    private fun book(id: String, name: String, kind: String, film: String = "Kites") = row("b" to "http://www.wikidata.org/entity/$id", "bLabel" to name, "aLabel" to "Ivy Lane", "kLabel" to kind, "fLabel" to film)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val q = x.requestBody.readBytes().decodeToString().let { if (x.requestURI.path == "/sparql") URLDecoder.decode(it, "UTF-8") else it }
            val body = if (x.requestURI.path == "/sparql") {
                asked += q
                when {
                    "\"tt1\"" in q -> listOf(book("Q1", "Kites", "literary work"), book("Q8", "Some Play", "literary work"))
                    "\"tt2\"" in q -> listOf(book("Q2", "The Harbour", "novel series"))
                    "\"tt3\"" in q -> listOf(book("Q3", "The First Film", "film"))
                    "\"tt4\"" in q -> listOf(book("Q4", "Lantern Street", "manga series"))
                    "\"55\"" in q -> listOf(book("Q5", "Another Story", "novel", "Another Film"), book("Q1", "Kites", "novel"))
                    "wd:Q2" in q -> listOf(row("b" to "b", "bLabel" to "Low Tide", "n" to "2", "aLabel" to "Ivy Lane"), row("b" to "a", "bLabel" to "Night Ferry", "n" to "1", "aLabel" to "Ivy Lane"))
                    else -> emptyList()
                }.joinToString(",", """{"results":{"bindings":[""", "]}}")
            } else if ("ANIME" in q) """{"data":{"Page":{"media":[
                {"title":{"romaji":"Umi no Akari Zoku"},"synonyms":[],"relations":{"edges":[]}},
                {"title":{"romaji":"Umi no Akari","english":"Sea Light"},"synonyms":["Lights at Sea"],"relations":{"edges":[
                    {"relationType":"ADAPTATION","node":{"id":8,"type":"MANGA","format":"MANGA","title":{"english":"Sea Light: The Comic"}}},
                    {"relationType":"SEQUEL","node":{"id":7,"type":"ANIME","title":{"english":"Sea Light 2"}}},
                    {"relationType":"SOURCE","node":{"id":9,"type":"MANGA","format":"NOVEL","title":{"english":"Sea Light"}}}]}}]}}}"""
            else if ("Page" in q) """{"data":{"Page":{"media":[{"id":4,"title":{"english":"Lantern Street"}}]}}}""" else """{"docs":[]}"""
            x.sendResponseHeaders(if (works) 200 else 500, body.toByteArray().size.toLong()); x.responseBody.use { it.write(body.toByteArray()) }
        }
        start()
    }
    private val home = "http://127.0.0.1:${server.address.port}"; private val http = OkHttpClient(); private val details = Details(http, home, home, home, home)
    private val origins = Origins(Works(http, home, home, home), SeriesFinder(http, details, home), details)
    @After fun stop() = server.stop(0)
    private fun item(id: String, type: String = "movie") = """{"id":"$id","type":"$type","title":"Kites"}"""

    @Test fun findsTheBookOfAFilm() = runBlocking {
        assertEquals("The one with its name", "Kites", origins.name("Kites", item("tt1"))); val first = asked.size
        assertEquals("Ivy Lane", (origins.find("Kites", item("tt1")) as Origin.ABook).info.author); assertEquals("Only asked once", first, asked.size)
        assertNull("A remake isn't a book", origins.name("Kites", item("tt3"))); assertNull(origins.name("Kites", item("tt99")))
        assertEquals("A film at TMDB, not the show with its number", "Kites", origins.name("Kites", item("tmdb:55")))
    }

    @Test fun beginsASeriesWithItsFirstBook() = runBlocking {
        assertEquals("The Harbour", origins.name("Harbour Lights", item("tt2", "series"))); assertTrue("Its books aren't needed for the name", asked.none { "wd:Q2" in it })
        assertEquals("Night Ferry", (origins.find("Harbour Lights", item("tt2", "series")) as Origin.ABook).info.title)
    }

    @Test fun findsMangaAndLightNovels() = runBlocking {
        (origins.find("Lantern Street", item("tt4")) as Origin.AWork).work.let { assertEquals("Lantern Street", it.title); assertEquals(Print.MANGA, it.print) }
        (origins.find("Lights at Sea", item("kitsu:12", "anime")) as Origin.AWork).work.let { assertEquals("What it was made from goes first", 9, it.anilist); assertEquals(Print.NOVEL, it.print) }
        assertNull("Only the same name counts", origins.name("Sea", item("kitsu:13", "anime")))
    }

    @Test fun aMissingAnswerIsntRemembered() = runBlocking {
        works = false; assertTrue(runCatching { origins.name("Kites", item("tt1")) }.isFailure)
        works = true; assertEquals("Kites", origins.name("Kites", item("tt1")))
        assertNull("Nothing to go by", origins.name("Kites", null)); assertNull(origins.name("Kites", "not json")); assertNull(origins.name("Kites", item("""tt1\" } DELETE""")))
    }
}
