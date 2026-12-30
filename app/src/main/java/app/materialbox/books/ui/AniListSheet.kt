package app.materialbox.books.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import app.materialbox.books.data.AniList
import app.materialbox.books.data.Entry
import app.materialbox.books.data.Link
import app.materialbox.books.details.Work
import app.materialbox.common.attempt
import kotlinx.coroutines.launch

internal fun AniList.Kept?.line() = when {
    this?.name == null -> "Keeps track of manga and light novels there"
    over || until <= System.currentTimeMillis() -> "Sign in again to go on"
    else -> { val n = links.values.count { it.asks }; "Signed in as $name" + if (n == 0) "" else if (n == 1) " · 1 series needs you" else " · $n series need you" }
}

/** Signs in to AniList, and says how that goes. */
@Composable
fun AniListSheet(onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; val go = LocalGo.current; val links = LocalUriHandler.current; val kept by app.aniList.state.collectAsLive(); val problem by app.aniList.problem.collectAsLive(); val works by app.reads.kept.collectAsLive(); val k = kept
    SheetTitle("AniList")
    val on = k?.name != null && !k.over && k.until > System.currentTimeMillis()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (on) {
            Text("Signed in as ${k.name}. The volumes you finish show up there by themselves.", style = MaterialTheme.typography.bodyLarge, color = ink)
            (problem ?: k.last.takeIf { it > 0 }?.let { "Last sent ${android.text.format.DateUtils.getRelativeTimeSpanString(it).toString().replaceFirstChar(Char::lowercase)}" })?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet) }
        } else {
            Text("Marks manga and light novels as being read or completed on AniList, with the volume you're at. It starts with what you've read so far.", style = MaterialTheme.typography.bodyLarge, color = ink)
            Text("It only goes one way: AniList changes nothing here. It asks for nearly your whole account, as it has no smaller permission. The sign-in stays locked on this phone.", style = MaterialTheme.typography.bodyMedium, color = quiet)
        }
    }
    if (on) works?.works?.filter { k.links[it.work.id]?.asks == true }?.forEach { f -> Line(f.work.title, "Which one is it on AniList?", Modifier.padding(horizontal = 6.dp), { close(); go.work(f.work) }) }
    Row(Modifier.padding(18.dp, 20.dp)) {
        if (on) PillButton("Sign out", null) { app.scope.launch { app.aniList.signOut() }; close() }
        else PillButton("Sign in", null, bright = true) { app.scope.launch { attempt { app.aniList.begin() }.onFailure { app.news.tryEmit(it.message ?: "This phone can't keep the sign-in safe") }.onSuccess { page -> attempt { links.openUri(page) }.onFailure { app.news.tryEmit("There's no browser to sign in with") } } }; close() }
    }
}

/** Which series on AniList is [w]? */
@Composable
internal fun AniListChoice(w: Work, link: Link?, onClose: () -> Unit) = GlassSheet(onClose, full = true) { close ->
    val app = LocalAppContainer.current; var query by remember { mutableStateOf(w.title) }; var asked by remember { mutableStateOf(w.title) }; var found by remember { mutableStateOf<Result<List<Entry>>?>(null) }
    LaunchedEffect(asked) { found = null; found = attempt { app.aniList.options(w, asked) } }
    fun choose(e: Entry?) { app.scope.launch { attempt { app.aniList.choose(w, e) }.onFailure { app.news.tryEmit(it.message ?: "That didn't work") } }; close() }
    SheetTitle("Which one is it on AniList?"); Text("If it's split into parts there, choose the first. The others follow.", Modifier.padding(24.dp, 0.dp, 24.dp, 14.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
    GlassField(query, { query = it }, "Title", "Search") { if (query.isNotBlank()) asked = query }
    Spacer(Modifier.height(10.dp)); val list = found?.getOrNull()
    if (found == null) Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ink) }
    else if (list.isNullOrEmpty()) Text(found?.exceptionOrNull()?.message ?: "Nothing by that name", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
    list?.forEach { e -> Choice(e.title, e.volumes?.let { if (it == 1) "1 volume" else "$it volumes" } ?: if (e.ended) null else "Still running", link?.entries?.firstOrNull()?.id == e.id) { choose(e) } }
    Choice("Leave it off AniList", null, link != null && link.entries.isEmpty() && !link.asks) { choose(null) }
    Spacer(Modifier.height(20.dp))
}
