package app.materialbox.books.ui

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Followed
import app.materialbox.books.data.Reading
import app.materialbox.books.data.ReadingFont
import app.materialbox.books.manga.Chapter
import app.materialbox.books.manga.Chapters
import app.materialbox.books.novels.OnlineText
import app.materialbox.books.text.Setting
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Reads a chapter of a light novel at a site, and goes straight on with the next one. */
@Composable
internal fun NovelScreen(work: String, first: String, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; var at by rememberSaveable { mutableStateOf(first) }; var tries by remember { mutableIntStateOf(0) }
    val kept by app.reads.kept.collectAsLive(); val lists by app.chapters.state.collectAsLive(); val prefs by app.prefs.value.collectAsLive(); val reading = prefs?.reading ?: Reading()
    val f = kept?.works?.firstOrNull { it.work.id == work }; val all = lists?.by?.get(work)?.all.orEmpty(); val c = all.firstOrNull { it.key == at }
    var open by remember { mutableStateOf<Pair<String, Result<OnlineText>>?>(null) }
    LaunchedEffect(c?.url, f?.chapters?.source, tries) {
        val l = f?.chapters ?: return@LaunchedEffect; open = null; if (c == null) return@LaunchedEffect
        val text = attempt { app.chapters.read(l, c) }; open = c.key to text
        // The next one is here before you are.
        val next = Chapters.after(all, c.key); if (text.isSuccess && next != null) { delay(4_000); attempt { app.chapters.read(l, next, ahead = true) } }
    }
    // The site opens by itself, and closes once it lets you in. Then this starts again.
    val now = open?.takeIf { it.first == at }?.second; val site = (now?.exceptionOrNull() as? ChallengeException)?.page
    LaunchedEffect(site) { if (site != null && app.passes.opens(site)) go.check(site) }
    val colours = papers(reading.paper, f?.work?.cover); SystemIcons(dark = colours.page.luminance() > 0.5f)
    Box(Modifier.fillMaxSize().background(colours.page)) {
        val o = now?.getOrNull()
        if (kept != null && lists != null && c == null) Nothing("This chapter isn't there any more", "Look at the list again.", Modifier.align(Alignment.Center)) { PillButton("Back", null, bright = true, onClick = onBack) }
        else if (now?.isFailure == true) Nothing("This chapter can't be opened", now.exceptionOrNull()?.message.orEmpty(), Modifier.align(Alignment.Center)) { if (site != null) PillButton("Open the site", null, bright = true) { go.check(site) }; PillButton("Try again", null, bright = site == null) { tries++ }; PillButton("Back", null, onClick = onBack) }
        else if (o != null && c != null && f != null) key(at) { NovelPages(o, c, all, f, reading, colours, onBack) { at = it.key } }
        else CircularProgressIndicator(Modifier.align(Alignment.Center), color = colours.accent)
    }
}

