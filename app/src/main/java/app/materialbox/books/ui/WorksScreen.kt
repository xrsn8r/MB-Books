package app.materialbox.books.ui

import app.materialbox.books.data.StartPage
import app.materialbox.common.LocalPageShown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Book
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Reads
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Print
import app.materialbox.books.manga.Chapters
import app.materialbox.books.details.Work
import app.materialbox.books.details.numberText
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.common.attempt
import kotlinx.coroutines.delay

/** For covers. */
internal val Work.face get() = BookInfo(title, author, cover = cover)

/** Manga and light novels, apart from the other books: the ones you're in, the ones you keep, and what others read. */
@Composable
fun WorksScreen(query: String, room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val focus = LocalFocusManager.current
    var print by rememberSaveable { mutableStateOf(if (app.prefs.value.value?.start == StartPage.NOVELS) Print.NOVEL else Print.MANGA) }
    val all by app.reads.kept.collectAsLive(); val books by app.library.books.collectAsLive(); val fronts by app.reads.front.collectAsLive()
    LaunchedEffect(print) { app.reads.refresh(print) }
    val mine = all?.works.orEmpty().filter { it.work.print == print }; val by = remember(books) { books.orEmpty().filter { it.info.code != null }.groupBy { it.info.workId } }
    // Stays in place while you're here.
    val order = rememberSaveable(mine.map { it.work.id }.toSet().hashCode(), LocalPageShown.current) { ArrayList(mine.sortedByDescending { maxOf(it.opened, it.added) }.map { it.work.id }) }
    val sorted = order.mapNotNull { id -> mine.firstOrNull { it.work.id == id } }; val reading = sorted.filter { it.shelf == ShelfKind.READING }
    val front = fronts?.by?.get(print)
    var found by remember { mutableStateOf<Result<List<Work>>?>(null) }; var asked by remember { mutableStateOf("") }; val q = query.trim(); val typing = q.length >= 2
    LaunchedEffect(q, print) { val key = "$print $q"; if (key == asked && found?.isSuccess == true) return@LaunchedEffect; found = null; asked = ""; if (!typing) return@LaunchedEffect; delay(500); val answer = attempt { app.works.search(print, q) }; found = answer; asked = key }
    val pager = rememberPagerState { reading.size }; val lit = if (typing) found?.getOrNull()?.firstOrNull() else reading.getOrNull(pager.currentPage)?.work ?: sorted.firstOrNull()?.work ?: front?.now?.firstOrNull()
    Backdrop(lit?.cover, strength = 0.85f, until = 0.5f)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + pageTop(), bottom = room + 10.dp)) {
        item {
            PageTitle(if (print == Print.MANGA) "Manga" else "Light novels") { AddFiles(print) { RoundButton(Plus, "Add files from this phone", onClick = it) } }
            Pills(Print.entries.map { it to it.title }, print, Modifier.padding(top = 14.dp, bottom = 18.dp)) { print = it }
        }
        if (typing) {
            val list = found?.getOrNull()
            if (found?.isFailure == true) item { Nothing("Can't search right now", found?.exceptionOrNull()?.message.orEmpty(), Modifier.padding(top = 40.dp)) }
            else if (list == null) item { Box(Modifier.fillMaxWidth().padding(50.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) } }
            else if (list.isEmpty()) item { Nothing("Nobody knows this one", "You can still add files of your own.", Modifier.padding(top = 40.dp)) }
            else items(list, key = { it.id }) { w -> FoundWork(w, mine.any { it.work.same(w) }) { focus.clearFocus(); go.work(w) } }
            return@LazyColumn
        }
        if (reading.isNotEmpty()) item(key = "reading") {
            HorizontalPager(pager, Modifier.fillMaxWidth().padding(bottom = 28.dp), PaddingValues(horizontal = 24.dp), PageSize.Fill, pageSpacing = 12.dp, key = { reading.getOrNull(it)?.work?.id ?: it }) { i -> reading.getOrNull(i)?.let { GoOn(it, by[it.work.id].orEmpty()) } }
        }
        if (all != null && mine.isEmpty()) item { Column(Modifier.padding(24.dp, 4.dp, 24.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(if (print == Print.MANGA) "Your manga will live here" else "Your light novels will live here", style = MaterialTheme.typography.titleLarge, color = ink); Text("Search for a series below, pick one that others read, or add your own ${if (print == Print.MANGA) "CBZ" else "EPUB"} files with the plus.", style = MaterialTheme.typography.bodyLarge, color = quiet) } }
        val rest = sorted.filter { it.shelf != ShelfKind.READING }
        for (k in listOf(ShelfKind.WANT, ShelfKind.FINISHED)) rest.filter { it.shelf == k }.takeIf { it.isNotEmpty() }?.let { l -> item(key = k.name) { WorkRow(if (k == ShelfKind.WANT) "Want to read" else "Finished", l.map { it.work }) } }
        val had = { w: Work -> mine.any { it.work.same(w) } }
        front?.now?.filterNot(had)?.takeIf { it.isNotEmpty() }?.let { l -> item(key = "now") { WorkRow("Popular now", l) } }
        front?.all?.filterNot { w -> had(w) || front.now.any { it.id == w.id } }?.takeIf { it.isNotEmpty() }?.let { l -> item(key = "all") { WorkRow("Most read", l) } }
        item { Text(if (print == Print.MANGA) "Details by AniList" else "Details by RanobeDB (ODbL) and AniList", Modifier.padding(24.dp, 8.dp), style = MaterialTheme.typography.bodySmall, color = quiet) }
    }
}

