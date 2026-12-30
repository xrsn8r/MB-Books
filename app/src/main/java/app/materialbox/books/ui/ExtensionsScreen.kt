package app.materialbox.books.ui

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalConfiguration
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material.icons.rounded.ContentCopy
import app.materialbox.books.manga.NotWorking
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import app.materialbox.books.manga.Extension
import app.materialbox.books.manga.ExtensionRepo
import app.materialbox.books.manga.Extensions
import app.materialbox.common.attempt
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.launch

/** Mihon extensions: where they come from, which are on, and which is asked first. */
@Composable
fun ExtensionsScreen(onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope(); val state by app.extensions.state.collectAsLive(); val problems by app.extensions.problems.collectAsLive(); val all = state?.installed.orEmpty()
    var link by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Pair<ExtensionRepo, List<Extension>>?>(null) }; var setting by remember { mutableStateOf<Extension?>(null) }; val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    // Without the focus gone, the keyboard would come back once the list closes.
    fun browse(url: String) { focus.clearFocus(); busy = true; problem = null; scope.launch { attempt { app.extensions.browse(url) }.onSuccess { found = it; link = "" }.onFailure { problem = it.message ?: "That link doesn't work" }; busy = false } }
    val kept by app.reads.kept.collectAsLive(); Backdrop(kept?.works?.maxByOrNull { it.opened }?.work?.cover, strength = 0.65f, until = 0.4f)
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
        item {
            PageTitle("Manga extensions"); Spacer(Modifier.height(16.dp))
            GlassField(link, { link = it; problem = null }, "Paste a repository link", "Add", busy = busy) { browse(link) }
            Text(problem ?: "They're made for Mihon, by others. Unlike addons, they can't be closed off, so only add them from people you trust.", Modifier.padding(28.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (problem != null) MaterialTheme.colorScheme.error else quiet)
        }
        item { ThroughServer(); Spacer(Modifier.height(12.dp)) }
        val repos = state?.repos.orEmpty()
        if (repos.isNotEmpty()) item {
            SmallHeading("Repositories", Modifier.padding(top = 10.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) { repos.forEachIndexed { i, r -> if (i > 0) CardLine(); Line(r.name, "See what's in it", onClick = { browse(r.url) }) { RoundButton(Icons.Rounded.Close, "Forget ${r.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { scope.launch { app.extensions.forgetRepo(r.url) } } } } }
        }
        if (all.isNotEmpty()) item {
            SmallHeading("Added, best first", Modifier.padding(top = 22.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                DragColumn(all.map { it.pkg }, 0.dp, { id, to -> app.scope.launch { app.extensions.move(all.indexOfFirst { it.pkg == id }, to) } }) { id, handle ->
                    val e = all.firstOrNull { it.pkg == id } ?: return@DragColumn
                    Column { if (all.first().pkg != id) CardLine()
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 4.dp)) { Text(e.name, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(problems[id] ?: about(e), style = MaterialTheme.typography.bodyMedium, color = if (id in problems) MaterialTheme.colorScheme.error else quiet, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            RoundButton(Icons.Rounded.Settings, "Settings of ${e.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { setting = e }
                            Toggle(state?.on(e) == true, e.name) { on -> app.scope.launch { app.extensions.switch(id, on) } }
                            Icon(Icons.Rounded.DragIndicator, "Move ${e.name}", handle.size(40.dp, 48.dp).padding(9.dp), tint = quiet)
                        }
                    }
                }
            }
        }
    }
    TopVeil(list.canScrollBackward)
    Row(Modifier.statusBarsPadding().padding(18.dp, 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { RoundButton(BackIcon, "Back", onClick = onBack); if (all.isNotEmpty()) RoundButton(Icons.Rounded.MoreHoriz, "More") { more = true } }
    if (more) GlassSheet({ more = false }) { close -> SheetTitle("Manga extensions"); Line("Update all", "Gets the newest version of each one", Modifier.padding(horizontal = 6.dp), { close(); go.say("Updating extensions…") { val n = app.extensions.update(); if (n == 0) "All extensions are up to date" else if (n == 1) "Updated one extension" else "Updated $n extensions" } }); Spacer(Modifier.height(20.dp)) }
    found?.let { (repo, list) -> ExtensionList(repo, list, state) { found = null } }
    setting?.let { ExtensionSheet(it) { setting = null } }
}

/** Your own server in between, so the network you're on doesn't know the sites. */
@Composable
private fun ThroughServer() {
    val app = LocalAppContainer.current; val prefs by app.prefs.value.collectAsLive(); val s by app.sync.state.collectAsLive(); val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }; val on = prefs?.throughServer == true
    GlassCard(Modifier.padding(horizontal = 18.dp)) {
        Line("Through your server", problem ?: when { on && !s.signedIn -> "Sign in to your server again, or nothing loads"; on -> "Your internet provider sees your server instead of the sites. Without it, nothing loads."; !s.signedIn -> "Hides the sites from your internet provider. Turn on Sync in Settings first."; else -> "Hides the sites from your internet provider" }) {
            if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = ink, strokeWidth = 3.dp)
            else Toggle(on, "Through your server") { new -> busy = true; problem = null; scope.launch { attempt { app.throughServer(new) }.onFailure { problem = it.message ?: "That didn't work" }; busy = false } }
        }
    }
}

private fun about(e: Extension) = listOfNotNull(language(e.lang) ?: "Several languages", e.version, if (e.adult) "18+" else null).joinToString(" · ")

/** What a repository has. The first one you add from somebody asks whether you trust them. */
@Composable
private fun ExtensionList(repo: ExtensionRepo, list: List<Extension>, state: Extensions.Kept?, onClose: () -> Unit) = GlassSheet(onClose, full = true) {
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val busy = remember { mutableStateListOf<String>() }; val problems = remember { mutableStateMapOf<String, String>() }
    var name by remember { mutableStateOf("") }; var adult by remember { mutableStateOf(false) }; var asks by remember { mutableStateOf<Extension?>(null) }
    val langs = remember(list) { list.map { it.lang }.distinct() }; val mine = LocalConfiguration.current.locales[0].language; var lang by remember { mutableStateOf(listOf(mine, "en").firstOrNull { it in langs }) }
    fun add(e: Extension) { busy += e.pkg; problems -= e.pkg; scope.launch { attempt { app.extensions.install(e) }.onFailure { problems[e.pkg] = it.message ?: "It couldn't be added" }; busy -= e.pkg } }
    val ask = asks
    if (ask != null) {
        SheetTitle("Do you trust ${repo.name}?")
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Its extensions run as a part of MB Books. They can do everything the app can: use the internet, and see your books, your settings and the sign-ins kept here.", style = MaterialTheme.typography.bodyLarge, color = ink)
            Text("MB Books only checks that they're really made by ${repo.name}, not what they do.", style = MaterialTheme.typography.bodyLarge, color = quiet)
            Row(Modifier.padding(top = 6.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { PillButton("Trust and add", null, bright = true) { asks = null; scope.launch { app.extensions.trust(ask.key); add(ask) } }; PillButton("Not now", null) { asks = null } }
        }
        return@GlassSheet
    }
    SheetTitle(repo.name); GlassField(name, { name = it }, if (list.size == 1) "Search in one extension" else "Search in ${list.size} extensions", null) {}
    if (langs.size > 1) Pills(listOf(null to "All") + langs.filter { it == mine || it == "en" || it == "all" }.map { it to (language(it) ?: "Several") }, lang, Modifier.padding(top = 14.dp)) { lang = it }
    val shown = remember(list, name, adult, lang) { list.filter { e -> (adult || !e.adult) && (lang == null || e.lang == lang || e.lang == "all" && name.isNotBlank()) && (name.isBlank() || (e.sites + e.name).any { it.contains(name.trim(), true) }) } }
    LazyColumn(Modifier.padding(top = 8.dp)) {
        if (shown.isEmpty()) item { Nothing("Nothing here", "Try another language or name.", Modifier.padding(vertical = 40.dp)) }
        items(shown, key = { it.pkg }) { e ->
            val had = state?.installed?.firstOrNull { it.pkg == e.pkg }
            Line(e.name, problems[e.pkg] ?: if (e.fits) about(e) else "Made for another version of Mihon", Modifier.padding(horizontal = 6.dp)) {
                Spacer(Modifier.width(10.dp))
                if (e.pkg in busy) CircularProgressIndicator(Modifier.size(28.dp), color = ink, strokeWidth = 3.dp) else if (had != null && had.code >= e.code) Icon(Icons.Rounded.Check, "Added", tint = quiet)
                else if (e.fits) PillButton(if (had != null) "Update" else "Add", null, bright = true) { if (e.key in state?.trusted.orEmpty()) add(e) else asks = e }
            }
        }
        if (list.any { it.adult }) item { Line("Show 18+ extensions", null, Modifier.padding(horizontal = 6.dp)) { Toggle(adult, "Show 18+ extensions") { adult = it } } }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun ExtensionSheet(e: Extension, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val go = LocalGo.current; val state by app.extensions.state.collectAsLive(); var open by remember { mutableStateOf<Source?>(null) }
    val all by produceState<Result<List<Source>>?>(null) { value = app.extensions.sources(e) }; val sites = all?.getOrNull().orEmpty(); val one = open ?: sites.singleOrNull()
    SheetTitle(open?.let { "${it.name} · ${language(it.language) ?: "Several languages"}" } ?: e.name)
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (open == null) Text(about(e), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        if (all == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = ink)
        all?.exceptionOrNull()?.let { Text(it.message.orEmpty(), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        (all?.exceptionOrNull() as? NotWorking)?.let { x ->
            Text(x.reason, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
            val copy = LocalContext.current.getSystemService(ClipboardManager::class.java)
            PillButton("Copy details", Icons.Rounded.ContentCopy, Modifier.padding(18.dp, 8.dp)) { copy.setPrimaryClip(ClipData.newPlainText("Extension", x.report)) }
        }
        if (one != null) {
            (one as? HttpSource)?.let { s -> Line("Open the site", "To sign in there, or when it wants to check that you're human", Modifier.padding(horizontal = 6.dp), { close(); go.site(s.baseUrl) }) }
            if (one is ConfigurableSource) SiteSettings(one)
        } else sites.forEach { s -> Line("${s.name} · ${language(s.language) ?: "Several languages"}", null, Modifier.padding(horizontal = 6.dp), { open = s }) { Toggle(s.id !in state?.hidden.orEmpty(), "${s.name} ${s.language}") { on -> app.scope.launch { app.extensions.hide(s.id, !on) } } } }
        Row(Modifier.padding(18.dp, 14.dp, 18.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { if (open != null) PillButton("Back", null) { open = null } else PillButton("Remove extension", Icons.Rounded.Delete) { app.scope.launch { app.extensions.remove(e.pkg) }; close() } }
    }
}

/** An extension describes its settings with Android's own classes. These are drawn like the rest of the app. */
@SuppressLint("RestrictedApi") // Mihon makes the same screen for them, and there is no other way without a fragment.
@Composable
private fun SiteSettings(s: ConfigurableSource) {
    val context = LocalContext.current
    val all = remember(s) { runCatching { val m = PreferenceManager(context).apply { sharedPreferencesName = "source_${s.id}" }; val screen = m.createPreferenceScreen(context); s.setupPreferenceScreen(screen); flat(screen) } }
    var turn by remember { mutableStateOf(0) }
    fun <P : Preference> P.keep(v: Any, set: P.() -> Unit) { runCatching { if (callChangeListener(v)) set() }; turn++ }
    if (all.isFailure) { Text("Its settings can't be shown here", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet); return }
    all.getOrDefault(emptyList()).forEach { p -> androidx.compose.runtime.key(p, turn) {
        val title = p.title?.toString().orEmpty(); val about = runCatching { p.summary?.toString() }.getOrNull()?.ifBlank { null }
        when (p) {
            is TwoStatePreference -> Line(title, about, Modifier.padding(horizontal = 6.dp)) { Toggle(p.isChecked, title) { on -> p.keep(on) { isChecked = on } } }
            is ListPreference -> { SmallHeading(title, Modifier.padding(top = 8.dp)); p.entries.orEmpty().zip(p.entryValues.orEmpty()).forEach { (name, v) -> Choice("$name", null, p.value == "$v") { p.keep("$v") { value = "$v" } } } }
            is MultiSelectListPreference -> { SmallHeading(title, Modifier.padding(top = 8.dp)); p.entries.orEmpty().zip(p.entryValues.orEmpty()).forEach { (name, v) -> val on = "$v" in p.values; Choice("$name", null, on) { val new = if (on) p.values - "$v" else p.values + "$v"; p.keep(new) { values = new } } } }
            is EditTextPreference -> { var text by remember { mutableStateOf(p.text.orEmpty()) }; SmallHeading(title, Modifier.padding(top = 8.dp)); GlassField(text, { text = it }, title, if (text == p.text && text.isNotEmpty()) "Saved" else "Save") { p.keep(text) { this.text = text } }; about?.takeIf { it != p.text }?.let { Text(it, Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodySmall, color = quiet) } }
            is PreferenceGroup -> SmallHeading(title, Modifier.padding(top = 8.dp))
            else -> Line(title, about, Modifier.padding(horizontal = 6.dp), { runCatching { p.onPreferenceClickListener?.onPreferenceClick(p) }; turn++ })
        }
    } }
    Box(Modifier.height(4.dp))
}
private fun flat(g: PreferenceGroup): List<Preference> = (0 until g.preferenceCount).map { g.getPreference(it) }.filter { it.isVisible }.flatMap { if (it is PreferenceGroup) listOf(it) + flat(it) else listOf(it) }
