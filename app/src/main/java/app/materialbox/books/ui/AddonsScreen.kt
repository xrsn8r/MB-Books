package app.materialbox.books.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.books.addons.AddonSetting
import app.materialbox.books.addons.Addons
import app.materialbox.books.addons.Installed
import app.materialbox.books.addons.Listed
import app.materialbox.books.addons.Repository
import app.materialbox.books.data.Book
import app.materialbox.books.data.TorBox
import app.materialbox.books.details.Source
import app.materialbox.common.attempt
import kotlinx.coroutines.launch

@Composable
fun AddonsScreen(onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope()
    val state by app.addons.state.collectAsLive(); val prefs by app.prefs.value.collectAsLive(); val books = state?.books.orEmpty(); val sources = prefs?.sources.orEmpty()
    var link by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<Pair<Repository, List<Listed>>?>(null) }; var setting by remember { mutableStateOf<Installed?>(null) }; var more by remember { mutableStateOf(false) }; var torBox by remember { mutableStateOf(false) }; val list = rememberLazyListState()
    fun browse(url: String) { busy = true; problem = null; scope.launch { attempt { app.addons.browse(url) }.onSuccess { found = it; link = "" }.onFailure { problem = it.message ?: "That link doesn't work" }; busy = false } }
    val lit by app.library.books.collectAsLive(); val dark = LocalDarkTheme.current; val accent = rememberLook(lit?.maxByOrNull { it.opened }?.cover)?.accent(dark) ?: MaterialTheme.colorScheme.primary
    Backdrop(lit?.maxByOrNull { it.opened }?.cover, strength = 0.65f, until = 0.4f)
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
        item {
            PageTitle("Addons"); Spacer(Modifier.height(16.dp))
            GlassField(link, { link = it; problem = null }, "Paste a repository link", "Add", busy = busy) { browse(link) }
            Text(problem ?: "Addons are made by others. They run closed off from your phone and your files, and what they find is up to them.", Modifier.padding(28.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (problem != null) MaterialTheme.colorScheme.error else quiet)
        }
        val repos = state?.repos.orEmpty()
        if (repos.isNotEmpty()) item {
            SmallHeading("Repositories", Modifier.padding(top = 10.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) { repos.forEachIndexed { i, r -> if (i > 0) CardLine(); Line(r.name, "See what's in it", onClick = { browse(r.url) }) { RoundButton(Icons.Rounded.Close, "Forget ${r.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { scope.launch { app.addons.forgetRepo(r.url) } } } } }
        }
        val needs = books.count { it.addon.needsDebrid }; val signedIn = prefs?.torBox != null
        if (needs > 0) item {
            GlassCard(Modifier.padding(horizontal = 18.dp).padding(top = 22.dp)) {
                Line("TorBox", if (signedIn) "Connected to every addon that needs it" else if (needs == 1) "One of your addons needs it. Sign in here." else "$needs of your addons need it. Sign in once for all of them.", onClick = { torBox = true }) {
                    Spacer(Modifier.width(12.dp)); if (signedIn) Icon(Icons.Rounded.Check, "Connected", tint = accent) else PillButton("Sign in", null, bright = true) { torBox = true }
                }
            }
        }
        if (books.isNotEmpty()) item {
            SmallHeading("On, best first", Modifier.padding(top = 22.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                DragColumn(books.map { it.addon.id }, 0.dp, { id, to -> app.scope.launch { app.addons.move(books.indexOfFirst { it.addon.id == id }, to) } }) { id, handle ->
                    val a = books.firstOrNull { it.addon.id == id } ?: return@DragColumn
                    Column { if (books.first().addon.id != id) CardLine()
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(46.dp).background(veil, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Icon(if (a.addon.audio && !a.addon.books) ListenIcon else ReadIcon, null, Modifier.size(23.dp), tint = ink) }
                            Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) { Text(a.addon.name, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(kinds(a.addon, signedIn), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            RoundButton(Icons.Rounded.Settings, "Settings of ${a.addon.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { setting = a }
                            Toggle(a.on, a.addon.name) { on -> app.scope.launch { app.addons.switch(id, on) } }
                            Icon(Icons.Rounded.DragIndicator, "Move ${a.addon.name}", handle.size(40.dp, 48.dp).padding(9.dp), tint = quiet)
                        }
                    }
                }
            }
        }
        item { GlassCard(Modifier.padding(horizontal = 18.dp).padding(top = 22.dp)) { Line("Manga extensions", "Read chapters from sites, with extensions made for Mihon", onClick = go.extensions) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) }; CardLine(); Line("Light novel plugins", "Read chapters from sites, with plugins made for LNReader", onClick = go.plugins) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) } } }
        item {
            SmallHeading("Book details come from", Modifier.padding(top = 24.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                DragColumn(sources.map { it.name }, 0.dp, { k, to -> app.change { p -> p.copy(sources = p.sources.toMutableList().apply { val s = Source.valueOf(k); remove(s); add(to, s) }) } }) { k, handle ->
                    val s = Source.valueOf(k); val i = sources.indexOf(s)
                    Column { if (i > 0) CardLine()
                        Line(s.title, if (s == Source.GOOGLE && prefs?.googleKey == null) "Needs your API key, in Settings" else s.about, start = { Text("${i + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.titleLarge, color = accent, textAlign = TextAlign.Center) }) { Icon(Icons.Rounded.DragIndicator, "Move ${s.title}", handle.size(40.dp, 48.dp).padding(9.dp), tint = quiet) }
                    }
                }
            }
        }
    }
    TopButtons(list.canScrollBackward, onBack, onMore = if (books.isNotEmpty()) ({ more = true }) else null)
    if (more) GlassSheet({ more = false }) { close -> SheetTitle("Addons"); Line("Update all", "Gets the newest version of each addon", Modifier.padding(horizontal = 6.dp), { close(); go.say("Updating addons…") { val n = app.addons.updateAll(); if (n == 0) "All addons are up to date" else if (n == 1) "Updated one addon" else "Updated $n addons" } }); Spacer(Modifier.height(20.dp)) }
    found?.let { (repo, list) -> RepositorySheet(repo, list, books) { found = null } }
    if (torBox) TorBoxSheet(prefs?.torBox != null) { torBox = false }
    setting?.let { AddonSheet(it, { setting = null; torBox = true }) { setting = null } }
}

private fun kinds(a: Listed, signedIn: Boolean = false) = listOfNotNull(if (a.books && a.audio) "Books and audiobooks" else if (a.audio) "Audiobooks" else "Books", if (a.needsDebrid) (if (signedIn) "through TorBox" else "needs TorBox") else null).joinToString(" · ")

@Composable
private fun RepositorySheet(repo: Repository, list: List<Listed>, have: List<Installed>, onClose: () -> Unit) = GlassSheet(onClose, full = true, list = true) {
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val busy = remember { mutableStateListOf<String>() }; val problems = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    SheetTitle(repo.name)
    LazyColumn(contentPadding = sheetEnd()) {
        if (list.isEmpty()) item { Nothing("Nothing for this app", "None of the addons in this repository find books or audiobooks.", Modifier.padding(vertical = 40.dp)) }
        items(list, key = { it.id }) { a ->
            val mine = have.firstOrNull { it.addon.id == a.id }
            Line(a.name, problems[a.id] ?: listOf(kinds(a), a.description).filter { it.isNotBlank() }.joinToString("\n"), Modifier.padding(horizontal = 6.dp)) {
                Spacer(Modifier.width(10.dp))
                if (a.id in busy) CircularProgressIndicator(Modifier.size(28.dp), color = ink, strokeWidth = 3.dp) else if (mine != null && mine.addon.version == a.version) Icon(Icons.Rounded.Check, "Added", tint = quiet)
                else PillButton(if (mine != null) "Update" else "Add", null, bright = true) { busy += a.id; problems -= a.id; scope.launch { attempt { app.addons.install(repo.url, a) }.onFailure { problems[a.id] = it.message ?: "It couldn't be added" }; busy -= a.id } }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun AddonSheet(a: Installed, onTorBox: () -> Unit, onClose: () -> Unit) = GlassSheet(onClose) { close ->
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val prefs by app.prefs.value.collectAsLive()
    val all by produceState<Result<List<AddonSetting>>?>(null) { value = attempt { app.addons.settings(a.addon.id) } }
    SheetTitle(a.addon.name)
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(listOf(a.addon.description, "Version ${a.addon.version}").filter { it.isNotBlank() }.joinToString("\n"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        if (a.addon.needsDebrid) GlassCard(Modifier.padding(horizontal = 18.dp)) {
            val connected = prefs?.torBox != null
            Line("TorBox", if (connected) "Connected. There's nothing to fill in." else "This addon needs it", onClick = if (connected) null else onTorBox) { if (connected) Icon(Icons.Rounded.Check, "Connected", tint = ink) else PillButton("Sign in", null, bright = true, onClick = onTorBox) }
        }
        if (all == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = ink)
        all?.getOrNull()?.forEach { s ->
            var value by remember { mutableStateOf(app.addons.setting(a.addon.id, s)) }; var kept by remember { mutableStateOf(value) }
            fun keep(v: String) { value = v; kept = v; app.scope.launch { app.addons.set(a.addon.id, s, v) } }
            when (s.kind) {
                AddonSetting.Kind.SWITCH -> Line(s.label, s.about, Modifier.padding(horizontal = 6.dp)) { Toggle(value == "true", s.label) { keep("$it") } }
                // What it says about needing a service is already above.
                AddonSetting.Kind.NOTE -> Text(if (a.addon.needsDebrid) s.about ?: return@forEach else listOfNotNull(s.label, s.about).joinToString("\n"), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
                AddonSetting.Kind.OTHER -> Line(s.label, "MB Books can't do this yet", Modifier.padding(horizontal = 6.dp))
                AddonSetting.Kind.CHOICE -> { SmallHeading(s.label); Pills(s.options, value) { keep(it) } }
                else -> { SmallHeading(s.label); GlassField(value, { value = it }, s.hint ?: s.label, if (value == kept && value.isNotEmpty()) "Saved" else "Save", secret = s.kind == AddonSetting.Kind.SECRET) { keep(value.trim()) }; s.about?.let { Text(it, Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodySmall, color = quiet) } }
            }
        }
        Box(Modifier.padding(18.dp, 8.dp, 18.dp, 20.dp)) { PillButton("Remove addon", Icons.Rounded.Delete) { app.scope.launch { app.addons.remove(a.addon.id) }; close() } }
    }
}
