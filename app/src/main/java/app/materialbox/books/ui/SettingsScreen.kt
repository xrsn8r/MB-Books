package app.materialbox.books.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.BuildConfig
import app.materialbox.books.addons.Addons
import app.materialbox.books.data.ThemeMode
import app.materialbox.books.data.TorBox
import app.materialbox.common.UpdateState
import app.materialbox.common.attempt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(room: Dp) {
    val app = LocalAppContainer.current; val go = LocalGo.current; val saved by app.prefs.value.collectAsLive(); val p = saved ?: return
    val shelf by app.addons.state.collectAsLive(); val books by app.library.books.collectAsLive(); val update by app.updates.state.collectAsLive()
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val more: @Composable RowScope.() -> Unit = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = quiet) }
    Backdrop(books?.maxByOrNull { it.opened }?.cover, strength = 0.55f, until = 0.36f)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 18.dp, bottom = room + 14.dp)) {
        item { PageTitle("Settings", Modifier.heightIn(min = 48.dp)) }
        group("Books") {
            val on = shelf?.books.orEmpty().count { it.on }
            Line("Addons", if (on == 0) "Where copies of books come from" else "$on on", onClick = go.addons, end = more); CardLine()
            Line("Google Books key", if (p.googleKey != null) "Saved on this phone" else "For better covers, descriptions and ratings", onClick = { asked = "google" }, end = more); CardLine()
            Line("TorBox", if (p.torBox != null) "Signed in" else "Fetches what some addons find", onClick = { asked = "torbox" }, end = more); CardLine()
            Line("Only download on Wi-Fi", null) { Toggle(p.wifiOnly, "Only download on Wi-Fi") { on -> app.change { it.copy(wifiOnly = on) } } }
        }
        group("Reading and listening") {
            Line("Pages", "${p.reading.paper.title} · ${p.reading.font.title} · ${if (p.reading.scroll) "scrolling" else "turning pages"}", onClick = { asked = "pages" }, end = more); CardLine()
            Line("Speed for new audiobooks", speedText(p.speed), onClick = { asked = "speed" }, end = more)
        }
        group("Look") {
            Column(Modifier.padding(vertical = 16.dp)) { Pills(ThemeMode.entries.map { it to it.title }, p.theme, inset = 18.dp) { t -> app.change { it.copy(theme = t) } } }; CardLine()
            Line("Pure black", "Saves battery in the dark") { Toggle(p.pureBlack, "Pure black") { on -> app.change { it.copy(pureBlack = on) } } }
        }
        group("App") {
            val s = update
            Line(if (s is UpdateState.Available) "Version ${s.update.version} is ready" else "Version ${BuildConfig.VERSION_NAME}", when (s) { is UpdateState.Checking -> "Looking…"; is UpdateState.UpToDate -> "This is the newest one"; is UpdateState.Available -> "Tap to install it"; is UpdateState.Downloading -> "Downloading ${percent(s.progress)}"; is UpdateState.Installing -> "Installing…"; is UpdateState.NeedsPermission -> "Allow installing, then come back"; is UpdateState.Failed -> s.message; else -> "Tap to look for a newer one" },
                onClick = { if (s is UpdateState.Available) app.updates.install(s.update) else app.updates.check() }, end = {}); CardLine()
            val links = LocalUriHandler.current
            Line("Thanks to", "Google Books, Apple Books and Open Library for book details, and Literata for the reading font", onClick = { links.openUri("https://github.com/xrsn8r/MaterialBox-Books") }, end = more)
        }
    }
    when (asked) {
        "google" -> GoogleSheet(p.googleKey) { asked = null }
        "torbox" -> TorBoxSheet(p.torBox != null) { asked = null }
        "pages" -> GlassSheet({ asked = null }) { SheetTitle("Pages"); PageSettings(p.reading) { change -> app.change { it.copy(reading = change(it.reading)) } } }
        "speed" -> SpeedSheet(p.speed, { asked = null }) { s -> app.change { it.copy(speed = s) } }
    }
}

