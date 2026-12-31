package app.materialbox.books.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.common.Profile
import app.materialbox.common.SyncState
import app.materialbox.common.attempt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How things stand, for the row in Settings. */
internal fun syncLine(s: SyncState) = when {
    !s.signedIn -> s.error ?: "Your library and places on all your devices"
    s.profile == null -> "Choose a profile to sync your library"
    s.locked -> "Needs your sync key"
    s.error != null -> s.error!!
    else -> "On, as ${s.profile!!.name}"
}

/** Something that's being asked of the server: one thing at a time, and why it didn't work. */
private class Doing(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false); var problem by mutableStateOf<String?>(null)
    operator fun invoke(work: suspend () -> Unit) { if (busy) return; busy = true; problem = null; scope.launch { attempt { work() }.onFailure { problem = it.message ?: "Something went wrong" }; busy = false } }
}
@Composable private fun rememberDoing(): Doing { val scope = rememberCoroutineScope(); return remember { Doing(scope) } }

@Composable private fun Quiet(text: String) = Text(text, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
@Composable private fun Problem(text: String?) { if (text != null) Text(text, Modifier.padding(horizontal = 28.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Buttons(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
/** Something to copy by hand onto another device. */
@Composable private fun Big(text: String) = SelectionContainer { Text(text, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 2.sp), color = ink, textAlign = TextAlign.Center) }

@Composable
fun SyncSheet(onClose: () -> Unit) = GlassSheet(onClose, full = true) {
    val app = LocalAppContainer.current; val s by app.sync.state.collectAsLive()
    SheetTitle(when { !s.signedIn -> "Sync"; s.profile == null -> "Who's reading?"; s.locked -> "Your books are locked"; else -> "Sync" })
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when { !s.signedIn -> { ContinueWithAccount(); SignIn(s) } s.profile == null -> ChooseProfile(); s.locked -> Locked(); else -> Synced(s) }
    }
}

@Composable
private fun ColumnScope.SignIn(s: SyncState) {
    val app = LocalAppContainer.current; val doing = rememberDoing()
    var address by rememberSaveable(s.server) { mutableStateOf(s.server?.removePrefix("https://").orEmpty()) }; var code by rememberSaveable { mutableStateOf("") }
    Quiet("Keeps your library, places, highlights, addons and settings the same on all your devices, through your own MaterialBox server. Everything is locked on this phone first, so the server can't read it. The files of your books aren't sent.")
    GlassField(address, { address = it; doing.problem = null }, "Your server's address", null, keyboard = KeyboardType.Uri) {}
    GlassField(code, { code = it; doing.problem = null }, "Code", if (address.isBlank()) null else "Sign in", capitals = true, busy = doing.busy) { doing { app.sync.awaitCode(app.sync.claimCode(address, code.trim())) } }
    Problem(doing.problem ?: s.error)
    Quiet("For the first device, get the code in MaterialBox: Settings → Accounts → Sign in a device. After that, get it here in MB Books on a device that already syncs, so it can open your books too.")
}

@Composable
private fun ColumnScope.ChooseProfile() {
    val app = LocalAppContainer.current; val doing = rememberDoing(); var tries by remember { mutableIntStateOf(0) }
    val found by produceState<Result<List<Profile>>?>(null, tries) { value = null; value = attempt { app.sync.profiles() } }
    var locked by remember { mutableStateOf<Profile?>(null) }; val p = locked; val list = found
    when {
        p != null -> {
            var pin by remember { mutableStateOf("") }
            Quiet("Enter ${p.name}'s PIN.")
            GlassField(pin, { new -> pin = new.filter(Char::isDigit).take(4); doing.problem = null }, "PIN", if (pin.length == 4) "Unlock" else null, secret = true, keyboard = KeyboardType.NumberPassword, busy = doing.busy) { if (pin.length == 4) doing { app.sync.choose(p, pin) } }
        }
        list == null -> Quiet("Loading your profiles…")
        list.isFailure -> { Problem(list.exceptionOrNull()?.message); Buttons { PillButton("Try again", null, bright = true) { tries++ } } }
        else -> { Quiet("Your books are kept with this profile."); GlassCard(Modifier.padding(horizontal = 18.dp)) { list.getOrThrow().forEachIndexed { i, each -> if (i > 0) CardLine(); Line(each.name, if (each.locked) "Needs its PIN" else null, onClick = { if (each.locked) locked = each else doing { app.sync.choose(each) } }) } } }
    }
    Problem(doing.problem)
    Buttons { if (p != null) PillButton("Back", null) { locked = null; doing.problem = null }; PillButton("Sign out", null) { app.scope.launch { app.sync.signOut() } } }
}

@Composable
private fun ColumnScope.Locked() {
    val app = LocalAppContainer.current; val doing = rememberDoing(); var key by remember { mutableStateOf("") }; var lost by remember { mutableStateOf(false) }
    if (lost) {
        Quiet("Without the key, what was synced so far can't be opened. You can start over: the server forgets it and gets what's on this phone instead, with a new key. Your other devices keep what they have and need the new key to sync again.")
        Problem(doing.problem)
        Buttons { PillButton("Start over", null, bright = true, enabled = !doing.busy) { doing { app.sync.startOver() } }; PillButton("Back", null) { lost = false } }
        return
    }
    Quiet("Enter the sync key from a device that already syncs MB Books. There it's under Settings → Sync.")
    GlassField(key, { key = it; doing.problem = null }, "Sync key", "Unlock", capitals = true, busy = doing.busy) { doing { app.sync.unlock(key) } }
    Problem(doing.problem)
    Buttons { PillButton("I lost the key", null) { lost = true }; PillButton("Sign out", null) { app.scope.launch { app.sync.signOut() } } }
}

@Composable
private fun ColumnScope.Synced(s: SyncState) {
    val app = LocalAppContainer.current; val doing = rememberDoing(); var page by rememberSaveable { mutableStateOf<String?>(null) }
    val prefs by app.prefs.value.collectAsLive(); val key by app.keySync.state.collectAsLive()
    when (page) {
        "add" -> AddDevice { page = null }
        "key" -> { Big(s.key.orEmpty()); Quiet("Keep it somewhere safe, such as your password manager. It opens your synced books on a new device when no other one is at hand. The server doesn't know it, so it can't be recovered."); Buttons { PillButton("Done", null, bright = true) { page = null } } }
        "out" -> { Quiet("Everything stays on this phone and on the server. To sync again you need your sync key, or another device that has it."); Buttons { PillButton("Sign out", null, bright = true) { app.scope.launch { app.sync.signOut() } }; PillButton("Cancel", null) { page = null } } }
        else -> {
            GlassCard(Modifier.padding(horizontal = 18.dp)) {
                Line("${s.profile?.name} on ${s.server.orEmpty().substringAfter("://")}", when {
                    s.syncing -> "Syncing…"
                    s.error != null -> s.error
                    s.last == 0L -> "Not synced yet"
                    System.currentTimeMillis() - s.last < 60_000 -> "Synced just now"
                    else -> "Synced " + DateUtils.getRelativeTimeSpanString(s.last).toString().replaceFirstChar { it.lowercase() }
                }, onClick = { doing { app.sync.syncNow(); app.keySync.sync() } }); CardLine()
                Line("Add a device", "Shows a code to type there", onClick = { page = "add" }); CardLine()
                Line("Sync key", "Opens your books without another device", onClick = { page = "key" }); CardLine()
                Line("Share the OpenRouter key", key?.problem ?: "With MaterialBox and every profile on your server, which can read it") { Toggle(prefs?.shareKey == true, "Share the OpenRouter key") { on -> app.change { it.copy(shareKey = on) } } }
            }
            Quiet("Downloads and your TorBox sign-in stay on each device.")
            Buttons { PillButton("Sync now", null, bright = true, enabled = !s.syncing) { doing { app.sync.syncNow(); app.keySync.sync() } }; PillButton("Sign out", null) { page = "out" } }
        }
    }
}

/** Shows a code to type on a new device, which then gets the key as well. */
@Composable
private fun ColumnScope.AddDevice(onDone: () -> Unit) {
    val sync = LocalAppContainer.current.sync; val server = remember { sync.state.value.server?.substringAfter("://").orEmpty() }
    var code by remember { mutableStateOf<String?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var added by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    LaunchedEffect(Unit) {
        // A new code replaces one that expired.
        while (added == null && problem == null) attempt { val c = sync.offerCode(); code = c.code; sync.awaitTyped(c)?.let { added = it.deviceName to sync.approve(c.code, it) } }.onFailure { problem = it.message ?: "Something went wrong" }
    }
    val done = added
    if (done != null) Quiet("${done.first} is signed in. " + if (done.second) "Your books show up there in a moment." else "If it asks for your sync key, you find it here.")
    else if (problem != null) Problem(problem)
    else { Quiet("In MB Books on the new device, enter $server and this code. Keep this open until it's done."); Big(code ?: "…"); Quiet("It works once, for five minutes. Only type it on a device you own.") }
    Buttons { PillButton(if (done != null) "Done" else "Cancel", null, bright = done != null, onClick = onDone) }
    Spacer(Modifier.height(1.dp))
}
