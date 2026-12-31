package app.materialbox.books.ui

import androidx.compose.runtime.saveable.rememberSaveable
import eu.kanade.tachiyomi.source.online.HttpSource
import app.materialbox.books.manga.SiteCover
import app.materialbox.books.novels.PluginSource
import app.materialbox.books.details.Print
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.Followed
import app.materialbox.books.details.BookInfo
import app.materialbox.books.details.Work
import app.materialbox.books.manga.Candidate
import app.materialbox.books.manga.Chapter
import app.materialbox.books.manga.Search
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.network.interceptor.ChallengeException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** What a series page knows about chapters. */
internal class ChaptersThere(val work: Work) {
    val novel = work.print == Print.NOVEL
    /** Who knows the sites. */ val helpers = if (novel) "plugins" else "extensions"
    var followed by mutableStateOf<Followed?>(null); var all by mutableStateOf<List<Chapter>>(emptyList())
    /** Nobody to ask. */ var nobody by mutableStateOf(false)
    var busy by mutableStateOf(false); var problem by mutableStateOf<Throwable?>(null); var search by mutableStateOf<Search?>(null)
    var tries by mutableIntStateOf(0); var newest by mutableStateOf(false)
    var chosen by mutableStateOf<Chapter?>(null); var switching by mutableStateOf(false); var link: (Candidate) -> Unit = {}
    fun again() { tries++ }
}

@Composable
internal fun rememberChapters(w: Work, f: Followed?, shown: Boolean): ChaptersThere {
    val app = LocalAppContainer.current; val lists by app.chapters.state.collectAsLive(); val extensions by app.extensions.state.collectAsLive(); val plugins by app.plugins.state.collectAsLive()
    val on = if (w.print == Print.NOVEL) plugins?.let { k -> k.installed.filter(k::on).map { it.id to it.version } } else extensions?.let { k -> k.installed.filter(k::on).map { it.pkg to "${it.code}" } }
    val t = remember(w.id) { ChaptersThere(w) }; var checked by rememberSaveable(w.id) { mutableStateOf(false) }; val l = f?.chapters
    t.followed = f; t.all = lists?.by?.get(f?.work?.id ?: w.id)?.takeIf { it.source == l?.source && it.url == l.url }?.all.orEmpty(); t.nobody = on?.isEmpty() == true
    t.link = { c -> app.scope.launch { app.chapters.link(w, c); t.search = null; t.switching = false } }
    // Only once you look at them: every site is asked.
    LaunchedEffect(shown, l?.source, l?.url, on, t.tries) {
        if (!shown || on == null || on.isEmpty()) return@LaunchedEffect
        t.busy = true; t.problem = null
        if (f != null && l != null) attempt { app.chapters.refresh(f, t.tries > 0 || checked) }.onFailure { t.problem = it } else attempt { app.chapters.search(w) }.onSuccess { t.search = it }.onFailure { t.problem = it }
        t.busy = false; checked = false
    }
    // The site opens by itself, and once it's closed this page asks again.
    val go = LocalGo.current; val wants = (t.problem as? ChallengeException)?.page ?: t.search?.takeIf { it.found.isEmpty() }?.checks()?.values?.firstOrNull()
    LaunchedEffect(wants) { if (wants != null && app.passes.opens(wants)) { checked = true; go.check(wants) } }
    return t
}

