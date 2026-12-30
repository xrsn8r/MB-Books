package app.materialbox.books.ui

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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Book
import app.materialbox.books.data.Way
import app.materialbox.books.details.numberText
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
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
private class Shown(val comic: Comic) {
    private val turn = Mutex()
    private val kept = object : LruCache<Int, List<Bitmap>>((Runtime.getRuntime().maxMemory() / 4).coerceAtMost(192L * 1024 * 1024).toInt()) { override fun sizeOf(key: Int, value: List<Bitmap>) = value.sumOf { it.allocationByteCount } }
    fun now(i: Int): List<Bitmap>? = kept[i]
    suspend fun load(i: Int, width: Int, height: Int): List<Bitmap> = kept[i] ?: withContext(Dispatchers.IO) { turn.withLock { kept[i] ?: comic.picture(i, width, height).also { kept.put(i, it) } } }
    suspend fun close() = withContext(Dispatchers.IO) { turn.withLock { comic.close() } }
}

/** Reads a manga: page by page, two side by side when the phone lies on its side, or as one long strip. */
@Composable
fun ComicScreen(book: Book, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val copy = book.comic ?: return
    val open by produceState<Result<Shown>?>(null, copy) { value = withContext(Dispatchers.IO) { attempt { Shown(Comic(app.library.file(book.id, false, copy.file)).also { it.pages }) } } }
    DisposableEffect(open) { val o = open?.getOrNull(); onDispose { if (o != null) app.scope.launch { o.close() } } }
    SystemIcons(dark = false)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val o = open?.getOrNull()
        if (open?.isFailure == true || o?.comic?.pages?.isEmpty() == true) Nothing("This volume can't be opened", open?.exceptionOrNull()?.message ?: "There are no pages in it.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
        else if (o != null) key(o) { Pages(book, o, onBack) } else CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
}

@Composable
private fun Pages(book: Book, shown: Shown, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val pages = shown.comic.pages; val scope = rememberCoroutineScope()
    val kept by app.reads.kept.collectAsLive(); val way = kept?.works?.firstOrNull { it.work.id == book.info.workId }?.turns ?: return
    // A finished volume starts at its first page again.
    var place by rememberSaveable { mutableIntStateOf(book.readTo.takeIf { it < pages.lastIndex } ?: 0) }; var jumped by rememberSaveable { mutableIntStateOf(0) }
    var bar by rememberSaveable { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }
    val next = rememberNext(book)
    fun saw(first: Int, last: Int) { place = first; app.scope.launch { app.library.read(book.id, first, last) } }
    fun jump(to: Int) { place = to; jumped++; saw(to, to) }
    fun ended() { if (sheet == null) { app.scope.launch { app.library.read(book.id, pages.lastIndex) }; sheet = "end" } }
    HideSystemBars(!bar); KeepAwake()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight; val width = constraints.maxWidth; val height = constraints.maxHeight
        key(way, wide, jumped) {
            if (way == Way.STRIP) Strip(shown, place, width, { bar = !bar }, ::ended, ::saw)
            else Turned(shown, remember(wide) { spreads(pages, wide) }, place, way == Way.RIGHT, width, height, { bar = !bar }, ::ended, ::saw)
        }
        AnimatedVisibility(bar, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) { RoundButton(BackIcon, "Back", Modifier.statusBarsPadding().padding(16.dp, 4.dp), fill = barGlass, onClick = onBack) }
        AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(Modifier.navigationBarsPadding().padding(DockMargin).widthIn(max = 520.dp).fillMaxWidth().frosted(null, RoundedCornerShape(34.dp)).padding(start = 22.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)) {
                var drag by remember { mutableStateOf<Float?>(null) }; val at = drag?.roundToInt() ?: place
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(book.info.title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("Page ${at + 1} of ${pages.size}", style = MaterialTheme.typography.bodyMedium, color = quiet) }
                    RoundButton(Icons.Rounded.Tune, "How pages turn", fill = Color.Transparent) { sheet = "way" }
                }
                if (pages.size > 1) Slider(at.toFloat(), { drag = it }, Modifier.padding(end = 10.dp).graphicsLayer { if (way == Way.RIGHT) scaleX = -1f }.semantics { contentDescription = "Page" }, onValueChangeFinished = { drag?.let { jump(it.roundToInt()) }; drag = null }, valueRange = 0f..pages.lastIndex.toFloat(), colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = ink.copy(alpha = 0.2f)))
            }
        }
    }
    when (sheet) {
        "way" -> GlassSheet({ sheet = null }) { close -> SheetTitle("How pages turn"); Way.entries.forEach { w -> Choice(w.title, when (w) { Way.RIGHT -> "How manga is read"; Way.LEFT -> "How most other comics are read"; Way.STRIP -> "For webtoons, which are drawn to scroll" }, w == way) { app.scope.launch { app.reads.way(book.info.workId!!, w) }; close() } }; Text("Remembered for this series.", Modifier.padding(24.dp, 12.dp, 24.dp, 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet) }
        "end" -> if (next != null) EndSheet(book, next, { sheet = null }, onBack) else GlassSheet({ sheet = null }) { SheetTitle("You finished ${book.info.title}"); Box(Modifier.padding(18.dp, 4.dp, 18.dp, 24.dp)) { PillButton("Done", null, bright = true, onClick = onBack) } }
    }
}

