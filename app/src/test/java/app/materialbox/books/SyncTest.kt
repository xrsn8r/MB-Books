package app.materialbox.books

import android.app.Application
import app.materialbox.books.sync.SyncedReads
import app.materialbox.books.details.workId
import app.materialbox.books.details.Tome
import app.materialbox.books.details.Print
import app.materialbox.books.details.Work
import app.materialbox.books.details.Works
import app.materialbox.books.data.ComicCopy
import app.materialbox.books.data.Way
import app.materialbox.books.data.Reads
import app.materialbox.books.addons.Addons
import app.materialbox.books.data.AudioChapter
import app.materialbox.books.data.AudioCopy
import app.materialbox.books.data.AudioPart
import app.materialbox.books.data.Backup
import app.materialbox.books.data.Book
import app.materialbox.books.data.Bookmark
import app.materialbox.books.data.Highlight
import app.materialbox.books.data.Library
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.Reading
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.Store
import app.materialbox.books.data.TextCopy
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.restore
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.InSeries
import app.materialbox.books.sync.BooksSync
import app.materialbox.books.sync.SyncedAddons
import app.materialbox.books.sync.SyncedBooks
import app.materialbox.books.sync.SyncedSettings
import app.materialbox.books.text.Block
import app.materialbox.books.text.BookText
import app.materialbox.books.text.Chapter
import app.materialbox.books.ui.settled
import app.materialbox.common.SyncException
import app.materialbox.common.SyncKey
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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

