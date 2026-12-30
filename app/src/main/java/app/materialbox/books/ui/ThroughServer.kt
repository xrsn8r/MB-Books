package app.materialbox.books.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.books.manga.Trial
import app.materialbox.common.attempt
import kotlinx.coroutines.launch

/** Your own server in between, so the network you're on doesn't know the sites. */
@Composable
fun ThroughServer(modifier: Modifier = Modifier) {
    var trying by remember { mutableStateOf(false) }
    GlassCard(modifier) { ServerSwitch(); CardLine(); Line("Check that it works", "Your server, the address sites see, and FlareSolverr", onClick = { trying = true }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) } }
    if (trying) TrialSheet { trying = false }
}

@Composable
private fun ServerSwitch() {
    val app = LocalAppContainer.current; val prefs by app.prefs.value.collectAsLive(); val s by app.sync.state.collectAsLive(); val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }; val on = prefs?.throughServer == true
    Line("Through your server", problem ?: when { on && !s.signedIn -> "Sign in to your server again, or nothing loads"; on -> "Your internet provider sees your server instead of the sites. Without it, nothing loads."; !s.signedIn -> "Hides the sites from your internet provider. Turn on Sync in Settings first."; else -> "Hides the sites from your internet provider" }) {
        if (busy) CircularProgressIndicator(Modifier.size(28.dp), color = ink, strokeWidth = 3.dp)
        else Toggle(on, "Through your server") { new -> busy = true; problem = null; scope.launch { attempt { app.throughServer(new) }.onFailure { problem = it.message ?: "That didn't work" }; busy = false } }
    }
}

/** Tries each part for real, and says what came of it. */
@Composable
private fun TrialSheet(onClose: () -> Unit) = GlassSheet(onClose) {
    val app = LocalAppContainer.current; val prefs by app.prefs.value.collectAsLive(); var found by remember { mutableStateOf<Map<Trial.Part, Trial.Found>>(emptyMap()) }; var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) { found = emptyMap(); app.trial.run().collect { found = it } }
    val done = found.size == Trial.Part.entries.size; val works = found[Trial.Part.SERVER]?.ok == true && found[Trial.Part.ADDRESS]?.ok == true
    SheetTitle(if (!done) "Checking…" else if (!works) "Something's wrong" else if (prefs?.throughServer == true) "It works" else "It works, but it's off")
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(when { done && works && prefs?.throughServer != true -> "Turn on “Through your server” to use it. Until then, extensions go to sites directly."; done && !works && prefs?.throughServer == true -> "Until this is solved, extensions may load nothing. They won't go to sites directly."; done && works -> "Extensions go through your server, and sites see its address instead of yours."; else -> "This tries it for real, by opening a page of Cloudflare's that tells which address you come from." }, Modifier.padding(24.dp, 0.dp, 24.dp, 14.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
        GlassCard(Modifier.padding(horizontal = 18.dp)) {
            Trial.Part.entries.forEachIndexed { i, p ->
                if (i > 0) CardLine(); val f = found[p]
                Line(p.title, f?.said ?: when (p) { Trial.Part.SERVER -> "Asking it…"; Trial.Part.ADDRESS -> "Looking from there and from here…"; Trial.Part.CHECKS -> "Letting FlareSolverr open a page…" }) {
                    Spacer(Modifier.size(12.dp))
                    if (f == null) CircularProgressIndicator(Modifier.size(26.dp), color = ink, strokeWidth = 3.dp)
                    else Icon(when (f.ok) { true -> Icons.Rounded.Check; false -> Icons.Rounded.Close; null -> Icons.Rounded.Remove }, when (f.ok) { true -> "Works"; false -> "Doesn't work"; null -> "Not there" }, Modifier.size(28.dp), tint = when (f.ok) { true -> ink; false -> MaterialTheme.colorScheme.error; null -> quiet })
                }
            }
        }
        PillButton("Check again", null, Modifier.align(Alignment.CenterHorizontally).padding(top = 18.dp, bottom = 26.dp), bright = done && !works) { if (done) tries++ }
    }
}