/** Which pages are next to each other: the cover alone, and pictures that are two pages already too. */
internal fun spreads(pages: List<Comic.Page>, two: Boolean): List<IntRange> {
    if (!two) return pages.indices.map { it..it }
    val all = ArrayList<IntRange>(); var i = 0
    while (i < pages.size) { val pair = i > 0 && !pages[i].wide && i + 1 < pages.size && !pages[i + 1].wide; all += i..if (pair) i + 1 else i; i += if (pair) 2 else 1 }
    return all
}

@Composable
private fun Turned(shown: Shown, spreads: List<IntRange>, start: Int, fromRight: Boolean, width: Int, height: Int, onMiddle: () -> Unit, onEnd: () -> Unit, saw: (Int, Int) -> Unit) {
    val scope = rememberCoroutineScope(); val first = remember { spreads.indexOfFirst { start in it }.coerceAtLeast(0) }
    // One more after the last, which only says that it's over.
    val pager = rememberPagerState(first) { spreads.size + 1 }; val end by rememberUpdatedState(onEnd); val see by rememberUpdatedState(saw)
    LaunchedEffect(pager) { var before = first; snapshotFlow { pager.settledPage }.collectLatest { i -> if (i == spreads.size) { end(); pager.animateScrollToPage(spreads.lastIndex) } else if (i != before) see(spreads[i].first, spreads[i].last); before = i } }
    LaunchedEffect(pager.settledPage) { for (i in listOf(1, 2, -1)) spreads.getOrNull(pager.settledPage + i)?.forEach { p -> attempt { shown.load(p, width, height) } } }
    HorizontalPager(pager, Modifier.fillMaxSize(), reverseLayout = fromRight, key = { it }) { i ->
        val s = spreads.getOrNull(i)
        if (s == null) Box(Modifier.fillMaxSize()) else Zoomed(pager.settledPage == i, { x -> val ahead = if (x < 0.3f) -1 else if (x > 0.7f) 1 else 0; if (ahead == 0) onMiddle() else scope.launch { pager.animateScrollToPage((i + if (fromRight) -ahead else ahead).coerceIn(0, spreads.size)) } }) {
            Row(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterVertically) { (if (fromRight) s.reversed() else s.toList()).forEach { p -> Picture(shown, p, width, height, if (s.first == s.last) Modifier.fillMaxSize() else Modifier.weight(1f).fillMaxHeight(), if (s.first == s.last) 0f else if ((p == s.first) == fromRight) -1f else 1f) } }
        }
    }
}

/** Two pages meet in the middle: [side] is -1 for one that starts at the left of its room, and 1 for one that ends at the right. */
@Composable
private fun Picture(shown: Shown, i: Int, width: Int, height: Int, modifier: Modifier, side: Float = 0f) {
    val page = shown.comic.pages[i]; val picture by produceState(shown.now(i)?.let { Result.success(it) }, i) { if (value == null) value = attempt { shown.load(i, width, height) } }
    Box(modifier.semantics { contentDescription = "Page ${i + 1}" }.drawBehind {
        val all = picture?.getOrNull() ?: return@drawBehind; val by = minOf(size.width / page.width, size.height / page.height); val w = page.width * by; val x = if (side < 0) 0f else if (side > 0) size.width - w else (size.width - w) / 2
        drawPieces(all, x, (size.height - page.height * by) / 2, w, page.height * by)
    }, contentAlignment = Alignment.Center) { if (picture == null) CircularProgressIndicator(color = Color.White.copy(alpha = 0.5f)) else if (picture?.isFailure == true) Text("This page can't be shown", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyLarge) }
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
    val pages = shown.comic.pages; val list = rememberLazyListState(start); val end by rememberUpdatedState(onEnd); val see by rememberUpdatedState(saw); val tap by rememberUpdatedState(onTap)
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.first { it }
        snapshotFlow { list.isScrollInProgress }.distinctUntilChanged().collectLatest { moving -> if (!moving) { val over = !list.canScrollForward; see(list.firstVisibleItemIndex.coerceAtMost(pages.lastIndex), if (over) pages.lastIndex else list.firstVisibleItemIndex); if (over) end() } }
    }
    LazyColumn(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { tap() } }, list, horizontalAlignment = Alignment.CenterHorizontally) {
        items(pages.size, key = { it }) { i -> Picture(shown, i, width, 1, Modifier.widthIn(max = 720.dp).fillMaxWidth().aspectRatio(pages[i].ratio)) }
        item { Spacer(Modifier.height(80.dp)) }
    }
}
