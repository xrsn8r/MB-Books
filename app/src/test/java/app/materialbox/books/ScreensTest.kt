package app.materialbox.books

import app.materialbox.books.data.ShelfKind
import androidx.compose.ui.test.click
import app.materialbox.books.ai.AiModel
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import app.materialbox.books.addons.Copy
import app.materialbox.books.data.Language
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

    @Test fun keySyncPage() {
        fill(); show(); tap("Settings")
        see("Sync the key"); shot("settings-sync"); press("Sync the key"); compose.onNodeWithText("Uses the key from MaterialBox", substring = true).assertExists(); shot("key-sync", true)
    }

    @Test fun libraryAndSearch() {
        fill(); show(); play(); tap("Library"); shot("library"); press("Finished"); compose.onNodeWithText("The Lamplighter").assertExists(); compose.onAllNodesWithText("Paper Boats").fetchSemanticsNodes().let { assertEquals(0, it.size) }
        tap("Search"); until("popular") { compose.onAllNodesWithText("Popular in", substring = true).fetchSemanticsNodes().isNotEmpty() }; until("tiles") { container.genres.state.value!!.by.size == 9 }; settle(20); shot("search")
        compose.onNodeWithContentDescription("Titles and authors").performTextInput("night ferry"); compose.mainClock.advanceTimeBy(600); until("found") { compose.onAllNodesWithText("Ivy Lane · 1920").fetchSemanticsNodes().isNotEmpty() }; shot("search-found")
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
