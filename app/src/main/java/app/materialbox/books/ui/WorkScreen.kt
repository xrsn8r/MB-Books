package app.materialbox.books.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.data.Book
import app.materialbox.books.data.Reads
import app.materialbox.books.data.ShelfKind
import app.materialbox.books.details.Print
import app.materialbox.books.manga.Chapters
import app.materialbox.books.details.Tome
import app.materialbox.books.details.Work
import app.materialbox.books.details.numberText
import app.materialbox.books.details.volume
import app.materialbox.books.details.workId
import app.materialbox.common.attempt
import java.time.LocalDate
import kotlinx.coroutines.launch

/** A manga or light novel: what it's about, and all its volumes. */
@Composable
fun WorkScreen(given: Work, onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val dark = LocalDarkTheme.current
    val kept by app.reads.kept.collectAsLive(); val f = kept?.works?.firstOrNull { it.work.same(given) }
    val whole by produceState<Work?>(null, given.id, f != null) { value = attempt { app.reads.whole(given) }.getOrNull() ?: value }
    val w = f?.work ?: whole ?: given; val books by app.library.books.collectAsLive(); val mine = remember(books, w.id) { books.orEmpty().filter { it.info.workId == w.id } }
    val at = Reads.current(w, f, mine); val now = mine.firstOrNull { it.info.volume == at }
    var part by rememberSaveable { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }; var naming by remember { mutableStateOf(false) }; var linking by remember { mutableStateOf(false) }; val aniList by app.aniList.state.collectAsLive(); val link = aniList?.links?.get(w.id); var chosen by remember { mutableStateOf<Double?>(null) }
    val numbers = remember(w, f, mine) { val named = w.tomes.map { it.number }; (named + (1..Reads.count(w, f, mine)).map { it.toDouble() }.filter { named.isEmpty() || it > named.last() } + mine.mapNotNull { it.info.volume }).distinct().sorted() }
    val accent = rememberLook(w.cover)?.accent(dark) ?: MaterialTheme.colorScheme.primary; val list = rememberLazyListState()
    val byChapter = Reads.byChapter(f, mine); val extensions by app.extensions.state.collectAsLive()
    // With extensions, chapters are what you came for, unless you have volumes of it.
    val shows = part ?: if (byChapter || w.print == Print.MANGA && mine.isEmpty() && extensions?.let { k -> k.installed.any(k::on) } == true) "chapters" else "volumes"
    val there = if (w.print == Print.MANGA) rememberChapters(w, f, shows == "chapters") else null; val nextUp = f?.chapters?.let { Chapters.current(it, there?.all.orEmpty()) }
    Backdrop(w.cover)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, bottom = dockRoom())) {
        item(key = "head") {
            Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.Bottom) {
                BookCover(w.face, w.cover, Modifier.width(148.dp), RoundedCornerShape(14.dp), lift = 18.dp, spine = false); Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(w.title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp, lineHeight = 31.sp), color = ink, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    w.author?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = accent, maxLines = 2) }
                    Text(listOfNotNull(w.year?.toString(), w.length()).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2)
                    w.rating?.let { Score(it) }
                }
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                if (byChapter && nextUp != null) PillButton("Read ${nextUp.label}", ReadIcon, Modifier.weight(1f, fill = false), bright = true) { go.chapter(f!!.work.id, nextUp.key) }
                else if (at != null && !byChapter) VolumeButton(w, at, now, named = true)
                if (f == null) PillButton("Keep", Plus) { app.scope.launch { app.reads.add(w) } }
            }
            if (f != null && aniList?.name != null && link?.asks == true) Line("Which one is it on AniList?", "Its name there is different", Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp), { linking = true })
            Pills(listOfNotNull("volumes" to "Volumes", if (there != null) "chapters" to "Chapters" else null, "about" to "About"), shows, Modifier.padding(top = 22.dp, bottom = 8.dp)) { part = it }
        }
        if (shows == "chapters" && there != null) chapters(there, accent, go)
        else if (shows == "about") item(key = "about") {
            Column(Modifier.padding(24.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                listOfNotNull(w.genres.joinToString(", ").ifEmpty { null }, w.other).forEach { Text(it, style = MaterialTheme.typography.titleSmall, color = quiet) }
                Text(w.about ?: "Nobody has written about this one yet.", style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp), color = ink.copy(alpha = 0.88f))
            }
        } else {
            items(numbers, key = { "volume ${numberText(it)}" }) { n -> Volume(w, n, mine.firstOrNull { it.info.volume == n }, w.tomes.firstOrNull { it.number == n }, n == at, accent) { chosen = n } }
            if (w.known == 0 || w.running) item(key = "other") { Line("Another volume", if (w.known == 0) "Nobody has counted them yet" else "For one that isn't listed yet", Modifier.padding(horizontal = 6.dp), { naming = true }) { Icon(Plus, null, tint = quiet) } }
        }
    }
    TopVeil(list.canScrollBackward)
    Row(Modifier.statusBarsPadding().padding(18.dp, 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { val fill = Color.Black.copy(alpha = if (dark) 0.35f else 0.12f); RoundButton(BackIcon, "Back", fill = fill, onClick = onBack); RoundButton(Icons.Rounded.MoreHoriz, "More", fill = fill) { more = true } }
    there?.let { ChapterSheets(it) }
    if (linking) AniListChoice(w, link) { linking = false }
    chosen?.let { n -> VolumeSheet(w, n, mine.firstOrNull { it.info.volume == n }) { chosen = null } }
    if (naming) GlassSheet({ naming = false }) { close ->
        var n by remember { mutableStateOf("") }; val number = n.toIntOrNull()?.takeIf { it in 1..999 }
        fun show() { if (number != null) { app.scope.launch { app.reads.add(w); app.reads.most(w.id, number) }; close() } }
        SheetTitle("Up to which volume?"); GlassField(n, { n = it }, "Like 24", null, keyboard = KeyboardType.Number) { show() }
        Box(Modifier.padding(18.dp, 18.dp)) { PillButton("Show them", null, bright = true, enabled = number != null) { show() } }
    }
    if (more) GlassSheet({ more = false }) { close ->
        SheetTitle(w.title)
        ShelfKind.entries.forEach { k -> Choice(when (k) { ShelfKind.READING -> "Reading"; ShelfKind.WANT -> "Want to read"; ShelfKind.FINISHED -> "Finished" }, null, f?.shelf == k) { app.scope.launch { app.reads.shelve(w, k) }; close() } }
        if (f != null && aniList?.name != null) Line("On AniList", when { link == null -> "Looked up once you've started"; link.asks -> "Which one is it?"; link.entries.isEmpty() -> "Left off"; else -> link.entries.first().title + if (link.entries.size > 1) " and ${link.entries.size - 1} more" else "" }, Modifier.padding(horizontal = 6.dp), { close(); linking = true })
        if (f?.chapters != null) Line("Look for new chapters", "At ${f.chapters.site}", Modifier.padding(horizontal = 6.dp), { close(); part = "chapters"; there?.again() })
        if (f != null) Line("Remove from collection", if (mine.any { it.here }) "Also deletes its files from this phone" else null, Modifier.padding(horizontal = 6.dp), { app.scope.launch { mine.forEach { b -> app.forget(b) }; app.reads.remove(w.id); app.chapters.forget(w.id) }; close() }) { Icon(Icons.Rounded.Delete, null, tint = quiet) }
        Spacer(Modifier.height(16.dp))
    }
}

/** Stops everything that goes on with it. */
internal fun app.materialbox.books.AppContainer.forget(b: Book) { if (listening.now.value.book == b.id) listening.stop(); listOf(true, false).forEach { fetching.forget(fetching.key(b.id, it)) } }

/** Reads a volume, gets it first, or says how far it is with that. */
@Composable
internal fun VolumeButton(w: Work, n: Double, b: Book?, named: Boolean = false) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val info = b?.info ?: w.info(n); val f = rememberFetch(info.key, false); var choosing by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }
    val what = if (named) " volume ${numberText(n)}" else ""
    if (f != null) { PillButton(f.short(), null, bright = true) { if (f.problem != null) app.fetching.again(app.fetching.key(f.book, false)) else if (f.volumes.isNotEmpty()) picking = true } }
    else if (b?.text != null || b?.comic != null) PillButton("Read$what", ReadIcon, bright = true) { go.read(b.id, null) }
    else PillButton("Get$what", Icons.Rounded.Download, bright = true) { choosing = true }
    if (choosing) CopiesSheet(info, false) { choosing = false }
    if (picking && f != null && f.volumes.isNotEmpty()) VolumesSheet(info, f) { picking = false }
}