internal fun LazyListScope.chapters(t: ChaptersThere, accent: Color, go: Go) {
    val l = t.followed?.chapters
    if (l == null) {
        val found = t.search?.found.orEmpty()
        item(key = "from") {
            if (t.nobody) Nothing("No ${t.helpers} yet", "Chapters come from sites that ${if (t.novel) "LNReader plugins" else "Mihon extensions"} know.", Modifier.padding(top = 30.dp)) { PillButton("Add ${t.helpers}", Plus, bright = true, onClick = if (t.novel) go.plugins else go.extensions) }
            else if (t.busy) Box(Modifier.fillMaxWidth().padding(50.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) }
            else if (t.problem != null) Trouble("Can't look for it right now", t.problem!!, t, go)
            else if (t.search != null) { if (found.isEmpty()) Nothing("None of your ${t.helpers} have it", t.search!!.problems.entries.joinToString("\n") { "${it.key}: ${it.value.message}" }.ifEmpty { "It may have another name there." }, Modifier.padding(top = 30.dp)) { t.search!!.checks().values.firstOrNull()?.let { s -> PillButton("Open the site", null, bright = true) { go.check(s) } }; PillButton("Search by another name", null) { t.switching = true } } else Text("Where do you want to read it?", Modifier.padding(24.dp, 12.dp, 24.dp, 6.dp), style = MaterialTheme.typography.titleMedium, color = ink) }
        }
        items(found.take(20)) { c -> Found(c) { t.link(c) } }
        if (found.isNotEmpty()) t.search!!.checks().forEach { (site, page) -> item(key = "check $site") { Line(site, "Wants to check that you're human", Modifier.padding(horizontal = 6.dp), { go.check(page) }) } }
        if (found.isNotEmpty()) item(key = "other name") { Line("Search by another name", null, Modifier.padding(horizontal = 6.dp), { t.switching = true }) }
        return
    }
    item(key = "from") {
        Row(Modifier.padding(start = 24.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(onClickLabel = "Read it somewhere else") { t.switching = true }) { Text(l.site, style = MaterialTheme.typography.titleSmall, color = accent); Text(if (t.busy) "Looking for new chapters…" else "${t.all.size} chapters · Change", style = MaterialTheme.typography.bodyMedium, color = quiet) }
            if (t.busy) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.5.dp)
            RoundButton(Icons.Rounded.SwapVert, if (t.newest) "Show the first chapters first" else "Show the newest chapters first", fill = Color.Transparent, tint = quiet) { t.newest = !t.newest }
        }
        t.problem?.let { if (t.all.isEmpty()) Trouble("Can't get the chapters", it, t, go) else Text(it.message.orEmpty(), Modifier.padding(24.dp, 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        if (!t.busy && t.problem == null && t.all.isEmpty()) Nothing("No chapters there", "Try another site.", Modifier.padding(top = 30.dp))
    }
    val here = app.materialbox.books.manga.Chapters.current(l, t.all)?.key
    items(if (t.newest) t.all.asReversed() else t.all, key = { "chapter ${it.key}" }) { c -> ChapterRow(c, c.key in l.read, if (c.key == l.at && l.page > 0) if (t.novel) pageOf(l.page) else l.page + 1 else null, c.key == here, accent, { go.chapter(t.followed!!.work.id, c.key) }) { t.chosen = c } }
}
private fun Search.checks() = problems.mapNotNull { (site, e) -> (e as? ChallengeException)?.let { site to it.page } }.toMap()

@Composable
private fun Trouble(title: String, e: Throwable, t: ChaptersThere, go: Go) = Nothing(title, e.message.orEmpty(), Modifier.padding(top = 30.dp)) { (e as? ChallengeException)?.let { PillButton("Open the site", null, bright = true) { go.check(it.page) } }; PillButton("Try again", null, bright = e !is ChallengeException) { t.again() } }

@Composable
private fun ChapterRow(c: Chapter, read: Boolean, page: Int?, here: Boolean, accent: Color, onOpen: () -> Unit, onMore: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 24.dp, end = 14.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(c.name, style = MaterialTheme.typography.titleMedium, color = if (here) accent else if (read) quiet else ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(page?.let { "Page $it" }, if (c.locked) "Locked there" else null, if (c.out > 0) DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(c.out)) else null, c.by).joinToString(" · ").ifEmpty { return@Column }, style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (read) Icon(Icons.Rounded.Check, "Read", Modifier.size(22.dp), tint = accent); RoundButton(Icons.Rounded.MoreHoriz, "More about ${c.name}", fill = Color.Transparent, tint = quiet, onClick = onMore)
}

@Composable
private fun Found(c: Candidate, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Read it here", onClick = onClick).padding(24.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val cover = remember(c) { c.manga.thumbnail_url?.let { url -> when (val s = c.source) { is HttpSource -> SiteCover(s, url); is PluginSource -> s.cover(url); else -> null } } }
    BookCover(BookInfo(c.manga.title, null), cover, Modifier.width(50.dp), RoundedCornerShape(8.dp), spine = false); Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(c.manga.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(c.source.name, language(c.source.language)).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1)
        if (c.exact) Text("Same name", style = MaterialTheme.typography.bodySmall, color = quiet)
    }
}

/** "English" for en. Nothing for those that have several. */
internal fun language(code: String): String? = if (code in setOf("all", "mul", "und", "", "other")) null else java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.ENGLISH).ifEmpty { code }

@Composable
internal fun ChapterSheets(t: ChaptersThere) {
    val app = LocalAppContainer.current; val f = t.followed
    t.chosen?.let { c -> GlassSheet({ t.chosen = null }) { close ->
        val read = f?.chapters?.read.orEmpty(); val upTo = t.all.takeWhile { it.key != c.key }.map { it.key }; val id = f?.work?.id ?: return@GlassSheet; val last = t.all.lastOrNull()?.key == c.key; val row = Modifier.padding(horizontal = 6.dp)
        SheetTitle(c.name)
        if (c.key in read) Line("Mark as unread", null, row, { app.scope.launch { app.reads.chapters(id, listOf(c.key), false) }; close() }) else Line("Mark as read", null, row, { app.scope.launch { app.reads.chapters(id, listOf(c.key), true, last) }; close() }) { Icon(Icons.Rounded.Check, null, tint = quiet) }
        if (upTo.any { it !in read }) Line("Mark all before it as read", null, row, { app.scope.launch { app.reads.chapters(id, upTo, true) }; close() })
        Line("Mark as unread from here", null, row, { app.scope.launch { app.reads.chapters(id, t.all.dropWhile { it.key != c.key }.map { it.key }, false) }; close() })
        Spacer(Modifier.height(16.dp))
    } }
    if (t.switching) GlassSheet({ t.switching = false }, full = true, list = true) {
        var name by remember { mutableStateOf(t.work.title) }; var asked by remember { mutableStateOf(t.work.title) }; var tries by remember { mutableIntStateOf(0) }; var found by remember { mutableStateOf<Search?>(null) }
        LaunchedEffect(asked, tries) { found = null; found = attempt { app.chapters.search(t.work, asked.takeIf { it != t.work.title }) }.getOrElse { Search(emptyList(), mapOf((if (t.novel) "Plugins" else "Extensions") to it)) } }
        SheetTitle("Where do you want to read it?"); GlassField(name, { name = it }, "Its name there", "Search", busy = found == null) { asked = name.trim(); tries++ }; Spacer(Modifier.height(10.dp))
        LazyColumn(contentPadding = sheetEnd()) {
            items(found?.found.orEmpty()) { c -> Found(c) { t.link(c) } }
            found?.let { s -> if (s.found.isEmpty() && s.problems.isEmpty()) item { Nothing("Nothing by that name", "Try a shorter one.", Modifier.padding(top = 30.dp)) }; items(s.problems.entries.toList()) { (site, e) -> Text("$site: ${e.message}", Modifier.padding(24.dp, 6.dp), style = MaterialTheme.typography.bodyMedium, color = quiet) } }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
