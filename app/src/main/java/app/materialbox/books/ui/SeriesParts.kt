package app.materialbox.books.ui

import app.materialbox.books.data.Reads
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Book
import app.materialbox.books.data.NextBook
import app.materialbox.books.data.SeriesShelf
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.InSeries
import app.materialbox.books.details.Series
import app.materialbox.books.details.SeriesBook
import app.materialbox.books.details.numberText
import app.materialbox.books.details.seriesKey
import kotlinx.coroutines.launch

/** "Book 2 of The Harbour". */
fun InSeries.words() = if (number == null) "Part of $name" else "Book ${numberText(number)} of $name"

/** What comes after [b], as soon as that's known. */
@Composable
fun rememberNext(b: Book): NextBook? {
    val app = LocalAppContainer.current; val books by app.library.books.collectAsLive(); val kept by app.series.kept.collectAsLive(); val works by app.reads.kept.collectAsLive()
    return remember(b.id, b.series, books, kept, works) { if (b.info.code != null) Reads.next(b, works?.works.orEmpty(), books.orEmpty()) else SeriesShelf.next(b, books.orEmpty(), kept) }
}

/** A book of a series, as a row: what it is, and how far you are with it. */
@Composable
fun SeriesRow(x: SeriesBook, mine: Book?, here: Boolean, onClick: () -> Unit) = Line(
    mine?.info?.title ?: x.info.title,
    listOfNotNull(x.number?.let { "Book ${numberText(it)}" }, when {
        here -> "You're looking at it"; mine?.shelf == ShelfKind.FINISHED -> "Finished"; mine?.shelf == ShelfKind.READING && mine.part > 0f -> percent(mine.part); mine?.here == true -> "On this phone"; mine != null -> "Want to read"
        !SeriesShelf.out(x) -> "Not out yet"; else -> x.info.year?.toString()
    }).joinToString(" · "), Modifier.padding(horizontal = 6.dp), onClick,
    start = { BookCover(mine?.info ?: x.info, mine?.cover ?: x.info.cover, Modifier.width(44.dp), RoundedCornerShape(7.dp), spine = false) },
) { if (mine?.shelf == ShelfKind.FINISHED) Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary) }

/** What to read next, with one button that does it. */
@Composable
fun NextUp(n: NextBook, audio: Boolean, modifier: Modifier = Modifier, onLeave: () -> Unit = {}) {
    val app = LocalAppContainer.current; val go = LocalGo.current; var choosing by remember { mutableStateOf(false) }; val b = n.book; val f = rememberFetch(n.info.key, audio)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).clickable(onClickLabel = "About it") { onLeave(); go.book(n.info) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        BookCover(n.info, b?.cover ?: n.info.cover, Modifier.width(48.dp), RoundedCornerShape(8.dp), spine = false)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text("Next in ${n.series.name}", style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(n.info.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            audio && b?.audio != null -> PillButton("Listen", null, bright = true) { app.listening.play(b); go.player() }
            !audio && (b?.text != null || b?.comic != null) -> PillButton("Read", null, bright = true) { onLeave(); go.read(b.id, null) }
            f != null -> PillButton(f.short(), null) { if (f.problem != null) app.fetching.again(app.fetching.key(f.book, f.audio)) else { onLeave(); go.book(n.info) } }
            else -> PillButton("Get", Icons.Rounded.Download, bright = true) { choosing = true }
        }
    }
    if (choosing) CopiesSheet(n.info, audio) { choosing = false }
}

/** At the last page: what comes next. */
@Composable
fun EndSheet(b: Book, n: NextBook, onClose: () -> Unit, onLeave: () -> Unit) = GlassSheet(onClose) {
    SheetTitle("You finished ${b.info.title}"); NextUp(n, false, Modifier.padding(horizontal = 14.dp), onLeave); Spacer(Modifier.height(24.dp))
}

