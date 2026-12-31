package app.materialbox.books

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import app.materialbox.books.ui.collectAsLive
import app.materialbox.books.data.AppStyle
import androidx.compose.runtime.getValue
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import app.materialbox.books.data.Locker
import app.materialbox.books.data.AniList
import app.materialbox.books.data.AudioChapter
import app.materialbox.books.data.AudioCopy
import app.materialbox.books.data.AudioPart
import app.materialbox.books.data.Paper
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.TextCopy
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Details
import app.materialbox.books.details.Source
import app.materialbox.books.details.Works
import app.materialbox.books.player.Heard
import app.materialbox.books.manga.ExtensionFiles
import app.materialbox.books.manga.Inspected
import app.materialbox.books.text.Epub
import app.materialbox.testext.Lighthouse
import app.materialbox.books.ui.AppRoot
import app.materialbox.books.ui.BooksTheme
import app.materialbox.books.ui.LocalAppContainer
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The app's own pages, with made-up books, addons and answers. MB_SHOTS keeps pictures of them; MB_ART has covers for those. */
abstract class Pages {
    @get:Rule val compose = createComposeRule()
    protected val titles = listOf("Night Ferry", "Paper Boats", "The Glass Orchard", "Low Tide", "Small Weather", "A House of Salt", "The Lamplighter", "Kites", "Winter Garden", "Moth and Moon")
    private val art = System.getenv("MB_ART")?.let { d -> File(d).listFiles { f -> f.extension == "jpg" }!!.sorted() }

