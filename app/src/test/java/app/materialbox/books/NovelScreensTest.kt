package app.materialbox.books

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.details.Print
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Light novels by the chapter, with a made-up plugin for a made-up site. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class NovelScreensTest : Pages() {
    @Volatile private var guarded = false; private val loaded = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val site: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = "${x.requestURI}"; loaded += at
            val b: ByteArray? = when {
                at == "/plugins.min.json" -> listOf("tide" to "Tidewater", "moss" to "Mosswood", "pier" to "Old Pier").joinToString(",", "[", "]") { (id, n) -> """{"id":"$id","name":"$n","site":"$at0/","lang":"${if (id == "pier") "Français" else "English"}","version":"1.0.${id.length}","url":"tide.js","iconUrl":""}""" }.toByteArray()
                at == "/tide.js" -> PluginsTest.tide(at0, "1.0.4").toByteArray()
                guarded -> null
                at == "/search" -> """<div class="n"><a href="/novel/tales">Tales of the Tide</a><img src="/c.png"></div><div class="n"><a href="/novel/mage">The Tide Mage</a><img src="/c.png"></div>""".toByteArray()
                at == "/c.png" -> Told.page(1)
                at == "/novel/mage" -> """<b class="pages">2</b>""".toByteArray()
                at.startsWith("/novel/mage?page=") -> { val p = at.last().digitToInt(); (1..2).joinToString("") { val n = (p - 1) * 2 + it; "<li><a href=/c/$n>Chapter $n: ${listOf("Low water", "The bell", "Salt", "Morning")[n - 1]}</a><i>2026-03-0$n</i></li>" }.toByteArray() }
                at.startsWith("/c/") -> ("<div id=text>" + (0 until if (at.endsWith("2")) 3 else 12).joinToString("") { "<p>${lines[it % 4]}</p>" } + (if (at.endsWith("1")) "<img src='/map.png'>" else "") + "</div>").toByteArray()
                at == "/map.png" -> Told.page(2)
                else -> null
            }
            if (b == null && guarded) x.responseHeaders.add("cf-mitigated", "challenge")
            x.sendResponseHeaders(if (b == null) if (guarded) 403 else 404 else 200, b?.size?.toLong() ?: -1); b?.let { x.responseBody.use { o -> o.write(it) } }; x.close()
        }; executor = java.util.concurrent.Executors.newCachedThreadPool(); start()
    }
    private val at0: String get() = "http://127.0.0.1:${site.address.port}"
    @After fun stopSite() = site.stop(0)
    private fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun says(part: String) = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(part, substring = true) or androidx.compose.ui.test.hasText(part, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun turn(x: Float) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(width * x, height * 0.5f)) }; compose.mainClock.advanceTimeBy(1200); settle(30) }
    private fun closeSheet() { compose.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }; until("the sheet closes") { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }; settle(10) }
    private val f get() = container.reads.kept.value!!.works.first { it.work.print == Print.NOVEL }.chapters!!

    private fun toTheNovel() { tap("Manga and light novels"); press("Light novels"); until("novels") { there("Popular now") }; compose.onNode(hasSetTextAction()).performTextInput("tide"); until("found") { there("The Tide Mage") }; press("The Tide Mage") }

    @Test fun fromAPluginToTheNextChapter() {
        fill(); show(); toTheNovel(); until("volumes") { there("Part 1 Volume 1") }; press("Chapters"); until("nobody") { there("No plugins yet") }; press("Add plugins"); shot("plugins-none")
        compose.onNode(hasSetTextAction()).performTextInput("$at0/plugins.min.json"); press("Add"); until("list") { there("Tidewater") }; assertTrue("Other languages wait", !there("Old Pier")); shot("plugins-list", true)
        // Mosswood gives itself out for another one.
        compose.onAllNodesWithText("Add")[1].performClick(); until("refused") { there("That's another plugin than the list says") }
        compose.onAllNodesWithText("Add")[2].performClick(); until("added") { compose.onAllNodesWithContentDescription("Added").fetchSemanticsNodes().isNotEmpty() }; closeSheet(); shot("plugins")
        tap("Settings of Tidewater"); until("settings") { there("Shout") }; shot("plugin-settings", true); closeSheet()

        guarded = true; tap("Back"); until("the site opens by itself") { there("This closes by itself once the site lets you in") }; guarded = false; tap("Back"); until("asks again") { there("Same name") || there("Try again") || there("Open the site") }; settle(20)
        if (!there("Same name")) { press("Volumes"); press("Chapters"); if (there("Search by another name")) { press("Search by another name") } }; until("found there") { there("Same name") }; shot("novel-found"); compose.onAllNodesWithText("Same name").onFirst().performClick(); until("chapters") { there("Read chapter 1") && there("Chapter 4: Morning") }; shot("novel-chapters")

        press("Read chapter 1"); until("the text") { says("There was music on the pier") }; settle(20); shot("novel-page"); assertTrue("Its picture is there before the pages are", "/map.png" in loaded)
        turn(0.9f); shot("novel-page-2"); assertTrue(f.at == "1" && f.page > 0); turn(0.5f); shot("novel-bar"); turn(0.5f)
        for (i in 1..8) { if ("1" in f.read) break; turn(0.9f) }; assertEquals("Read once its last page shows", setOf("1"), f.read)
        // One more goes straight on.
        for (i in 1..3) { if (says("The bell")) break; turn(0.9f) }; until("chapter 2") { says("The bell") }; until("its text") { says("There was music on the pier") }; settle(10); shot("novel-next")
        turn(0.5f); tap("Next chapter"); until("chapter 3") { says("Salt") }; until("its text too") { says("There was music on the pier") }
        turn(0.5f); tap("Next chapter"); until("the last") { says("Morning") }; until("text") { says("There was music on the pier") }; for (i in 1..9) { if (there("You finished chapter 4")) break; turn(0.9f) }; until("the end") { there("You finished chapter 4") }; shot("novel-end", true); assertTrue("4" in f.read); press("Done"); until("back") { there("4 chapters · Change") }
    }

    @Test fun inOneLongPage() {
        fill(); run { container.plugins.browse("$at0/plugins.min.json").second.first { it.id == "tide" }.let { container.plugins.install(it) }; container.prefs.update { it.copy(reading = it.reading.copy(scroll = true)) } }
        show(ThemeMode.LIGHT); toTheNovel(); until("chapters first, now that there is a plugin") { there("Same name") }; until("found there") { there("Same name") }; compose.onAllNodesWithText("Same name").onFirst().performClick(); until("chapters") { there("Chapter 2: The bell") }
        press("Chapter 2: The bell"); until("text") { says("There was music on the pier") }; settle(20); shot("novel-scroll")
        for (i in 1..6) { if (there("Read chapter 3") && "2" in f.read) break; compose.onAllNodes(isRoot()).onFirst().performTouchInput { down(Offset(width / 2f, height * 0.8f)); repeat(8) { moveBy(Offset(0f, -height * 0.08f)) }; up() }; compose.mainClock.advanceTimeBy(1200); settle(20) }
        assertEquals(setOf("2"), f.read); shot("novel-scroll-end"); press("Read chapter 3"); until("on") { says("There was music on the pier") && !there("Read chapter 3") }
    }
}
