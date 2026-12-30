package app.materialbox.books.ui

import app.materialbox.books.data.SeriesShelf
import app.materialbox.books.details.seriesKey
import app.materialbox.books.details.SeriesBook
import app.materialbox.books.details.InSeries
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Book
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.common.attempt
import kotlinx.coroutines.launch

private enum class Part(val title: String) { CHAPTERS("Chapters"), ABOUT("About"), SERIES("Series"), COPIES("Copies"), SIMILAR("More like this") }

@Composable
fun BookScreen(given: BookInfo, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope()
    val books by app.library.books.collectAsLive(); val book = books?.firstOrNull { it.id == given.key }
    // Search only knows the short version of some books.
    val fuller by produceState<BookInfo?>(null, given.key) { if ((book?.info ?: given).about == null) value = app.find.find(given.title, given.author)?.also { f -> app.library.change(given.key) { it.copy(info = f.copy(cover = it.info.cover ?: f.cover, square = it.info.square ?: f.square)) } } }
    val info = book?.info ?: fuller?.let { it.copy(cover = given.cover ?: it.cover) } ?: given; val cover = book?.cover ?: info.cover ?: info.square
    var part by rememberSaveable { mutableStateOf<Part?>(null) }; var choosing by remember { mutableStateOf<Boolean?>(null) }; var more by remember { mutableStateOf(false) }
    val shown = part ?: if (book?.here == true) Part.CHAPTERS else Part.ABOUT
    val now by app.listening.now.collectAsLive(); val dark = LocalDarkTheme.current; val accent = rememberLook(cover)?.accent(dark) ?: MaterialTheme.colorScheme.primary
    val similar by produceState<List<BookInfo>?>(null, info.key, shown == Part.SIMILAR) { if (shown == Part.SIMILAR && value == null) value = attempt { app.find.search(info.author ?: info.genre ?: info.title) }.getOrDefault(emptyList()).filter { it.key != info.key } }
    val found by produceState<InSeries?>(null, info.key, book?.series) { if (book?.series == null) value = app.series.of(info) }; val series = if (book?.series != null) book.series.takeIf { it.known } else found
    val kept by app.series.kept.collectAsLive(); LaunchedEffect(series, info.author) { if (series != null) app.series.list(series, info.author) }
    val whole = series?.let { kept?.of(it, info.author) }; var naming by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    Backdrop(cover)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, bottom = dockRoom())) {
        item {
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.Bottom) {
                BookCover(info, cover, Modifier.width(148.dp), lift = 18.dp); Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(info.title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, lineHeight = 31.sp), color = ink, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    info.author?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 2) }
                    series?.let { Text(it.words(), Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Show the series") { part = Part.SERIES }.padding(vertical = 3.dp), style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    listOfNotNull(info.year?.toString(), info.genre).joinToString(" · ").ifEmpty { null }?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (info.rating != null) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Star, null, Modifier.size(18.dp), tint = Color(0xFFE9B949)); Text(" %.1f ".format(info.rating), style = MaterialTheme.typography.titleSmall, color = ink); Text(info.rated?.title.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1) }
                }
            }
            Spacer(Modifier.height(24.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                val text = book?.text; val audio = book?.audio
                Way(info, false, ReadIcon, "Read", text?.let { "Page ${pageOf(book.readTo)} of ${pagesOf(it.length)} · EPUB" }, book, { choosing = false }) { go.read(book!!.id, null) }
                CardLine()
                Way(info, true, ListenIcon, "Listen", audio?.let { a -> listOfNotNull(book.heardChapter?.title?.let(::chapterName).takeIf { book.heardToMs > 0 }, spoken(a.lengthMs - book.heardToMs) + if (book.heardToMs > 0) " left" else "").joinToString(" · ") }, book, { choosing = true }) { app.listening.play(book!!); go.player() }
            }
            Spacer(Modifier.height(14.dp))
            Pills(Part.entries.filter { (it != Part.COPIES || book?.here == true) && (it != Part.SERIES || series != null) }.map { it to it.title }, shown) { part = it }
            Spacer(Modifier.height(10.dp))
        }
        when (shown) {
            Part.CHAPTERS -> {
                val text = book?.text; val audio = book?.audio
                // The way you used last, when you have both.
                val hear = audio != null && (text == null || book.listenedLast)
                if (book == null || !book.here) item { Quiet("Chapters show up once the book is on this phone.") }
                else if (hear) itemsIndexed(audio!!.chapters) { i, c ->
                    val at = audio.chapterAt(book.heardToMs); Chapter(chapterName(c.title), spoken(c.endMs - c.startMs), i < at, i == at, i == at && now.book == book.id && now.playing, accent) { app.listening.play(book, c.startMs); go.player() }
                } else itemsIndexed(text!!.chapters) { i, c ->
                    val at = text.chapters.indexOfLast { it.from <= book.readTo }; Chapter(chapterName(c.title), "${pagesOf(c.to - c.from)} p", i < at, i == at, false, accent) { go.read(book.id, c.from) }
                }
            }
            Part.ABOUT -> item {
                val facts = listOfNotNull(info.pages?.let { "$it pages" }, info.ratings?.let { "$it ratings" }).joinToString(" · ")
                Column(Modifier.padding(24.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.titleSmall, color = quiet); Text(info.about ?: "Nobody has written about this one yet.", style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp), color = ink.copy(alpha = 0.88f)) }
            }
            Part.SERIES -> if (series != null) {
                val rows = whole?.books ?: books.orEmpty().filter { it.series?.known == true && seriesKey(it.series.name, it.info.author) == seriesKey(series.name, info.author) }.sortedBy { it.series?.number ?: 1e9 }.map { SeriesBook(it.info, it.series?.number) }
                items(rows, key = { "series " + it.info.key }) { x -> val mine = books?.firstOrNull { it.id == x.info.key }; SeriesRow(x, mine, x.info.key == info.key) { if (x.info.key != info.key) go.book(mine?.info ?: x.info) } }
                item { if (whole == null) Quiet("Nobody has the whole list of ${series.name}. These are the ones in your library."); SeriesAdd(series, rows.filter { x -> books?.none { it.id == x.info.key } == true && SeriesShelf.out(x) }) }
            }
            Part.COPIES -> item {
                book?.text?.let { t -> Line("Book", "EPUB · ${size(t.bytes)} · ${t.from}", Modifier.padding(horizontal = 6.dp), start = { Icon(ReadIcon, null, tint = quiet) }) { RoundButton(Icons.Rounded.Delete, "Delete the book's file") { app.scope.launch { app.library.removeFiles(book.id, false) } } } }
                book?.audio?.let { a -> Line("Audiobook", "${spoken(a.lengthMs)} · ${size(a.bytes)} · ${a.from}", Modifier.padding(horizontal = 6.dp), start = { Icon(ListenIcon, null, tint = quiet) }) { RoundButton(Icons.Rounded.Delete, "Delete the audiobook's files") { app.scope.launch { if (now.book == book.id) app.listening.stop(); app.library.removeFiles(book.id, true) } } } }
                Box(Modifier.padding(24.dp, 14.dp)) { PillButton("Find another copy", Icons.Rounded.Search) { choosing = false } }
            }
            Part.SIMILAR -> item {
                val s = similar
                if (s == null) Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) } else if (s.isEmpty()) Quiet("Nothing found right now.")
                else LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(s, key = { it.key }) { b -> SmallBook(b, b.cover ?: b.square, Modifier.width(112.dp)) { go.book(b) } } }
            }
        }
    }
    TopVeil(list.canScrollBackward)
    Row(Modifier.statusBarsPadding().padding(18.dp, 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { RoundButton(BackIcon, "Back", fill = Color.Black.copy(alpha = if (dark) 0.35f else 0.12f), onClick = onBack); RoundButton(Icons.Rounded.MoreHoriz, "More", fill = Color.Black.copy(alpha = if (dark) 0.35f else 0.12f)) { more = true } }
    choosing?.let { CopiesSheet(info, it) { choosing = null } }
    if (naming && book != null) SeriesSheet(book) { naming = false }
    if (more) GlassSheet({ more = false }) { close ->
        SheetTitle(info.title)
        ShelfKind.entries.forEach { k -> Choice(when (k) { ShelfKind.READING -> "Reading"; ShelfKind.WANT -> "Want to read"; ShelfKind.FINISHED -> "Finished" }, null, book?.shelf == k) { app.scope.launch { val id = app.library.add(info, k, series).id; app.library.change(id) { it.copy(shelf = k) } }; close() } }
        if (book != null) Line("Series", book.series?.takeIf { it.known }?.words() ?: "Not in one", Modifier.padding(horizontal = 6.dp), { close(); naming = true })
        if (book != null) Line("Remove from library", if (app.sync.account.collectAsLive().value != null) "On all your devices, with its files" else if (book.here) "Also deletes its files from this phone" else null, Modifier.padding(horizontal = 6.dp), { app.scope.launch { if (now.book == book.id) app.listening.stop(); listOf(true, false).forEach { app.fetching.forget(app.fetching.key(book.id, it)) }; app.library.remove(book.id) }; close() }) { Icon(Icons.Rounded.Delete, null, tint = quiet) }
        Spacer(Modifier.height(16.dp))
    }
}

/** Reading or listening: how far you are, or how to get it. */
@Composable
private fun Way(info: BookInfo, audio: Boolean, icon: ImageVector, title: String, about: String?, book: Book?, onGet: () -> Unit, onOpen: () -> Unit) {
    val app = LocalAppContainer.current; val f = rememberFetch(info.key, audio); val key = app.fetching.key(info.key, audio); val have = about != null; val several = f != null && f.volumes.isNotEmpty()
    // Opens by itself, as you're looking at it anyway.
    var picking by rememberSaveable { mutableStateOf(false) }; LaunchedEffect(several) { picking = several }
    if (picking && several) VolumesSheet(info, f) { picking = false }
    Row(Modifier.fillMaxWidth().clickable { if (f?.problem != null) app.fetching.again(key) else if (several) picking = true else if (have) onOpen() else if (f == null) onGet() }.padding(20.dp, 17.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).background(if (have) ink else veil, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (have) paper else ink)
            if (f != null && f.busy) { if (f.part == null) CircularProgressIndicator(Modifier.size(50.dp), color = ink, strokeWidth = 3.dp) else CircularProgressIndicator({ f.part }, Modifier.size(50.dp), color = ink, strokeWidth = 3.dp, trackColor = Color.Transparent) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = ink)
            Text(f?.problem ?: f?.short() ?: about ?: if (audio) "Find the audiobook" else "Find a copy", style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (f != null) RoundButton(Icons.Rounded.Close, "Stop getting it", size = 44.dp) { app.fetching.forget(key) }
        else Box(Modifier.size(44.dp).background(veil, CircleShape), contentAlignment = Alignment.Center) { Icon(if (have) Icons.Rounded.DownloadDone else Icons.Rounded.Download, if (have) "On this phone" else null, Modifier.size(21.dp), tint = ink) }
    }
}

@Composable
private fun Chapter(title: String, length: String, done: Boolean, here: Boolean, playing: Boolean, accent: Color, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 26.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.width(38.dp)) { if (done) Icon(Icons.Rounded.Check, "Finished", Modifier.size(20.dp), tint = accent) else if (here) Icon(if (playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, "You're here", Modifier.size(20.dp), tint = quiet) }
    Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Text(length, style = MaterialTheme.typography.bodyMedium, color = quiet)
}

@Composable
private fun Quiet(text: String) = Text(text, Modifier.padding(24.dp, 16.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)

@Composable
fun SmallBook(info: BookInfo, cover: String?, modifier: Modifier = Modifier, part: Float? = null, audio: Boolean = false, onClick: () -> Unit) = Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
    Box { BookCover(info, cover, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), spine = false)
        if (audio) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(28.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) { Icon(ListenIcon, "Audiobook", Modifier.size(16.dp), tint = Color.White) }
        if (part != null && part > 0f) ProgressLine(part, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(9.dp, 7.dp), on = Color.White, off = Color.Black.copy(alpha = 0.45f))
    }
    Text(info.title, Modifier.padding(top = 9.dp, bottom = 12.dp), style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
