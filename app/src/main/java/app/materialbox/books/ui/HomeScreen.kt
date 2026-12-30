package app.materialbox.books.ui

import app.materialbox.books.details.Print
import app.materialbox.books.data.SeriesShelf
import app.materialbox.books.details.numberText
import app.materialbox.books.details.InSeries
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.ai.Pick
import app.materialbox.books.data.Book
import app.materialbox.books.data.Fetch
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.BookInfo
import app.materialbox.common.LocalPageShown
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

/** A page of Home: a book of yours, the next of a series, or one that's suggested. */
private class Front(val id: String, val info: BookInfo, val cover: String?, val book: Book?, val pick: Pick?, /** It follows one you finished. */ val next: InSeries? = null)

/** The book you're in, as large as it fits. Swipe for the others, and then for what's suggested. */
@Composable
fun HomeScreen(room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope()
    val all by app.library.books.collectAsLive(); val books = (all ?: return).filter { it.info.code == null }
    // Stays in place while you're here, also when another book is opened.
    val order = rememberSaveable(books.map { it.id }.toSet().hashCode(), LocalPageShown.current) { ArrayList(books.filter { it.shelf != ShelfKind.FINISHED }.sortedWith(compareByDescending<Book> { it.opened }.thenByDescending { it.here }.thenByDescending { it.added }).take(12).map { it.id }) }
    val prefs by app.prefs.value.collectAsLive(); val kept by app.picks.kept.collectAsLive(); val work by app.picks.work.collectAsLive(); var asking by rememberSaveable { mutableStateOf(false) }
    val ready = prefs?.aiKey != null && prefs?.aiModel != null
    LaunchedEffect(LocalPageShown.current, ready) { if (ready) app.picks.refreshIfDue() }
    val mine = books.map { it.id }.toSet(); val picks = if (ready) kept?.books.orEmpty().filter { it.info.key !in mine } else emptyList()
    val lists by app.series.kept.collectAsLive(); val nexts = remember(books, lists) { SeriesShelf.nexts(books, lists) }; val follows = nexts.map { it.info.key }.toSet()
    // A suggestion you want to read keeps its id, so its page stays in front as it becomes yours.
    val shown = order.mapNotNull { id -> books.firstOrNull { it.id == id } }.filter { it.id !in follows }.map { Front(it.id, it.info, it.cover, it, null) }.let { l ->
        // After the books you're in, and before those you only want to read.
        val at = l.indexOfLast { it.book?.shelf == ShelfKind.READING } + 1; l.take(at) + nexts.map { Front(it.info.key, it.info, it.book?.cover ?: it.info.cover, it.book, null, it.series) } + l.drop(at)
    } + picks.filter { it.info.key !in follows }.map { Front(it.info.key, it.info, it.info.cover ?: it.info.square, null, it) }
    if (asking) AskSheet { asking = false }
    if (shown.isEmpty()) {
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = room), contentAlignment = Alignment.Center) {
            Nothing("What are you reading?", "Find a book, or add one you already have. It'll be waiting for you here.") { PillButton("Find a book", Icons.Rounded.Search, bright = true, onClick = go.search); AddFiles { PillButton("Add a file", Plus, onClick = it) }; if (ready) PillButton(if (work.busy) "Looking for books…" else "Suggest something", null) { asking = true } }
        }
        return
    }
    val pager = rememberPagerState { shown.size }; val front = shown[pager.currentPage.coerceAtMost(shown.lastIndex)]
    Backdrop(front.cover)
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = room)) {
        // The others underneath only where there's room for them.
        val short = maxHeight < 600.dp; val row = if (short) 0.dp else if (ready) 166.dp else if (shown.size > 1) 132.dp else 0.dp
        val wide = short && maxWidth > maxHeight * 1.3f
        // The reason for a suggestion needs room above the buttons.
        fun width(words: Dp) = if (wide) (maxHeight - 40.dp).coerceIn(90.dp, 420.dp) * BOOK_RATIO else minOf(maxWidth * 0.62f, (maxHeight - 250.dp - words - row).coerceAtLeast(120.dp) * BOOK_RATIO, 300.dp)
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.weight(1f), key = { shown.getOrNull(it)?.id ?: it }) { i ->
                val f = shown.getOrNull(i) ?: return@HorizontalPager; val b = f.book
                val picture: @Composable (Modifier) -> Unit = { m ->
                    BookCover(f.info, f.cover, m.width(if (f.pick?.reason.isNullOrEmpty()) width(0.dp) else width(82.dp)).graphicsLayer {
                        val away = (pager.getOffsetDistanceInPages(i)).coerceIn(-1f, 1f); scaleX = 1f - away.absoluteValue * 0.12f; scaleY = scaleX; alpha = 1f - away.absoluteValue * 0.4f
                    }.clickable(onClickLabel = "Open") { go.book(f.info) }, lift = 24.dp)
                }
                val about: @Composable () -> Unit = {
                    val accent = rememberLook(f.cover)?.accent(LocalDarkTheme.current) ?: MaterialTheme.colorScheme.primary
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        val chapter = if (b == null) null else (if (b.listenedLast) b.heardChapter?.title else b.readChapter?.title)?.let(::chapterName)
                        Text(if (f.next != null) "Next in ${f.next.name}" + (f.next.number?.let { " · Book ${numberText(it)}" } ?: "") else if (b == null) "For you" else if (b.opened > 0 && b.here) listOfNotNull(chapter, percent(b.part)).joinToString(" · ") else if (b.here) "Ready to start" else "Want to read", style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.info.title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 37.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        f.info.author?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        f.pick?.reason?.ifEmpty { null }?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = ink.copy(alpha = 0.86f), maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            if (b == null) { PillButton("Want to read", Plus, bright = true) { app.scope.launch { app.library.add(f.info, series = f.next) } }; RoundButton(Icons.Rounded.Close, "Not for me: ${f.info.title}", size = ButtonHeight) { app.scope.launch { if (f.next != null) app.series.pass(f.id) else app.picks.decline(f.info) } } }
                            if (b?.text != null) PillButton("Read", ReadIcon, bright = true) { go.read(b.id, null) }
                            if (b?.audio != null) PillButton("Listen", ListenIcon, bright = b.text == null) { app.listening.play(b); go.player() }
                            if (b?.here == false) GetButton(b)
                            RoundButton(Icons.Rounded.MoreHoriz, "More about ${f.info.title}", size = ButtonHeight) { go.book(f.info) }
                        }
                    }
                }
                if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 40.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { picture(Modifier); Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { about() } }
                else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(22.dp)); picture(Modifier.align(Alignment.CenterHorizontally)); Spacer(Modifier.height(24.dp)); about(); Spacer(Modifier.height(20.dp))
                }
            }
            if (row > 0.dp) {
                // With suggestions, those are the row: your other books are a swipe away, and in Library.
                if (ready) Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 24.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("For you", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = ink)
                    if (work.busy) CircularProgressIndicator(Modifier.padding(14.dp).size(18.dp), color = quiet, strokeWidth = 2.dp)
                    Text("Ask for a book", Modifier.clip(CircleShape).clickable(role = Role.Button) { asking = true }.padding(12.dp, 11.dp), style = MaterialTheme.typography.titleSmall, color = quiet)
                }
                val under = if (ready) shown.filter { it.pick != null } else shown.filter { it.id != front.id }
                if (under.isEmpty()) Text(if (work.busy) "Looking for books you'd like…" else work.problem ?: "Suggestions show up here.", Modifier.padding(horizontal = 24.dp).height(row - 44.dp), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 4, overflow = TextOverflow.Ellipsis)
                else LazyRow(Modifier.height(if (ready) row - 44.dp else row), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(under, key = { it.id }) { f ->
                        val ahead = f.id == front.id
                        BookCover(f.info, f.cover, Modifier.animateItem().height(if (ready) 112.dp else 122.dp).then(if (ahead) Modifier.border(2.dp, ink, RoundedCornerShape(12.dp)) else Modifier).clickable(onClickLabel = "Show") { scope.launch { pager.animateScrollToPage(shown.indexOfFirst { it.id == f.id }) } }.semantics { contentDescription = f.info.title }, RoundedCornerShape(12.dp), spine = false)
                    }
                }
            }
        }
    }
}

