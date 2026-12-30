package app.materialbox.books

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import app.materialbox.books.data.ComicCopy
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.Way
import app.materialbox.books.details.Print
import app.materialbox.books.details.Work
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class WorksScreensTest : Pages() {
    private val two = "manga|al:100|2"; private fun volume() = container.library.books.value!!.single { it.id == two }
    private fun keep(at: Int = 3) = run {
        container.prefs.get(); container.addons.load(); val all = container.works.front(Print.MANGA).first
        val w = container.reads.add(all[0]).work; container.reads.shelve(all[2], ShelfKind.WANT); val file = Told.cbz()
        container.library.add(w.info(1.0), ShelfKind.FINISHED); container.library.add(w.info(2.0))
        container.library.file(two, false, "book.cbz").apply { parentFile!!.mkdirs(); file.copyTo(this, true) }
        container.library.change(two) { it.copy(comic = ComicCopy("book.cbz", "My server", 80_000_000, 9), readTo = at, opened = 100, shelf = ShelfKind.READING) }; container.reads.shelve(w, ShelfKind.READING)
    }
    private fun page(n: Int) = compose.onAllNodesWithContentDescription("Page $n").onFirst()
    private fun open() { tap("Manga and light novels"); until("front") { compose.onAllNodesWithText("Read").fetchSemanticsNodes().isNotEmpty() }; press("Read"); until("pages") { compose.onAllNodesWithContentDescription("Page 4").fetchSemanticsNodes().isNotEmpty() } }

    @Test fun theSection() {
        fill(); keep(); show(); compose.onAllNodesWithText("Lantern Street").fetchSemanticsNodes().let { assertEquals("Not among your books", 0, it.size) }
        tap("Manga and light novels"); until("popular") { compose.onAllNodesWithText("Popular now").fetchSemanticsNodes().isNotEmpty() }; compose.onNodeWithText("Volume 2 · 33%").assertExists(); compose.onNodeWithText("Want to read").assertExists(); shot("manga")
        compose.onAllNodesWithText("Lantern Street").onFirst().performTouchInput { click() }; settle(20); compose.onNodeWithText("Read volume 2").assertExists(); compose.onNodeWithText("33% read").assertExists(); compose.onNodeWithText("Volume 4").assertExists(); shot("manga-work")
        press("About"); compose.onNodeWithText("Fantasy, Mystery").assertExists(); press("Volumes"); tap("More about volume 3"); shot("manga-volume", true); press("Mark as read up to here"); settle(30); compose.onNodeWithText("Get volume 4").assertExists()
    }

    @Test fun lightNovels() {
        fill(); keep(); show(ThemeMode.LIGHT); tap("Manga and light novels"); press("Light novels"); until("novels") { compose.onAllNodesWithText("Your light novels will live here").fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithText("Popular now").fetchSemanticsNodes().isNotEmpty() }; shot("novels-light")
        compose.onNode(hasSetTextAction()).performTextInput("tide"); until("found") { compose.onAllNodesWithText("4 volumes · Still running").fetchSemanticsNodes().isNotEmpty() }; shot("novels-search"); press("The Tide Mage")
        until("volumes") { compose.onAllNodesWithText("Part 1 Volume 1").fetchSemanticsNodes().isNotEmpty() }; compose.onNodeWithText("Not out yet").assertExists(); press("Keep"); assertEquals("novel|rn:9", container.reads.kept.value!!.works.last().work.id); shot("novels-work")
    }

    @Test fun readsFromRightToLeft() {
        fill(); keep(); show(); open(); shot("manga-page"); assertEquals(3, volume().readTo)
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeRight() }; settle(30); assertEquals(4, volume().readTo)
        // A tap at the left goes on, in the middle it shows the bar.
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(width * 0.1f, height * 0.5f)) }; compose.mainClock.advanceTimeBy(500); settle(30); assertEquals(5, volume().readTo)
        page(6).performTouchInput { doubleClick() }; settle(20); shot("manga-zoom"); compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeRight(startX = width * 0.4f, endX = width * 0.6f) }; settle(20); assertEquals("Large pages move instead of turning", 5, volume().readTo)
        page(6).performTouchInput { doubleClick() }; settle(20); page(6).performTouchInput { click() }; compose.mainClock.advanceTimeBy(500); settle(20); compose.onNodeWithText("Page 6 of 9").assertExists(); shot("manga-bar")
        tap("How pages turn"); shot("manga-ways", true); press("Left to right"); settle(30); assertEquals(Way.LEFT, container.reads.kept.value!!.works.first().way); compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }; settle(30); assertEquals(6, volume().readTo)
        repeat(3) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }; settle(30) }; compose.onNodeWithText("You finished Lantern Street, Vol. 2").assertExists(); compose.onNodeWithText("Lantern Street, Vol. 3").assertExists(); assertEquals(ShelfKind.FINISHED, volume().shelf); shot("manga-end", true)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi") fun twoPagesOnItsSide() {
        fill(); keep(); show(); run { }; compose.runOnIdle { }; open(); page(5).assertExists(); shot("manga-two")
        val a = page(4).fetchSemanticsNode().boundsInRoot; val b = page(5).fetchSemanticsNode().boundsInRoot; assert(a.left > b.left) { "The first of two is on the right" }
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeRight() }; settle(30); assertEquals("A picture that's two pages stands alone", 5, volume().readTo)
    }

    @Test fun oneLongStrip() {
        fill(); keep(); run { container.reads.way("manga|al:100", Way.STRIP) }; show(); open(); compose.onNodeWithContentDescription("Page 5").assertExists(); shot("manga-strip")
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeUp(height * 0.8f, height * 0.2f) }; settle(40); assert(volume().readTo > 3) { "It keeps where you are: ${volume().readTo}" }
    }

    @Test fun progressOnAniList() {
        fill(); keep(); val own = Work.mine(Print.MANGA, "Lamp Road", null); run { container.reads.add(own); container.reads.seen(own, 1.0, true) }
        show(); tap("Settings"); press("AniList"); compose.onNodeWithText("nearly your whole account", substring = true).assertExists(); shot("anilist-out", true)
        // The browser comes back with this.
        run { val page = container.aniList.begin(); container.signedIn("mbbooks://anilist#access_token=${"t".repeat(40)}&expires_in=31536000&state=" + page.substringAfter("state=")) }
        until("signed in") { compose.onAllNodesWithText("Signed in as Alex. The volumes you finish show up there by themselves.").fetchSemanticsNodes().isNotEmpty() }
        until("asks") { compose.onAllNodesWithText("Lamp Road").fetchSemanticsNodes().isNotEmpty() }; settle(20); shot("anilist-in", true); press("Lamp Road"); settle(30)
        shot("anilist-work"); press("Which one is it on AniList?"); settle(30); compose.onNodeWithText("Nothing by that name").assertExists(); shot("anilist-choice", true); press("Leave it off AniList"); settle(30)
        compose.onNodeWithText("Its name there is different").assertDoesNotExist(); assertEquals(false, container.aniList.state.value!!.links[own.id]!!.asks)
    }
}