private fun LazyListScope.group(title: String, content: @Composable ColumnScope.() -> Unit) = item { SmallHeading(title, Modifier.padding(top = 24.dp, bottom = 10.dp)); GlassCard(Modifier.padding(horizontal = 18.dp), content = content) }

/** A field on glass, with a button in it. */
@Composable
fun GlassField(value: String, onValue: (String) -> Unit, hint: String, button: String, secret: Boolean = false, busy: Boolean = false, onDone: () -> Unit) = Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth().clip(CircleShape).background(veil).padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    BasicTextField(value, onValue, Modifier.weight(1f).semantics { contentDescription = hint }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink), cursorBrush = SolidColor(ink), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false), keyboardActions = KeyboardActions(onDone = { if (value.isNotBlank() && !busy) onDone() })) { field -> Box { if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = quiet, maxLines = 1); field() } }
    Spacer(Modifier.width(8.dp)); if (busy) Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = ink) } else PillButton(button, null, bright = true, enabled = value.isNotBlank(), onClick = onDone)
}

@Composable
private fun GoogleSheet(key: String?, onClose: () -> Unit) = GlassSheet(onClose) { close ->
    val app = LocalAppContainer.current; val scope = rememberCoroutineScope(); val links = LocalUriHandler.current
    var typed by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    SheetTitle("Google Books key")
    Text("Optional. The key is free, and stays on this phone. In Google Cloud, make a project, turn on “Books API” and create an API key under Credentials.", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet)
    Spacer(Modifier.height(18.dp))
    if (key == null) GlassField(typed, { typed = it; problem = null }, "Paste your key", "Save", secret = true, busy = busy) { busy = true; scope.launch { attempt { app.find.check(typed.trim()) }.onSuccess { app.change { it.copy(googleKey = typed.trim()) }; close() }.onFailure { problem = it.message }; busy = false } }
    problem?.let { Text(it, Modifier.padding(28.dp, 10.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
    Row(Modifier.padding(18.dp, 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { PillButton("Get a key", null) { links.openUri("https://console.cloud.google.com/apis/library/books.googleapis.com") }; if (key != null) PillButton("Remove key", null) { app.change { it.copy(googleKey = null) }; close() } }
}

@Composable
private fun TorBoxSheet(signedIn: Boolean, onClose: () -> Unit) = GlassSheet(onClose) { close ->
    val app = LocalAppContainer.current; val links = LocalUriHandler.current; var again by remember { mutableIntStateOf(0) }
    SheetTitle("TorBox")
    if (signedIn) { Text("You're signed in. Addons that need it can fetch copies through your account.", Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyLarge, color = quiet); Box(Modifier.padding(18.dp)) { PillButton("Sign out", null) { app.change { it.copy(torBox = null) }; close() } }; return@GlassSheet }
    var code by remember { mutableStateOf<TorBox.SignIn?>(null) }; var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(again) {
        code = null; problem = null
        attempt {
            val s = app.torBox.startSignIn(); code = s; val end = System.currentTimeMillis() + s.forSeconds * 1000
            while (System.currentTimeMillis() < end) { delay(s.everySeconds * 1000); app.torBox.finishSignIn(s)?.let { t -> app.change { it.copy(torBox = t) }; close(); return@LaunchedEffect } }
            error("The code has expired")
        }.onFailure { problem = it.message; code = null }
    }
    val c = code
    Column(Modifier.fillMaxWidth().padding(24.dp, 4.dp, 24.dp, 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (problem != null) { Text(problem!!, style = MaterialTheme.typography.bodyLarge, color = quiet, textAlign = TextAlign.Center); PillButton("Try again", null, bright = true) { again++ } }
        else if (c == null) CircularProgressIndicator(color = ink)
        else { Text(c.code, style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp), color = ink); Text("Open TorBox and allow this code. This page closes by itself.", style = MaterialTheme.typography.bodyLarge, color = quiet, textAlign = TextAlign.Center); PillButton("Open TorBox", null, bright = true) { links.openUri(c.page) } }
    }
}
