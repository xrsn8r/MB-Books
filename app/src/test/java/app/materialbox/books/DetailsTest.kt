package app.materialbox.books

import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Details
import app.materialbox.books.details.Source
import app.materialbox.books.details.bookKey
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsTest {
    private val asked = ArrayList<String>()
    private var appleCode = 200
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = x.requestURI.path; synchronized(asked) { asked += x.requestURI.toString() }
            val (code, body) = when {
                at.startsWith("/books") -> 200 to """{"items":[{"volumeInfo":{"title":"Night Ferry","authors":["Ivy Lane"],"publishedDate":"2011-04","description":"<p>One.</p><p>Two <b>bold</b></p>","averageRating":4.5,"ratingsCount":12,"imageLinks":{"thumbnail":"http://b.example/c?zoom=1&edge=curl"}}}]}"""
                at.startsWith("/search.json") -> 200 to """{"docs":[{"title":"The Night Ferry: A Novel","author_name":["I. Lane"],"first_publish_year":1998,"cover_i":7,"ratings_average":3.1,"number_of_pages_median":210},{"title":"Ferry Tales","author_name":["Moss"]}]}"""
                else -> appleCode to """{"results":[{"collectionName":"Night Ferry (Unabridged)","artistName":"Ivy Lane","artworkUrl100":"https://a.example/100x100bb.jpg","previewUrl":"https://a.example/p.m4a","primaryGenreName":"Fiction"}]}"""
            }
            x.sendResponseHeaders(code, body.toByteArray().size.toLong()); x.responseBody.use { it.write(body.toByteArray()) }
        }
        start()
    }
    private var clock = 1_000_000L
    private val home = "http://127.0.0.1:${server.address.port}"
    private val details = Details(OkHttpClient(), home, home, home, "https://covers.example") { clock }
    @After fun stop() = server.stop(0)

    @Test fun putsThreeSourcesTogether() = runBlocking {
        details.key = "k"
        val all = details.search("night ferry"); val b = all.first()
        assertEquals(2, all.size)
        assertEquals(BookInfo("Night Ferry", "Ivy Lane", 1998, "One.\n\nTwo bold", "https://b.example/c?zoom=2", "https://a.example/600x600bb.jpg", 4.5, 12, Source.GOOGLE, 210, "Fiction"), b)
        assertEquals(b, details.find("Night Ferry (Unabridged)", "Ivy Lane")); assertNull(details.find("Night Ferry", "Somebody Else"))
    }

    @Test fun yourOrderDecides() = runBlocking {
        details.key = "k"; details.order = listOf(Source.OPEN, Source.GOOGLE, Source.APPLE)
        val b = details.search("night ferry").first()
        assertEquals("https://covers.example/b/id/7-L.jpg", b.cover); assertEquals(Source.OPEN, b.rated)
    }

    @Test fun worksWithoutAKey() = runBlocking {
        val b = details.search("night ferry").first()
        assertEquals(Source.OPEN, b.rated); assertTrue(asked.none { "/books/" in it })
        // A key added later counts at once, though the others' answers are remembered.
        val before = asked.size; details.key = "k"
        assertEquals(Source.GOOGLE, details.search("Night  ferry").first().rated); assertEquals(before + 1, asked.size)
    }

    /** The background waits 15 seconds between two questions; somebody who searches meanwhile doesn't. */
    @Test fun searchesDontWaitForTheBackground() = runBlocking {
        details.search("one", quiet = true); val slow = launch(Dispatchers.Default) { details.search("two", quiet = true) }; delay(300); val from = System.nanoTime()
        details.search("three"); assertTrue(System.nanoTime() - from < 2_500_000_000); assertTrue(slow.isActive); slow.cancel()
    }

    @Test fun appleGetsABreak() = runBlocking {
        appleCode = 403
        assertEquals("https://covers.example/b/id/7-L.jpg", details.search("night ferry").first().cover)
        appleCode = 200; clock += Details.APPLE_PAUSE_MS
        details.search("another"); assertEquals(1, asked.count { "term=" in it })
        clock += Details.APPLE_BREAK_MS
        details.search("a third"); assertEquals(2, asked.count { "term=" in it })
    }

    @Test fun knowsTheSameBook() {
        assertEquals(bookKey("The Café (Unabridged)", "Zoë Lane"), bookKey("Cafe: A Novel", "Z. Lane"))
        assertEquals("night ferry/lane", bookKey("Night Ferry", "Ivy Lane, Moss"))
        assertTrue(bookKey("Night Ferry", "Ivy Lane") != bookKey("Night Ferry", "Moss"))
    }
}