/** Gets a book that isn't here, or says how far it is. */
@Composable
private fun GetButton(b: Book) {
    val app = LocalAppContainer.current; val f = rememberFetch(b.id, false) ?: rememberFetch(b.id, true); var choosing by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }
    if (picking && f != null && f.volumes.isNotEmpty()) VolumesSheet(b.info, f) { picking = false }
    PillButton(if (f == null) "Get book" else f.short(), if (f == null) Icons.Rounded.Download else null, bright = true) { if (f?.problem != null) app.fetching.again(app.fetching.key(b.id, f.audio)) else if (f?.volumes?.isNotEmpty() == true) picking = true else if (f == null) choosing = true }
    if (choosing) CopiesSheet(b.info, false) { choosing = false }
}

@Composable
fun rememberFetch(id: String, audio: Boolean): Fetch? { val app = LocalAppContainer.current; val all by app.fetching.state.collectAsLive(); return all[app.fetching.key(id, audio)] }
fun Fetch.short() = if (problem != null) "Try again" else if (volumes.isNotEmpty()) "Choose from ${volumes.size} books" else part?.let { "$step ${percent(it)}" } ?: "$step…"

/** Lets you pick books from the phone. [button] gets what opens the picker. */
@Composable
fun AddFiles(/** For one of the two in the other section. */ print: Print? = null, button: @Composable (() -> Unit) -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files -> if (files.isNotEmpty()) go.say("Adding…") { "Added ${app.import(files, print).info.title}" } }
    button { pick.launch(arrayOf("application/epub+zip", "audio/*", "application/zip", "application/vnd.comicbook+zip", "application/x-cbz", "application/octet-stream")) }
}
