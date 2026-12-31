package app.materialbox.books.ui

import app.materialbox.books.details.workId
import app.materialbox.books.details.volume
import app.materialbox.books.details.print
import app.materialbox.books.details.numberText
import app.materialbox.books.details.Work
import app.materialbox.books.details.Print
import app.materialbox.common.attempt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Copy
import app.materialbox.books.data.BestCopy
import app.materialbox.books.data.Fetch
import app.materialbox.books.data.Languages
import app.materialbox.books.data.Volume
import app.materialbox.books.data.Volumes
import app.materialbox.books.details.BookInfo
import kotlinx.coroutines.launch

/** Everything the addons have of one book, best first. */
@Composable
fun CopiesSheet(info: BookInfo, audio: Boolean, onClose: () -> Unit) = GlassSheet(onClose, full = true, list = true) { close ->
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val open = LocalGo.current
    val shelf by app.addons.state.collectAsLive(); val prefs by app.prefs.value.collectAsLive(); val languages = prefs?.languages ?: Languages()
    var every by rememberSaveable { mutableStateOf(false) }
    var listen by rememberSaveable { mutableStateOf(audio) }
    val print = info.print; val works by app.reads.kept.collectAsLive(); val work = if (print == null) null else works?.works?.firstOrNull { it.work.id == info.workId }?.work ?: Work(info.workId!!, print, info.title.substringBeforeLast(Work.VOL), author = info.author); val number = info.volume ?: 1.0
    val on = shelf?.books.orEmpty().filter { it.on && if (listen) it.addon.audio else it.addon.books }
    val found = remember(listen) { mutableStateListOf<Copy>() }; val problems = remember(listen) { mutableStateListOf<String>() }
    var left by remember(listen) { mutableIntStateOf(-1) }
    LaunchedEffect(listen, on.map { it.addon.id }) {
        found.clear(); problems.clear(); left = on.size
        // Once for the whole series, as volumes are written in many ways, and once for this one.
        val questions = if (work == null) listOf(listOfNotNull(info.title, info.author).joinToString(" ")) else listOf(work.title.substringBefore(':'), "${work.title.substringBefore(':')} volume ${numberText(number)}")
        for ((i, q) in questions.withIndex()) if (on.isNotEmpty()) app.addons.search(q, listen).collect { (from, answer) ->
            if (i == questions.lastIndex) left--; answer.onSuccess { found += it.filter { c -> c.audio == listen && found.none { h -> h.addon == c.addon && h.id == c.id } } }.onFailure { if (i == 0) problems += "${from.addon.name}: ${it.message ?: "no answer"}" }
        }
        left = 0
    }
    // Copies of something else are only noise.
    val order = on.withIndex().associate { (i, a) -> a.addon.id to i }
    val (fits, away) = found.partition { every || languages.shows(it) }
    fun opens(c: Copy) = if (print != null) BestCopy.opens(c, print) else BestCopy.opens(c)
    fun ranked(l: List<Copy>) = l.map { it to (if (work != null) BestCopy.score(it, work, number) else BestCopy.score(it, info.title, info.author)) }.filter { (c, s) -> s > 0 || !opens(c) && s > (if (work != null) -50 else -80) }.sortedWith(compareByDescending<Pair<Copy, Int>> { it.second }.thenBy { listen && languages.audioOnly.isNotEmpty() && it.first.languages.isEmpty() }.thenBy { order[it.first.addon] ?: 99 }).map { it.first }
    val best = ranked(fits); val hidden = ranked(away).size
    fun get(c: Copy) { app.scope.launch { if (work != null) app.reads.add(work); app.fetching.get(app.library.add(info), c) }; close() }
    SheetTitle(if (work != null) "Get volume ${numberText(number)}" else "Get this book")
    if (print != Print.MANGA) Pills(listOf(false to "Read", true to "Listen"), listen) { listen = it }
    Spacer(Modifier.height(14.dp))
    LazyColumn(Modifier.fillMaxWidth().heightIn(min = 380.dp), contentPadding = sheetEnd()) {
        if (shelf != null && on.isEmpty()) item {
            Nothing(if (listen) "No audiobook addons yet" else "No book addons yet", "Addons find copies of books. You can also add files of your own in your library.", Modifier.padding(vertical = 40.dp)) { PillButton("Open addons", Icons.Rounded.Extension, bright = true) { close(); open.addons() } }
        }
        val top = best.firstOrNull()?.takeIf(::opens)
        if (top != null) item(key = "best") { BestCard(top) { get(top) } }
        val rest = best.filter { it !== top }
        if (rest.isNotEmpty()) item { SmallHeading("Other copies", Modifier.padding(top = 22.dp, bottom = 4.dp)) }
        items(rest) { c ->
            val opens = opens(c)
            Line(c.title, (if (opens) listOf(c.format?.uppercase(), c.tongue(), c.size, c.author.takeIf { it != info.author }, c.addonName) else listOf(c.format?.uppercase(), c.size, "can't be opened here yet")).filterNotNull().joinToString(" · "), Modifier.padding(horizontal = 6.dp).alpha(if (opens) 1f else 0.5f), if (opens) ({ get(c) }) else null,
                start = { Icon(if (listen) ListenIcon else Icons.Rounded.Description, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary) }) { if (opens) Icon(Icons.Rounded.Download, "Download", tint = quiet) }
        }
        if (left > 0) item { Row(Modifier.padding(24.dp, 18.dp), verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), color = quiet, strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(if (left == on.size && on.size == 1) "Looking…" else "$left of ${on.size} addons still looking", style = MaterialTheme.typography.bodyMedium, color = quiet) } }
        if (left == 0 && on.isNotEmpty() && best.isEmpty() && hidden == 0) item { Nothing("Nothing found", "None of your addons have this ${if (listen) "audiobook" else "book"}.", Modifier.padding(vertical = 40.dp)) }
        if (hidden > 0) item { Line(if (hidden == 1) "One copy hidden because of its language" else "$hidden copies hidden because of their language", "Tap to see ${if (hidden == 1) "it" else "them"} this once", Modifier.padding(horizontal = 6.dp), { every = true }) }
        items(problems) { Text(it, Modifier.padding(24.dp, 6.dp), style = MaterialTheme.typography.bodySmall, color = quiet) }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

private fun Copy.tongue() = languages.takeIf { it.size in 1..3 }?.joinToString("/") { it.title }

@Composable
private fun BestCard(c: Copy, onGet: () -> Unit) = Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(ink).clickable(onClick = onGet).padding(22.dp, 18.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text("Best match", style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = paper)
        Text(listOfNotNull(c.format?.uppercase(), c.tongue(), c.size, c.addonName).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = paper.copy(alpha = 0.65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Box(Modifier.size(50.dp).background(paper, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, "Download the best match", tint = ink) }
}

/** The books in a copy that has several. */
@Composable
fun VolumesSheet(info: BookInfo, f: Fetch, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val all = f.volumes; val prefs by app.prefs.value.collectAsLive()
    var chosen by remember(all) { mutableStateOf(setOfNotNull(if (info.code != null && !f.audio) all.firstOrNull { it.of == info.volume } else Volumes.wanted(all, info.title))) }
    var sorting by remember { mutableStateOf(false) }; var wrong by remember { mutableStateOf<String?>(null) }; val scope = rememberCoroutineScope()
    fun get(v: List<Volume>) { app.scope.launch { app.fetching.choose(app.fetching.key(f.book, f.audio), v) { t, a -> app.find.find(t, a) } }; close() }
    SheetTitle("${all.size} ${if (info.code != null) "volumes" else "books"} in this copy")
    Text("Only the ones you choose are downloaded.", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
    LazyColumn(Modifier.weight(1f, false)) {
        items(all) { v ->
            val on = v in chosen; val change = { chosen = if (on) chosen - v else chosen + v }
            Line(v.title, listOfNotNull(v.number?.let { if (info.code != null) "Volume $it" else "Book $it" }, size(v.bytes), if (v.files.size > 1) "${v.files.size} files" else null).joinToString(" · "), Modifier.padding(horizontal = 6.dp).semantics { selected = on }, change) {
                Box(Modifier.size(30.dp).background(if (on) ink else veil, CircleShape), contentAlignment = Alignment.Center) { if (on) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(19.dp), tint = paper) }
            }
        }
        if (info.code == null && prefs?.aiKey != null && prefs?.aiModel != null) item { Line(if (sorting) "Sorting…" else "Sort with AI", wrong ?: "When these aren't the right books", Modifier.padding(horizontal = 6.dp), {
            if (!sorting) { sorting = true; wrong = null; scope.launch { attempt { app.fetching.sort(app.fetching.key(f.book, f.audio)) }.onFailure { wrong = (it as? java.io.IOException)?.message ?: "That didn't work. Try again." }; sorting = false } }
        }) }
        if (f.audio) item { Line("It's one audiobook", "Keep all of it together", Modifier.padding(horizontal = 6.dp), { get(listOf(Volume(info.title, null, all.flatMap { it.files }))) }) }
    }
    Row(Modifier.padding(18.dp, 14.dp, 18.dp, 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (chosen.isNotEmpty()) PillButton(if (chosen.size == 1) "Get 1 ${if (info.code != null) "volume" else "book"}" else "Get ${chosen.size} ${if (info.code != null) "volumes" else "books"}", Icons.Rounded.Download, bright = true) { get(all.filter { it in chosen }) }
        PillButton(if (chosen.size == all.size) "Choose none" else "Choose all", null) { chosen = if (chosen.size == all.size) emptySet() else all.toSet() }
    }
}
