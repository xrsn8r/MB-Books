package app.materialbox.books.ui

import app.materialbox.books.details.seriesKey
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.ShelfKind

@Composable
fun LibraryScreen(room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current
    val all by app.library.books.collectAsLive(); val books = remember(all) { all?.filter { it.info.code == null } } ?: return
    /** Empty for everything; "here" for what's on the phone, "series" for whole series. */
    var kind by rememberSaveable { mutableStateOf("") }
    val kept by app.series.kept.collectAsLive()
    val series = remember(books) { books.filter { it.series?.known == true }.groupBy { seriesKey(it.series!!.name, it.info.author) }.values.sortedByDescending { l -> l.maxOf { maxOf(it.opened, it.added) } } }
    val shown = if (kind == "series") emptyList() else books.filter { kind == "" || (if (kind == "here") it.here else it.shelf.name == kind) }.sortedByDescending { maxOf(it.opened, it.added) }
    val lit = remember(books) { books.maxByOrNull { maxOf(it.opened, it.added) }?.cover }
    Backdrop(lit, strength = 0.75f, until = 0.4f)
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp, WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + pageTop(), 24.dp, room + 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.wide(24.dp)) {
                PageTitle("Library") { AddFiles { RoundButton(Plus, "Add books from this phone", onClick = it) } }
                Pills(listOf("" to "All") + ShelfKind.entries.map { it.name to it.title } + ("series" to "Series") + ("here" to "Offline"), kind, Modifier.padding(top = 14.dp, bottom = 14.dp)) { kind = it }
            }
        }
        if (kind == "series") items(series, key = { "series " + it.first().id }, span = { GridItemSpan(maxLineSpan) }) { l -> SeriesCard((l.firstOrNull { it.series!!.id != null } ?: l.first()).series!!.name, l, kept?.of(l.first()), Modifier.wide(6.dp).padding(bottom = 10.dp).animateItem()) }
        if (kind == "series" && series.isEmpty() && books.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing("No series yet", "Series of the books in your library show up here. You can also fill one in from the menu of a book.", Modifier.padding(top = 60.dp)) }
        else if (shown.isEmpty() && series.none { kind == "series" }) item(span = { GridItemSpan(maxLineSpan) }) { if (books.isEmpty()) Nothing("Your library is empty", "Books you want to read, are reading or have finished all live here.", Modifier.padding(top = 60.dp)) { PillButton("Find a book", Icons.Rounded.Search, bright = true, onClick = go.search) } else Nothing("Nothing here", "None of your books fit this.", Modifier.padding(top = 60.dp)) }
        items(shown, key = { it.id }) { b -> SmallBook(b.info, b.cover, Modifier.animateItem(), b.part, b.audio != null) { go.book(b.info) } }
    }
}

/** Wider than the padding around it, up to both edges. */
private fun Modifier.wide(by: Dp) = layout { m, c -> val x = by.roundToPx() * 2; val p = m.measure(c.copy(minWidth = c.maxWidth + x, maxWidth = c.maxWidth + x)); layout(c.maxWidth, p.height) { p.place(-x / 2, 0) } }