    private fun picture(n: Int): ByteArray = art?.let { it[n % it.size].readBytes() } ?: ByteArrayOutputStream().also { o ->
        Bitmap.createBitmap(200, 296, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).drawColor(android.graphics.Color.HSVToColor(floatArrayOf(n * 36f, 0.6f, 0.6f))) }.compress(Bitmap.CompressFormat.PNG, 90, o)
    }.toByteArray()

    protected val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = x.requestURI.path
            fun addon(id: String, name: String, kinds: String) = """{"id":"$id","name":"$name","description":"Finds made-up books.","version":"1","contentTypes":[$kinds],"debridSupport":"${if (id == "both") "required" else "none"}","scriptUrl":"/$id.js"}"""
            val body: ByteArray = when {
                at.startsWith("/b/id/") -> picture(at.removePrefix("/b/id/").substringBefore('-').toInt())
                at == "/ani" -> Told.anilist(x.requestBody.readBytes().decodeToString(), home).toByteArray()
                at.startsWith("/rn/") -> Told.ranobe(at.removePrefix("/rn/")).toByteArray()
                at.startsWith("/rnp/") -> picture(at.removePrefix("/rnp/").substringBefore('.').toInt())
                at == "/ai/key" -> "{}".toByteArray()
                at == "/ai/models" -> """{"data":[{"id":"~m/small-latest","name":"Small Latest","pricing":{"prompt":"0.0000002","completion":"0.000001"},"supported_parameters":["structured_outputs","max_tokens"]},{"id":"~m/large-latest","name":"Large Latest","pricing":{"prompt":"0.000001","completion":"0.000006"}},{"id":"m/free:free","name":"Free one","pricing":{"prompt":"0","completion":"0"}}]}""".toByteArray()
                at == "/ai/chat/completions" -> { asked += x.requestBody.readBytes().decodeToString(); """{"choices":[{"finish_reason":"stop","message":{"content":${kotlinx.serialization.json.JsonPrimitive(answer)}}}]}""".toByteArray() }
                at == "/search.json" -> titles.mapIndexed { i, t -> """{"title":"$t","author_name":["Ivy Lane"],"first_publish_year":${1920 + i},"cover_i":$i,"ratings_average":3.9,"ratings_count":120}""" }.joinToString(",", """{"docs":[""", "]}").toByteArray()
                at == "/box/torrents/createtorrent" -> """{"success":true,"data":{"torrent_id":7}}""".toByteArray()
                at == "/box/torrents/mylist" -> listOf("Night Ferry", "Low Water", "The Far Shore", "Paper Boats", "Kites over Moss").mapIndexed { i, t -> """{"id":$i,"name":"Tide Books 1-5/Tide ${i + 1} - $t.m4b","size":${900 + i * 70}000000}""" }.joinToString(",", """{"success":true,"data":{"id":7,"cached":true,"files":[""", "]}}").toByteArray()
                at == "/sparql" -> {
                    val q = java.net.URLDecoder.decode(x.requestBody.readBytes().decodeToString(), "UTF-8"); fun row(vararg v: Pair<String, String>) = v.joinToString(",", "{", "}") { (k, t) -> """"$k":{"value":"$t"}""" }
                    (if ("wdt:P345 \"tt1\"" in q) listOf(row("b" to "/Q5", "bLabel" to "Kites", "aLabel" to "Ivy Lane", "kLabel" to "novel")) else if (!series) emptyList() else if ("?t ?aLabel" in q) harbour.filter { "\"$it\"" in q }.map { row("t" to it, "aLabel" to "Ivy Lane", "s" to "/Q1", "sLabel" to "The Harbour", "n" to "${harbour.indexOf(it) + 1}") }
                    else if ("wd:Q1" in q) harbour.mapIndexed { i, t -> row("b" to "$i", "bLabel" to t, "n" to "${i + 1}", "aLabel" to "Ivy Lane", "d" to if (i == 5) "2999-01-01T00:00:00Z" else "19${20 + i}-01-01T00:00:00Z") } else emptyList()).joinToString(",", """{"results":{"bindings":[""", "]}}").toByteArray()
                }
                at == "/repo.json" -> """{"name":"My shelves","extensions":[${addon("text", "My server", "\"ebook\"")},${addon("both", "Archive shelf", "\"ebook\",\"audiobook\"")}]}""".toByteArray()
                at == "/text.js" -> """__cinderExport = { id: "text", resolve() { return { debridLink: "magnet:?xt=urn:btih:00" }; }, getSettings() { return [{ id: "server", label: "Server address", type: "text" }, { id: "big", label: "Large files too", type: "toggle" }]; }, search(q) { return [{ id: "1", title: "Night Ferry", author: "Ivy Lane", format: "epub", size: "0.9 MB" }, { id: "2", language: "English", title: "Night Ferry, annotated", author: "Ivy Lane", format: "epub", size: "3.1 MB" }, { id: "3", title: "Night Ferry", author: "Ivy Lane", format: "pdf", size: "41 MB" }, { id: "4", language: "de", title: "Nachtfähre", author: "Ivy Lane", format: "epub", size: "1.1 MB" }]; }, getDiscoverSections() { return [{ id: "new", title: "New on my server" }]; }, getDiscoverItems() { return [{ id: "9", title: "Kites", author: "Ivy Lane" }]; } };""".toByteArray()
                at == "/both.js" -> """__cinderExport = { id: "both", getSettings() { return [{ id: "service", label: "Connected service needed", type: "label", subtitle: "Only looks for audiobooks." }, { id: "check", label: "Check the website", type: "webview" }]; }, search(q) { throw new Error("Closed today"); } };""".toByteArray()
                else -> "{}".toByteArray()
            }
            x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        executor = java.util.concurrent.Executors.newCachedThreadPool(); start()
    }
    /** A made-up series, for tests about those: then only its books are in the library, as Apple is asked for others, which takes its time. */
    @Volatile protected var series = false
    protected val harbour = listOf("Small Weather", "Kites", "Night Ferry", "The Lamplighter", "Winter Garden", "Moth and Moon")
    /** What the model says, and what it was sent. */
    protected val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile protected var answer = """Here: {"books":[{"title":"Winter Garden","author":"Ivy Lane","reason":"You finish quiet books by the sea, and this one keeps that stillness through a long winter."},{"title":"Moth and Moon","author":"Ivy Lane","reason":"It has the night-time wandering you liked in Night Ferry."},{"title":"Night Ferry","author":"Ivy Lane","reason":"Already yours."},{"title":"A Book That Isn't","author":"Nobody Real","reason":"Made up."}]}"""
    protected val home: String = "http://127.0.0.1:${server.address.port}"
    protected val app get() = RuntimeEnvironment.getApplication()
    protected open val trial: app.materialbox.books.manga.Trial? = null
    protected val container by lazy { AppContainer(app, Details(OkHttpClient(), home, home, home, home), torBoxBase = "$home/box", aiBase = "$home/ai", wikidata = home, extensionFiles = extensionFiles, pluginsAt = { setOf("127.0.0.1") }, trial = trial, works = Works(OkHttpClient(), "$home/ani", "$home/rn", "$home/rnp"), aniList = { AniList(RuntimeEnvironment.getApplication().filesDir, works, reads, library, scope, object : Locker { override fun lock(text: String) = text.reversed(); override fun open(locked: String) = locked.reversed() }, pauseMs = 0) }) }
    /** Every file is the made-up extension of testext, signed by whom the list says. */
    private val extensionFiles = object : ExtensionFiles { override fun inspect(apk: File) = Inspected("x.light", 3, 1.6, "ab".repeat(32), emptyList()); override fun open(apk: File, what: Inspected) = listOf(Lighthouse()) }
    protected val ferry = "night ferry/lane"

    /** Its graphics have to be loaded on this thread first: from another one they stop everything. */
    @Before fun graphics() { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(java.nio.IntBuffer.allocate(1)) }
    @After fun stop() { server.stop(0) }

    protected fun settle(times: Int = 12) = repeat(times) { Thread.sleep(25); shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle() }
    protected fun until(what: String, done: () -> Boolean) { val end = System.nanoTime() + 20_000_000_000; while (!done()) { settle(1); if (System.nanoTime() > end) fail("$what never came. There is: " + compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text)).fetchSemanticsNodes().joinToString("|") { it.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") }) } }
    protected fun run(work: suspend () -> Unit) { var done = false; var wrong: Throwable? = null; container.scope.launch { try { work() } catch (e: Throwable) { wrong = e }; done = true }; val end = System.nanoTime() + 20_000_000_000; while (!done && System.nanoTime() < end) { Thread.sleep(5); shadowOf(Looper.getMainLooper()).idle() }; wrong?.let { throw it }; assertTrue(done) }
    protected fun shot(name: String, sheet: Boolean = false) { val dir = System.getenv("MB_SHOTS") ?: return; settle(20); val b = (if (sheet) compose.onNode(isDialog()) else compose.onAllNodes(isRoot()).onFirst()).captureToImage().asAndroidBitmap(); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    protected val lines = listOf(
        "There was music on the pier through the summer nights. In the blue light the passengers came and went like moths among the whispering and the lanterns.",
        "At high tide in the afternoon I watched the children diving from the end of the jetty, or taking the sun on the hot planks, while two small boats cut the water of the bay and drew their white lines over it.",
        "“You will miss it,” said the ticket man. He did not look up. “Everyone does, the first time.”",
        "On Fridays the old bus became a second ferry. It carried people to and from the town between nine in the morning and long past midnight, and on Mondays someone swept out the sand.",
    )
    protected fun epub(): File {
        val n = 5; val ids = (1..n)
        return Books.zip("META-INF/container.xml" to Books.CONTAINER, "OEBPS/book.opf" to Books.opf(ids.joinToString("") { """<item id="c$it" href="$it.xhtml" media-type="application/xhtml+xml"/>""" } + """<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""", ids.joinToString("") { """<itemref idref="c$it"/>""" }),
            "OEBPS/toc.ncx" to "<ncx><navMap>" + ids.joinToString("") { """<navPoint id="n$it"><navLabel><text>$it</text></navLabel><content src="$it.xhtml"/></navPoint>""" } + "</navMap></ncx>",
            *ids.map { c -> "OEBPS/$c.xhtml" to "<html><body><h1>$c</h1>" + (0 until 14).joinToString("") { "<p>${lines[it % 4]}</p>" } + "</body></html>" }.toTypedArray())
    }

    protected fun fill() = run {
        container.prefs.get(); container.addons.load(); container.genres.state
        val infos = titles.mapIndexed { i, t -> BookInfo(t, "Ivy Lane", 1920 + i, "Every night at eleven a small ferry leaves for an island that isn't on any map.\n\nOne summer, Alex buys a ticket.", "$home/b/id/$i-L.jpg", rating = 3.9, ratings = 120, rated = Source.GOOGLE, pages = 180, genre = "Fiction") }
        val file = epub(); val text = Epub(file).read()
        infos.take(8).forEachIndexed { i, info ->
            if (series && info.title !in harbour) return@forEachIndexed
            val b = container.library.add(info)
            if (i < 4) container.library.file(b.id, false, "book.epub").apply { parentFile!!.mkdirs(); file.copyTo(this, true) }
            container.library.change(b.id) { x -> x.copy(shelf = listOf(ShelfKind.READING, ShelfKind.READING, ShelfKind.READING, ShelfKind.READING, ShelfKind.WANT, ShelfKind.WANT, ShelfKind.FINISHED, ShelfKind.WANT)[i], opened = if (i < 4) 100L - i else 0, added = 50L - i, readTo = if (i < 4) text.chapters[(3 - i).coerceAtLeast(0)].from + 1 - 1 else 0,
                text = if (i < 4) TextCopy("book.epub", "My server", 900_000, text.chapters) else null,
                audio = if (i % 3 == 0 && i < 4) AudioCopy(listOf(AudioPart("0", null, 12_000_000)), "Archive shelf", 210_000_000, List(5) { c -> AudioChapter("${c + 1}", c * 2_400_000L, (c + 1) * 2_400_000L) }) else null, heardToMs = if (i == 0) 5_404_000 else 0, listenedLast = i == 0) }
        }
    }
    /** What the back button does. */
    protected var back: androidx.activity.OnBackPressedDispatcher? = null
    protected fun show(mode: ThemeMode = ThemeMode.DARK, black: Boolean = true) {
        container.listening.pretend(Heard(), 0)
        compose.setContent { back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher; CompositionLocalProvider(LocalAppContainer provides container) { val p by container.prefs.value.collectAsLive(); BooksTheme(mode, black, p?.style == AppStyle.GLASS) { AppRoot() } } }; settle()
    }
    /** Off this thread, whose clock stands still. */
    protected suspend fun findSeries() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { container.series.look() }
    protected fun book(id: String = ferry) = container.library.books.value!!.single { it.id == id }
    protected fun tap(label: String) { compose.onAllNodesWithContentDescription(label).onFirst().performClick(); settle() }
    protected fun press(text: String) { compose.onAllNodesWithText(text).onFirst().performClick(); settle() }
    /** A choice in a row that may be longer than the screen. */
    protected fun pill(text: String) { compose.onNodeWithText(text).performScrollTo().performClick(); settle() }
    /** Scrolls until a row of a page is clear of the bar at the bottom. */
    protected fun see(text: String) {
        val list = compose.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst(); list.performScrollToIndex(0); settle()
        repeat(12) { if (compose.onAllNodesWithText(text).fetchSemanticsNodes().firstOrNull()?.let { it.boundsInRoot.height > 0 && it.boundsInRoot.bottom < list.fetchSemanticsNode().size.height * 0.75f } == true) return; list.performTouchInput { swipeUp(height * 0.6f, height * 0.4f) }; settle() }
    }
    protected fun player() { compose.onAllNodesWithText("Night Ferry").onLast().performClick(); settle(30) }
    protected fun play() { container.listening.pretend(Heard(ferry, playing = true, speed = 1.25f), 5_404_000); settle() }
}