@Composable
private fun Volume(w: Work, n: Double, b: Book?, t: Tome?, here: Boolean, accent: Color, onMore: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val info = b?.info ?: w.info(n); val f = rememberFetch(info.key, false); var choosing by remember { mutableStateOf(false) }; var picking by remember { mutableStateOf(false) }
    val read = b?.text != null || b?.comic != null; val out = t?.out == null || t.out <= LocalDate.now().toString()
    Row(Modifier.fillMaxWidth().clickable { if (f?.problem != null) app.fetching.again(app.fetching.key(info.key, false)) else if (f?.volumes?.isNotEmpty() == true) picking = true else if (f == null) { if (read) go.read(b!!.id, null) else choosing = true } }.padding(start = 24.dp, end = 14.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        val cover = b?.ownCover ?: t?.cover
        if (cover != null) BookCover(info, cover, Modifier.width(46.dp), RoundedCornerShape(7.dp), spine = false)
        else Box(Modifier.size(46.dp, 68.dp).background(veil, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) { Text(numberText(n), style = MaterialTheme.typography.titleMedium, color = quiet) }
        Column(Modifier.weight(1f).padding(horizontal = 15.dp)) {
            Text("Volume ${numberText(n)}", style = MaterialTheme.typography.titleMedium, color = if (here) accent else ink)
            val about = f?.problem ?: f?.short() ?: when {
                b?.shelf == ShelfKind.READING && b.part > 0f -> "${percent(b.part)} read" + if (read) "" else " · not on this phone"
                b?.shelf == ShelfKind.FINISHED -> if (read) "Read · on this phone" else "Read"
                read -> listOfNotNull("On this phone", b?.comic?.let { "${it.pages} pages" }).joinToString(" · "); !out -> "Not out yet"; t?.english == false -> "Not in English yet"; else -> null
            }
            // Titles in a series that starts over with every part say which part.
            val name = t?.title?.removePrefix(w.title)?.trim(' ', ':', ',', '-')?.takeIf { it.isNotEmpty() && !it.matches(Regex("""(?i)(vol(ume|\.)?\s*)?[\d.]+""")) }
            listOfNotNull(name, about).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (f != null) { if (f.busy) { if (f.part == null) CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 2.5.dp) else CircularProgressIndicator({ f.part }, Modifier.size(24.dp), color = ink, strokeWidth = 2.5.dp, trackColor = veil) }; RoundButton(Icons.Rounded.Close, "Stop getting volume ${numberText(n)}", fill = Color.Transparent) { app.fetching.forget(app.fetching.key(info.key, false)) } }
        else { if (b?.shelf == ShelfKind.FINISHED) Icon(Icons.Rounded.Check, null, Modifier.size(22.dp), tint = accent); RoundButton(Icons.Rounded.MoreHoriz, "More about volume ${numberText(n)}", fill = Color.Transparent, tint = quiet, onClick = onMore) }
    }
    if (choosing) CopiesSheet(info, false) { choosing = false }
    if (picking && f != null && f.volumes.isNotEmpty()) VolumesSheet(info, f) { picking = false }
}

@Composable
private fun VolumeSheet(w: Work, n: Double, b: Book?, onClose: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; var choosing by remember { mutableStateOf<Boolean?>(null) }; val info = b?.info ?: w.info(n); val name = numberText(n)
    if (choosing != null) { CopiesSheet(info, choosing!!) { onClose() }; return }
    GlassSheet(onClose) { close ->
        SheetTitle("Volume $name"); val row = Modifier.padding(horizontal = 6.dp)
        if (b?.shelf != ShelfKind.FINISHED) Line(if (n <= 1) "Mark as read" else "Mark as read up to here", null, row, { app.scope.launch { app.reads.seen(w, n, true) }; close() }) { Icon(Icons.Rounded.Check, null, tint = quiet) }
        else Line("Mark as unread from here", null, row, { app.scope.launch { app.reads.seen(w, n, false) }; close() })
        val read = b?.text != null || b?.comic != null
        Line(if (read) "Find another copy" else "Get this volume", null, row, { choosing = false }) { Icon(Icons.Rounded.Download, null, tint = quiet) }
        if (w.print == Print.NOVEL) { if (b?.audio != null) Line("Listen", spoken(b.audio.lengthMs), row, { app.listening.play(b); go.player(); close() }) { Icon(ListenIcon, null, tint = quiet) } else Line("Get the audiobook", null, row, { choosing = true }) { Icon(ListenIcon, null, tint = quiet) } }
        if (read) Line("Delete its file", "${size(b!!.comic?.bytes ?: b.text!!.bytes)} · you keep your place", row, { app.scope.launch { app.library.removeFiles(b.id, false) }; close() }) { Icon(Icons.Rounded.Delete, null, tint = quiet) }
        if (b?.audio != null) Line("Delete the audiobook's files", size(b.audio.bytes), row, { app.scope.launch { if (app.listening.now.value.book == b.id) app.listening.stop(); app.library.removeFiles(b.id, true) }; close() }) { Icon(Icons.Rounded.Delete, null, tint = quiet) }
        Spacer(Modifier.height(16.dp))
    }
}
