package app.materialbox.books

import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import android.app.Application
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import app.materialbox.books.data.Paper
import app.materialbox.books.data.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ReadingScreensTest : Pages() {
    @Test fun readingTurnsMarksAndRemembers() {
        fill(); show(); val start = book().readTo; press("Read"); settle(20)
        compose.onNodeWithText("Chapter 4").assertExists(); shot("read")
        fun side(x: Float) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { down(androidx.compose.ui.geometry.Offset(width * x, height * 0.5f)); up() }; settle(20) }
        assertEquals("Opening isn't reading on", start, book().readTo)
        side(0.95f); val second = book().readTo; assertTrue("$second", second > start)
        // Back over the start of the chapter, into the one before.
        side(0.05f); assertEquals(start, book().readTo); side(0.05f); assertTrue(book().readTo < start); compose.onNodeWithText("Chapter 3").assertExists()
        side(0.95f); side(0.5f); compose.onNodeWithText("min left in chapter", substring = true).assertExists(); compose.onNodeWithText("Listen from here").assertExists(); tap("Bookmark"); assertEquals(1, book().bookmarks.size); shot("read-bar")
        side(0.5f); compose.onAllNodes(isRoot()).onFirst().performTouchInput { longClick(androidx.compose.ui.geometry.Offset(width * 0.4f, height * 0.35f)) }; settle(); compose.onNodeWithText("Highlight").assertExists(); shot("read-choose"); press("Highlight")
        assertEquals(1, book().highlights.size); assertTrue(book().highlights.single().text.isNotBlank()); shot("read-marked")
    }

    @Test fun theLastPageLeadsToTheNextBook() {
        series = true; fill(); run { container.library.change(ferry) { it.copy(readTo = it.text!!.chapters.last().to - 5) }; findSeries() }; show(); press("Read"); settle(20)
        fun turn() { compose.onAllNodes(isRoot()).onFirst().performTouchInput { down(androidx.compose.ui.geometry.Offset(width * 0.95f, height * 0.5f)); up() }; settle(20) }
        turn(); until("offered") { compose.onAllNodesWithText("You finished Night Ferry").fetchSemanticsNodes().isNotEmpty() }; shot("read-next", true); compose.onNodeWithText("Next in The Harbour").assertExists(); compose.onNodeWithText("Winter Garden").assertExists(); compose.onNodeWithText("Get").assertExists()
    }

    @Test fun everyKindOfPage() {
        fill(); show(); press("Read"); settle(20)
        listOf(Paper.COVER, Paper.LIGHT, Paper.GREY).forEach { p -> run { container.prefs.update { it.copy(reading = it.reading.copy(paper = p, size = if (p == Paper.LIGHT) 24 else 19, scroll = p == Paper.GREY)) } }; settle(20); compose.onNodeWithText("Chapter 4").assertExists(); shot("read-${p.name.lowercase()}") }
    }

    @Test fun listening() {
        fill(); show(); play(); player()
        compose.onNodeWithText("Read here").assertExists(); compose.onNodeWithText("1 h 28 min left in book").assertExists(); compose.onNodeWithText("1.25×").assertExists(); shot("listen")
        tap("Sleep timer"); compose.onNodeWithText("At the end of this chapter").assertExists(); shot("listen-sleep", true); press("In 30 minutes"); settle(30)
        compose.onNodeWithContentDescription("Sleep timer is on").assertExists()
    }

    @Test fun inTheLight() { fill(); show(ThemeMode.LIGHT); play(); shot("light-home"); tap("More about Night Ferry"); shot("light-book"); tap("Library"); shot("light-library"); tap("Settings"); shot("light-settings"); player(); shot("light-listen") }

    @Test @Config(qualifiers = "w891dp-h411dp-land-xxhdpi") fun sideways() { fill(); show(); play(); compose.onAllNodesWithContentDescription("More about Night Ferry").onFirst().assertIsDisplayed(); shot("wide-home"); player(); compose.onNodeWithContentDescription("Forward 30 seconds").assertIsDisplayed(); compose.onNodeWithText("Read here").assertIsDisplayed(); shot("wide-listen") }
}
