package app.materialbox.books.ui

import androidx.compose.foundation.pager.PagerDefaults
import android.graphics.Bitmap
import androidx.collection.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Book
import app.materialbox.books.data.Way
import app.materialbox.books.details.Print
import app.materialbox.books.details.workId
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.books.manga.Leaves
import app.materialbox.books.manga.FilePages
import app.materialbox.books.manga.Chapters
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import app.materialbox.books.text.Comic
import app.materialbox.common.attempt
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Pages that were shown last, and those around them. */
private class Shown(val leaves: Leaves) {
    private val turn = Mutex()
    private val kept = object : LruCache<Int, List<Bitmap>>((Runtime.getRuntime().maxMemory() / 4).coerceAtMost(192L * 1024 * 1024).toInt()) { override fun sizeOf(key: Int, value: List<Bitmap>) = value.sumOf { it.allocationByteCount } }
    fun now(i: Int): List<Bitmap>? = kept[i]
    suspend fun load(i: Int, width: Int, height: Int): List<Bitmap> { kept[i]?.let { return it }; leaves.ready(i); return withContext(Dispatchers.IO) { turn.withLock { kept[i] ?: leaves.picture(i, width, height).also { kept.put(i, it) } } } }
    suspend fun close() = withContext(Dispatchers.IO) { turn.withLock { leaves.close() } }
}

