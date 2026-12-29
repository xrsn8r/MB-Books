package app.materialbox.books.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Book
import app.materialbox.books.data.Fetch
import app.materialbox.books.data.ShelfKind
import app.materialbox.common.LocalPageShown
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

/** The book you're in, as large as it fits. Swipe for the others. */
@Composable
fun HomeScreen(room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope()
    val all by app.library.books.collectAsLive(); val books = all ?: return
    // Stays in place while you're here, also when another book is opened.
    val order = rememberSaveable(books.map { it.id }.toSet().hashCode(), LocalPageShown.current) { ArrayList(books.filter { it.shelf != ShelfKind.FINISHED }.sortedWith(compareByDescending<Book> { it.opened }.thenByDescending { it.here }.thenByDescending { it.added }).take(12).map { it.id }) }
    val shown = order.mapNotNull { id -> books.firstOrNull { it.id == id } }
    if (shown.isEmpty()) {
        Box(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = room), contentAlignment = Alignment.Center) {
            Nothing("What are you reading?", "Find a book, or add one you already have. It'll be waiting for you here.") { PillButton("Find a book", Icons.Rounded.Search, bright = true, onClick = go.search); AddFiles { PillButton("Add a file", Plus, onClick = it) } }
        }
        return
    }
    val pager = rememberPagerState { shown.size }; val front = shown[pager.currentPage.coerceAtMost(shown.lastIndex)]
    Backdrop(front.cover)
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().padding(bottom = room)) {
        // The others underneath only where there's room for them.
        val short = maxHeight < 600.dp; val row = if (shown.size > 1) (if (short) 0.dp else 132.dp) else 0.dp
        val wide = short && maxWidth > maxHeight * 1.3f
        val cover = if (wide) (maxHeight - 40.dp).coerceIn(90.dp, 420.dp) * BOOK_RATIO else minOf(maxWidth * 0.62f, (maxHeight - 250.dp - row).coerceAtLeast(120.dp) * BOOK_RATIO, 300.dp)
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.weight(1f), key = { shown.getOrNull(it)?.id ?: it }) { i ->
                val b = shown.getOrNull(i) ?: return@HorizontalPager
                val picture: @Composable (Modifier) -> Unit = { m ->
                    BookCover(b.info, b.cover, m.width(cover).graphicsLayer {
                        val away = (pager.getOffsetDistanceInPages(i)).coerceIn(-1f, 1f); scaleX = 1f - away.absoluteValue * 0.12f; scaleY = scaleX; alpha = 1f - away.absoluteValue * 0.4f
                    }.clickable(onClickLabel = "Open") { go.book(b.info) }, lift = 24.dp)
                }
                val about: @Composable () -> Unit = {
                    val accent = rememberLook(b.cover)?.accent(LocalDarkTheme.current) ?: MaterialTheme.colorScheme.primary
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        val chapter = (if (b.listenedLast) b.heardChapter?.title else b.readChapter?.title)?.let(::chapterName)
                        Text(if (b.opened > 0 && b.here) listOfNotNull(chapter, percent(b.part)).joinToString(" · ") else if (b.here) "Ready to start" else "Want to read", style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(b.info.title, style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 37.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        b.info.author?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            if (b.text != null) PillButton("Read", ReadIcon, bright = true) { go.read(b.id, null) }
                            if (b.audio != null) PillButton("Listen", ListenIcon, bright = b.text == null) { app.listening.play(b); go.player() }
                            if (!b.here) GetButton(b)
                            RoundButton(Icons.Rounded.MoreHoriz, "More about ${b.info.title}", size = ButtonHeight) { go.book(b.info) }
                        }
                    }
                }
                if (wide) Row(Modifier.fillMaxSize().padding(horizontal = 40.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { picture(Modifier); Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { about() } }
                else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(22.dp)); picture(Modifier.align(Alignment.CenterHorizontally)); Spacer(Modifier.height(24.dp)); about(); Spacer(Modifier.height(20.dp))
                }
            }
            if (row > 0.dp) LazyRow(Modifier.height(row), contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(shown.filter { it.id != front.id }, key = { it.id }) { b ->
                    BookCover(b.info, b.cover, Modifier.animateItem().height(122.dp).clickable(onClickLabel = "Show") { scope.launch { pager.animateScrollToPage(shown.indexOf(b)) } }, RoundedCornerShape(12.dp), spine = false)
                }
            }
        }
    }
}

/** Gets a book that isn't here, or says how far it is. */
@Composable
private fun GetButton(b: Book) {
    val app = LocalAppContainer.current; val f = rememberFetch(b.id, false) ?: rememberFetch(b.id, true); var choosing by remember { mutableStateOf(false) }
    PillButton(if (f == null) "Get book" else f.short(), if (f == null) Icons.Rounded.Download else null, bright = true) { if (f?.problem != null) app.fetching.again(app.fetching.key(b.id, f.audio)) else if (f == null) choosing = true }
    if (choosing) CopiesSheet(b.info, false) { choosing = false }
}

@Composable
fun rememberFetch(id: String, audio: Boolean): Fetch? { val app = LocalAppContainer.current; val all by app.fetching.state.collectAsLive(); return all[app.fetching.key(id, audio)] }
fun Fetch.short() = if (problem != null) "Try again" else part?.let { "$step ${percent(it)}" } ?: "$step…"

/** Lets you pick books from the phone. [button] gets what opens the picker. */
@Composable
fun AddFiles(button: @Composable (() -> Unit) -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files -> if (files.isNotEmpty()) go.say("Adding…") { "Added ${app.import(files).info.title}" } }
    button { pick.launch(arrayOf("application/epub+zip", "audio/*", "application/zip", "application/octet-stream")) }
}
