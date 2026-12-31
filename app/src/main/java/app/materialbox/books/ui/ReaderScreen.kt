package app.materialbox.books.ui

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.pager.PagerDefaults
import app.materialbox.books.data.Bookmark
import kotlin.math.abs
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.materialbox.books.data.Book
import app.materialbox.books.data.Highlight
import app.materialbox.books.data.Paper
import app.materialbox.books.data.Reading
import app.materialbox.books.data.ReadingFont
import app.materialbox.books.data.SamePlace
import app.materialbox.books.text.BookText
import app.materialbox.books.text.Epub
import app.materialbox.books.text.Leaf
import app.materialbox.books.text.Setting
import app.materialbox.books.text.Slice
import app.materialbox.books.text.Typesetter
import app.materialbox.common.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A page in a printed book holds about this many letters. Page numbers count these, so they don't change with the text size. */
const val PAGE_LETTERS = 1500
/** About 230 words a minute. */
private const val LETTERS_A_MINUTE = 1300
fun pageOf(place: Int) = place / PAGE_LETTERS + 1
fun pagesOf(length: Int) = maxOf(1, (length + PAGE_LETTERS - 1) / PAGE_LETTERS)

internal class Papers(val page: Color, val ink: Color, val accent: Color, val mark: Color)

@Composable
internal fun papers(paper: Paper, cover: String?): Papers {
    val look = rememberLook(cover)
    val dark = paper != Paper.LIGHT
    val accent = look?.accent(dark) ?: if (dark) Color(0xFFB9CDEB) else Color(0xFF7A4B1E); val mark = look?.mark(dark) ?: if (dark) Color(0xFF2C4560) else Color(0xFFF0D9A8)
    return when (paper) {
        Paper.COVER -> Papers(look?.paper(true) ?: Color(0xFF101318), Color(0xFFE4E4E8), accent, mark)
        Paper.LIGHT -> Papers(Color(0xFFF7F1E5), Color(0xFF26211A), accent, mark)
        Paper.GREY -> Papers(Color(0xFF1D1D20), Color(0xFFDCDCE0), accent, mark)
        Paper.BLACK -> Papers(Color.Black, Color(0xFFDADADE), accent, mark)
    }
}

