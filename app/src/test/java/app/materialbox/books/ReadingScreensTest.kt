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

    /** Holds a page halfway, looks at it, and lets go. */
    private fun half(name: String, y: Float, from: Float = 0.92f, to: Float = 0.36f, on: Boolean = true) {
        val root = compose.onAllNodes(isRoot()).onFirst()
        root.performTouchInput { val h = height * y; val w = width; down(androidx.compose.ui.geometry.Offset(w * from, h)); for (i in 1..12) { advanceEventTime(30); moveTo(androidx.compose.ui.geometry.Offset(w * (from + (to - from) * i / 12), h)) } }
        settle(4); shot(name)
        root.performTouchInput { if (!on) for (i in 1..12) { advanceEventTime(30); moveTo(androidx.compose.ui.geometry.Offset(width * (to + (from - to) * i / 12), height * y)) }; advanceEventTime(300); up() }; settle(30)
    }

    @Test fun pagesFlip() {
        fill(); show(); press("Read"); settle(20); val start = book().readTo
        half("flip-black", 0.85f); val second = book().readTo; assertTrue("$second", second > start); shot("flip-done")
        half("flip-back", 0.8f, 0.2f, 0.78f); assertEquals("The page before is there again", start, book().readTo)
        half("flip-kept", 0.9f, to = 0.8f, on = false); assertEquals("It fell back", start, book().readTo)
        run { container.prefs.update { it.copy(reading = it.reading.copy(paper = Paper.LIGHT)) } }; settle(20); half("flip-light", 0.85f)
        half("flip-top", 0.12f, to = 0.38f); half("flip-early", 0.9f, to = 0.72f)
        run { container.prefs.update { it.copy(reading = it.reading.copy(paper = Paper.COVER)) } }; settle(20); half("flip-cover", 0.75f, to = 0.35f)
        val before = book().readTo; run { container.prefs.update { it.copy(reading = it.reading.copy(flip = false)) } }; settle(20); half("flip-slide", 0.85f); assertTrue(book().readTo > before)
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
