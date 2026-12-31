package app.materialbox.books.ui

import app.materialbox.books.details.Print
import kotlinx.serialization.json.JsonElement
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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.books.novels.Plugin
import app.materialbox.books.novels.PluginList
import app.materialbox.books.novels.PluginSetting
import app.materialbox.books.novels.Plugins
import app.materialbox.common.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** Plugins made for LNReader: where they come from, which are on, and which is asked first. */
@Composable
fun PluginsScreen(onBack: () -> Unit) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val scope = rememberCoroutineScope(); val state by app.plugins.state.collectAsLive(); val all = state?.installed.orEmpty()
    var link by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }; var more by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Pair<PluginList, List<Plugin>>?>(null) }; var setting by remember { mutableStateOf<Plugin?>(null) }; val list = rememberLazyListState(); val focus = LocalFocusManager.current
    // Without the focus gone, the keyboard would come back once the list closes.
    fun browse(url: String) { focus.clearFocus(); busy = true; problem = null; scope.launch { attempt { app.plugins.browse(url) }.onSuccess { found = it; link = "" }.onFailure { problem = it.message ?: "That link doesn't work" }; busy = false } }
    val kept by app.reads.kept.collectAsLive(); Backdrop(kept?.works?.filter { it.work.print == Print.NOVEL }?.maxByOrNull { it.opened }?.work?.cover, strength = 0.65f, until = 0.4f)
    LazyColumn(Modifier.fillMaxSize().imePadding(), list, contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 66.dp, bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp)) {
        item {
            PageTitle("Light novel plugins"); Spacer(Modifier.height(16.dp))
            GlassField(link, { link = it; problem = null }, "Paste the link of a plugin list", "Add", busy = busy) { browse(link) }
            Text(problem ?: "They're made for LNReader, by others. They run closed off from your phone and your files. The page of a project on GitHub works as a link too.", Modifier.padding(28.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = if (problem != null) MaterialTheme.colorScheme.error else quiet)
        }
        item { ThroughServer(Modifier.padding(horizontal = 18.dp)); Spacer(Modifier.height(12.dp)) }
        val lists = state?.lists.orEmpty()
        if (lists.isNotEmpty()) item {
            SmallHeading("Lists", Modifier.padding(top = 10.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) { lists.forEachIndexed { i, l -> if (i > 0) CardLine(); Line(l.name, "See what's in it", onClick = { browse(l.url) }) { RoundButton(Icons.Rounded.Close, "Forget ${l.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { scope.launch { app.plugins.forgetList(l.url) } } } } }
        }
        if (all.isNotEmpty()) item {
            SmallHeading("Added, best first", Modifier.padding(top = 22.dp, bottom = 10.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                DragColumn(all.map { it.id }, 0.dp, { id, to -> app.scope.launch { app.plugins.move(all.indexOfFirst { it.id == id }, to) } }) { id, handle ->
                    val p = all.firstOrNull { it.id == id } ?: return@DragColumn
                    Column { if (all.first().id != id) CardLine()
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 4.dp)) { Text(p.name, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(about(p), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            RoundButton(Icons.Rounded.Settings, "Settings of ${p.name}", size = 44.dp, fill = Color.Transparent, tint = quiet) { setting = p }
                            Toggle(state?.on(p) == true, p.name) { on -> app.scope.launch { app.plugins.switch(id, on) } }
                            Icon(Icons.Rounded.DragIndicator, "Move ${p.name}", handle.size(40.dp, 48.dp).padding(9.dp), tint = quiet)
                        }
                    }
                }
            }
        }
    }
    TopButtons(list.canScrollBackward, onBack, onMore = if (all.isNotEmpty()) ({ more = true }) else null)
    if (more) GlassSheet({ more = false }) { close -> SheetTitle("Light novel plugins"); Line("Update all", "Gets the newest version of each one", Modifier.padding(horizontal = 6.dp), { close(); go.say("Updating plugins…") { val n = app.plugins.update(); if (n == 0) "All plugins are up to date" else if (n == 1) "Updated one plugin" else "Updated $n plugins" } }); Spacer(Modifier.height(20.dp)) }
    found?.let { (l, there) -> PluginListSheet(l, there, state) { found = null } }
    setting?.let { PluginSheet(it) { setting = null } }
}

private fun name(lang: String) = language(lang) ?: "Several languages"
private fun about(p: Plugin) = "${name(p.language)} · ${p.version}"

@Composable
private fun PluginListSheet(l: PluginList, list: List<Plugin>, state: Plugins.Kept?, onClose: () -> Unit) = GlassSheet(onClose, full = true, list = true) {
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val busy = remember { mutableStateListOf<String>() }; val problems = remember { mutableStateMapOf<String, String>() }; var name by remember { mutableStateOf("") }
    val langs = remember(list) { list.groupingBy { it.language }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }; val mine = LocalConfiguration.current.locales[0].language; var lang by remember { mutableStateOf(listOf(mine, "en").firstOrNull { it in langs }) }
    SheetTitle(l.name); GlassField(name, { name = it }, if (list.size == 1) "Search in one plugin" else "Search in ${list.size} plugins", null) {}
    if (langs.size > 1) Pills(listOf(null to "All") + langs.sortedBy { it != mine }.map { it to (language(it) ?: "Several") }, lang, Modifier.padding(top = 14.dp)) { lang = it }
    val shown = remember(list, name, lang) { list.filter { p -> (lang == null || p.language == lang) && (name.isBlank() || p.name.contains(name.trim(), true) || p.site.contains(name.trim(), true)) } }
    LazyColumn(Modifier.padding(top = 8.dp), contentPadding = sheetEnd()) {
        if (shown.isEmpty()) item { Nothing("Nothing here", "Try another language or name.", Modifier.padding(vertical = 40.dp)) }
        items(shown, key = { it.id }) { p ->
            val had = state?.installed?.firstOrNull { it.id == p.id }; val newer = had != null && Plugins.compare(p.version, had.version) > 0
            Line(p.name, problems[p.id] ?: about(p), Modifier.padding(horizontal = 6.dp)) {
                Spacer(Modifier.width(10.dp))
                if (p.id in busy) CircularProgressIndicator(Modifier.size(28.dp), color = ink, strokeWidth = 3.dp) else if (had != null && !newer) Icon(Icons.Rounded.Check, "Added", tint = quiet)
                else PillButton(if (newer) "Update" else "Add", null, bright = true) { busy += p.id; problems -= p.id; scope.launch { attempt { app.plugins.install(p) }.onFailure { problems[p.id] = it.message ?: "It couldn't be added" }; busy -= p.id } }
            }
        }
    }
}

@Composable
private fun PluginSheet(p: Plugin, onClose: () -> Unit) = GlassSheet(onClose) { close ->
    val app = LocalAppContainer.current; val go = LocalGo.current; val all by produceState<Result<List<PluginSetting>>?>(null) { value = attempt { app.plugins.settings(p) } }
    SheetTitle(p.name)
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(about(p), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        if (p.site.startsWith("http")) Line("Open the site", "To sign in there, or when it wants to check that you're human", Modifier.padding(horizontal = 6.dp), { close(); go.site(p.site) })
        if (all == null) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally), color = ink)
        all?.exceptionOrNull()?.let { Text(it.message.orEmpty(), Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        all?.getOrNull()?.forEach { s -> OneSetting(p, s) }
        Box(Modifier.padding(18.dp, 14.dp, 18.dp, 24.dp)) { PillButton("Remove plugin", Icons.Rounded.Delete) { app.scope.launch { app.plugins.remove(p) }; close() } }
    }
}

@Composable
private fun OneSetting(p: Plugin, s: PluginSetting) {
    val app = LocalAppContainer.current; var value by remember { mutableStateOf(s.value) }; fun keep(v: JsonElement) { value = v; app.scope.launch(Dispatchers.IO) { app.plugins.set(p, s.key, v) } }
    when (s.type) {
        "Switch" -> { val on = (value as? JsonPrimitive)?.booleanOrNull == true; Line(s.label, null, Modifier.padding(horizontal = 6.dp)) { Toggle(on, s.label) { keep(JsonPrimitive(it)) } } }
        "Select", "Picker" -> { SmallHeading(s.label, Modifier.padding(top = 8.dp)); s.options.forEach { (v, name) -> Choice(name, null, (value as? JsonPrimitive)?.contentOrNull == v) { keep(JsonPrimitive(v)) } } }
        "Checkbox", "CheckboxGroup" -> { val on = (value as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }; SmallHeading(s.label, Modifier.padding(top = 8.dp)); s.options.forEach { (v, name) -> Choice(name, null, v in on) { keep(JsonArray((if (v in on) on - v else on + v).map(::JsonPrimitive))) } } }
        else -> { val now = (value as? JsonPrimitive)?.contentOrNull.orEmpty(); var text by remember { mutableStateOf(now) }; SmallHeading(s.label, Modifier.padding(top = 8.dp)); GlassField(text, { text = it }, s.label, if (text == now && text.isNotEmpty()) "Saved" else "Save") { keep(JsonPrimitive(text.trim())) } }
    }
}