/** Opens at [at], or where you were. */
@Composable
fun ReaderScreen(id: String, at: Int?, onBack: () -> Unit, onListen: (Book) -> Unit) {
    val app = LocalAppContainer.current
    val books by app.library.books.collectAsLive(); val book = books?.firstOrNull { it.id == id }
    val prefs by app.prefs.value.collectAsLive(); val reading = prefs?.reading ?: Reading()
    if (book?.comic != null && book.text == null) { ComicScreen(book, onBack); return }
    val epub = remember(id) { mutableStateOf<Epub?>(null) }
    val text by produceState<Result<BookText>?>(null, id, book?.text) {
        val copy = book?.text ?: return@produceState
        value = withContext(Dispatchers.IO) { attempt { Epub(app.library.file(id, false, copy.file)).also { epub.value = it }.read() } }
    }
    val colours = papers(reading.paper, book?.cover)
    SystemIcons(dark = colours.page.luminance() > 0.5f)
    Box(Modifier.fillMaxSize().background(colours.page)) {
        val open = text?.getOrNull()
        when {
            books != null && book?.text == null -> Nothing("This book isn't here", "It was removed from this phone.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
            text?.isFailure == true || open?.blocks?.isEmpty() == true -> Nothing("This book can't be opened", text?.exceptionOrNull()?.message ?: "There's no text in it.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
            open != null && book != null -> key(open) { Reader(book, open, epub.value!!, at, reading, colours, onBack, onListen) }
            else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = colours.accent)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Reader(book: Book, text: BookText, epub: Epub, at: Int?, reading: Reading, colours: Papers, onBack: () -> Unit, onListen: (Book) -> Unit) {
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val density = LocalDensity.current
    var bar by rememberSaveable { mutableStateOf(false) }
    var place by rememberSaveable { mutableIntStateOf((at ?: book.readTo).coerceIn(0, maxOf(text.length - 1, 0))) }
    /** Goes up to open [place] again: after a jump, or when the text looks different. */
    var opened by rememberSaveable { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Chosen?>(null) }; var asked by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Highlight?>(null) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val typesetter = typesetterFor(text, epub::picture)
    fun jump(to: Int) { place = to.coerceIn(0, maxOf(text.length - 1, 0)); opened++; app.scope.launch { app.library.read(book.id, place) } }
    fun saw(from: Int, to: Int) { place = from; app.scope.launch { app.library.read(book.id, from, to) } }
    val next = rememberNext(book); fun ended() { if (next != null && sheet == null) sheet = "next" }
    fun clear() { chosen = null; asked = false; held = null }
    HideSystemBars(!bar); KeepAwake()
    // They may come from another edition, on another device.
    LaunchedEffect(text) {
        val here = withContext(Dispatchers.Default) { book.highlights.associateWith(text::settled).filter { (a, b) -> a != b } }
        if (here.isNotEmpty()) app.library.change(book.id) { b -> b.copy(highlights = b.highlights.map { here[it] ?: it }.sortedBy { it.from }) }
    }
    BackHandler(chosen != null || held != null) { clear() }

    // Room for the bars whether they show or not, so the text never moves.
    val edges = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()
    val top = edges.calculateTopPadding() + 44.dp; val bottom = maxOf(edges.calculateBottomPadding(), 14.dp) + 34.dp
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = minOf(maxWidth - 56.dp, 640.dp); val side = (maxWidth - wide) / 2
        val setting = with(density) { Setting(if (reading.font == ReadingFont.SERIF) BookFont else AppFont, reading.size.toFloat(), reading.spacing, colours.ink, colours.accent, wide.roundToPx(), (maxHeight - top - bottom).roundToPx()) }
        val flips = reading.turn == Turn.FLIP
        key(opened, setting, reading.turn) {
            if (reading.scroll) Scrolled(text, typesetter, setting, place, PaddingValues(side, top, side, bottom + 60.dp), book.highlights, colours, epub::picture, chosen, { c, done -> chosen = c; asked = done; held = null; bar = false }, { p -> if (chosen != null || held != null) clear() else { held = p?.let { x -> book.highlights.firstOrNull { x in it.from until it.to } }; if (held == null) bar = !bar } }, ::ended, ::saw)
            else Paged(text, typesetter, setting, place, ::ended, ::saw, if (flips) colours.page else null) { leaf, turn ->
                if (flips) PageEdges(book.info.title, text, leaf.from, colours.ink, wide, edges, !bar, place in leaf.from until maxOf(leaf.to, leaf.from + 1))
                BookLines(leaf, book.highlights, chosen, colours.mark, epub::picture, Modifier.fillMaxSize(), start = with(density) { Offset(side.toPx(), top.toPx()) },
                    onChoose = { c, done -> chosen = c; asked = done; held = null; bar = false },
                    onTap = { p, size, word ->
                        val mark = word?.let { w -> book.highlights.firstOrNull { w in it.from until it.to } }
                        when { chosen != null || held != null -> clear(); mark != null -> { held = mark; bar = false }; bar -> bar = false; p.x < size.width * 0.22f -> turn(-1); p.x > size.width * 0.78f -> turn(1); else -> bar = true }
                    })
            }
        }
        val chapter = text.chapters.getOrNull(text.chapterAt(place))
        if (!flips) PageEdges(book.info.title, text, place, colours.ink, wide, edges, !bar && !reading.scroll)

        AnimatedVisibility(bar, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) { RoundButton(BackIcon, "Back", Modifier.statusBarsPadding().padding(16.dp, 4.dp), fill = barGlass, onClick = onBack) }
        AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            ReaderBar(book, text, place, chapter, { sheet = it }, {
                val copy = book.text; val audio = book.audio
                if (copy != null && audio != null) { app.listening.play(book, SamePlace.inAudio(place, copy, audio)); onListen(book) } else sheet = "audio"
            }) { app.scope.launch { app.library.change(book.id) { b -> val here = b.bookmarks.filter { pageOf(it.place) == pageOf(place) }; b.copy(bookmarks = if (here.isEmpty()) (b.bookmarks + Bookmark(place)).sortedBy { it.place } else b.bookmarks - here.toSet()) } } }
        }
        val c = chosen; val h = held
        AnimatedVisibility(asked && c != null || h != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
            val from = c?.from ?: h?.from ?: 0; val to = c?.to ?: h?.to ?: 0; val words = remember(from, to) { text.words(from, to) }
            val clipboard = LocalClipboard.current; val context = LocalContext.current
            Row(Modifier.navigationBarsPadding().padding(14.dp).frosted(null, CircleShape).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (h == null) PillButton("Highlight", null, bright = true) { app.scope.launch { app.library.change(book.id) { b -> b.copy(highlights = b.highlights.marked(Highlight(from, to, words, System.currentTimeMillis())) { a, z -> text.words(a, z) }) } }; clear() }
                else PillButton("Remove", null, bright = true) { app.scope.launch { app.library.change(book.id) { b -> b.copy(highlights = b.highlights - h) } }; clear() }
                PillButton("Copy", null) { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Quote", words).toClipEntry()) }; clear() }
                PillButton("Share", null) { runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "“$words”\n${book.info.title}${book.info.author?.let { ", $it" }.orEmpty()}"), null)) }; clear() }
            }
        }
    }
    when (sheet) {
        "chapters" -> ContentsSheet(book, text, place, { sheet = null }) { jump(it) }
        "look" -> GlassSheet({ sheet = null }) { SheetTitle("Page"); PageSettings(reading) { change -> opened++; app.change { p -> p.copy(reading = change(p.reading)) } } }
        "audio" -> CopiesSheet(book.info, true) { sheet = null }
        "next" -> if (next != null) EndSheet(book, next, { sheet = null }, onBack)
    }
}

