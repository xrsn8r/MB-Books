package app.materialbox.books.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.books.addons.Addons
import app.materialbox.books.data.TorBox
import app.materialbox.common.attempt
import kotlinx.coroutines.delay

/** Signing in to TorBox once is enough for every addon that needs it. */
@Composable
fun TorBoxSheet(signedIn: Boolean, onClose: () -> Unit) = GlassSheet(onClose) { close ->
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
        else { Text(c.code, style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp), color = ink); Text("Open TorBox and allow this code. This page closes by itself, and every addon that needs TorBox can use it.", style = MaterialTheme.typography.bodyLarge, color = quiet, textAlign = TextAlign.Center); PillButton("Open TorBox", null, bright = true) { links.openUri(c.page) } }
    }
}