@Composable
private fun NovelPages(open: OnlineText, c: Chapter, all: List<Chapter>, f: Followed, reading: Reading, colours: Papers, onBack: () -> Unit, onOpen: (Chapter) -> Unit) {
    val app = LocalAppContainer.current; val density = LocalDensity.current; val text = open.text; val work = f.work
    val next = Chapters.after(all, c.key); val before = all.getOrNull(all.indexOfFirst { it.key == c.key } - 1)
    var bar by rememberSaveable { mutableStateOf(false) }; var sheet by remember { mutableStateOf<String?>(null) }; var chosen by remember { mutableStateOf<Chosen?>(null) }; var asked by remember { mutableStateOf(false) }
    var place by rememberSaveable { mutableIntStateOf(f.chapters?.page?.takeIf { f.chapters.at == c.key && it < text.length } ?: 0) }
    /** Goes up when the text looks different. */
    var opened by rememberSaveable { mutableIntStateOf(0) }
    fun finish() { app.scope.launch { app.reads.chapters(work.id, listOf(c.key), true, next == null) } }
    fun saw(from: Int, to: Int) { place = from; if (to >= text.length) finish() else app.scope.launch { app.reads.chapter(work.id, c.key, from) } }
    fun ended() { finish(); if (next != null) onOpen(next) else if (sheet == null) sheet = "end" }
    fun clear() { chosen = null; asked = false }
    val typesetter = typesetterFor(text, open::picture)
    HideSystemBars(!bar); KeepAwake(); BackHandler(chosen != null) { clear() }

    val edges = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).asPaddingValues()
    val top = edges.calculateTopPadding() + 44.dp; val bottom = maxOf(edges.calculateBottomPadding(), 14.dp) + 34.dp
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val wide = minOf(maxWidth - 56.dp, 640.dp); val side = (maxWidth - wide) / 2
        val setting = with(density) { Setting(if (reading.font == ReadingFont.SERIF) BookFont else AppFont, reading.size.toFloat(), reading.spacing, colours.ink, colours.accent, wide.roundToPx(), (maxHeight - top - bottom).roundToPx()) }
        val flips = reading.turn == Turn.FLIP
        key(opened, setting, reading.turn) {
            if (reading.scroll) Scrolled(text, typesetter, setting, place, PaddingValues(side, top, side, bottom + 60.dp), emptyList(), colours, open::picture, chosen, { s, done -> chosen = s; asked = done; bar = false }, { if (chosen != null) clear() else bar = !bar }, ::finish, ::saw) {
                // Down here you decide yourself when it goes on.
                Column(Modifier.fillMaxWidth().padding(top = 44.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) { if (next != null) PillButton("Read ${next.label}", null, bright = true) { ended() } else Text(over(f), style = MaterialTheme.typography.bodyLarge, color = colours.ink.copy(alpha = 0.6f)) }
            }
            else Paged(text, typesetter, setting, place, ::ended, ::saw, if (flips) colours.page else null) { leaf, turn ->
                if (flips) PageEdges(work.title, text, leaf.from, colours.ink, wide, edges, !bar, place in leaf.from until maxOf(leaf.to, leaf.from + 1))
                BookLines(leaf, emptyList(), chosen, colours.mark, open::picture, Modifier.fillMaxSize(), start = with(density) { Offset(side.toPx(), top.toPx()) },
                    onChoose = { s, done -> chosen = s; asked = done; bar = false },
                    onTap = { p, size, _ -> when { chosen != null -> clear(); bar -> bar = false; p.x < size.width * 0.22f -> turn(-1); p.x > size.width * 0.78f -> turn(1); else -> bar = true } })
            }
        }
        if (!flips) PageEdges(work.title, text, place, colours.ink, wide, edges, !bar && !reading.scroll)

        AnimatedVisibility(bar, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) { RoundButton(BackIcon, "Back", Modifier.statusBarsPadding().padding(16.dp, 4.dp), fill = barGlass, onClick = onBack) }
        AnimatedVisibility(bar, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Column(Modifier.navigationBarsPadding().padding(DockMargin).widthIn(max = 520.dp).fillMaxWidth().frosted(null, RoundedCornerShape(34.dp)).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${pageOf(place)} / ${pagesOf(text.length)}", style = MaterialTheme.typography.bodyMedium, color = quiet) }
                ProgressLine(place / maxOf(text.length, 1).toFloat(), Modifier.fillMaxWidth().padding(vertical = 12.dp).height(4.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    RoundButton(Icons.Rounded.SkipPrevious, "Chapter before this", fill = Color.Transparent, tint = if (before == null) quiet else ink) { before?.let(onOpen) }
                    Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Page settings") { sheet = "look" }.padding(20.dp, 10.dp)) { Text("Aa", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = ink) }
                    RoundButton(ListIcon, "Chapters", fill = Color.Transparent) { sheet = "chapters" }
                    RoundButton(Icons.Rounded.SkipNext, "Next chapter", fill = Color.Transparent, tint = if (next == null) quiet else ink) { next?.let(onOpen) }
                }
            }
        }
        val s = chosen
        AnimatedVisibility(asked && s != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = fadeOut()) {
            val words = remember(s) { s?.let { text.words(it.from, it.to) }.orEmpty() }; val clipboard = LocalClipboard.current; val context = LocalContext.current; val scope = rememberCoroutineScope()
            Row(Modifier.navigationBarsPadding().padding(14.dp).frosted(null, CircleShape).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PillButton("Copy", null, bright = true) { scope.launch { clipboard.setClipEntry(ClipData.newPlainText("Quote", words).toClipEntry()) }; clear() }
                PillButton("Share", null) { runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "“$words”\n${work.title}, ${c.name}"), null)) }; clear() }
            }
        }
    }
    when (sheet) {
        "look" -> GlassSheet({ sheet = null }) { SheetTitle("Page"); PageSettings(reading) { change -> opened++; app.change { p -> p.copy(reading = change(p.reading)) } } }
        "chapters" -> GlassSheet({ sheet = null }, list = true) { close ->
            val here = all.indexOfFirst { it.key == c.key }; val read = f.chapters?.read.orEmpty(); SheetTitle(work.title)
            LazyColumn(state = rememberLazyListState((here - 2).coerceAtLeast(0)), contentPadding = sheetEnd()) { itemsIndexed(all) { i, x -> Choice(x.name, if (x.key in read) "Read" else null, i == here) { close(); if (i != here) onOpen(x) } } }
        }
        "end" -> GlassSheet({ sheet = null }) { SheetTitle("You finished ${c.label}"); Column(Modifier.padding(18.dp, 4.dp, 18.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(over(f), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge, color = quiet); PillButton("Done", null, bright = true, onClick = onBack) } }
    }
}

private fun over(f: Followed) = if (f.work.running) "That's the newest one there is." else "That was the last one."
