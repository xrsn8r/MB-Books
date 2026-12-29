package app.materialbox.books.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.books.ai.AiModel
import app.materialbox.books.ai.OpenRouter
import app.materialbox.books.ai.Pick
import app.materialbox.books.ai.Picks
import app.materialbox.books.data.Prefs
import app.materialbox.common.attempt
import kotlinx.coroutines.launch
/** The key first, then a model. */
@Composable
fun OpenRouterSheet(p: Prefs, onClose: () -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(p.aiKey != null && p.aiModel == null) }
    if (choosing && p.aiKey != null) ModelSheet(p.aiModel?.id) { choosing = false; onClose() } else KeySheet(p, { choosing = true }, onClose)
}

@Composable
private fun KeySheet(p: Prefs, onChoose: () -> Unit, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val links = LocalUriHandler.current; val synced by app.keySync.state.collectAsLive(); val shared = synced?.token != null
    var typed by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    SheetTitle("OpenRouter")
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding()) {
        Text("With your own OpenRouter key, a model of your choice looks at your library and suggests what to read next. You pay OpenRouter for it: the price is next to each model, some are free, and you can set a limit on the key.", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
        Spacer(Modifier.height(18.dp))
        if (p.aiKey == null) GlassField(typed, { typed = it; problem = null }, "Paste your key", "Save", secret = true, busy = busy) { busy = true; scope.launch { attempt { app.picks.useKey(typed) }.onSuccess { onChoose() }.onFailure { problem = it.message }; busy = false } }
        else GlassCard(Modifier.padding(horizontal = 18.dp)) { Line("Model", p.aiModel?.let { "${it.name} · ${it.priceLabel}" } ?: "Choose one to get started", onClick = onChoose) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) } }
        problem?.let { Text(it, Modifier.padding(28.dp, 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.padding(18.dp, 18.dp)) { if (p.aiKey == null) PillButton("Get a key", null) { links.openUri(OpenRouter.KEYS_URL) } else PillButton(if (shared) "Remove key everywhere" else "Remove key", null) { app.scope.launch { app.picks.removeKey() }; close() } }
        Text(Picks.PRIVACY + if (shared) " The key is shared with MaterialBox through your sync server." else " The key stays on this phone.", Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
    }
}

/** Signing in to the sync server, only for the key. */
@Composable
fun KeySyncSheet(onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val state by app.keySync.state.collectAsLive(); val busy by app.keySync.busy.collectAsLive(); val s = state ?: return@GlassSheet
    var address by rememberSaveable(s.server) { mutableStateOf(s.server?.removePrefix("https://").orEmpty()) }; var code by rememberSaveable { mutableStateOf("") }
    var trying by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    SheetTitle("Sync the key")
    Column(Modifier.verticalScroll(rememberScrollState()).imePadding()) {
        if (s.token != null) {
            Text("Your OpenRouter key and model are the same here and in MaterialBox. A change in one reaches the other the next time it's open.", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
            Spacer(Modifier.height(18.dp))
            GlassCard(Modifier.padding(horizontal = 18.dp)) { Line(s.server.orEmpty().removePrefix("https://"), if (busy) "Syncing…" else s.problem ?: "Up to date. Tap to sync now.", onClick = { if (!busy) app.scope.launch { app.keySync.sync() } }) }
            Row(Modifier.padding(18.dp, 18.dp)) { PillButton("Sign out", null) { app.scope.launch { app.keySync.signOut() }; close() } }
        } else {
            Text("Uses the key from MaterialBox, or gives it yours. In MaterialBox, open Settings → Accounts → Sign in a device to get a code.", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
            Spacer(Modifier.height(18.dp))
            GlassField(address, { address = it; problem = null }, "Your server's address", null) {}
            Spacer(Modifier.height(10.dp))
            GlassField(code, { code = it; problem = null }, "Code", if (address.isBlank()) null else "Sign in", busy = trying) { trying = true; scope.launch { attempt { app.keySync.signIn(address, code) }.onFailure { problem = it.message }; trying = false } }
            (problem ?: s.problem)?.let { Text(it, Modifier.padding(28.dp, 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        }
        Text("Only the key and the model are shared, with every profile on your server. The server can read them, so use one you run yourself.", Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 24.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
    }
}

@Composable
private fun ModelSheet(chosen: String?, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; var words by remember { mutableStateOf("") }; var again by remember { mutableIntStateOf(0) }
    val all by produceState<Result<List<AiModel>>?>(null, again) { value = null; value = attempt { app.picks.models() } }
    SheetTitle("Choose a model")
    GlassField(words, { words = it }, "Search models", null) {}
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        val models = all?.getOrNull()
        if (all == null) item { Box(Modifier.fillMaxWidth().padding(60.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) } }
        else if (models == null) item { Nothing("Can't load the models", all?.exceptionOrNull()?.message.orEmpty(), Modifier.padding(vertical = 40.dp)) { PillButton("Try again", null) { again++ } } }
        else {
            val found = OpenRouter.sections(models, words)
            if (found.isEmpty()) item { Nothing("No such model", "Try another name.", Modifier.padding(vertical = 40.dp)) }
            found.forEach { (title, list) ->
                item(key = title) { SmallHeading(title, Modifier.padding(top = 20.dp, bottom = 4.dp)) }
                items(list, key = { "$title ${it.id}" }) { m -> Choice(m.name, m.priceLabel, m.id == chosen) { app.change { it.copy(aiModel = m) }; close() } }
            }
        }
    }
}

@Composable
private fun LikesSheetText(value: String, hint: String, onValue: (String) -> Unit) = Box(Modifier.padding(horizontal = 18.dp).fillMaxWidth().heightIn(min = 130.dp).clip(RoundedCornerShape(24.dp)).background(veil).padding(20.dp, 17.dp)) {
    BasicTextField(value, onValue, Modifier.fillMaxWidth().semantics { contentDescription = hint }, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink), cursorBrush = SolidColor(ink), maxLines = 8)
    if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = quiet)
}

@Composable
fun LikesSheet(now: String, onClose: () -> Unit) = GlassSheet(onClose) { close ->
    val app = LocalAppContainer.current; var words by rememberSaveable { mutableStateOf(now) }
    SheetTitle("What you like")
    Column(Modifier.imePadding()) {
        LikesSheetText(words, "Slow, eerie stories by the sea. No gore, and nothing over 500 pages.") { words = it.take(400) }
        Row(Modifier.padding(18.dp, 18.dp)) { PillButton("Save", null, bright = true, enabled = words.trim() != now) { app.change { it.copy(likes = words.trim()) }; close() } }
    }
}

/** Asking for something in your own words, and getting new suggestions. */
@Composable
fun AskSheet(onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val go = LocalGo.current; val asked by app.picks.asked.collectAsLive(); val work by app.picks.work.collectAsLive(); val books by app.library.books.collectAsLive(); val keys = LocalSoftwareKeyboardController.current
    var words by rememberSaveable { mutableStateOf(asked?.question.orEmpty()) }; val a = asked
    fun ask(q: String) { words = q; keys?.hide(); app.picks.ask(q) }
    SheetTitle("What are you in the mood for?")
    GlassField(words, { words = it }, "Short, funny and set on a boat", "Ask", busy = a != null && a.books == null && a.problem == null) { ask(words) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(min = 380.dp).imePadding(), contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)) {
        if (a == null) {
            item { Pills(listOf("A weekend read", "Something to laugh about", "A great narrator", "Like my last one").map { it to it }, "", onChoose = ::ask) }
            item {
                Column(Modifier.padding(top = 18.dp)) {
                    Line("New suggestions on Home", if (work.busy) "Looking for books…" else work.problem ?: "Another set, based on your library", Modifier.padding(horizontal = 6.dp), if (work.busy) null else app.picks::refresh) { if (work.busy) CircularProgressIndicator(Modifier.size(24.dp), color = ink, strokeWidth = 3.dp) else Icon(Icons.Rounded.Refresh, null, tint = quiet) }
                }
            }
        }
        a?.problem?.let { p -> item { Text(p, Modifier.padding(28.dp, 8.dp), style = MaterialTheme.typography.bodyLarge, color = quiet) } }
        items(a?.books.orEmpty(), key = { it.info.key }) { p -> Suggested(p, books?.any { it.id == p.info.key } == true) { close(); go.book(p.info) } }
        if (a?.books != null) item { Box(Modifier.padding(18.dp, 14.dp)) { PillButton("Ask something else", null) { words = ""; app.picks.forgetAsked() } } }
    }
}

@Composable
private fun Suggested(p: Pick, mine: Boolean, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(24.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
    BookCover(p.info, p.info.cover ?: p.info.square, Modifier.width(66.dp), RoundedCornerShape(9.dp), spine = false); Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Text(p.info.title, style = MaterialTheme.typography.titleMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(p.info.author, if (mine) "in your library" else null).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.reason.isNotEmpty()) Text(p.reason, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = 0.86f), maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

