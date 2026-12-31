package app.materialbox.books

import android.app.Application
import android.os.Looper
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import app.materialbox.common.Cut
import app.materialbox.common.liquid
import app.materialbox.common.liquidSource
import app.materialbox.common.rememberLiquidSource
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import app.materialbox.books.player.Sleep
import androidx.compose.ui.test.onAllNodesWithContentDescription
import app.materialbox.books.addons.Copy
import app.materialbox.books.ai.AiModel
import app.materialbox.books.data.AppStyle
import app.materialbox.books.data.Backup
import app.materialbox.books.data.Highlight
import app.materialbox.books.data.Language
import app.materialbox.books.data.Languages
import app.materialbox.books.data.Paper
import app.materialbox.books.data.Prefs
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.restore
import app.materialbox.books.manga.Passes
import app.materialbox.books.manga.Through
import app.materialbox.books.manga.Trial
import app.materialbox.books.player.Heard
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Liquid glass style, page by page. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class GlassTest : Pages() {
    private fun glass() { run { container.prefs.update { it.copy(style = AppStyle.GLASS) } }; settle() }
    private fun away() { compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; settle(30); assertEquals(0, compose.onAllNodes(isDialog()).fetchSemanticsNodes().size) }

    @Test fun everyTabAndBothSearches() {
        fill(); glass(); show(); shot("glass-home")
        tap("Library"); compose.onNodeWithText("Offline").assertExists(); shot("glass-library")
        tap("Manga"); compose.onNodeWithText("Light novels").assertExists(); shot("glass-manga")
        // Manga has a search of its own, which leads back to it.
        tap("Search"); compose.onNodeWithContentDescription("Manga and light novels").performTextInput("light"); settle(30); shot("glass-manga-search"); tap("Manga"); compose.onNodeWithContentDescription("Manga and light novels").assertDoesNotExist()
        tap("Search"); compose.onNodeWithContentDescription("Manga and light novels").assertExists(); tap("Manga"); tap("Library"); tap("Search")
        compose.onNodeWithContentDescription("Titles and authors").assertExists(); shot("glass-search"); compose.onNodeWithContentDescription("Titles and authors").performTextInput("night ferry"); compose.mainClock.advanceTimeBy(600)
        until("found") { compose.onAllNodesWithText("Ivy Lane · 1920").fetchSemanticsNodes().isNotEmpty() }; shot("glass-found")
        // Back to the tab it was opened from.
        tap("Library"); compose.onNodeWithText("Offline").assertExists(); tap("Settings"); compose.onNodeWithText("Where copies of books come from").assertExists(); shot("glass-settings")
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst().performTouchInput { swipeUp(height * 0.7f, height * 0.4f) }; settle(20); shot("glass-folded"); tap("Show tabs"); tap("Home")
    }

    @Test fun aBookAndItsMenu() {
        fill(); glass(); show(); tap("More about Night Ferry"); settle(30); shot("glass-book"); tap("More"); settle(30); compose.onNodeWithText("Remove from library").assertExists(); shot("glass-sheet", true); away()
        compose.onAllNodes(androidx.compose.ui.test.hasScrollToIndexAction()).onFirst().performTouchInput { swipeUp(height * 0.8f, height * 0.2f) }; settle(20); shot("glass-book-down"); tap("Back"); compose.onAllNodesWithContentDescription("More about Night Ferry").onFirst().assertExists()
    }

    @Test fun thePlayer() {
        fill(); glass(); show(); play(); shot("glass-mini"); player(); shot("glass-player")
        compose.onNodeWithText("left in book", substring = true).assertExists(); for (b in listOf("Pause", "Back 30 seconds", "Forward 30 seconds", "Previous chapter", "Next chapter", "Place in the chapter", "Read here")) compose.onAllNodesWithContentDescription(b).onLast().assertExists()
        compose.onNodeWithText("1.25×").performTouchInput { click() }; settle(30); compose.onNodeWithText("1.75×").assertExists(); shot("glass-speed", true); away()
        for ((b, inside) in listOf("Sleep timer" to "At the end of this chapter", "More for this audiobook" to "Start over")) { compose.onNodeWithContentDescription(b).performTouchInput { click() }; settle(30); compose.onNodeWithText(inside).assertExists(); away() }
        container.listening.sleep(Sleep.At(System.currentTimeMillis() + 600_000)); container.listening.pretend(Heard(ferry, playing = false, speed = 1f), 5_404_000); settle(40)
        compose.onNodeWithContentDescription("Sleep timer is on").assertExists(); shot("glass-player-paused"); container.listening.sleep(null)
        compose.onNodeWithContentDescription("Close").performTouchInput { click() }; settle(40); compose.onNodeWithText("left in book", substring = true).assertDoesNotExist()
    }

    @Test @Config(qualifiers = "w891dp-h411dp-xxhdpi") fun thePlayerSideways() { fill(); glass(); show(); play(); player(); compose.onNodeWithText("left in book", substring = true).assertExists(); shot("glass-player-wide") }
    @Test @Config(qualifiers = "w360dp-h600dp-xhdpi") fun thePlayerOnASmallPhone() { fill(); glass(); show(); play(); player(); compose.onNodeWithContentDescription("Read here").assertExists(); shot("glass-player-small") }

    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun allButtonsFitOnANarrowPhone() {
        fill(); glass(); show(); play(); player(); shot("glass-player-narrow")
        // The bar behind the player has some of the same buttons.
        fun middle(name: String) = compose.onAllNodesWithContentDescription(name).fetchSemanticsNodes().maxBy { it.boundsInRoot.width }.boundsInRoot
        val before = middle("Previous chapter"); val after = middle("Next chapter")
        assertEquals(before.width, after.width, 1f); assertEquals("As far from one edge as from the other", before.left, 640 - after.right, 1f)
    }

    @Test fun switchesInSettings() {
        fill(); show(); tap("Settings"); see("Liquid glass"); shot("style-material"); press("Liquid glass"); settle(20); assertEquals(AppStyle.GLASS, container.prefs.value.value!!.style); compose.onNodeWithText("Pure black").assertDoesNotExist(); shot("style-glass")
        tap("Show tabs"); tap("Library"); tap("Settings"); see("Liquid glass"); press("Material"); settle(20); assertEquals(AppStyle.MATERIAL, container.prefs.value.value!!.style); compose.onNodeWithText("Pure black").assertExists()
    }

    /** The glass of a sheet runs on past the bottom of the screen, where there's no page. It still has to hide what's behind it, up to the very edge. */
    @Test @Config(qualifiers = "w411dp-h891dp-mdpi") fun theGlassOfASheetHidesThePageUpToItsEdges() {
        var mirrored by mutableStateOf(false)
        compose.setContent {
            val page = rememberLiquidSource()
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize().liquidSource(page)) { for (i in 0..(size.width / 16).toInt() step 2) drawRect(Color.White, Offset(i * 16f, 0f), Size(16f, size.height)) }
                Box(Modifier.fillMaxSize().layout { m, c -> val more = 64.dp.roundToPx(); val p = m.measure(c.copy(minHeight = c.maxHeight + more, maxHeight = c.maxHeight + more)); layout(c.maxWidth, c.maxHeight) { p.place(0, 0) } }.liquid(if (mirrored) page.mirrored else page, Cut.Sheet, RoundedCornerShape(0.dp), shadow = false))
            }
        }
        // How far apart the darkest and the lightest are, of what were black and white bands.
        fun bands(up: Int): Int { settle(6); val b = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap(); return (b.width / 3..b.width * 2 / 3).map { android.graphics.Color.green(b.getPixel(it, b.height - up)) }.let { it.max() - it.min() } }
        val middle = bands(400); val before = bands(3); mirrored = true; val now = bands(3)
        assertTrue("Without the mirror they'd show: $middle in the middle, $before at the edge", before > middle + 8); assertTrue("$middle in the middle, $now at the edge", now <= middle + 3)
    }

    /** Every frame on the way, as a phone draws them: no page may end up inside itself. */
    @Test @Config(qualifiers = "w411dp-h891dp-mdpi") fun sheetsNeverDrawAPageIntoItself() {
        fun frames(n: Int) = repeat(n) { compose.mainClock.advanceTimeByFrame(); shadowOf(Looper.getMainLooper()).idle(); for (k in compose.onAllNodes(isRoot()).fetchSemanticsNodes().indices) compose.onAllNodes(isRoot())[k].captureToImage() }
        fun open(tap: () -> Unit) { compose.mainClock.autoAdvance = false; tap(); frames(10); compose.onNode(isDialog()).assertExists(); compose.onNode(isDialog()).performTouchInput { down(androidx.compose.ui.geometry.Offset(width / 2f, 60f)); up() }; frames(25); compose.mainClock.autoAdvance = true }
        fill(); glass(); show(); tap("Settings"); see("Google Books key"); open { compose.onNodeWithText("Google Books key").performClick() }
        play(); player(); frames(2); open { compose.onNodeWithText("1.25×").performClick() }
    }
}
