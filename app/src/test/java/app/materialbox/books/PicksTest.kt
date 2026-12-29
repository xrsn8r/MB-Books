package app.materialbox.books

import org.junit.Assert.fail
import kotlinx.coroutines.runBlocking
import app.materialbox.books.data.Volumes
import app.materialbox.books.data.TorBox
import app.materialbox.books.ai.Sorter
import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.materialbox.books.ai.AiException
import app.materialbox.books.ai.AiModel
import app.materialbox.books.ai.OpenRouter
import app.materialbox.books.ai.Picks
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.ThemeMode
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Suggestions, from pasting the key to a book on your shelf. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class PicksTest : Pages() {
    private fun on() = run { container.prefs.update { it.copy(aiKey = "made-up", aiModel = AiModel("m/x", "Small")) } }
    private fun picks() = container.picks.kept.value!!.books.map { it.info.title }
    private fun arrived() = until("suggestions") { container.picks.kept.value?.books?.size == 2 }

    @Test fun fromTheKeyToHome() {
        fill(); show(); compose.onAllNodesWithText("For you").fetchSemanticsNodes().let { assertEquals("Nothing without a key", 0, it.size) }; assertEquals(0, asked.size)
        tap("Settings"); press("OpenRouter"); settle(20); shot("ai-key", true)
        compose.onNodeWithContentDescription("Paste your key").performTextInput("made-up"); settle(); press("Save")
        until("models") { compose.onAllNodesWithText("Small Latest").fetchSemanticsNodes().isNotEmpty() }; settle(20); compose.onNodeWithText("Under 1¢ each time").assertExists(); shot("ai-models", true)
        press("Small Latest"); settle(30); assertEquals("Small Latest", container.prefs.value.value!!.aiModel!!.name); compose.onAllNodesWithText("Small Latest", substring = true).onFirst().assertExists(); shot("ai-settings")
        tap("Home"); arrived(); settle(30); shot("ai-home")
        assertEquals("Not what's yours, nor what nobody knows", listOf("Winter Garden", "Moth and Moon"), picks())
        val sent = asked.single(); assertTrue("Finished, newest first" in sent && "The Lamplighter by Ivy Lane" in sent && "json_schema" in sent); assertFalse("made-up" in sent)
        tap("Winter Garden"); settle(40); compose.onNodeWithText("You finish quiet books", substring = true).assertIsDisplayed()
        val button = compose.onNodeWithText("Want to read").fetchSemanticsNode().boundsInRoot; assertTrue("Whole buttons", button.height >= 150f); shot("ai-pick")
        // The page stays in front as the book becomes yours.
        press("Want to read"); settle(30); assertEquals(ShelfKind.WANT, book("winter garden/lane").shelf); compose.onAllNodesWithText("Get book").onFirst().assertIsDisplayed(); shot("ai-wanted")
        tap("Moth and Moon"); settle(40); tap("Not for me: Moth and Moon"); settle(20); assertEquals(listOf("Winter Garden"), picks()); assertEquals(listOf("Moth and Moon by Ivy Lane"), container.picks.kept.value!!.declined)
        run { container.picks.refreshIfDue() }; settle(); assertEquals("Not twice a day", 1, asked.size)
        container.picks.refresh(); until("again") { asked.size == 2 && !container.picks.work.value.busy }; assertTrue("Turned down" in asked[1] && "- Moth and Moon by Ivy Lane" in asked[1]); assertTrue("Never again", "Moth and Moon" !in picks())
    }

    @Test fun askingInYourOwnWords() {
        fill(); on(); show(); arrived(); settle(20); press("Ask for a book"); settle(20); shot("ai-ask", true)
        compose.onNodeWithContentDescription("Short, funny and set on a boat").performTextInput("quiet and cold"); settle(); press("Ask")
        until("answer") { container.picks.asked.value?.books != null }; settle(20); compose.onNodeWithText("It has the night-time wandering", substring = true).assertExists(); shot("ai-asked", true)
        assertTrue("The reader asks for: quiet and cold" in asked.last()); assertEquals("Home keeps its own", 2, picks().size)
        press("Moth and Moon"); settle(30); compose.onNodeWithText("Find a copy").assertExists()
    }

    @Test fun withoutBooksOrAnAnswer() {
        run { container.prefs.get(); container.library.load() }; on(); show(); settle(20); assertEquals("Nothing to go on yet", 0, asked.size); compose.onNodeWithText("Suggest something").assertExists(); shot("ai-empty")
        answer = "I'd rather not"; run { container.prefs.update { it.copy(likes = "Ghosts") } }
        container.picks.refresh(); until("problem") { container.picks.work.value.problem != null }; assertTrue("couldn't be read" in container.picks.work.value.problem!!); assertTrue("Ghosts" in asked.single())
        run { container.picks.removeKey() }; assertNull(container.prefs.value.value!!.aiKey); assertNull(container.picks.work.value.problem)
    }

    @Test fun inLight() { fill(); on(); show(ThemeMode.LIGHT); arrived(); settle(30); shot("ai-home-light") }
    @Test @Config(qualifiers = "w891dp-h411dp-xxhdpi") fun sideways() { fill(); on(); show(); arrived(); settle(30); compose.onNodeWithContentDescription("More about Night Ferry").assertIsDisplayed(); shot("ai-home-wide") }

    @Test fun answersAndPrices() {
        val raw = Picks.parse("Sure:\n```json\n{\"books\":[{\"title\":\"Kites\",\"author\":\"\",\"reason\":\"Short\"},{\"author\":\"x\"}]}\n```").single(); assertEquals("Kites", raw.title); assertNull(raw.author)
        assertThrows(AiException::class.java) { Picks.parse("no") }
        val router = OpenRouter(OkHttpClient(), "$home/ai"); var all = emptyList<AiModel>(); run { all = router.models() }
        assertEquals("About 2¢ each time", all.single { it.name == "Large Latest" }.priceLabel); assertEquals("Small Latest", OpenRouter.sections(all, "").first().second.first().name)
    }

    @Test fun oneTorBoxSignInForAllAddons() {
        fill(); run { val (repo, all) = container.addons.browse("$home/repo.json"); all.forEach { container.addons.install(repo.url, it) } }
        show(); tap("Settings"); press("Addons"); settle(20); compose.onNodeWithText("Archive shelf").assertExists()
        compose.onNodeWithText("Sign in").assertExists(); compose.onNodeWithText("Books and audiobooks · needs TorBox").assertExists(); shot("addons-torbox-out")
        // A note is only something to read, never a field.
        tap("Settings of Archive shelf"); until("note") { compose.onAllNodesWithText("Only looks for audiobooks.").fetchSemanticsNodes().isNotEmpty() }; settle(20)
        assertEquals(0, compose.onAllNodesWithText("Save").fetchSemanticsNodes().size); compose.onNodeWithText("MB Books can't do this yet").assertExists(); compose.onNodeWithText("This addon needs it").assertExists()
        run { container.prefs.update { it.copy(torBox = "made-up") } }; settle(20); compose.onNodeWithText("nothing to fill in", substring = true).assertExists(); shot("addon-note", true)
        compose.onNode(isDialog()).performTouchInput { down(Offset(width / 2f, 60f)); up() }; settle(30)
        compose.onNodeWithText("Connected to every addon that needs it").assertExists(); compose.onNodeWithText("Books and audiobooks · through TorBox").assertExists(); shot("addons-torbox")
        press("Connected to every addon that needs it"); settle(20); assertEquals(1, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size)
    }

    @Test fun sortingFiles() = runBlocking {
        val files = List(6) { TorBox.RemoteFile(it.toLong(), "x/$it.mp3", 1) }; fun of(a: String) = Sorter.parse(a, files).map { b -> "${b.title} ${b.number} ${b.files.map { it.id }}" }
        assertEquals(listOf("A 1 [0, 1, 4]", "B null [2, 3, 5]"), of("""Sure: {"books":[{"title":"A","number":1,"files":"1-2, 5"},{"title":"B","number":null,"files":"3 – 4, 6"}]}"""))
        // Files it names twice, forgets or makes up.
        assertEquals(listOf("A 1 [0, 1, 2]", "B 2 [3]", "Other files null [4, 5]"), of("""{"books":[{"title":"A","number":1,"files":"1-3"},{"title":"B","number":2,"files":"2-4, 99, 0"},{"title":"C","number":3,"files":"70-999999"}]}"""))
        for (bad in listOf("No", """{"books":[]}""", """{"books":[{"title":"A","number":1,"files":"none"}]}""")) try { of(bad); fail(bad) } catch (e: AiException) { }
        fun big(vararg n: String, mb: Long = 9) = Volumes.unsure(n.mapIndexed { i, x -> TorBox.RemoteFile(i.toLong(), x, mb * 1_000_000) })
        assertTrue(big("Tide Series/01.mp3", "Tide Series/02.mp3")); assertTrue(big("Tide_Books_1-5/a.mp3", "Tide_Books_1-5/b.mp3")); assertTrue(big("T/1.mp3", "T/2.mp3", mb = 900))
        assertFalse(big("Night Ferry/01.mp3", "Night Ferry/02.mp3")); assertFalse(big("Series.m4b", mb = 9000))
    }
}