/** Reads a manga: page by page, two side by side when the phone lies on its side, or as one long strip. */
@Composable
fun ComicScreen(book: Book, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val copy = book.comic ?: return
    val open by produceState<Result<Shown>?>(null, copy) { value = withContext(Dispatchers.IO) { attempt { Shown(FilePages(Comic(app.library.file(book.id, false, copy.file)))) } } }
    DisposableEffect(open) { val o = open?.getOrNull(); onDispose { if (o != null) app.scope.launch { o.close() } } }
    SystemIcons(dark = false)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val o = open?.getOrNull()
        if (open?.isFailure == true || o?.leaves?.size == 0) Nothing("This volume can't be opened", open?.exceptionOrNull()?.message ?: "There are no pages in it.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
        else if (o != null) key(o) {
            val next = rememberNext(book)
            // A finished volume starts at its first page again.
            Pages(o, book.info.title, book.info.workId!!, book.readTo.takeIf { it < o.leaves.size - 1 } ?: 0, { first, last -> app.scope.launch { app.library.read(book.id, first, last) } }, onBack) { close -> if (next != null) EndSheet(book, next, close, onBack) else GlassSheet(close) { SheetTitle("You finished ${book.info.title}"); Box(Modifier.padding(18.dp, 4.dp, 18.dp, 24.dp)) { PillButton("Done", null, bright = true, onClick = onBack) } } }
        } else CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
}

/** Reads a chapter at a site, and then the next one. */
@Composable
fun ChapterScreen(work: String, first: String, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val all by app.reads.kept.collectAsLive()
    when (all?.works?.firstOrNull { it.work.id == work }?.work?.print) { Print.NOVEL -> NovelScreen(work, first, onBack); Print.MANGA -> MangaChapter(work, first, onBack); null -> Box(Modifier.fillMaxSize().background(Color.Black)) }
}

@Composable
private fun MangaChapter(work: String, first: String, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; var at by rememberSaveable { mutableStateOf(first) }; var tries by remember { mutableIntStateOf(0) }
    val kept by app.reads.kept.collectAsLive(); val lists by app.chapters.state.collectAsLive(); val f = kept?.works?.firstOrNull { it.work.id == work }; val all = lists?.by?.get(work)?.all.orEmpty(); val c = all.firstOrNull { it.key == at }
    var open by remember { mutableStateOf<Result<Shown>?>(null) }
    LaunchedEffect(c?.url, f?.chapters?.source, tries) { val l = f?.chapters ?: return@LaunchedEffect; open = null; if (c != null) open = attempt { Shown(app.chapters.open(l, c)) } }
    // The site opens by itself, and closes once it lets you in. Then this starts again.
    val site = (open?.exceptionOrNull() as? ChallengeException)?.page
    LaunchedEffect(site) { if (site != null && app.passes.opens(site)) go.check(site) }
    SystemIcons(dark = false)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val o = open?.getOrNull()
        if (kept != null && lists != null && c == null) Nothing("This chapter isn't there any more", "Look at the list again.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
        else if (open?.isFailure == true) Nothing("This chapter can't be opened", open?.exceptionOrNull()?.message.orEmpty(), Modifier.align(Alignment.Center)) { if (site != null) PillButton("Open the site", null, bright = true) { go.check(site) }; PillButton("Try again", null, bright = site == null) { tries++ }; PillButton("Back", null, onClick = onBack) }
        else if (o != null && c != null && f != null) key(o) {
            val next = Chapters.after(all, c.key); val l = f.chapters
            Pages(o, c.name, work, l?.page?.takeIf { l.at == c.key && it < o.leaves.size - 1 } ?: 0, { page, last -> app.scope.launch { if (last >= o.leaves.size - 1) app.reads.chapters(work, listOf(c.key), true, next == null) else app.reads.chapter(work, c.key, page) } }, onBack) { close ->
                GlassSheet(close) { SheetTitle("You finished ${c.label}"); Column(Modifier.padding(18.dp, 4.dp, 18.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { if (next != null) PillButton("Read ${next.label}", ReadIcon, bright = true) { at = next.key; close() } else Text(if (f.work.running) "That's the newest one there is." else "That was the last one.", Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge, color = quiet); PillButton("Done", null, bright = next == null, onClick = onBack) } }
            }
        } else CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
}

@Composable
private fun Pages(shown: Shown, title: String, work: String, start: Int, saw: (Int, Int) -> Unit, onBack: () -> Unit, end: @Composable (() -> Unit) -> Unit) {
    val app = LocalAppContainer.current; val leaves = shown.leaves; val count = leaves.size
    val kept by app.reads.kept.collectAsLive(); val way = kept?.works?.firstOrNull { it.work.id == work }?.turns ?: return
    val prefs by app.prefs.value.collectAsLive()
    var place by rememberSaveable { mutableIntStateOf(start) }; var jumped by rememberSaveable { mutableIntStateOf(0) }
    var bar by rememberSaveable { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }
    fun see(first: Int, last: Int) { place = first; saw(first, last) }
    fun jump(to: Int) { place = to; jumped++; see(to, to) }
    fun ended() { if (sheet == null) { saw(count - 1, count - 1); sheet = "end" } }
    HideSystemBars(!bar); KeepAwake()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight; val width = constraints.maxWidth; val height = constraints.maxHeight
        key(way, wide, jumped) {
            if (way == Way.STRIP) Strip(shown, place, width, { bar = !bar }, ::ended, ::see)
            else Turned(shown, remember(wide) { spreads(List(count) { leaves.page(it) }, wide) }, place, way == Way.RIGHT, prefs?.reading?.flip != false && canFlip && !wide, width, height, { bar = !bar }, ::ended, ::see)
        }
        AnimatedVisibility(bar, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) { RoundButton(BackIcon, "Back", Modifier.statusBarsPadding().padding(16.dp, 4.dp), fill = barGlass, onClick = onBack) }
        AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(Modifier.navigationBarsPadding().padding(DockMargin).widthIn(max = 520.dp).fillMaxWidth().frosted(null, RoundedCornerShape(34.dp)).padding(start = 22.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)) {
                var drag by remember { mutableStateOf<Float?>(null) }; val at = drag?.roundToInt() ?: place
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Page ${at + 1} of $count", style = MaterialTheme.typography.bodyMedium, color = quiet) }
                    RoundButton(Icons.Rounded.Tune, "How pages turn", fill = Color.Transparent) { sheet = "way" }
                }
                if (count > 1) Slider(at.toFloat(), { drag = it }, Modifier.padding(end = 10.dp).graphicsLayer { if (way == Way.RIGHT) scaleX = -1f }.semantics { contentDescription = "Page" }, onValueChangeFinished = { drag?.let { jump(it.roundToInt()) }; drag = null }, valueRange = 0f..(count - 1).toFloat(), colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = ink.copy(alpha = 0.2f)))
            }
        }
    }
    when (sheet) {
        "way" -> GlassSheet({ sheet = null }) { close -> SheetTitle("How pages turn"); Way.entries.forEach { w -> Choice(w.title, when (w) { Way.RIGHT -> "How manga is read"; Way.LEFT -> "How most other comics are read"; Way.STRIP -> "For webtoons, which are drawn to scroll" }, w == way) { app.scope.launch { app.reads.way(work, w) }; close() } }; Text("Remembered for this series.", Modifier.padding(24.dp, 12.dp, 24.dp, if (way == Way.STRIP || !canFlip) 24.dp else 12.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
            if (way != Way.STRIP && canFlip) { Pills(listOf(true to "Flip", false to "Slide"), prefs?.reading?.flip != false) { f -> app.change { it.copy(reading = it.reading.copy(flip = f)) } }; Spacer(Modifier.height(20.dp)) }
        }
        "end" -> end { sheet = null }
    }
}

/** Which pages are next to each other: the cover alone, and pictures that are two pages already too. Those of a site are only known to be once they're there. */
internal fun spreads(pages: List<Comic.Page?>, two: Boolean): List<IntRange> {
    if (!two) return pages.indices.map { it..it }
    val all = ArrayList<IntRange>(); var i = 0
    while (i < pages.size) { val pair = i > 0 && pages[i]?.wide != true && i + 1 < pages.size && pages[i + 1]?.wide != true; all += i..if (pair) i + 1 else i; i += if (pair) 2 else 1 }
    return all
}

@Composable
private fun Turned(shown: Shown, spreads: List<IntRange>, start: Int, fromRight: Boolean, /** Two pages next to each other always slide. */ flips: Boolean, width: Int, height: Int, onMiddle: () -> Unit, onEnd: () -> Unit, saw: (Int, Int) -> Unit) {
    val scope = rememberCoroutineScope(); val first = remember { spreads.indexOfFirst { start in it }.coerceAtLeast(0) }
    // One more after the last, which only says that it's over.
    val pager = rememberPagerState(first) { spreads.size + 1 }; val end by rememberUpdatedState(onEnd); val see by rememberUpdatedState(saw)
    LaunchedEffect(pager) { var before = first; snapshotFlow { pager.settledPage }.collectLatest { i -> if (i == spreads.size) { end(); pager.animateScrollToPage(spreads.lastIndex) } else if (i != before) see(spreads[i].first, spreads[i].last); before = i } }
    LaunchedEffect(pager.settledPage) { for (i in listOf(1, 2, -1)) spreads.getOrNull(pager.settledPage + i)?.forEach { p -> attempt { shown.load(p, width, height) } } }
    val page = @Composable { i: Int ->
        val s = spreads.getOrNull(i)
        if (s == null) Box(Modifier.fillMaxSize()) else Zoomed(pager.settledPage == i, { x -> val ahead = if (x < 0.3f) -1 else if (x > 0.7f) 1 else 0; if (ahead == 0) onMiddle() else scope.launch { pager.animateScrollToPage((pager.targetPage + if (fromRight) -ahead else ahead).coerceIn(0, spreads.size)) } }) {
            Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) { (if (fromRight) s.reversed() else s.toList()).forEach { p -> Picture(shown, p, width, height, if (s.first == s.last) Modifier.fillMaxSize() else Modifier.weight(1f).fillMaxHeight(), if (s.first == s.last) 0f else if ((p == s.first) == fromRight) -1f else 1f) } }
        }
    }
    if (flips && canFlip) FlippingPager(pager, Color.Black, fromRight, page)
    else HorizontalPager(pager, Modifier.fillMaxSize(), reverseLayout = fromRight, key = { it }) { page(it) }
}

/** Two pages meet in the middle: [side] is -1 for one that starts at the left of its room, and 1 for one that ends at the right. */
@Composable
private fun Picture(shown: Shown, i: Int, width: Int, height: Int, modifier: Modifier, side: Float = 0f) {
    var tries by remember { mutableIntStateOf(0) }; val picture by produceState(shown.now(i)?.let { Result.success(it) }, i, tries) { if (value?.isSuccess != true) { value = null; value = attempt { shown.load(i, width, height) } } }
    Box(modifier.semantics { contentDescription = "Page ${i + 1}" }.drawBehind {
        val all = picture?.getOrNull() ?: return@drawBehind; val page = shown.leaves.page(i) ?: return@drawBehind; val by = minOf(size.width / page.width, size.height / page.height); val w = page.width * by; val x = if (side < 0) 0f else if (side > 0) size.width - w else (size.width - w) / 2
        drawPieces(all, x, (size.height - page.height * by) / 2, w, page.height * by)
    }, contentAlignment = Alignment.Center) { if (picture == null) CircularProgressIndicator(color = Color.White.copy(alpha = 0.5f)) else if (picture?.isFailure == true) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("This page can't be shown", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge); picture?.exceptionOrNull()?.message?.takeIf { it.length < 160 && it != "This page can't be shown" }?.let { Text(it, Modifier.widthIn(max = 300.dp), color = Color.White.copy(alpha = 0.55f), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }; PillButton("Try again", null) { tries++ } } }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPieces(all: List<Bitmap>, x: Float, y: Float, w: Float, h: Float) {
    val whole = all.sumOf { it.height }.toFloat(); var done = 0
    for (b in all) {
        val a = y + h * done / whole; done += b.height; val z = y + h * done / whole
        drawImage(b.asImageBitmap(), dstOffset = IntOffset(x.roundToInt(), a.roundToInt()), dstSize = IntSize(w.roundToInt().coerceAtLeast(1), (z.roundToInt() - a.roundToInt()).coerceAtLeast(1)), filterQuality = FilterQuality.High)
    }
}

/** Two fingers or a double tap make it larger. As long as it's large, one finger moves it, and doesn't turn the page. */
@Composable
private fun Zoomed(settled: Boolean, onTap: (Float) -> Unit, content: @Composable () -> Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }; var move by remember { mutableStateOf(Offset.Zero) }; val scope = rememberCoroutineScope(); val tap by rememberUpdatedState(onTap)
    LaunchedEffect(settled) { if (!settled) { zoom = 1f; move = Offset.Zero } }
    fun keep(o: Offset, z: Float, w: Int, h: Int): Offset { val x = w * (z - 1) / 2; val y = h * (z - 1) / 2; return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y)) }
    Box(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val e = awaitPointerEvent(); val fingers = e.changes.count { it.pressed }
                if (fingers > 1 || zoom > 1f) {
                    val by = e.calculateZoom(); val to = (zoom * by).coerceIn(1f, 5f); val c = e.calculateCentroid(useCurrent = false)
                    if (c != Offset.Unspecified) { val from = c - Offset(size.width / 2f, size.height / 2f); move = keep(from - (from - move) * (to / zoom) + e.calculatePan(), to, size.width, size.height); zoom = to }
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } while (e.changes.any { it.pressed })
            if (zoom < 1.05f) { zoom = 1f; move = Offset.Zero }
        }
    }.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { p ->
            val to = if (zoom > 1f) 1f else 2.5f; val from = zoom; val was = move; val at = p - Offset(size.width / 2f, size.height / 2f); val end = if (to == 1f) Offset.Zero else keep(at - at * to, to, size.width, size.height)
            scope.launch { Animatable(0f).animateTo(1f) { zoom = from + (to - from) * value; move = was + (end - was) * value } }
        }) { p -> tap(if (zoom > 1f) 0.5f else p.x / size.width) }
    }.graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = move.x; translationY = move.y }) { content() }
}

