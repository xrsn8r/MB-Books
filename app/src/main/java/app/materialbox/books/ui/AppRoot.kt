@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.materialbox.books.ui

import app.materialbox.books.data.StartPage
import app.materialbox.books.details.Origin
import app.materialbox.books.details.Print
import app.materialbox.common.GlassPage
import app.materialbox.common.LiquidDock
import app.materialbox.common.LiquidDockMargin
import app.materialbox.common.LocalLiquidApp
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.NavBarItem
import app.materialbox.common.liquidDockHeight
import app.materialbox.common.liquidSource
import app.materialbox.common.rememberLiquidSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.mutableIntStateOf
import app.materialbox.books.details.workId
import app.materialbox.books.details.Work
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.materialbox.books.addons.Addons
import app.materialbox.books.data.AppJson
import app.materialbox.books.data.Book
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Genre
import app.materialbox.books.player.Heard
import app.materialbox.common.LocalSheetBackdrop
import app.materialbox.common.SheetBackdrop
import app.materialbox.common.SlidingPage
import app.materialbox.common.attempt
import app.materialbox.common.rememberPageSlides
import app.materialbox.common.sheetBackdrop
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable internal data object HomeRoute
@Serializable internal data object SearchRoute
@Serializable internal data object LibraryRoute
@Serializable internal data object SettingsRoute
@Serializable internal data object AddonsRoute
@Serializable internal data object ExtensionsRoute
@Serializable internal data object PluginsRoute
@Serializable internal data class ChapterRoute(val work: String, val key: String)
@Serializable internal data class SiteRoute(val url: String, val check: Boolean = false)
@Serializable internal data class BookRoute(val book: String)
@Serializable internal data object WorksRoute
@Serializable internal data class WorkRoute(val work: String)
@Serializable internal data class ReadRoute(val id: String, val at: Int = -1)
@Serializable internal data class GenreRoute(val genre: String)
@Serializable internal data class ListRoute(val addon: String, val id: String, val title: String)

/** Where pages can take you. */
class Go(
    val book: (BookInfo) -> Unit, val read: (id: String, at: Int?) -> Unit, val player: () -> Unit, val search: () -> Unit, val addons: () -> Unit, val genre: (Genre) -> Unit, val shelf: (Addons.Shelf) -> Unit,
    /** Does something slow, and tells what came of it at the bottom of the screen. */ val say: (String, suspend () -> String) -> Unit, val work: (Work) -> Unit,
    val extensions: () -> Unit, val chapter: (work: String, key: String) -> Unit, /** Shows a site in the app itself. */ val site: (String) -> Unit, /** The same, to be let in: it closes by itself then. */ val check: (String) -> Unit, val plugins: () -> Unit,
)
val LocalGo = staticCompositionLocalOf<Go> { error("Go not provided") }

private val tabs = listOf(DockItem("Home", Icons.Rounded.Home, Icons.Rounded.Home), DockItem("Search", Icons.Rounded.Search, Icons.Rounded.Search), DockItem("Library", ReadIcon, ReadIcon), DockItem("Manga and light novels", MangaIcon, MangaIcon), DockItem("Settings", Icons.Rounded.Tune, Icons.Rounded.Tune))
private val routes = listOf(HomeRoute, SearchRoute, LibraryRoute, WorksRoute, SettingsRoute)
private val StartPage.tab get() = when (this) { StartPage.HOME -> 0; StartPage.LIBRARY -> 2; StartPage.MANGA, StartPage.NOVELS -> 3 }
private fun tabOf(e: NavBackStackEntry?) = routes.indexOfFirst { e?.destination?.hasRoute(it::class) == true }
private fun hasDock(e: NavBackStackEntry?) = e?.destination?.let { !it.hasRoute<ReadRoute>() && !it.hasRoute<ChapterRoute>() && !it.hasRoute<AddonsRoute>() && !it.hasRoute<ExtensionsRoute>() && !it.hasRoute<PluginsRoute>() && !it.hasRoute<SiteRoute>() } ?: true

private val LocalDockRoom = staticCompositionLocalOf { 0.dp }
/** How much of the bottom of a page is under the bar. */
@Composable fun dockRoom() = LocalDockRoom.current + 14.dp

