package app.materialbox.books

import app.materialbox.books.data.Prefs
import app.materialbox.books.ai.AiModel
import app.materialbox.books.ai.OpenRouter
import app.materialbox.books.ai.Sorter
import app.materialbox.books.data.Volumes
import app.materialbox.books.data.Volume
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Copy
import app.materialbox.books.data.AudioProbe
import app.materialbox.books.data.BestCopy
import app.materialbox.books.data.Fetching
import app.materialbox.books.data.Language
import app.materialbox.books.data.Languages
import app.materialbox.books.data.Library
import app.materialbox.books.data.TorBox
import app.materialbox.books.details.BookInfo
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FetchingTest {
    private val epub = Books.simple.readBytes()
    private fun mp3(n: Int) = "ID3".toByteArray() + ByteArray(300_000) { (it * n).toByte() }
    private val asked = java.util.Collections.synchronizedList(ArrayList<String>())
    @Volatile private var cutOnce = true
    @Volatile private var polls = 0
    @Volatile private var series = false
    @Volatile private var vague = false
    @Volatile private var said = ""
    @Volatile private var busy = 2
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = java.util.concurrent.Executors.newCachedThreadPool()
        createContext("/") { x ->
            val at = x.requestURI.path; val range = x.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt(); asked += "$at $range ${x.requestHeaders.getFirst("Referer")}"
            fun json(d: String) = """{"success":true,"data":$d}""".toByteArray()
            val body = when {
                at == "/repo.json" -> """{"extensions":[{"id":"s","name":"Shelf","version":"1","contentTypes":["ebook","audiobook"],"scriptUrl":"/s.js"}]}""".toByteArray()
                at == "/short.mp3" -> mp3(1); at == "/busy" && busy-- <= 0 -> epub
                at == "/s.js" -> """__cinderExport = { id: "s", resolve(i) { const h = "${"$"}HOME"; return { epub: { url: h + "/b.epub", headers: { Referer: "shelf" } }, page: { url: h + "/page" }, parts: { audioFiles: [{ url: h + "/2.mp3", title: "One" }, { url: h + "/3.mp3", title: "Two" }] }, magnet: { debridLink: "magnet:?xt=urn:btih:00" }, gone: { url: h + "/gone" }, busy: { epub: { url: h + "/busy" } }.epub, short: { url: h + "/short.mp3" } }[i.id]; } };""".replace("\$HOME", home).toByteArray()
                at == "/b.epub" -> epub; at == "/page" -> "<html>Log in".toByteArray()
                at.endsWith(".mp3") -> mp3(at[1].digitToInt())
                at == "/torrents/createtorrent" -> json("""{"torrent_id":7}""")
                at == "/chat/completions" -> """{"choices":[{"finish_reason":"stop","message":{"content":"$said"}}]}""".toByteArray()
                at == "/torrents/mylist" && vague -> json("""{"id":7,"cached":true,"files":[{"id":4,"name":"Tide Series/02.mp3","size":90000000},{"id":2,"name":"Tide Series/01.mp3","size":90000000}]}""")
                at == "/torrents/mylist" && series -> json("""{"id":7,"cached":true,"files":[{"id":4,"name":"Tide Books 1-2/Tide 2 - Low Water.m4b","size":900000000},{"id":2,"name":"Tide Books 1-2/Tide 1 - Night Ferry.m4b","size":900000000}]}""")
                at == "/torrents/mylist" -> json("""{"id":7,"cached":${++polls > 0},"files":[{"id":1,"name":"B/Book 10.mp3","size":5},{"id":2,"name":"B/Book 9.mp3","size":5},{"id":3,"name":"B/read me.txt","size":5}]}""")
                at == "/torrents/requestdl" -> json("\"$home/${if ("file_id=2" in x.requestURI.query) 4 else 5}.mp3\"")
                else -> ByteArray(0)
            }
            if (at == "/busy" && body.isEmpty()) { x.sendResponseHeaders(503, -1); x.close(); return@createContext }
            // Never sends all of it, and can't go on in the middle.
            if (at == "/short.mp3") { x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.write(body, 0, 90_000 + (asked.size % 3) * 10_000); x.responseBody.flush(); x.close(); return@createContext }
            if (body.isEmpty()) { x.sendResponseHeaders(404, -1); x.close(); return@createContext }
            if (at == "/3.mp3" && cutOnce) { cutOnce = false; x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.write(body, 0, 100_000); x.responseBody.flush(); x.close(); return@createContext }
            val part = if (range != null) body.copyOfRange(range, body.size) else body
            x.sendResponseHeaders(if (range != null) 206 else 200, part.size.toLong()); x.responseBody.use { it.write(part) }
        }
        start()
    }
    private val home: String = "http://127.0.0.1:${server.address.port}"
    private val dir = Files.createTempDirectory("fetch").toFile(); private val scope = CoroutineScope(Dispatchers.Default); private val http = OkHttpClient()
    private val library = Library(dir, scope); private val addons = Addons(dir, http); private var allowed = true
    private val fetching = Fetching(library, addons, TorBox(http, home) { "t" }, http, AudioProbe { 60_000L to null }, scope, mayLoad = { allowed }, sorter = Sorter(OpenRouter(http, home)) { Prefs(aiKey = "k", aiModel = AiModel("m", "M")) })
    @After fun stop() = server.stop(0)

    private fun copy(id: String, audio: Boolean = false, title: String = "Night Ferry", author: String? = "Ivy Lane", format: String? = null) = Copy("s", "Shelf", id, title, author, null, null, format, null, audio, JsonObject(mapOf("id" to JsonPrimitive(id))))
    private suspend fun get(c: Copy): String? {
        if (addons.load().books.isEmpty()) addons.browse(home).let { (r, a) -> addons.install(r.url, a.single()) }
        val b = library.add(BookInfo("Night Ferry", "Ivy Lane")); fetching.get(b, c)
        return withTimeout(40_000) { fetching.state.first { s -> s.values.all { it.problem != null } } }.values.firstOrNull()?.problem
    }
    private suspend fun book() = library.load().single()

    @Test fun aBookToRead() = runBlocking {
        assertNull(get(copy("epub"))); val b = book()
        assertEquals(listOf("1. The pier", "2. Fog"), b.text!!.chapters.map { it.title }); assertEquals("Shelf", b.text.from)
        assertArrayEquals(epub, library.file(b.id, false, b.text.file).readBytes()); assertTrue("/b.epub null shelf" in asked)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(java.net.URI(b.ownCover!!)).readBytes())
        // What goes wrong later leaves the book alone.
        assertTrue("web page" in get(copy("page"))!!); assertTrue("404" in get(copy("gone"))!!); assertNotNull(book().text); assertTrue(library.file(b.id, false, "book.epub").exists())
    }

    @Test fun aBookToHear() = runBlocking {
        assertNull(get(copy("parts", true))); val b = book()
        assertEquals(listOf("One", "Two"), b.audio!!.chapters.map { it.title }); assertEquals(120_000L, b.audio.lengthMs)
        // The second file was cut off, and went on where it stopped.
        assertArrayEquals(mp3(3), library.file(b.id, true, b.audio.parts[1].file).readBytes()); assertTrue(asked.any { it.startsWith("/3.mp3 ") && it.split(' ')[1].toIntOrNull() ?: 0 > 0 })
        assertTrue("not an audiobook" in get(copy("epub", true))!!)
    }

    @Test fun throughTorBox() = runBlocking {
        assertNull(get(copy("magnet", true)))
        assertEquals(listOf("Book 9", "Book 10"), book().audio!!.parts.map { it.title }); assertArrayEquals(mp3(4), library.file(book().id, true, "0000").readBytes())
        assertTrue("no EPUB" in get(copy("magnet"))!!)
    }

    @Test fun aBusySiteGetsAnotherTry() = runBlocking { assertNull(get(copy("busy"))); assertNotNull(book().text) }

    @Test fun givesUpInTheEnd() = runBlocking { assertTrue(get(copy("short", true))!!.contains("connection was lost")); assertTrue(library.files.walk().none { it.isFile }) }

    @Test fun stoppedAndStartedAgain() = runBlocking {
        get(copy("epub")); val b = book()
        repeat(5) { fetching.get(b, copy("parts", true)); delay(40L * it); fetching.forget(fetching.key(b.id, true)) }
        assertNull(get(copy("parts", true))); assertEquals(2, library.folder(b.id, true).listFiles()!!.size)
        assertTrue(library.files.walk().none { it.name.endsWith(".new") || it.name.endsWith(".old") })
    }

    @Test fun tidiesWhatWasLeftHalfway() = runBlocking {
        val at = library.folder("x", false); File("$at.old").mkdirs(); File("$at.old/book.epub").writeText("old"); File("$at.new").mkdirs(); library.tidy()
        assertEquals("old", File(at, "book.epub").readText()); assertEquals(listOf("text"), at.parentFile!!.list()!!.toList())
    }

    @Test fun aSeriesBecomesItsBooks() = runBlocking {
        series = true; if (addons.load().books.isEmpty()) addons.browse(home).let { (r, a) -> addons.install(r.url, a.single()) }
        val b = library.add(BookInfo("Night Ferry", "Ivy Lane")); val key = fetching.key(b.id, true); fetching.get(b, copy("magnet", true))
        val all = withTimeout(20_000) { fetching.state.first { it[key]?.volumes?.isNotEmpty() == true } }.getValue(key).volumes
        assertEquals(listOf("Night Ferry" to 1, "Low Water" to 2), all.map { it.title to it.number }); assertTrue(asked.none { "requestdl" in it })
        fetching.choose(key, all) { _, _ -> null }; withTimeout(20_000) { fetching.state.first { it.isEmpty() } }
        val books = library.load(); assertEquals(listOf("Night Ferry", "Low Water"), books.map { it.info.title }); assertEquals(b.id, books[0].id)
        assertTrue(books.all { it.audio!!.parts.size == 1 && it.info.author == "Ivy Lane" })
    }

    @Test fun unclearNamesAreSortedByItself() = runBlocking {
        series = true; vague = true; if (addons.load().books.isEmpty()) addons.browse(home).let { (r, a) -> addons.install(r.url, a.single()) }
        val b = library.add(BookInfo("Night Ferry", "Ivy Lane")); val key = fetching.key(b.id, true)
        said = "busy"; fetching.get(b, copy("magnet", true)); withTimeout(20_000) { fetching.state.first { it.isNotEmpty() }; fetching.state.first { it.isEmpty() } }
        assertEquals(2, library.book(b.id)!!.audio!!.parts.size)
        said = """{\"books\":[{\"title\":\"Night Ferry\",\"number\":1,\"files\":\"1\"},{\"title\":\"Low Water\",\"number\":2,\"files\":\"2\"}]}"""
        fetching.get(b, copy("magnet", true)); val all = withTimeout(20_000) { fetching.state.first { it[key]?.volumes?.isNotEmpty() == true } }.getValue(key).volumes
        assertEquals(listOf("Night Ferry", "Low Water"), all.map { it.title })
    }

    @Test fun whichFilesAreBooks() {
        fun of(vararg names: String, mb: Long = 500, audio: Boolean = true) = Volumes.split(names.mapIndexed { i, n -> TorBox.RemoteFile(i.toLong(), n, mb * 1_000_000) }, audio, "Ivy Lane").map { it.title + (it.number?.let { n -> " #$n" } ?: "") + " x${it.files.size}" }
        val one = { n: Int -> listOf(" x$n") }
        assertEquals(listOf("Night Ferry #1 x1", "Low Water #2 x1", "Far Shore #10 x1"), of("S/Tide 10 - Far Shore.m4b", "S/Tide 1 - Night Ferry.m4b", "S/Tide 2 - Low Water.m4b"))
        assertEquals(listOf("Night Ferry #1 x2", "Low Water #2 x2"), of("S/Book 1 - Night Ferry/01.mp3", "S/Book 1 - Night Ferry/02.mp3", "S/Book 2 - Low Water/CD 1/01.mp3", "S/Book 2 - Low Water/CD 2/01.mp3", mb = 9))
        assertEquals(listOf("Night Ferry #1 x1", "Low Water #2 x2"), of("S/01 Night Ferry (Unabridged).m4b", "S/02 Low Water Part 1.m4b", "S/02 Low Water Part 2.m4b"))
        assertEquals(listOf("Night Ferry #1 x1", "Low Water #2 x1"), of("Ivy Lane - Night Ferry, Book 1.m4b", "Ivy Lane - Low Water, Book 2.m4b"))
        assertEquals(listOf("Tide 1 #1 x1", "Tide 2 #2 x1"), of("S/Tide 1.m4b", "S/Tide 2.m4b")); assertEquals(listOf("Low Water x1", "Night Ferry x1"), of("Night Ferry.epub", "Low Water.epub", audio = false, mb = 1))
        // All of these are one book.
        assertEquals(one(3), of("B/01.m4b", "B/02.m4b", "B/03.m4b")); assertEquals(one(2), of("B/Night Ferry Part 1.m4b", "B/Night Ferry Part 2.m4b")); assertEquals(one(2), of("B/CD 1/a.mp3", "B/CD 2/a.mp3"))
        assertEquals(one(2), of("B/1 The pier.mp3", "B/2 Fog.mp3", mb = 9)); assertEquals(one(2), of("B/Chapter 1.m4b", "B/Chapter 2.m4b", mb = 20)); assertEquals(one(2), of("B/Night Ferry 1.m4b", "B/Night Ferry 2.m4b", mb = 20)); assertEquals(one(1), of("a.m4b"))
        fun v(t: String, n: Int?) = Volume(t, n, emptyList())
        assertEquals(2, Volumes.wanted(listOf(v("Night Ferry", 1), v("Low Water", 2)), "Low Water: A Novel")!!.number); assertEquals(1, Volumes.wanted(listOf(v("Tide 1", 1), v("Tide 2", 2)), "Tide")!!.number); assertNull(Volumes.wanted(listOf(v("Night Ferry", 1), v("Low Water", 2)), "Kites"))
    }

    @Test fun languages() {
        fun of(title: String, said: String? = null, about: String? = null, addon: String? = null) = Language.of(said, title, about, addon).joinToString("/") { it.title }
        assertEquals("German", of("Night Ferry", "ger")); assertEquals("English", of("Night Ferry", "en-GB")); assertEquals("English/French", of("Night Ferry", "English, French"))
        assertEquals("", of("Night Ferry", "Multilingual", addon = "Multilingual")); assertEquals("English", of("Night Ferry", addon = "English"))
        assertEquals("German", of("Night Ferry [German] (M4B)", addon = "English")); assertEquals("German", of("Nachtfähre - Hörbuch")); assertEquals("French", of("Night Ferry [FR]")); assertEquals("Spanish", of("Night Ferry (SPA 64kbps)"))
        assertEquals("Russian", of("Ночной паром")); assertEquals("Japanese", of("夜のフェリー")); assertEquals("Dutch", of("Night Ferry", about = "Read by Moss. Language: Dutch"))
        assertEquals("Spanish", of("El barco de los días perdidos: Night Ferry, Vol. 4")); assertEquals("German", of("Der Hund und das Meer")); assertEquals("French", of("Les îles du nord et la mer"))
        // Words that only look like one.
        for (t in listOf("The English Patient", "Night Ferry [HE-AAC]", "Night Ferry (It Ends)", "Night Ferry (No 2 in the series)", "Night Ferry [64 kbps]", "La La Island", "Die Another Day", "The Lord of De La Mar", "Night Ferry (books 1 - 8)")) assertEquals(t, "", of(t))
        fun c(audio: Boolean, vararg l: Language) = copy("1", audio).copy(languages = l.toSet())
        val rules = Languages(hidden = setOf(Language.GERMAN), audioOnly = setOf(Language.ENGLISH, Language.GERMAN))
        assertTrue(rules.shows(c(false, Language.ENGLISH)) && !rules.shows(c(false, Language.GERMAN)) && rules.shows(c(false)) && rules.shows(c(false, Language.GERMAN, Language.FRENCH)))
        assertTrue(rules.shows(c(true, Language.GERMAN)) && !rules.shows(c(true, Language.FRENCH)) && rules.shows(c(true)) && !rules.copy(strict = true).shows(c(true)))
        assertTrue(!Languages(hidden = setOf(Language.GERMAN)).shows(c(true, Language.GERMAN)))
    }

    @Test fun waitsForWifi() = runBlocking {
        allowed = false; assertTrue("Wi-Fi" in get(copy("epub"))!!); allowed = true
        fetching.again(fetching.key(book().id, false)); withTimeout(9_000) { fetching.state.first { it.isEmpty() } }; assertNotNull(book().text)
    }

    @Test fun yourOwnFiles() = runBlocking {
        val folder = Files.createTempDirectory("own").toFile()
        val b = fetching.import(listOf("x.epub" to File(folder, "a").apply { writeBytes(epub) })) { t, a -> BookInfo(t, a, 1998) }
        assertEquals("Night Ferry", b.info.title); assertEquals(1998, b.info.year); assertNotNull(b.text)
        val zip = Books.zip("x/Part 2.mp3" to mp3(1), "x/Part 10.mp3" to mp3(2), "../../evil.mp3" to mp3(3), "cover.jpg" to "x")
        val z = File(folder, "z").also { zip.copyTo(it) }
        assertEquals(listOf("evil", "Part 2", "Part 10"), fetching.import(listOf("Low_Tide.zip" to z)) { _, _ -> null }.let { assertEquals("Low Tide", it.info.title); it.audio!!.parts.map { p -> p.title } })
        try { fetching.import(listOf("a.pdf" to File(folder, "p").apply { writeText("%PDF-1.7") })) { _, _ -> null }; fail() } catch (e: java.io.IOException) { assertTrue("PDF" in e.message!!) }
    }

    @Test fun theBestCopyFirst() {
        val all = listOf(copy("pdf", format = "PDF"), copy("other", author = "Moss"), copy("guide", title = "Night Ferry: Summary and Study Guide"), copy("good", format = "epub"), copy("plain"))
        assertEquals("good", all.maxByOrNull { BestCopy.score(it, "The Night Ferry", "Ivy Lane") }!!.id); assertEquals("pdf", all.minByOrNull { BestCopy.score(it, "The Night Ferry", "Ivy Lane") }!!.id)
        assertEquals(listOf("a2b", "a10", "b1"), listOf("b1", "a10", "a2b").sortedWith(Fetching.InOrder))
    }
}