/** One series in the library: its covers in order, those you don't have only faintly. */
@Composable
fun SeriesCard(name: String, mine: List<Book>, all: Series?, modifier: Modifier = Modifier) {
    val go = LocalGo.current; val list = remember(mine, all) { all?.books ?: mine.sortedBy { it.series?.number ?: 1e9 }.map { SeriesBook(it.info, it.series?.number) } }
    val by = mine.associateBy { it.id }; val done = mine.count { it.shelf == ShelfKind.FINISHED }
    // Starts at the first that's still to read.
    val state = rememberLazyListState(remember { (list.indexOfFirst { by[it.info.key]?.shelf != ShelfKind.FINISHED } - 1).coerceAtLeast(0) })
    GlassCard(modifier) {
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.Bottom) {
            Text(name, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("$done of ${list.size} finished", style = MaterialTheme.typography.bodyMedium, color = quiet)
        }
        LazyRow(Modifier.fillMaxWidth().padding(bottom = 18.dp), state, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.info.key }) { x ->
                val b = by[x.info.key]; val label = listOfNotNull(x.info.title, x.number?.let { "book ${numberText(it)}" }, if (b == null) "not in your library" else if (b.shelf == ShelfKind.FINISHED) "finished" else null).joinToString(", ")
                Box(Modifier.width(76.dp).clip(RoundedCornerShape(9.dp)).clickable { go.book(b?.info ?: x.info) }.semantics { contentDescription = label }) {
                    BookCover(b?.info ?: x.info, b?.cover ?: x.info.cover, Modifier.fillMaxWidth().alpha(if (b == null) 0.35f else 1f), RoundedCornerShape(9.dp), spine = false)
                    if (b?.shelf == ShelfKind.FINISHED) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = Color.White) }
                    else if (b != null && b.part > 0f) ProgressLine(b.part, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(7.dp, 6.dp), on = Color.White, off = Color.Black.copy(alpha = 0.45f))
                }
            }
        }
    }
}

/** For what nobody knows, or knows wrong. */
@Composable
fun SeriesSheet(b: Book, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val books by app.library.books.collectAsLive(); val now = b.series?.takeIf { it.known }
    var name by remember { mutableStateOf(now?.name.orEmpty()) }; var number by remember { mutableStateOf(now?.number?.let(::numberText).orEmpty()) }
    val others = books.orEmpty().filter { it.series?.known == true }.distinctBy { seriesKey(it.series!!.name, it.info.author) }.sortedByDescending { it.info.author == b.info.author }.map { it.series!!.name }.distinct().take(12)
    fun save() { if (name.isNotBlank()) { app.scope.launch { app.series.set(b.id, name, number.trim().replace(',', '.').toDoubleOrNull()) }; close() } }
    SheetTitle("Series")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { GlassField(name, { name = it }, "Name of the series", null) { save() }; GlassField(number, { number = it }, "Which book it is, like 2", null, keyboard = KeyboardType.Decimal) { save() } }
    if (others.isNotEmpty()) { Spacer(Modifier.height(14.dp)); Pills(others.map { it to it }, name) { name = it } }
    Row(Modifier.padding(18.dp, 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { PillButton("Save", null, bright = true, enabled = name.isNotBlank()) { save() }; if (now != null) PillButton("Not in a series", null) { app.scope.launch { app.series.set(b.id, "", null) }; close() } }
    if (b.series?.mine == true) Line("Look it up again", "Instead of what you filled in", Modifier.padding(horizontal = 6.dp), { app.scope.launch { app.series.forget(b.id) }; close() })
    Spacer(Modifier.height(12.dp))
}

/** The books of a series, for the page of one of them. */
@Composable
fun SeriesAdd(s: InSeries, missing: List<SeriesBook>) {
    val app = LocalAppContainer.current
    if (missing.isNotEmpty()) Box(Modifier.padding(24.dp, 14.dp)) { PillButton(if (missing.size == 1) "Want to read the other one" else "Want to read the other ${missing.size}", Plus) { app.scope.launch { for (x in missing) app.library.add(x.info, ShelfKind.WANT, s.copy(number = x.number, mine = false)) } } }
}
