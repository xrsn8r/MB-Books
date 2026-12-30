package app.materialbox.books

import app.materialbox.books.manga.Passes
import app.materialbox.books.manga.Through
import app.materialbox.books.manga.Trial
import androidx.compose.ui.graphics.asAndroidBitmap
import okhttp3.OkHttpClient
import app.materialbox.books.player.Heard
import app.materialbox.books.data.ShelfKind
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.click
import app.materialbox.books.ai.AiModel
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import app.materialbox.books.addons.Copy
import app.materialbox.books.data.Language
import app.materialbox.books.data.Backup
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.Highlight
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.restore
import app.materialbox.books.data.Languages
import androidx.compose.ui.test.captureToImage
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import android.app.Application
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import app.materialbox.books.data.Paper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ScreensTest : Pages() {
    private val tried = kotlinx.coroutines.flow.MutableStateFlow<Map<Trial.Part, Trial.Found>>(emptyMap())
    override val trial by lazy { val t = Through(OkHttpClient(), { false }, { null }) { true }; object : Trial(OkHttpClient(), t, Passes(java.io.File(app.cacheDir, "p"), OkHttpClient(), kotlinx.coroutines.GlobalScope, t, { null }), { null }) { override fun run() = tried } }

    @Test fun seesWhetherTheServerWorks() {
        val server = Trial.Part.SERVER; val address = Trial.Part.ADDRESS; val checks = Trial.Part.CHECKS; fun f(ok: Boolean?, said: String) = Trial.Found(ok, said)
        fill(); show(); tap("Settings"); see("Extensions through your server"); press("Extensions through your server"); settle(20); shot("through", true)
        tried.value = mapOf(server to f(true, "Version 1.22.0 answers in 84 ms and lets extensions through")); press("Check that it works"); settle(20); compose.onNodeWithText("Checking…").assertExists()
        tried.value += mapOf(address to f(true, "203.0.113.5, which is your server. Without it: 2001:db8:85a3:8d3:1319:8a2e:370:7348."), checks to f(true, "FlareSolverr works, with Chrome 152. It can pass many checks, but not all.")); settle(20); compose.onNodeWithText("It works, but it's off").assertExists()
        run { container.prefs.update { it.copy(throughServer = true) } }; settle(20); compose.onNodeWithText("It works").assertExists(); top("trial-works")
        tried.value = mapOf(server to f(false, "Your server can't be reached"), address to f(false, "Your server can't be reached, so nothing was loaded"), checks to f(null, "FlareSolverr isn't running on your server. Sites' checks open in the app instead.")); settle(20); compose.onNodeWithText("Something's wrong").assertExists(); top("trial-wrong")
    }
    /** The sheet on top of another one. */
    private fun top(name: String) { val dir = System.getenv("MB_SHOTS") ?: return; val all = compose.onAllNodes(androidx.compose.ui.test.isDialog()); val b = all[all.fetchSemanticsNodes().size - 1].captureToImage().asAndroidBitmap(); java.io.File(dir, "$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }

    @Test fun homeShowsTheBookYoureIn() {
        fill(); show(); play()
        compose.onNodeWithText("Chapter 3 · 45%").assertExists(); shot("home")
        // A swipe brings the next one to the front.
        compose.onAllNodesWithText("Night Ferry").onFirst().performTouchInput { swipeLeft() }; settle(20); compose.onNodeWithText("Chapter 3 · 40%").assertExists(); shot("home-next")
    }

    @Test fun nothingYet() { run { container.prefs.get() }; show(); compose.onNodeWithText("What are you reading?").assertExists(); shot("home-empty"); press("Find a book"); compose.onNodeWithText("Browse").assertExists() }

    @Test fun aBookAndItsCopies() {
        fill(); run { val (repo, all) = container.addons.browse(home + "/repo.json"); all.forEach { container.addons.install(repo.url, it) } }
        show(); play(); tap("More about Night Ferry"); compose.onNodeWithText("Chapter 3 · 1 h 50 min left").assertExists(); shot("book")
        press("About"); compose.onNodeWithText("Alex buys a ticket", substring = true).assertExists(); shot("book-about")
        press("Copies"); compose.onNodeWithText("210 MB", substring = true).assertExists(); press("Find another copy")
        until("copies") { compose.onAllNodesWithText("Best match").fetchSemanticsNodes().isNotEmpty() }; settle()
        compose.onNodeWithText("Night Ferry, annotated").assertExists(); compose.onNodeWithText("can't be opened here yet", substring = true).assertExists(); compose.onNodeWithText("Closed today", substring = true).assertExists(); shot("copies", true)
    }

    @Test fun languagesYouDontWant() {
        fill(); run { val (repo, all) = container.addons.browse(home + "/repo.json"); all.forEach { container.addons.install(repo.url, it) } }
        show(); tap("Settings"); press("Languages"); settle(20); tap("Hide German"); tap("Only audiobooks in English"); settle(10); compose.onNodeWithText("Also hide those that don't say").assertExists(); shot("languages", true)
        assertEquals(Languages(setOf(Language.GERMAN), setOf(Language.ENGLISH)), container.prefs.value.value!!.languages)
        compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30)
        compose.onNodeWithText("German hidden · audiobooks only in English").assertExists()
        tap("Home"); tap("More about Night Ferry"); press("Copies"); press("Find another copy"); until("copies") { compose.onAllNodesWithText("One copy hidden because of its language").fetchSemanticsNodes().isNotEmpty() }; settle()
        compose.onNodeWithText("Nachtfähre").assertDoesNotExist(); compose.onNodeWithText("EPUB · English", substring = true).assertExists(); shot("languages-copies", true)
        press("One copy hidden because of its language"); settle(); compose.onNodeWithText("Nachtfähre").assertExists()
    }

    @Test fun aCopyWithSeveralBooks() {
        fill(); run { container.prefs.update { it.copy(torBox = "made-up", wifiOnly = false) }; val (repo, all) = container.addons.browse(home + "/repo.json"); container.addons.install(repo.url, all.first()) }
        show(); tap("More about Night Ferry")
        run { container.fetching.get(book(), Copy("text", "My server", "1", "Tide, books 1 - 5", null, null, null, "m4b", null, true, kotlinx.serialization.json.JsonObject(emptyMap()))) }
        until("asks ${container.fetching.state.value.values}") { compose.onAllNodesWithText("5 books in this copy").fetchSemanticsNodes().isNotEmpty() }; settle(20)
        compose.onNodeWithText("Get 1 book").assertExists()
        // The AI is asked with the names only, and what it says takes the place of the list.
        compose.onNodeWithText("Sort with AI").assertDoesNotExist(); run { container.prefs.update { it.copy(aiKey = "made-up", aiModel = AiModel("m/small", "Small")) } }; settle()
        answer = "Sorry"; press("Sort with AI"); until("says why") { compose.onAllNodesWithText("The model's answer couldn't be read. Try again, or choose another model.").fetchSemanticsNodes().isNotEmpty() }; compose.onNodeWithText("5 books in this copy").assertExists()
        answer = """{"books":[{"title":"Night Ferry","number":1,"files":"1"},{"title":"Low Water","number":2,"files":"2"},{"title":"The Far Shore","number":3,"files":"3-5"}]}"""; press("Sort with AI")
        until("sorted") { compose.onAllNodesWithText("3 books in this copy").fetchSemanticsNodes().isNotEmpty() }; assertTrue("Tide 4 - Paper Boats.m4b" in asked.last() && home !in asked.last())
        press("Low Water"); compose.onNodeWithText("Get 2 books").assertExists(); shot("volumes", true)
        press("Get 2 books"); until("started") { container.library.books.value!!.any { it.info.title == "Low Water" } }
        assertTrue(container.fetching.state.value.values.all { it.volumes.isEmpty() })
    }

    /** From a file manager, while the app is already running. */
    @Test fun openingAFile() {
        fill(); val uri = android.net.Uri.parse("content://files/tide"); val file = epub()
        org.robolectric.Shadows.shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { file.inputStream() }
        show(); container.scope.launch { container.opened.emit(uri) }; val before = container.library.books.value!!.size
        until("added") { container.library.books.value!!.size > before || container.library.books.value!!.any { it.text?.from == "Your files" } }
        until("shown") { compose.onAllNodesWithText("Read").fetchSemanticsNodes().isNotEmpty() || compose.onAllNodesWithText("Keep reading").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun everyButtonOfThePlayer() {
        fun away() { compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30); assertEquals(0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size) }
        fun open(button: String, inside: String) { compose.onNodeWithContentDescription(button).performTouchInput { click() }; settle(30); compose.onNodeWithText(inside).assertExists() }
        fill(); show(); tap("More about Night Ferry"); settle(30); play(); player()
        compose.onNodeWithText("1.25×").performTouchInput { click() }; settle(30); compose.onNodeWithText("1.75×").assertExists(); away()
        open("Sleep timer", "At the end of this chapter"); away(); compose.onNodeWithContentDescription("Chapters").performTouchInput { click() }; settle(30); assertEquals(1, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size); away()
        // Also when you came from the book's page.
        open("More for this audiobook", "Start over"); shot("listen-more", true); press("About this book"); settle(30); compose.onNodeWithText("left in book", substring = true).assertDoesNotExist(); compose.onNodeWithText("Copies").assertExists()
        player(); open("More for this audiobook", "Start over"); press("Mark as finished"); until("finished") { book().shelf == ShelfKind.FINISHED }
    }

    @Test fun syncAndBackupPages() {
        FakeSync().use { fake ->
            fake.profiles = """[{"id":"me","name":"Alex"},{"id":"kid","name":"Ivy","locked":true}]"""
            fill(); show(); tap("Settings"); see("Your library and places on all your devices"); shot("settings-sync"); press("Your library and places on all your devices"); settle(20); shot("sync-in", true)
            // Signed in as another device would be.
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.Default) { container.sync.startCode(fake.url).let { c -> val t = java.net.URI(fake.url + "/api/recovery").toURL().readText().let { Regex("\"token\":\"([^\"]+)").find(it)!!.groupValues[1] }
                (java.net.URI(fake.url + "/api/pair/approve").toURL().openConnection() as java.net.HttpURLConnection).run { requestMethod = "POST"; doOutput = true; setRequestProperty("Authorization", "Bearer $t"); outputStream.use { it.write("{\"code\":\"${c.code}\"}".toByteArray()) }; responseCode }
                container.sync.awaitCode(c) } }
            until("profiles") { compose.onAllNodesWithText("Ivy").fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("sync-who", true)
            press("Ivy"); compose.onNodeWithText("Enter Ivy's PIN.").assertExists(); press("Back"); press("Alex"); until("synced") { container.sync.state.value.run { profile != null && last > 0 } }; settle(20); shot("sync-on", true)
            press("Sync key"); compose.onNodeWithText(container.sync.state.value.key!!).assertExists(); press("Done"); press("Add a device"); until("code") { compose.onAllNodesWithText("WXYZ-", substring = true).fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("sync-add", true); press("Cancel")
            press("Sign out"); compose.onNodeWithText("Everything stays on this phone", substring = true).assertExists(); compose.onAllNodesWithText("Sign out").onFirst().performClick(); until("out") { !container.sync.state.value.signedIn }
            compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30)
        }
        see("Backup"); press("Backup"); settle(20); compose.onNodeWithText("Include keys").assertExists(); shot("backup", true)
    }

    @Test fun aBackupBringsItBack() {
        fill(); run { val (repo, all) = container.addons.browse(home + "/repo.json"); all.forEach { container.addons.install(repo.url, it) }; val asks = container.addons.settings("text").first(); container.addons.set("text", asks, "https://shelf.example")
            container.prefs.update { it.copy(theme = ThemeMode.LIGHT, googleKey = "g-key", aiKey = "sk-ai", torBox = "box-token") }; container.library.change(ferry) { it.copy(highlights = listOf(Highlight(3, 9, "music", 5))) } }
        var plain = ""; var full = ""; run { plain = Backup.of(container, false).text(); full = Backup.of(container, true).text() }
        for (secret in listOf("g-key", "sk-ai", "box-token", "shelf.example")) { org.junit.Assert.assertFalse(secret, secret in plain); assertEquals(secret, secret != "box-token", secret in full) }
        // Everything is gone, then one book is read further than in the backup.
        run { container.addons.remove("text"); container.library.merge { all -> all.filter { it.id == "paper boats/lane" }.map { it.copy(opened = 9_999, readTo = 77) } }; container.prefs.update { Prefs(torBox = "other") }; container.restore(Backup.read(full)) }
        assertEquals(8, container.library.books.value!!.size); assertEquals("music", book().highlights.single().text); assertEquals(5_404_000, book().heardToMs); assertEquals(77, book("paper boats/lane").readTo)
        container.prefs.value.value!!.run { assertEquals(ThemeMode.LIGHT, theme); assertEquals("g-key", googleKey); assertEquals("sk-ai", aiKey); assertEquals("other", torBox) }
        // The addon's script is fetched again when it's needed, and still knows what was filled in.
        run { assertEquals("https://shelf.example", container.addons.setting("text", container.addons.settings("text").first())) }
        assertEquals("That isn't a backup of MB Books", runCatching { Backup.read("[]") }.exceptionOrNull()!!.message); org.junit.Assert.assertTrue("newer" in runCatching { Backup.read("{\"mbBooks\":9}") }.exceptionOrNull()!!.message!!)
    }

    @Test fun aSeriesFromFirstToNext() {
        series = true; fill(); run { container.library.change("small weather/lane") { it.copy(shelf = ShelfKind.FINISHED, opened = 50) }; findSeries() }; show()
        assertEquals(3.0, book().series!!.number!!, 0.0); tap("More about Night Ferry"); press("Book 3 of The Harbour"); until("list") { compose.onAllNodesWithText("Book 1 · Finished").fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("series")
        compose.onNodeWithText("Book 1 · Finished").assertExists(); compose.onNodeWithText("Book 3 · You're looking at it").assertExists(); see("Book 6 · Not out yet")
        press("Want to read the other one"); until("added") { container.library.books.value!!.any { it.id == "winter garden/lane" && it.series?.number == 5.0 } }
        // Filled in by hand, and back again.
        tap("More"); press("Series"); settle(20); shot("series-own", true); compose.onAllNodesWithText("Series").onLast().performClick(); settle(20); shot("series-own", true)
        compose.onNodeWithContentDescription("Which book it is, like 2").performTextInput("1"); settle(); press("Save"); until("mine") { book().series!!.mine }; run { container.series.forget(ferry) }; until("again") { book().series?.id == "wd:Q1" }
        tap("Back"); tap("Library"); press("Series"); settle(20); shot("library-series"); compose.onNodeWithText("2 of 6 finished").assertExists(); compose.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onLast().performScrollToIndex(5); settle(); compose.onNodeWithContentDescription("Moth and Moon, book 6, not in your library").assertExists()
    }

    @Test fun homeOffersTheNextOne() {
        series = true; fill(); run { container.library.merge { all -> all.filter { it.id != "lamplighter/lane" }.map { if (it.id == ferry) it.copy(shelf = ShelfKind.FINISHED, heardToMs = 12_000_000) else it } }; findSeries() }; show()

        repeat(6) { if (compose.onAllNodesWithText("Next in The Harbour · Book 4").fetchSemanticsNodes().isEmpty()) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }; settle(20) } }
        compose.onAllNodesWithText("Next in The Harbour · Book 4").onFirst().assertExists(); shot("home-series"); tap("Not for me: The Lamplighter"); until("gone") { compose.onAllNodesWithText("Next in The Harbour", substring = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun theEndLeadsToTheNextOne() {
        series = true; fill(); run { container.library.change(ferry) { it.copy(heardToMs = 11_999_000, listenedLast = true) }; findSeries() }; show(); container.listening.pretend(Heard(ferry, playing = false), 11_999_000); settle()
        player(); until("next") { compose.onAllNodesWithText("Next in The Harbour").fetchSemanticsNodes().isNotEmpty() }; compose.onAllNodesWithText("Get").onLast().assertExists(); shot("listen-next")
    }

    @Test fun libraryAndSearch() {
        fill(); show(); play(); tap("Library"); shot("library"); press("Finished"); compose.onNodeWithText("The Lamplighter").assertExists(); compose.onAllNodesWithText("Paper Boats").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        tap("Search"); until("popular") { compose.onAllNodesWithText("Popular in", substring = true).fetchSemanticsNodes().isNotEmpty() }; until("tiles") { container.genres.state.value!!.by.size == 9 }; settle(20); shot("search")
        compose.onNodeWithContentDescription("Titles and authors").performTextInput("night ferry"); compose.mainClock.advanceTimeBy(600); until("found") { compose.onAllNodesWithText("Ivy Lane · 1920").fetchSemanticsNodes().isNotEmpty() }; shot("search-found")
    }

    @Test fun aTabLeadsBackToItsBeginning() {
        fill(); show()
        for (tab in listOf("Library", "Home")) { tap(tab); settle(20); compose.onAllNodes(androidx.compose.ui.test.hasText("Paper Boats", substring = true) or androidx.compose.ui.test.hasContentDescription("Paper Boats", substring = true) or androidx.compose.ui.test.hasContentDescription("Night Ferry", substring = true))[0].performClick(); settle(20); compose.onNodeWithContentDescription("Back").assertExists(); tap(tab); settle(20); compose.onNodeWithContentDescription("Back").assertDoesNotExist() }
    }

    @Test fun settingsAndAddons() {
        fill(); show(); tap("Settings"); compose.onNodeWithText("Where copies of books come from").assertExists(); shot("settings")
        see("Pages"); press("Pages"); settle(20); compose.onNodeWithText("Line spacing").assertExists(); shot("settings-pages", true); press("Paper"); assertEquals(Paper.LIGHT, container.prefs.value.value!!.reading.paper); compose.onAllNodes(isRoot()).onLast().performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30)
        see("Addons"); press("Addons"); compose.onNodeWithContentDescription("Paste a repository link").performTextInput("$home/repo.json"); settle(); press("Add")
        until("list") { compose.onAllNodesWithText("Archive shelf").fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("addons-list", true); compose.onAllNodesWithText("Add").onLast().performClick(); until("added") { container.addons.state.value!!.books.size == 1 }
        run { val (repo, all) = container.addons.browse("$home/repo.json"); all.forEach { container.addons.install(repo.url, it) } }
        compose.onAllNodes(isRoot()).onLast().performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30)
        compose.onNodeWithText("On, best first").assertExists(); shot("addons"); tap("Settings of My server"); until("settings") { compose.onAllNodesWithText("Large files too").fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("addon-settings", true)
    }

    @Test fun everySheetInSettingsOpens() {
        fill(); show(); tap("Settings")
        fun away() { compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30) }
        see("Google Books key"); press("Google Books key"); settle(20); compose.onNodeWithContentDescription("Paste your key").performTextInput("made-up"); settle(); shot("settings-google", true); away()
        see("OpenRouter"); press("OpenRouter"); settle(20); compose.onNodeWithContentDescription("Paste your key").assertExists(); away()
        see("TorBox"); press("TorBox"); settle(20); away(); see("Speed for new audiobooks"); press("Speed for new audiobooks"); settle(20); away()
        run { container.prefs.update { it.copy(googleKey = "made-up", torBox = "made-up") } }; settle()
        see("Google Books key"); press("Google Books key"); settle(20); away(); see("TorBox"); press("TorBox"); settle(20); compose.onNodeWithText("You're signed in", substring = true).assertExists()
    }

    /** Every frame on the way, drawn as phones do: a page that's behind its own sheet must not end up inside itself. */
    @Test fun sheetsOpenAndCloseWithoutDrawingAPageIntoItself() {
        fun frames(n: Int) = repeat(n) {
            compose.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idle()
            for (k in compose.onAllNodes(isRoot()).fetchSemanticsNodes().indices) compose.onAllNodes(isRoot())[k].captureToImage()
        }
        fun open(tap: () -> Unit) {
            compose.mainClock.autoAdvance = false; tap(); frames(12); compose.onNode(isDialog()).assertExists()
            compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; frames(30); compose.mainClock.autoAdvance = true
        }
        fill(); show(); tap("Settings"); frames(2)
        for (row in listOf("Speed for new audiobooks", "Google Books key")) { see(row); open { compose.onNodeWithText(row).performClick() } }
        player(); play(); frames(2); open { compose.onNodeWithText("1.25×").performClick() }
    }
}