/** All pages under each other, without a gap. */
@Composable
private fun Strip(shown: Shown, start: Int, width: Int, onTap: () -> Unit, onEnd: () -> Unit, saw: (Int, Int) -> Unit) {
    val count = shown.leaves.size; val list = rememberLazyListState(start); val end by rememberUpdatedState(onEnd); val see by rememberUpdatedState(saw); val tap by rememberUpdatedState(onTap)
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.first { it }
        snapshotFlow { list.isScrollInProgress }.distinctUntilChanged().collectLatest { moving -> if (!moving) { val over = !list.canScrollForward; see(list.firstVisibleItemIndex.coerceAtMost(count - 1), if (over) count - 1 else list.firstVisibleItemIndex); if (over) end() } }
    }
    LaunchedEffect(list) { snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index }.collectLatest { i -> if (i != null) for (n in i + 1..minOf(i + 3, count - 1)) attempt { shown.leaves.ready(n) } } }
    LazyColumn(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { tap() } }, list, horizontalAlignment = Alignment.CenterHorizontally) {
        items(count, key = { it }) { i -> Picture(shown, i, width, 1, Modifier.widthIn(max = 720.dp).fillMaxWidth().aspectRatio(shown.leaves.page(i)?.ratio ?: 0.7f)) }
        item { Spacer(Modifier.height(80.dp)) }
    }
}