/** A series you're in, with the volume you're at. */
@Composable
private fun GoOn(f: Followed, mine: List<Book>) {
    val go = LocalGo.current; val w = f.work; val at = Reads.current(w, f, mine); val b = mine.firstOrNull { it.info.volume == at }
    val app = LocalAppContainer.current; val lists by app.chapters.state.collectAsLive(); val c = if (Reads.byChapter(f, mine)) Chapters.current(f.chapters!!, lists?.by?.get(w.id)?.all.orEmpty()) else null; val byChapter = Reads.byChapter(f, mine)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClickLabel = "Open") { go.work(w) }, verticalAlignment = Alignment.CenterVertically) {
        BookCover(w.face, w.cover, Modifier.width(134.dp), RoundedCornerShape(14.dp), spine = false)
        Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val accent = rememberLook(w.cover)?.accent(LocalDarkTheme.current) ?: MaterialTheme.colorScheme.primary
            Text(if (byChapter) c?.label?.replaceFirstChar { it.uppercase() } ?: "You're up to date" else if (at == null) "You've read them all" else listOfNotNull("Volume ${numberText(at)}", b?.part?.takeIf { it > 0f && b.shelf == ShelfKind.READING }?.let(::percent)).joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(w.title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 23.sp, lineHeight = 28.sp), color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            w.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(7.dp)); if (byChapter) { if (c != null) PillButton("Read", ReadIcon, bright = true) { go.chapter(w.id, c.key) } } else if (at != null) VolumeButton(w, at, b)
        }
    }
}

@Composable
private fun WorkRow(title: String, all: List<Work>) = Column {
    val go = LocalGo.current
    Heading(title)
    LazyRow(Modifier.padding(top = 14.dp, bottom = 16.dp), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(all, key = { it.id }) { w -> SmallBook(w.face, w.cover, Modifier.width(112.dp)) { go.work(w) } } }
}

@Composable
private fun FoundWork(w: Work, mine: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    BookCover(w.face, w.cover, Modifier.width(56.dp), RoundedCornerShape(8.dp), spine = false); Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(w.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(w.author, w.year?.toString()).joinToString(" · ").ifEmpty { w.other.orEmpty() }, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (mine) "In your collection" else w.length(), style = MaterialTheme.typography.bodySmall, color = quiet)
    }
    w.rating?.let { Score(it) }
}

@Composable
internal fun Score(rating: Double) = Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Star, null, Modifier.width(18.dp), tint = androidx.compose.ui.graphics.Color(0xFFE9B949)); Text(" %.1f".format(rating), Modifier.semantics { contentDescription = "Rated %.1f out of ten".format(rating) }, style = MaterialTheme.typography.titleSmall, color = ink) }

/** "12 volumes", or that it's still running. */
internal fun Work.length() = listOfNotNull(known.takeIf { it > 0 }?.let { if (it == 1) "1 volume" else "$it volumes" }, if (running) "Still running" else if (known > 0) "Finished" else null).joinToString(" · ").ifEmpty { print.title }