@Composable
fun AppRoot() {
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val nav = rememberNavController(); val entry by nav.currentBackStackEntryAsState()
    val books by app.library.books.collectAsLive(); val now by app.listening.now.collectAsLive()
    val haze = remember { HazeState() }; val backdrop = remember { SheetBackdrop() }; val sheet = remember { PlayerSheet(scope) }
    var query by rememberSaveable { mutableStateOf("") }; var seek by rememberSaveable { mutableStateOf("") }; var said by remember { mutableStateOf<String?>(null) }
    // The last audiobook stays in the bar, also when nothing was played since the app opened.
    val heard = books?.let { all -> all.firstOrNull { it.id == now.book && it.audio != null } ?: all.filter { it.audio != null && it.listenedLast && it.shelf == ShelfKind.READING }.maxByOrNull { it.opened } }
    // Chosen in Settings, it counts from the next time the app opens.
    val first = rememberSaveable { (app.prefs.value.value?.start ?: StartPage.HOME).tab }
    fun tab(i: Int) {
        // Chosen from a page further in, a tab leads back to its beginning. The first one is under every other tab, so it only counts when it's alone.
        val inside = i != first || (routes - routes[first]).none { runCatching { nav.getBackStackEntry(it) }.isSuccess }
        if (inside && nav.popBackStack(routes[i], inclusive = false)) return
        nav.navigate(routes[i]) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
    }
    val ask = askToNotify()
    val go = remember(nav) {
        val work = { w: Work -> nav.navigate(WorkRoute(AppJson.encodeToString(w.copy(tomes = emptyList())))) { launchSingleTop = true } }
        Go({ b -> if (b.code != null) app.reads.kept.value?.works?.firstOrNull { it.work.id == b.workId }?.let { work(it.work) } ?: Unit else nav.navigate(BookRoute(AppJson.encodeToString(b))) { launchSingleTop = true } }, { id, at -> nav.navigate(ReadRoute(id, at ?: -1)) { launchSingleTop = true } }, { ask(); sheet.open() }, { tab(1) }, { nav.navigate(AddonsRoute) { launchSingleTop = true } }, { nav.navigate(GenreRoute(it.name)) }, { nav.navigate(ListRoute(it.addon.id, it.id, it.title)) },
            { first, work -> scope.launch { said = first; said = attempt { work() }.getOrElse { it.message ?: "That didn't work" }; delay(3500); said = null } }, work,
            { nav.navigate(ExtensionsRoute) { launchSingleTop = true } }, { w, k -> nav.navigate(ChapterRoute(w, k)) { launchSingleTop = true } }, { nav.navigate(SiteRoute(it)) { launchSingleTop = true } }, { nav.navigate(SiteRoute(it, true)) { launchSingleTop = true } }, { nav.navigate(PluginsRoute) { launchSingleTop = true } })
    }
    LaunchedEffect(Unit) { app.news.collect { said = it; delay(3500); if (said == it) said = null } }
    LaunchedEffect(Unit) { app.listening.connect(); app.opened.collect { uri -> go.say("Adding…") { val b = app.scope.async { app.import(listOf(uri)) }.await(); go.book(b.info); "Added ${b.info.title}" } } }
    LaunchedEffect(Unit) {
        app.asked.collect { (title, item) ->
            sheet.close(); go.say("Looking for the book…") {
                when (val o = app.scope.async { app.origins.find(title, item) }.await()) { is Origin.ABook -> { go.book(o.info); "The book of $title" }; is Origin.AWork -> { go.work(o.work); "The ${if (o.work.print == Print.NOVEL) "light novel" else "manga"} of $title" }; null -> { query = title; tab(1); "No book is known for it. Here's a search." } }
            }
        }
    }
    val fetching by app.fetching.state.collectAsLive(); LaunchedEffect(fetching.isNotEmpty()) { if (fetching.isNotEmpty()) ask() }
    val at = tabOf(entry); val seeks = at == 1 || at == 3; val top = heard != null || seeks; val typing = seeks && WindowInsets.isImeVisible
    // In the Liquid glass style Search isn't among the tabs, and manga has its field once you ask for it.
    val glass = LocalLiquidGlass.current; val pages = rememberLiquidSource(); val behind = rememberLiquidSource(); var folded by remember { mutableStateOf(false) }; var seeking by rememberSaveable { mutableStateOf(false) }; var last by rememberSaveable { mutableIntStateOf(first) }
    LaunchedEffect(entry) { folded = false; if (at >= 0 && at != 1) last = at; if (at != 3) seeking = false }
    val scrolls = remember { object : NestedScrollConnection { override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset { if (available.y < -6f) folded = true else if (available.y > 6f) folded = false; return Offset.Zero } } }
    val room = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (glass) liquidDockHeight(heard != null) else dockHeight(top)
    val slides = rememberPageSlides(::tabOf); val page = Modifier.background(MaterialTheme.colorScheme.background)
    CompositionLocalProvider(LocalGo provides go, LocalSheetBackdrop provides backdrop, LocalDockRoom provides room, LocalLiquidApp provides pages.takeIf { glass }) {
        BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(scrolls).background(MaterialTheme.colorScheme.background)) {
            val height = constraints.maxHeight.toFloat()
            // Always there: added while a sheet opens, the page would for one frame be drawn into itself, which ends the app. It records only for an open sheet.
            NavHost(nav, routes[first], Modifier.fillMaxSize().then(if (glass) Modifier.liquidSource(pages) else Modifier.hazeSource(haze).sheetBackdrop(always = true)), enterTransition = slides.enter, exitTransition = slides.exit, popEnterTransition = slides.popEnter, popExitTransition = slides.popExit, predictivePopEnterTransition = slides.swipeEnter, predictivePopExitTransition = slides.swipeExit) {
                composable<HomeRoute> { SlidingPage(slides, page) { GlassPage { HomeScreen(dockRoom()) } } }
                composable<SearchRoute> { SlidingPage(slides, page) { GlassPage { SearchScreen(query, dockRoom()) } } }
                composable<LibraryRoute> { SlidingPage(slides, page) { GlassPage { LibraryScreen(dockRoom()) } } }
                composable<WorksRoute> { SlidingPage(slides, page) { GlassPage { WorksScreen(seek, dockRoom()) } } }
                composable<WorkRoute> { e -> SlidingPage(slides, page) { GlassPage { val w = remember { AppJson.decodeFromString<Work>(e.toRoute<WorkRoute>().work) }; WorkScreen(w) { nav.popBackStack() } } } }
                composable<SettingsRoute> { SlidingPage(slides, page) { GlassPage { SettingsScreen(dockRoom()) } } }
                composable<BookRoute> { e -> SlidingPage(slides, page) { GlassPage { val b = remember { AppJson.decodeFromString<BookInfo>(e.toRoute<BookRoute>().book) }; BookScreen(b) { nav.popBackStack() } } } }
                composable<ReadRoute> { e -> val r = e.toRoute<ReadRoute>(); SlidingPage(slides, page) { ReaderScreen(r.id, r.at.takeIf { it >= 0 }, { nav.popBackStack() }) { go.player() } } }
                composable<AddonsRoute> { SlidingPage(slides, page) { GlassPage { AddonsScreen { nav.popBackStack() } } } }
                composable<ExtensionsRoute> { SlidingPage(slides, page) { GlassPage { ExtensionsScreen { nav.popBackStack() } } } }
                composable<PluginsRoute> { SlidingPage(slides, page) { GlassPage { PluginsScreen { nav.popBackStack() } } } }
                composable<ChapterRoute> { e -> val r = e.toRoute<ChapterRoute>(); SlidingPage(slides, page) { ChapterScreen(r.work, r.key) { nav.popBackStack() } } }
                composable<SiteRoute> { e -> SlidingPage(slides, page) { val r = e.toRoute<SiteRoute>(); SiteScreen(r.url, r.check) { nav.popBackStack() } } }
                composable<GenreRoute> { e -> val g = Genre.valueOf(e.toRoute<GenreRoute>().genre); SlidingPage(slides, page) { GlassPage { ShelfScreen(g.title, { app.genres.load(g) }) { nav.popBackStack() } } } }
                composable<ListRoute> { e -> val r = e.toRoute<ListRoute>(); SlidingPage(slides, page) { GlassPage { ShelfScreen(r.title, { app.addons.state.value?.books?.firstOrNull { it.addon.id == r.addon }?.let { a -> app.addons.open(Addons.Shelf(a.addon, r.id, r.title)) }.orEmpty().map { BookInfo(it.title, it.author, about = it.about, cover = it.cover) } }) { nav.popBackStack() } } } }
            }
            AnimatedVisibility(hasDock(entry), Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                val focus = LocalFocusManager.current
                if (glass) {
                    val shown = listOf(0, 2, 3, 4); val searching = at == 1 || at == 3 && seeking
                    LiquidDock(
                        shown.map { i -> tabs[i].let { NavBarItem(if (i == 3) "Manga" else it.label, it.icon, it.selectedIcon) } }, shown.indexOf(last).coerceAtLeast(0),
                        { i -> focus.clearFocus(); if (seeking) { seeking = false; seek = "" } else if (shown[i] != at) tab(shown[i]) }, pages, folded, searching, { folded = false }, { if (at == 3) seeking = true else tab(1) },
                        Modifier.imePadding().then(if (WindowInsets.isImeVisible) Modifier else Modifier.navigationBarsPadding()).padding(start = LiquidDockMargin, end = LiquidDockMargin, bottom = LiquidDockMargin),
                        field = { DockSearch(if (at == 3) seek else query, { if (at == 3) seek = it else query = it }, { focus.clearFocus() }, null, if (at == 3) "Manga and light novels" else "Titles and authors", alone = true) },
                        player = heard?.takeIf { !typing }?.let { h -> { small -> MiniPlayer(h, now, Modifier.dragsSheet(sheet, height), small) { sheet.open() } } },
                    )
                } else Dock(tabs, at, { i -> if (i == at) { if (i == 1) query = "" else if (i == 3) seek = "" } else tab(i) }, haze, folded = typing, Modifier.imePadding().navigationBarsPadding().padding(DockMargin), top = if (seeks) ({
                    DockSearch(if (at == 1) query else seek, { if (at == 1) query = it else seek = it }, { focus.clearFocus() }, heard?.let { h -> { BookCover(h.info, h.cover, Modifier.padding(end = 6.dp).height(42.dp).clickable(onClickLabel = "Open the player") { sheet.open() }, RoundedCornerShape(7.dp), spine = false) } }, if (at == 1) "Titles and authors" else "Manga and light novels")
                }) else heard?.let { h -> { MiniPlayer(h, now, Modifier.dragsSheet(sheet, height)) { sheet.open() } } })
            }
            OfferAccount()
            AnimatedVisibility(said != null, Modifier.align(Alignment.BottomCenter).padding(bottom = room + 26.dp), enter = fadeIn(), exit = fadeOut()) { var last by remember { mutableStateOf("") }; said?.let { last = it }; Box(Modifier.padding(horizontal = 24.dp).frosted(null, CircleShape).padding(22.dp, 13.dp)) { Text(last, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 2) } }
            if (sheet.shown && heard != null) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = (1f - sheet.open.value) * size.height; shape = RoundedCornerShape((36 * (1f - sheet.open.value)).dp); clip = true }.then(if (glass) Modifier.liquidSource(behind) else Modifier.sheetBackdrop(1f, always = true))) { CompositionLocalProvider(LocalLiquidApp provides behind.takeIf { glass }) { ListeningPage(heard, sheet, height) } }
                BackHandler { sheet.close() }
            }
        }
    }
}

