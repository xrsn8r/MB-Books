package app.materialbox.books.ui

import app.materialbox.books.details.workId
import app.materialbox.books.details.Work
import app.materialbox.books.details.Print
import app.materialbox.books.details.BookInfo
import app.materialbox.books.data.Reads
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Book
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

/** A book, or a whole series of manga or light novels. */
private class Kept(val id: String, val info: BookInfo, val cover: String?, val shelf: ShelfKind, val at: Long, val here: Boolean, val part: Float?, val audio: Boolean, val work: Work?)

private fun kept(books: List<Book>, works: List<Followed>): List<Kept> {
    val (volumes, own) = books.partition { it.info.code != null }; val by = volumes.groupBy { it.info.workId }
    return (own.map { Kept(it.id, it.info, it.cover, it.shelf, maxOf(it.opened, it.added), it.here, it.part, it.audio != null, null) } + works.map { f ->
        val w = f.work; val mine = by[w.id].orEmpty()
        // How much of the whole series, where its volumes are counted and you don't read it by the chapter.
        val part = if (w.known == 0 || Reads.byChapter(f, mine)) null else (mine.sumOf { if (it.shelf == ShelfKind.FINISHED) 1.0 else if (it.shelf == ShelfKind.READING) it.part.toDouble() else 0.0 } / w.known).toFloat().coerceAtMost(1f)
        Kept(w.id, w.face, w.cover, f.shelf, maxOf(f.opened, f.added), mine.any { it.here }, part, false, w)
    }).sortedByDescending { it.at }
}

@Composable
fun LibraryScreen(room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current
    val every by app.library.books.collectAsLive(); val works by app.reads.kept.collectAsLive(); val books = remember(every) { every?.filter { it.info.code == null } } ?: return
    val all = remember(every, works) { kept(every.orEmpty(), works?.works.orEmpty()) }
    /** Empty for everything; a shelf; "books" or what's printed; "here" for what's on the phone, "series" for whole series of books. */
    var kind by rememberSaveable { mutableStateOf("") }
    val kept by app.series.kept.collectAsLive()
    val series = remember(books) { books.filter { it.series?.known == true }.groupBy { seriesKey(it.series!!.name, it.info.author) }.values.sortedByDescending { l -> l.maxOf { maxOf(it.opened, it.added) } } }
    val shown = all.filter { when (kind) { "" -> true; "series" -> false; "here" -> it.here; "books" -> it.work == null; else -> it.shelf.name == kind || it.work?.print?.name == kind } }
    Backdrop(all.firstOrNull()?.cover, strength = 0.75f, until = 0.4f)
    LazyVerticalGrid(GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp, WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + pageTop(), 24.dp, room + 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.wide(24.dp)) {
                PageTitle("Library") { AddFiles { RoundButton(Plus, "Add books from this phone", onClick = it) } }
                Pills(listOf("" to "All", "books" to "Books") + Print.entries.map { it.name to it.title } + ShelfKind.entries.map { it.name to it.title } + ("series" to "Series") + ("here" to "Offline"), kind, Modifier.padding(top = 14.dp, bottom = 14.dp)) { kind = it }
            }
        }
        if (kind == "series") items(series, key = { "series " + it.first().id }, span = { GridItemSpan(maxLineSpan) }) { l -> SeriesCard((l.firstOrNull { it.series!!.id != null } ?: l.first()).series!!.name, l, kept?.of(l.first()), Modifier.wide(6.dp).padding(bottom = 10.dp).animateItem()) }
        if (kind == "series" && series.isEmpty() && books.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Nothing("No series yet", "Series of the books in your library show up here. You can also fill one in from the menu of a book.", Modifier.padding(top = 60.dp)) }
        else if (shown.isEmpty() && series.none { kind == "series" }) item(span = { GridItemSpan(maxLineSpan) }) { if (all.isEmpty()) Nothing("Your library is empty", "Books, manga and light novels you want to read, are reading or have finished all live here.", Modifier.padding(top = 60.dp)) { PillButton("Find a book", Icons.Rounded.Search, bright = true, onClick = go.search) } else if (Print.entries.any { it.name == kind }) Nothing(if (kind == Print.MANGA.name) "No manga yet" else "No light novels yet", "Series you keep on the page for manga and light novels show up here too.", Modifier.padding(top = 60.dp)) else Nothing("Nothing here", "Nothing in your library fits this.", Modifier.padding(top = 60.dp)) }
        items(shown, key = { it.id }) { b -> SmallBook(b.info, b.cover, Modifier.animateItem(), b.part, b.audio) { b.work?.let(go.work) ?: go.book(b.info) } }
    }
}

/** Wider than the padding around it, up to both edges. */
private fun Modifier.wide(by: Dp) = layout { m, c -> val x = by.roundToPx() * 2; val p = m.measure(c.copy(minWidth = c.maxWidth + x, maxWidth = c.maxWidth + x)); layout(c.maxWidth, p.height) { p.place(-x / 2, 0) } }
