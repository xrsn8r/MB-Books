package app.materialbox.books

import app.materialbox.books.data.AppStyle
import app.materialbox.books.data.StartPage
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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import app.materialbox.books.data.ComicCopy
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.Way
import app.materialbox.books.details.Print
import app.materialbox.testext.Lighthouse
import app.materialbox.books.details.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun seriesAreInTheLibraryToo() {
        fill(); keep(); val novel = Work("novel|my:tide mage", Print.NOVEL, "The Tide Mage"); run { container.reads.add(novel) }; show(); tap("Library")
        fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size
        assertEquals("One for the whole series, not one for each volume", 1, there("Lantern Street")); assertEquals(1, there("The Tide Mage")); assertTrue(there("Night Ferry") > 0); shot("library-all")
        pill("Finished"); assertEquals("One volume is, the series isn't", 0, there("Lantern Street")); pill("Reading"); assertEquals(1, there("Lantern Street"))
        pill("Manga"); assertEquals(1, there("Lantern Street")); assertEquals(0, there("Paper Boats") + there("The Tide Mage")); shot("library-manga")
        pill("Light novels"); assertEquals(0, there("Lantern Street")); assertEquals(1, there("The Tide Mage")); pill("Books"); assertEquals(0, there("The Tide Mage")); assertTrue(there("Paper Boats") > 0)
        pill("Offline"); assertEquals("A volume is here", 1, there("Lantern Street")); press("Lantern Street"); settle(20); compose.onNodeWithText("Read volume 2").assertExists(); tap("Back"); assertEquals(1, there("Lantern Street"))
    }

    @Test fun opensOnThePageYouChose() {
        fill(); keep(); show(); tap("Settings"); see("Light novels"); shot("settings-start"); press("Library"); until("saved") { container.prefs.value.value!!.start == StartPage.LIBRARY }
    }

    private fun onTab(name: String) = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription(name) and androidx.compose.ui.test.isSelected()).fetchSemanticsNodes().isNotEmpty()
    private fun leave() { compose.runOnIdle { back!!.onBackPressed() }; settle(30) }
    @Test fun startingInTheLibrary() {
        fill(); keep(); run { container.prefs.update { it.copy(start = StartPage.LIBRARY) } }; show(); assertTrue(onTab("Library")); assertTrue(compose.onAllNodesWithText("Finished").fetchSemanticsNodes().isNotEmpty())
        // Further in, the tab leads back to its beginning, and other tabs lead back to this one.
        press("Lantern Street"); settle(20); tap("Library"); settle(20); compose.onNodeWithText("Finished").assertExists()
        tap("Home"); settle(20); assertTrue(onTab("Home")); tap("Settings"); settle(20); leave(); assertTrue(onTab("Library")); assertFalse("Next it closes", back!!.hasEnabledCallbacks())
    }

    @Test fun startingWithLightNovels() {
        fill(); run { container.prefs.update { it.copy(start = StartPage.NOVELS, style = AppStyle.GLASS) } }; show(); until("novels") { there("Your light novels will live here") }; shot("start-novels-glass")
        press("Home"); settle(20); assertFalse(there("Your light novels will live here")); leave(); assertTrue(there("Your light novels will live here"))
    }

    @Test fun lightNovels() {
        fill(); keep(); show(ThemeMode.LIGHT); tap("Manga and light novels"); press("Light novels"); until("novels") { compose.onAllNodesWithText("Your light novels will live here").fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithText("Popular now").fetchSemanticsNodes().isNotEmpty() }; shot("novels-light")
        compose.onNode(hasSetTextAction()).performTextInput("tide"); until("found") { compose.onAllNodesWithText("4 volumes · Still running").fetchSemanticsNodes().isNotEmpty() }; shot("novels-search"); press("The Tide Mage")
        until("volumes") { compose.onAllNodesWithText("Part 1 Volume 1").fetchSemanticsNodes().isNotEmpty() }; compose.onNodeWithText("Not out yet").assertExists(); press("Keep"); assertEquals("novel|rn:9", container.reads.kept.value!!.works.last().work.id); shot("novels-work")
    }

    @Test fun readsFromRightToLeft() {
        fill(); keep(); show(); open(); shot("manga-page"); assertEquals(3, volume().readTo)
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeRight() }; settle(30); assertEquals(4, volume().readTo)
        // Held halfway, the page bends to the right.
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { down(Offset(width * 0.08f, height * 0.8f)); for (i in 1..12) { advanceEventTime(30); moveTo(Offset(width * (0.08f + 0.04f * i), height * 0.8f)) } }; settle(4); shot("flip-manga")
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { for (i in 1..12) { advanceEventTime(30); moveTo(Offset(width * (0.56f - 0.04f * i), height * 0.8f)) }; advanceEventTime(300); up() }; settle(30); assertEquals("It fell back", 4, volume().readTo)
        // A tap at the left goes on, in the middle it shows the bar.
        compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(width * 0.1f, height * 0.5f)) }; compose.mainClock.advanceTimeBy(500); settle(30); assertEquals(5, volume().readTo)
        page(6).performTouchInput { doubleClick() }; settle(20); shot("manga-zoom"); compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeRight(startX = width * 0.4f, endX = width * 0.6f) }; settle(20); assertEquals("Large pages move instead of turning", 5, volume().readTo)
        page(6).performTouchInput { doubleClick() }; settle(20); page(6).performTouchInput { click() }; compose.mainClock.advanceTimeBy(500); settle(20); compose.onNodeWithText("Page 6 of 9").assertExists(); shot("manga-bar")
        tap("How pages turn"); shot("manga-ways", true); press("Slide"); assertEquals(false, container.prefs.value.value!!.reading.flip); press("Flip"); press("Left to right"); settle(30); assertEquals(Way.LEFT, container.reads.kept.value!!.works.first().way); compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeLeft() }; settle(30); assertEquals(6, volume().readTo)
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

    /** The site that the made-up extension reads. It first wants to know who's there when [guarded]. */
    @Volatile private var guarded = false; @Volatile private var chapters = 6
    private val site = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            val at = x.requestURI.path; val ours = x.requestHeaders.getFirst("Referer")?.startsWith("http://127.0.0.1") == true
            val b: ByteArray = when {
                at == "/repo.json" -> """{"meta":{"name":"Harbour extensions","shortName":"H","website":"https://a.example","signingKeyFingerprint":"${"ab".repeat(32)}"}}""".toByteArray()
                at == "/index.min.json" -> (listOf("Lighthouse" to "x.light", "Tidepool" to "x.tide", "Moonreader" to "x.moon").joinToString(",", "[", ",") { (n, p) -> """{"name":"Tachiyomi: $n","pkg":"$p","apk":"$p.apk","lang":"en","code":3,"version":"1.6.3","nsfw":0,"sources":[]}""" } + """{"name":"Old Pier","pkg":"x.old","apk":"x.apk","lang":"en","code":3,"version":"1.4.3","nsfw":0},{"name":"Late Night","pkg":"x.late","apk":"x.apk","lang":"en","code":3,"version":"1.6.3","nsfw":1}]""").toByteArray()
                at.endsWith(".apk") -> "app".toByteArray()
                at == "/find" -> { val q = java.net.URLDecoder.decode(x.requestURI.rawQuery.removePrefix("q="), "UTF-8"); if (q.startsWith("Lantern Street")) """<a class="series" href="/s/lantern-tales"><img src="/c.png">Lantern Street Tales</a><a class="series" href="/s/lantern"><img src="/c.png">Lantern Street</a>""".toByteArray() else "<p>None".toByteArray() }
                at == "/s/lantern/chapters" -> (chapters downTo 1).joinToString(",", "[", "]") { """{"number":$it,"title":"Chapter $it: ${listOf("The first lamp", "Fog", "Somebody else", "Oil", "The keeper", "Home")[(it - 1) % 6]}","group":"Harbour Scans"}""" }.toByteArray()
                Regex("/chapter/[\\d.]+").matches(at) -> "<script>2 * 2</script>".toByteArray()
                at.startsWith("/chapter/") && at.endsWith(".png") -> if (ours) Told.page(at.substringAfterLast('/').removeSuffix(".png").toInt()) else ByteArray(0)
                at.startsWith("/chapter/") -> "<img src='$at.png'>".toByteArray()
                else -> ByteArray(0)
            }
            if (guarded && !at.endsWith("json") && !at.endsWith("apk")) x.responseHeaders.add("cf-mitigated", "challenge")
            x.sendResponseHeaders(if (b.isEmpty()) 404 else if (guarded && !at.endsWith("json") && !at.endsWith("apk")) 403 else 200, if (b.isEmpty()) -1 else b.size.toLong()); x.responseBody.use { it.write(b) }
        }; executor = java.util.concurrent.Executors.newCachedThreadPool(); start()
    }
    @org.junit.After fun stopSite() = site.stop(0)
    private fun there(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun turn(x: Float) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(width * x, height * 0.5f)) }; compose.mainClock.advanceTimeBy(500); settle(30) }

    private fun closeSheet() { compose.runOnIdle { org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }; until("the sheet closes") { compose.onAllNodes(androidx.compose.ui.test.isDialog()).fetchSemanticsNodes().isEmpty() }; settle(10) }

    @Test fun chaptersFromAnExtension() {
        // Extensions only start in an app that's ready for them.
        assertNotNull(container); val home = "http://127.0.0.1:${site.address.port}"; app.getSharedPreferences("source_${Lighthouse().id}", 0).edit().putString("address", home).commit()
        fill(); run { container.reads.add(container.works.front(Print.MANGA).first[0]) }; show(); tap("Manga and light novels"); until("mine") { there("Want to read") }; press("Lantern Street"); press("Chapters"); until("nobody") { there("No extensions yet") }; shot("chapters-none"); press("Add extensions")
        compose.onNode(hasSetTextAction()).performTextInput("$home/index.min.json"); press("Add"); until("list") { there("Moonreader") }; assertFalse("Hidden at first", there("Late Night")); compose.onNodeWithText("Made for another version of Mihon").assertExists(); shot("extensions-list", true)
        compose.onAllNodesWithText("Add")[1].performClick(); until("asks") { there("Do you trust Harbour extensions?") }; shot("extensions-trust", true); assertTrue(container.extensions.state.value!!.installed.isEmpty()); press("Trust and add"); until("added") { compose.onAllNodesWithContentDescription("Added").fetchSemanticsNodes().isNotEmpty() }
        closeSheet(); shot("extensions"); tap("Through your server"); until("not signed in") { there("Turn on Sync in Settings first") }; shot("extensions-server"); assertFalse(container.through.isOn); tap("Settings of Lighthouse"); until("settings") { there("Smaller pictures") }; shot("extension-settings", true); press("Oldest"); assertEquals("old", app.getSharedPreferences("source_${Lighthouse().id}", 0).getString("order", null))
        closeSheet(); guarded = true; tap("Back"); until("the site opens by itself") { there("This closes by itself once the site lets you in") }; tap("Back"); until("guard") { there("Open the site") }; settle(20); shot("chapters-guarded")
        press("Open the site"); until("again") { there("This closes by itself once the site lets you in") }; settle(20); guarded = false; android.webkit.CookieManager.getInstance().setCookie(home, "cf_clearance=x"); until("found") { compose.mainClock.advanceTimeBy(100); there("Same name") }; shot("chapters-found")
        press("Lantern Street Tales"); until("wrong one") { there("Can't get the chapters") }; press("0 chapters · Change"); until("again") { there("Same name") }; press("Same name"); until("chapters") { there("Read chapter 1") }; shot("chapters")
        tap("More about Chapter 3: Somebody else"); shot("chapter-more", true); press("Mark all before it as read"); settle(30); press("Read chapter 3"); until("pages") { compose.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty() }; settle(40); shot("chapter-page")
        repeat(3) { turn(0.1f) }; val f = { container.reads.kept.value!!.works.first().chapters!! }; assertEquals(setOf("1", "2", "3"), f().read)
        turn(0.1f); until("end") { there("You finished chapter 3") }; shot("chapter-end", true); press("Read chapter 4"); until("next") { compose.onAllNodesWithContentDescription("Page 1").fetchSemanticsNodes().isNotEmpty() }; settle(30)
        turn(0.1f); assertEquals("4" to 1, f().at to f().page)
        turn(0.5f); compose.onNodeWithText("Page 2 of 4").assertExists(); shot("chapter-bar"); tap("Back"); until("where you are") { there("Page 2 · Sep 13, 2020 · Harbour Scans") }; chapters = 7; tap("More"); press("Look for new chapters"); until("new") { there("7 chapters · Change") }; shot("chapters-reading"); tap("Back"); until("front") { there("Chapter 4") }; shot("manga-chapters")
        var other = ""; run { other = container.works.front(Print.MANGA).first[1].title }; press(other); until("its chapters first, now that there are extensions") { there("Search by another name") }; shot("chapters-first")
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