/** What you're listening to, in the bottom bar. Pulled up it becomes the whole page. */
@Composable
private fun MiniPlayer(b: Book, now: Heard, modifier: Modifier, /** Between two round buttons. */ small: Boolean = false, onOpen: () -> Unit) {
    val listening = LocalAppContainer.current.listening; val live = now.book == b.id; val audio = b.audio ?: return
    val at = if (live) rememberPlace(now) else b.heardToMs; val c = audio.chapters.getOrNull(audio.chapterAt(at)); val line = if (LocalLiquidGlass.current) Color.Transparent else ink.copy(alpha = 0.1f)
    Row(modifier.fillMaxSize().clickable(onClickLabel = "Open the player", onClick = onOpen).drawBehind { drawLine(line, Offset(20.dp.toPx(), size.height), Offset(size.width - 20.dp.toPx(), size.height), 1.dp.toPx()) }.padding(start = if (small) 14.dp else 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BookCover(b.info, b.cover, Modifier.height(if (small) 40.dp else 48.dp), RoundedCornerShape(6.dp), spine = false)
        Column(Modifier.weight(1f).padding(horizontal = 13.dp)) {
            Text(b.info.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.problem?.takeIf { live } ?: listOfNotNull(c?.title?.let(::chapterName), "${spoken((c?.endMs ?: audio.lengthMs) - at)} left").joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (live && !small) RoundButton(Icons.Rounded.Replay30, "Back 30 seconds", size = 48.dp, fill = Color.Transparent) { listening.skip(-30_000) }
        RoundButton(if (live && now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (live && now.playing) "Pause" else "Play", size = 52.dp, fill = Color.Transparent) { if (live) listening.toggle() else listening.play(b) }
    }
}

/** Asks once whether it may show downloads and the player in the notifications. */
@Composable
private fun askToNotify(): () -> Unit {
    val context = LocalContext.current; val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var asked by rememberSaveable { mutableStateOf(false) }
    return { if (!asked && Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) { asked = true; launcher.launch(Manifest.permission.POST_NOTIFICATIONS) } }
}