/** With MB_SYNC_SERVER set to the start script of a built MaterialBox server, each test runs against a fresh one instead of a stand-in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SyncTest {
    private val script: String? = System.getenv("MB_SYNC_SERVER"); private val data = Files.createTempDirectory("server").toString()
    private val real = script?.let { ProcessBuilder(it).redirectErrorStream(true).redirectOutput(File(data, "log")).apply { environment() += mapOf("MB_PORT" to "18794", "MB_DATA" to data) }.start() }
    private val fake = FakeSync(); private val http = OkHttpClient(); private val url = if (real != null) "http://127.0.0.1:18794" else fake.url
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Before fun ready() { if (real != null) for (i in 1..200) { if (runCatching { http.newCall(Request.Builder().url("$url/api/health").build()).execute().use { it.isSuccessful } }.getOrDefault(false)) break; Thread.sleep(100) } }
    @After fun close() { scope.cancel(); fake.close(); real?.destroy(); real?.waitFor() }

    private val ferry = BookInfo("Night Ferry", "Ivy Lane", 1920, "A small ferry leaves for an island."); private val boats = BookInfo("Paper Boats", "Ivy Lane")
    private fun text(length: Int) = TextCopy("book.epub", "Shelf", 900, listOf(Chapter("One", 0, length)))
    private fun audio(length: Long) = AudioCopy(listOf(AudioPart("0", null, length)), "Shelf", 900, listOf(AudioChapter("One", 0, length)))

    private inner class Phone(val dir: File = Files.createTempDirectory("sync").toFile()) {
        val library = Library(dir, scope); val prefs = Store(File(dir, "settings.json"), Prefs.serializer(), Prefs()); val addons = Addons(dir, http); val gone = mutableSetOf<String>()
        val reads = Reads(dir, Works(http), library, scope)
        val sync = BooksSync(http, File(dir, "account.json"), scope, "Phone", listOf(SyncedBooks(library) { gone += it }, SyncedAddons(addons), SyncedSettings(prefs), SyncedReads(reads)))
        suspend fun start() = apply { library.load(); prefs.get(); addons.load(); sync.start(emptyFlow<Unit>(), library.damaged || prefs.damaged || addons.damaged) }
        suspend fun book(info: BookInfo = ferry): Book = library.book(info.key)!!
        suspend fun change(info: BookInfo = ferry, change: (Book) -> Book) = library.change(info.key, change)
    }
    private fun post(path: String, body: String, token: String = "") = http.newCall(Request.Builder().url(url + path).header("Authorization", "Bearer $token").post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { it.body.string() }
    private suspend fun Phone.signIn(by: Phone? = null) {
        if (by != null) {
            // The new phone types what the old one shows, as in the app.
            val code = by.sync.offerCode(); val done = scope.async { sync.awaitCode(sync.claimCode(url, code.code)) }; assertTrue(by.sync.approve(code.code, by.sync.awaitTyped(code)!!)); done.await()
        } else {
            val once = if (script == null) FakeSync.CODE else ProcessBuilder(script, "code").redirectError(File(data, "code.log")).apply { environment() += mapOf("MB_DATA" to data) }.start().inputStream.reader().readText().trim().lines().last()
            val code = sync.startCode(url); post("/api/pair/approve", """{"code":"${code.code}"}""", Regex("\"token\":\"([^\"]+)").find(post("/api/recovery", """{"code":"$once"}"""))!!.groupValues[1]); sync.awaitCode(code)
        }
        assertTrue(sync.state.value.signedIn)
    }

    @Test fun twoPhonesStayTheSame() = runBlocking {
        val a = Phone().start(); val b = Phone().start()
        a.library.add(ferry); a.library.add(boats, ShelfKind.FINISHED)
        a.change { it.copy(text = text(10_000), audio = audio(100_000), speed = 1.25f, highlights = listOf(Highlight(2_000, 2_020, "moths in blue light", 7)), bookmarks = listOf(Bookmark(5_000, 9))) }
        a.library.read(ferry.key, 4_000); a.library.heard(ferry.key, 30_000)
        a.prefs.update { it.copy(theme = ThemeMode.LIGHT, googleKey = "g-key", torBox = "box-token", wifiOnly = false, reading = Reading(size = 22), likes = "Slow books") }
        a.signIn(); a.sync.sync(); assertNull(a.sync.state.value.error)
        b.signIn(by = a); b.sync.sync(); assertEquals(a.sync.state.value.key, b.sync.state.value.key)

        assertEquals(setOf(ferry.key, boats.key), b.library.load().map { it.id }.toSet()); assertEquals(ShelfKind.FINISHED, b.book(boats).shelf)
        b.book().run { assertFalse("Files stay where they are", here); assertEquals(ferry, info); assertEquals(ShelfKind.READING, shelf); assertEquals(1.25f, speed); assertEquals(0.4f, readPart!!, 0.001f); assertEquals(0.3f, heardPart!!, 0.001f); assertTrue(listenedLast); assertEquals(1, highlights.size); assertEquals(listOf(Bookmark(5_000, 9)), bookmarks) }
        b.prefs.get().run { assertEquals(ThemeMode.LIGHT, theme); assertEquals("g-key", googleKey); assertEquals(22, reading.size); assertEquals("Slow books", likes); assertNull("Sign-ins stay", torBox); assertTrue("So does what's about this phone", wifiOnly) }

        // Another edition, half as long: the places fit it, and that alone isn't news for the first phone.
        b.change { it.inEdition(5_000).copy(text = text(5_000)) }; b.change { it.inRecording(50_000).copy(audio = audio(50_000)) }
        b.book().run { assertEquals(2_000, readTo); assertEquals(15_000L, heardToMs); assertEquals(1_000, highlights.single().from); assertEquals(2_500, bookmarks.single().place) }
        b.sync.sync(); a.sync.sync(); a.book().run { assertEquals(4_000, readTo); assertEquals(30_000L, heardToMs); assertEquals(2_000, highlights.single().from); assertNotNull(text) }
        // On in one, back in the other. A mark is taken away, another comes.
        b.library.read(ferry.key, 3_000); b.change { it.copy(highlights = listOf(Highlight(4_000, 4_010, "low tide", 11)), bookmarks = emptyList()) }; b.sync.sync(); a.sync.sync()
        a.book().run { assertEquals(6_000, readTo); assertFalse(listenedLast); assertEquals(listOf(Highlight(8_000, 8_020, "low tide", 11)), highlights); assertTrue(bookmarks.isEmpty()) }

        // Removed in one, gone in both, with its files.
        val file = b.library.file(ferry.key, false, "book.epub").apply { parentFile!!.mkdirs(); writeText("x") }
        a.library.remove(ferry.key); a.prefs.update { it.copy(googleKey = null) }; a.sync.sync(); b.sync.sync()
        assertEquals(listOf(boats.key), b.library.load().map { it.id }); assertFalse(file.exists()); assertEquals(setOf(ferry.key), b.gone); assertNull(b.prefs.get().googleKey)
        if (real == null) { for (word in listOf("Ferry", "Ivy", "moths", "g-key", "box-token", a.sync.state.value.key!!)) assertFalse(word, word in fake.seenText); fake.seenText.setLength(0); a.sync.sync(); b.sync.sync(); assertFalse("Nothing more to send", "\"updatedAt\"" in fake.seenText) }
    }

    @Test fun seriesSyncToo() = runBlocking {
        val a = Phone().start(); a.library.add(ferry); val b = Phone().start()
        a.signIn(); a.library.series(ferry.key, InSeries("The Harbour", 3.0, "wd:Q1")); a.sync.sync(); b.signIn(by = a); b.sync.sync()
        assertEquals(InSeries("The Harbour", 3.0, "wd:Q1"), b.book().series)
        // What's filled in by hand reaches the other one, and what a phone finds by itself doesn't undo it.
        b.change { it.copy(series = InSeries("Boats", 1.0, mine = true)) }; b.sync.sync(); a.sync.sync(); assertEquals("Boats", a.book().series!!.name); a.library.series(ferry.key, InSeries("The Harbour", 3.0, "wd:Q1")); a.sync.sync(); b.sync.sync(); assertEquals("Boats", b.book().series!!.name)
        b.change { it.copy(series = null) }; b.sync.sync(); a.sync.sync(); assertEquals(null, a.book().series)
    }

    @Test fun mangaSyncsToo() = runBlocking {
        val a = Phone().start(); val b = Phone().start(); val w = Work("manga|my:lantern street", Print.MANGA, "Lantern Street", author = "Ren Hoshino", tomes = listOf(Tome(1.0, "One")))
        a.reads.add(w); a.reads.way(w.id, Way.STRIP); a.library.add(w.info(2.0)); a.library.change(w.info(2.0).key) { it.copy(comic = ComicCopy("book.cbz", "Shelf", 9, 40)) }; a.library.read(w.info(2.0).key, 7)
        a.signIn(); a.sync.sync(); b.signIn(by = a); b.sync.sync()
        assertEquals(Way.STRIP, b.reads.load().single().way); assertEquals("Lantern Street", b.reads.load().single().work.title)
        b.library.book(w.info(2.0).key)!!.let { assertEquals(null, it.comic); assertEquals(7, it.readTo); assertEquals(w.id, it.info.workId) }
        b.reads.remove(w.id); b.sync.sync(); a.sync.sync(); assertTrue(a.reads.load().isEmpty()); assertTrue(a.library.load().isEmpty())
    }

    @Test fun aDamagedFileRemovesNothing() = runBlocking {
        val a = Phone().start(); a.library.add(ferry); a.signIn(); a.sync.sync(); File(a.dir, "library.json").writeText("{oops")
        val hurt = Phone(a.dir).start(); assertTrue(hurt.library.load().isEmpty()); hurt.sync.sync(); assertEquals(ferry, hurt.book().info)
    }

    @Test fun withoutTheKeyItAsksForIt() = runBlocking {
        val a = Phone().start(); a.library.add(ferry); a.signIn(); a.sync.sync()
        val b = Phone().start(); if (real != null) return@runBlocking; b.signIn(); b.sync.sync(); assertTrue(b.sync.state.value.locked)
        assertTrue(runCatching { b.sync.unlock(SyncKey.new().toString()) }.exceptionOrNull() is SyncException); b.sync.unlock(a.sync.state.value.key!!); assertEquals(ferry, b.book().info)
        b.sync.signOut(); assertEquals("Everything stays", ferry, b.book().info)
    }

    /** Somebody who only shared the key so far has nothing to do but choose a profile. */
    @Test fun theOldSignInGoesOn() = runBlocking {
        val old = Phone().start(); old.signIn(); val token = old.sync.signIn!!.second
        val dir = Files.createTempDirectory("old").toFile(); File(dir, "sync.json").writeText("""{"server":"$url","token":"$token","agreed":{"openrouter_key":{"value":"sk","at":5}},"last":9}"""); File(dir, "library.json").writeText("""{"books":[{"id":"${ferry.key}","info":{"title":"Night Ferry","author":"Ivy Lane"},"bookmarks":[12,40]}]}""")
        BooksSync.takeOver(File(dir, "sync.json"), File(dir, "account.json")); val p = Phone(dir).start()
        assertTrue(p.sync.state.value.signedIn); assertNull(p.sync.state.value.profile); p.sync.sync(); assertNull("Nothing is sent yet", p.sync.state.value.key)
        assertEquals(listOf(Bookmark(12, 12), Bookmark(40, 40)), p.book().bookmarks)
        p.sync.choose(p.sync.profiles().first()); p.sync.sync(); assertNull(p.sync.state.value.error); assertNotNull(p.sync.state.value.key)
    }

    @Test fun marksFindTheirWords() {
        val blocks = listOf("The ferry left.", "Moths in blue light.", "Nobody spoke.", "Moths in blue light.").fold(emptyList<Block>()) { all, t -> all + Block(all.sumOf { it.length }, Block.Kind.TEXT, t) }
        val t = BookText(null, null, null, emptyList(), blocks); val second = blocks[3].at
        assertEquals(second, t.settled(Highlight(second + 4, second + 9, "Moths in", 1)).from); assertEquals(blocks[1].at, t.settled(Highlight(3, 9, "Moths in", 1)).from)
        t.settled(Highlight(30, 60, "light.\nNobody", 1)).run { assertEquals(blocks[1].at + 14, from); assertEquals(blocks[2].at + 6, to) }
        val lost = Highlight(3, 9, "Not in here", 1); assertEquals(lost, t.settled(lost))
    }
}
