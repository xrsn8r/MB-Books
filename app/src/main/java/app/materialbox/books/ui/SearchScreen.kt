package app.materialbox.books.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.addons.Addons
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Genre
import app.materialbox.common.attempt
import java.time.LocalDate
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(query: String, room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val focus = LocalFocusManager.current
    val kept by app.genres.state.collectAsLive(); val shelf by app.addons.state.collectAsLive()
    // Another genre up front every day.
    val today = Genre.entries[(LocalDate.now().toEpochDay() % Genre.entries.size).toInt()]
    LaunchedEffect(Unit) { (listOf(today) + (Genre.entries - today)).forEach { app.genres.load(it) } }
    var found by remember { mutableStateOf<Result<List<BookInfo>>?>(null) }; var asked by remember { mutableStateOf("") }; var ways by remember { mutableStateOf<BookInfo?>(null) }
    LaunchedEffect(query) {
        val q = query.trim(); if (q == asked && found != null) return@LaunchedEffect
        if (q.length < 2) { found = null; asked = ""; return@LaunchedEffect }
        delay(450); val answer = attempt { app.find.search(q) }; found = answer; asked = q
    }
    // The same few books lead many genres, so each tile takes one that no other has.
    val covers = remember(kept) { val used = HashSet<String>(); Genre.entries.associateWith { g -> kept?.by?.get(g)?.books?.firstOrNull { used.add(it.key) } } }
    val top = kept?.by?.get(today)?.books.orEmpty().take(10); val results = found?.getOrNull(); val typing = query.trim().length >= 2
    Backdrop((if (typing) results?.firstOrNull() else top.firstOrNull())?.cover, strength = 0.7f, until = 0.42f)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 18.dp, bottom = room + 10.dp)) {
        item { PageTitle("Search", Modifier.heightIn(min = 48.dp)); Spacer(Modifier.height(14.dp)) }
        if (typing) {
            if (found?.isFailure == true) item { Nothing("Can't search right now", found?.exceptionOrNull()?.message.orEmpty(), Modifier.padding(top = 50.dp)) }
            else if (results == null) item { Box(Modifier.fillMaxWidth().padding(50.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) } }
            else {
                items(results, key = { it.key }) { b -> Found(b) { focus.clearFocus(); go.book(b) } }
                if (asked == query.trim()) item { Line(if (results.isEmpty()) "Nobody knows this one" else "Not what you meant?", "Look for “$asked” in your addons", Modifier.padding(horizontal = 6.dp), { ways = BookInfo(asked, null) }, { Icon(Icons.Rounded.Extension, null, tint = quiet) }) }
            }
        } else {
            if (top.isNotEmpty()) item {
                Heading("Popular in ${today.title}")
                LazyRow(Modifier.padding(top = 16.dp, bottom = 28.dp), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(top, key = { _, b -> b.key }) { i, b ->
                        Box(Modifier.width(if (i == 9) 176.dp else 146.dp)) {
                            Text("${i + 1}", Modifier.align(Alignment.BottomStart).offset(x = (-4).dp, y = 14.dp), style = MaterialTheme.typography.displayLarge.copy(fontSize = 104.sp, letterSpacing = (-6).sp), color = ink.copy(alpha = 0.16f), maxLines = 1, softWrap = false)
                            BookCover(b, b.cover, Modifier.align(Alignment.CenterEnd).width(104.dp).clickable(onClickLabel = b.title) { go.book(b) }.semantics { contentDescription = "${i + 1}: ${b.title}" }, RoundedCornerShape(12.dp), spine = false)
                        }
                    }
                }
            }
            item { Heading("Browse", Modifier.padding(bottom = 14.dp)) }
            items(Genre.entries.chunked(2)) { pair ->
                Row(Modifier.padding(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { g -> Tile(g, covers[g]) { go.genre(g) } }; if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (shelf?.books?.any { it.on } == true) item { AddonShelves() }
        }
    }
    ways?.let { CopiesSheet(it, false) { ways = null } }
}

@Composable
private fun RowScope.Tile(g: Genre, book: BookInfo?, onClick: () -> Unit) = Box(Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(20.dp)).background(Color(g.colour)).clickable(onClick = onClick)) {
    if (book != null) BookCover(book, book.cover, Modifier.align(Alignment.BottomEnd).offset((-2).dp, 26.dp).width(62.dp).rotate(14f), RoundedCornerShape(8.dp), spine = false)
    Text(g.title, Modifier.padding(16.dp, 15.dp), style = MaterialTheme.typography.titleMedium, color = Color.White)
}

/** The lists your addons have themselves. */
@Composable
private fun AddonShelves() {
    val app = LocalAppContainer.current; val go = LocalGo.current; val state by app.addons.state.collectAsLive()
    val shelves by produceState(emptyList<Addons.Shelf>(), state?.books?.map { it.addon.id to it.on }) { value = attempt { app.addons.shelves() }.getOrDefault(emptyList()) }
    if (shelves.isEmpty()) return
    Heading("From your addons", Modifier.padding(top = 26.dp, bottom = 8.dp))
    shelves.take(30).forEach { s -> Line(s.title, s.addon.name, Modifier.padding(horizontal = 6.dp), { go.shelf(s) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) } }
}

@Composable
private fun Found(b: BookInfo, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    BookCover(b, b.cover ?: b.square, Modifier.width(56.dp), RoundedCornerShape(8.dp), spine = false); Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(b.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(b.author, b.year?.toString()).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (b.square != null) Row(verticalAlignment = Alignment.CenterVertically) { Icon(ListenIcon, null, Modifier.size(14.dp), tint = quiet); Text(" Also an audiobook", style = MaterialTheme.typography.bodySmall, color = quiet) }
    }
}

/** All of one genre, or of one list from an addon. */
@Composable
fun ShelfScreen(title: String, load: suspend () -> List<BookInfo>, onBack: () -> Unit) {
    val go = LocalGo.current; var again by remember { mutableIntStateOf(0) }
    val books by produceState<Result<List<BookInfo>>?>(null, again) { value = null; value = attempt { load() } }
    val grid = rememberLazyGridState(); val list = books?.getOrNull().orEmpty().distinctBy { it.key }
    Backdrop(list.firstOrNull()?.cover, strength = 0.7f, until = 0.4f)
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), grid, contentPadding = PaddingValues(24.dp, WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, 24.dp, dockRoom()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Text(title, Modifier.padding(bottom = 14.dp), style = MaterialTheme.typography.headlineLarge, color = ink) }
        if (books == null) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) } }
        else if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing("Nothing to show", books?.exceptionOrNull()?.message ?: "This list can't be loaded right now.", Modifier.padding(top = 40.dp)) { PillButton("Try again", null) { again++ } } }
        items(list, key = { it.key }) { b -> SmallBook(b, b.cover ?: b.square) { go.book(b) } }
    }
    TopVeil(grid.canScrollBackward)
    RoundButton(BackIcon, "Back", Modifier.statusBarsPadding().padding(18.dp, 8.dp), onClick = onBack)
}