/** What's written above and below the text: the book, the chapter and how far this page is. When pages flip it's on the paper. */
@Composable
internal fun PageEdges(title: String, text: BookText, place: Int, ink: Color, wide: Dp, edges: PaddingValues, far: Boolean, /** The pages next to this one are there too, but nobody has to hear of them. */ said: Boolean = true) = Box(Modifier.fillMaxSize().then(if (said) Modifier else Modifier.clearAndSetSemantics {})) {
    val chapter = text.chapters.getOrNull(text.chapterAt(place))
    Row(Modifier.width(wide).align(Alignment.TopCenter).padding(top = edges.calculateTopPadding() + 6.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        val small = MaterialTheme.typography.bodyMedium; val dim = ink.copy(alpha = 0.6f)
        Text(title, Modifier.weight(1f), style = small, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(chapter?.let { chapterName(it.title) }.orEmpty(), Modifier.widthIn(max = wide / 2), style = small, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (far) Text(percent(place / maxOf(text.length, 1).toFloat()), Modifier.align(Alignment.BottomCenter).padding(bottom = maxOf(edges.calculateBottomPadding(), 14.dp)), style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.45f))
}

@Composable
internal fun typesetterFor(text: BookText, picture: (String) -> ByteArray?): Typesetter {
    val fonts = LocalFontFamilyResolver.current; val density = LocalDensity.current; val side = LocalLayoutDirection.current
    return remember(density, fonts, text) { Typesetter(TextMeasurer(fonts, density, side, 0), density, picture) }
}

/** Highlights that touch become one. */
internal fun List<Highlight>.marked(new: Highlight, words: (Int, Int) -> String): List<Highlight> {
    val touching = filter { it.from <= new.to && new.from <= it.to }; if (touching.isEmpty()) return (this + new).sortedBy { it.from }
    val from = minOf(new.from, touching.minOf { it.from }); val to = maxOf(new.to, touching.maxOf { it.to })
    return (this - touching.toSet() + new.copy(from = from, to = to, text = words(from, to))).sortedBy { it.from }
}

/** Where the words of [h] are in this edition: the nearest place that has them, or where it was. */
internal fun BookText.settled(h: Highlight): Highlight {
    if (h.text.isEmpty() || words(h.from, h.to) == h.text) return h
    val lines = h.text.split("\n"); var best: Highlight? = null
    for (i in 0..blocks.size - lines.size) {
        var at = blocks[i].text.indexOf(lines.first())
        while (at >= 0) {
            val from = blocks[i].at + at; val last = blocks[i + lines.lastIndex]
            val end = if (lines.size == 1) from + lines[0].length else last.at + lines.last().length
            if (words(from, end) == h.text && (best == null || abs(from - h.from) < abs(best.from - h.from))) best = h.copy(from = from, to = end)
            at = blocks[i].text.indexOf(lines.first(), at + 1)
        }
    }
    return best ?: h
}

internal fun BookText.words(from: Int, to: Int): String = (blockAt(from)..blockAt(maxOf(to - 1, from))).joinToString("\n") { i -> val b = blocks[i]; b.text.substring((from - b.at).coerceIn(0, b.text.length), (to - b.at).coerceIn(0, b.text.length)) }.trim()

/** One page at a time. Chapters are laid out as you get near them. */
@Composable
internal fun Paged(text: BookText, typesetter: Typesetter, setting: Setting, start: Int, /** You turned the last page. */ onEnd: () -> Unit, saw: (Int, Int) -> Unit, /** What pages that flip are made of. Without it they slide. */ paper: Color?, page: @Composable (Leaf, (Int) -> Unit) -> Unit) {
    val scope = rememberCoroutineScope()
    val laid = remember { mutableStateMapOf<Int, List<Leaf>>() }
    /** The chapter and page that the middle of the pager stands for. */
    var anchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    suspend fun lay(c: Int) { if (c in text.chapters.indices && c !in laid) laid[c] = withContext(Dispatchers.Default) { typesetter.leaves(text.blocks(text.chapters[c]), setting) } }
    fun find(i: Int): Pair<Int, Leaf>? {
        val (c0, p0) = anchor ?: return null; var c = c0; var p = p0 + i - MIDDLE
        while (p < 0) { c--; p += (laid[c] ?: return null).size }
        while (true) { val n = (laid[c] ?: return null).size; if (p < n) return c to laid.getValue(c)[p]; p -= n; c++ }
    }
    LaunchedEffect(Unit) {
        val c = text.chapterAt(start); lay(c); anchor = c to laid[c].orEmpty().indexOfLast { it.from <= start }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(MIDDLE) { MIDDLE * 2 }
    if (anchor == null) return
    LaunchedEffect(pager) {
        var last = MIDDLE; var first = true
        snapshotFlow { pager.settledPage to find(pager.settledPage) }.collectLatest { (i, found) ->
            if (found == null) {
                // Past the cover or the last page, or not laid out yet.
                val (c, _) = find(last) ?: return@collectLatest
                val beyond = if (i > last) c + 1 else c - 1
                if (beyond in text.chapters.indices) lay(beyond) else { if (i > last) onEnd(); pager.animateScrollToPage(last) }
                return@collectLatest
            }
            last = i
            // Opening a book isn't reading it further.
            if (!first || found.second.from != start) saw(found.second.from, found.second.to); first = false
            // Empty chapters have no pages, so on until there's one on each side.
            var a = found.first + 1; do { lay(a); a++ } while (a in text.chapters.indices && laid[a - 1].isNullOrEmpty())
            var b = found.first - 1; do { lay(b); b-- } while (b in text.chapters.indices && laid[b + 1].isNullOrEmpty())
        }
    }
    val flips = paper != null && canFlip
    fun turn(by: Int) { val to = pager.targetPage + by; if (by > 0 || find(to) != null) scope.launch { if (flips) pager.animateScrollToPage(to, animationSpec = FlipByItself) else pager.animateScrollToPage(to) } }
    if (paper != null && canFlip) FlippingPager(pager, paper) { i -> val leaf = find(i)?.second; if (leaf != null) page(leaf, ::turn) }
    else HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { i -> Box(Modifier.fillMaxSize()) { val leaf = find(i)?.second; if (leaf != null) page(leaf, ::turn) } }
}

private const val MIDDLE = 100_000

/** The whole book under each other. */
@Composable
internal fun Scrolled(text: BookText, typesetter: Typesetter, setting: Setting, start: Int, room: PaddingValues, marks: List<Highlight>, colours: Papers, picture: (String) -> ByteArray?, chosen: Chosen?, onChoose: (Chosen, Boolean) -> Unit, onTap: (Int?) -> Unit, onEnd: () -> Unit, saw: (Int, Int) -> Unit, /** What comes below the text. */ end: (@Composable () -> Unit)? = null) {
    val list = rememberLazyListState(text.blockAt(start))
    val seen = remember { HashMap<Int, Leaf>() }
    fun leaf(i: Int) = seen.getOrPut(i) { val p = typesetter.piece(text.blocks[i], text.blocks.getOrNull(i - 1), setting); Leaf(listOf(Slice(p, 0, (p.text?.lineCount ?: 1) - 1, p.gap))) }
    LaunchedEffect(Unit) {
        // Into the middle of a long paragraph.
        val i = text.blockAt(start); val s = leaf(i).slices.single()
        s.piece.text?.let { t -> list.scrollToItem(i, (s.top + t.getLineTop(t.getLineForOffset((start - s.piece.block.at).coerceIn(0, t.layoutInput.text.length)))).toInt()) }
        snapshotFlow { list.isScrollInProgress }.distinctUntilChanged().collectLatest { moving ->
            if (moving || list.firstVisibleItemIndex == i && list.firstVisibleItemScrollOffset == 0 && start == 0) return@collectLatest
            val f = list.firstVisibleItemIndex; val slice = leaf(f).slices.single(); val t = slice.piece.text
            val from = slice.piece.block.at + (t?.let { it.getLineStart(it.getLineForVerticalPosition(list.firstVisibleItemScrollOffset - slice.top)) } ?: 0)
            val end = list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { text.blocks.getOrNull(it.index) }
            if (!list.canScrollForward) onEnd()
            if (from != start) saw(from, if (!list.canScrollForward) text.length else end?.at ?: from)
        }
    }
    // A short text may be over without any scrolling.
    val over by rememberUpdatedState(onEnd)
    if (end != null) LaunchedEffect(list) { delay(1_500); snapshotFlow { list.layoutInfo.visibleItemsInfo.isNotEmpty() && !list.canScrollForward }.first { it }; over() }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = room) {
        itemsIndexed(text.blocks, key = { i, _ -> i }) { i, _ -> val l = remember(i) { leaf(i) }; if (l.slices.single().height > 0f) BookLines(l, marks, chosen, colours.mark, picture, wraps = true, onChoose = onChoose, onTap = { _, _, p -> onTap(p) }) }
        if (end != null) item(key = "end") { end() }
    }
}

@Composable
private fun ReaderBar(book: Book, text: BookText, place: Int, chapter: app.materialbox.books.text.Chapter?, onSheet: (String) -> Unit, onListen: () -> Unit, onMark: () -> Unit) = Column(
    Modifier.navigationBarsPadding().padding(DockMargin).widthIn(max = 520.dp).fillMaxWidth().frosted(null, RoundedCornerShape(34.dp)).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp),
) {
    val left = ((chapter?.to ?: place) - place).coerceAtLeast(0) / LETTERS_A_MINUTE
    Row { Text(if (left < 1) "Less than a minute left in chapter" else "$left min left in chapter", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink); Text("${pageOf(place)} / ${pagesOf(text.length)}", style = MaterialTheme.typography.bodyMedium, color = quiet) }
    ProgressLine(place / maxOf(text.length, 1).toFloat(), Modifier.fillMaxWidth().padding(vertical = 12.dp).height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        RoundButton(ListIcon, "Chapters", fill = Color.Transparent) { onSheet("chapters") }
        Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Page settings") { onSheet("look") }.padding(12.dp, 10.dp)) { Text("Aa", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = ink) }
        PillButton(if (book.audio != null) "Listen from here" else "Get audiobook", ListenIcon, bright = true, onClick = onListen)
        val marked = book.bookmarks.any { pageOf(it.place) == pageOf(place) }
        RoundButton(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, if (marked) "Remove bookmark" else "Bookmark", fill = Color.Transparent, onClick = onMark)
    }
}

/** Chapters, bookmarks and what you marked. */
@Composable
private fun ContentsSheet(book: Book, text: BookText, place: Int, onClose: () -> Unit, onOpen: (Int) -> Unit) = GlassSheet(onClose, list = true) { close ->
    var tab by remember { mutableIntStateOf(0) }; val now = text.chapterAt(place)
    fun go(to: Int) { onOpen(to); close() }
    Pills(listOf(0 to "Chapters", 1 to "Bookmarks", 2 to "Highlights"), tab) { tab = it }
    Spacer(Modifier.height(8.dp))
    when (tab) {
        0 -> LazyColumn(state = rememberLazyListState((now - 2).coerceAtLeast(0)), contentPadding = sheetEnd()) { itemsIndexed(text.chapters) { i, c -> Choice(chapterName(c.title), "Page ${pageOf(c.from)}", i == now) { go(c.from) } } }
        1 -> if (book.bookmarks.isEmpty()) Nothing("No bookmarks", "Tap the bookmark while you read to keep a page.", Modifier.padding(vertical = 40.dp)) else LazyColumn(contentPadding = sheetEnd()) { itemsIndexed(book.bookmarks) { _, (b) -> Choice(text.words(b, b + 60).lineSequence().first() + "…", "Page ${pageOf(b)}", false) { go(b) } } }
        else -> if (book.highlights.isEmpty()) Nothing("No highlights", "Hold a word and drag to mark a passage.", Modifier.padding(vertical = 40.dp)) else LazyColumn(contentPadding = sheetEnd()) { itemsIndexed(book.highlights) { _, h -> Choice("“${h.text}”", "Page ${pageOf(h.from)}", false) { go(h.from) } } }
    }
}

@Composable
internal fun KeepAwake() { val view = LocalView.current; DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } } }

@Composable
internal fun HideSystemBars(hide: Boolean) {
    val window = LocalActivity.current?.window ?: return; val bars = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(bars, hide) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hide) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** Dark clock and icons for light pages. */
@Composable
fun SystemIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return; val normal = !LocalDarkTheme.current
    DisposableEffect(window, dark, normal) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.isAppearanceLightStatusBars = dark; bars.isAppearanceLightNavigationBars = dark
        onDispose { bars.isAppearanceLightStatusBars = normal; bars.isAppearanceLightNavigationBars = normal }
    }
}
